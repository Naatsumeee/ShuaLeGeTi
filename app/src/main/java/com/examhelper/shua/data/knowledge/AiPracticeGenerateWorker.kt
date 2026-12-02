package com.examhelper.shua.data.knowledge

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.examhelper.shua.R
import com.examhelper.shua.ShuaApp
import com.examhelper.shua.data.db.AiPracticeQuestion
import com.examhelper.shua.data.db.KnowledgeNode
import com.examhelper.shua.data.db.LlmProvider
import com.examhelper.shua.data.db.QuestionType
import com.examhelper.shua.data.ingest.DocumentIngestor
import com.examhelper.shua.data.llm.AiUsageCategory
import com.examhelper.shua.data.llm.AiUsageContext
import com.examhelper.shua.data.llm.LlmException
import com.examhelper.shua.data.llm.Prompts
import com.examhelper.shua.data.llm.ReasoningEffort
import com.examhelper.shua.data.model.JsonCodec
import com.examhelper.shua.data.ocr.MlKitOcrEngine
import com.examhelper.shua.data.ocr.RapidOcrEngine
import com.examhelper.shua.data.parse.ChunkPlanner
import com.examhelper.shua.data.repo.KnowledgeRepository
import com.examhelper.shua.data.settings.OcrEngine
import com.examhelper.shua.data.storage.AppStorage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import java.util.UUID
import kotlin.math.min

/**
 * 后台 AI 定制出题 Worker：
 * 1. 基于已有知识库选中节点出题（自动带入节点 ID，做完后可精确回写掌握度）；
 * 2. 基于用户上传的外部文档出题（若勾选「保存为知识库」，会同步将提取内容建库后出题；否则临时切块出题）。
 */
class AiPracticeGenerateWorker(
    appContext: Context,
    params: androidx.work.WorkerParameters
) : CoroutineWorker(appContext, params) {

    companion object {
        const val KEY_SESSION_ID = "sessionId"
        const val KEY_SOURCE_URI = "sourceUri"
        const val CHANNEL_ID = "ai_practice_gen"
        private const val NOTIFICATION_ID = 2031

        fun uniqueName(sessionId: String) = "ai_practice_$sessionId"

        fun enqueue(context: Context, sessionId: String, sourceUri: String? = null) {
            val req = OneTimeWorkRequestBuilder<AiPracticeGenerateWorker>()
                .setInputData(
                    workDataOf(
                        KEY_SESSION_ID to sessionId,
                        KEY_SOURCE_URI to sourceUri
                    )
                )
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .build()
            WorkManager.getInstance(context)
                .enqueueUniqueWork(uniqueName(sessionId), ExistingWorkPolicy.REPLACE, req)
        }

        fun cancel(context: Context, sessionId: String) {
            WorkManager.getInstance(context).cancelUniqueWork(uniqueName(sessionId))
        }
    }

    private val container by lazy { ShuaApp.instance.container }

    override suspend fun doWork(): Result {
        val sessionId = inputData.getString(KEY_SESSION_ID) ?: return Result.failure()
        val dao = container.database.aiPracticeDao()
        val session = dao.getSession(sessionId) ?: return Result.failure()

        try {
            runCatching { setForeground(foregroundInfo("正在准备 AI 出题…", 0, 0)) }
            val provider = selectProvider() ?: return fail(sessionId, "尚未配置可用大模型，请到设置页添加并启用模型")
            val config = runCatching {
                JsonCodec.json.decodeFromString<AiPracticeConfig>(session.configJson)
            }.getOrDefault(AiPracticeConfig())

            val taskId = "prac_${sessionId}_${UUID.randomUUID()}"
            var workingKbId = config.kbId
            var workingNodes: List<KnowledgeNode> = emptyList()
            var tempDocText: String? = null

            if (config.sourceKind == "DOC") {
                val uriStr = inputData.getString(KEY_SOURCE_URI)?.takeIf { it.isNotBlank() }
                    ?: return fail(sessionId, "缺少上传文档来源，请重新选择文件")
                val uri = Uri.parse(uriStr)
                val settings = container.settings.settings.first()
                val engine = if (settings.ocrEngine == OcrEngine.RAPID_OCR) RapidOcrEngine(applicationContext) else MlKitOcrEngine()
                val ingestor = DocumentIngestor(applicationContext, engine)
                val extracted = ingestor.ingest(uri) { p ->
                    runCatching { setForeground(foregroundInfo(p.message, p.current, p.total)) }
                }
                if (extracted.isBlank()) return fail(sessionId, "文档未提取到有效文字")

                if (config.saveDocAsKb) {
                    val kbName = config.docFileName?.substringBeforeLast('.')?.ifBlank { "文档知识库" } ?: "文档知识库"
                    val kbId = container.knowledgeRepo.createBuildingBase(
                        name = kbName,
                        description = "出题时自动沉淀的知识库",
                        sourceBankId = null,
                        sourceFileName = config.docFileName,
                        styleKey = config.styleKey,
                        customStylePrompt = config.customStylePrompt
                    )
                    AppStorage.knowledgeSourceFile(applicationContext, kbId.toString()).writeText(extracted, Charsets.UTF_8)
                    // 提炼前两段生成首批节点（确保即刻可用，后续可在知识库里按风格重生成全本）
                    val chunks = ChunkPlanner.plan(extracted, 4200, overlapLines = 4).take(4)
                    val styleInst = KnowledgeStyles.buildStyleInstruction(config.styleKey, config.customStylePrompt)
                    chunks.forEachIndexed { idx, ch ->
                        val p = "知识库名称：$kbName（第 ${idx + 1}/${chunks.size} 段）\n$styleInst\n\n${ch.text}"
                        val res = container.llmClient.chatWithUsage(
                            provider = provider,
                            systemPrompt = Prompts.KNOWLEDGE_BUILD_DEFAULT,
                            userPrompt = p,
                            jsonMode = true,
                            maxTokens = 4096,
                            reasoningEffort = ReasoningEffort.NONE,
                            usageContext = AiUsageContext(AiUsageCategory.KNOWLEDGE_BUILD, taskId)
                        )
                        val parsed = KnowledgeJsonParser.parseBatch(res.content)
                        container.knowledgeRepo.insertBatch(kbId, null, parsed)
                    }
                    val createdNodes = container.knowledgeRepo.nodesOf(kbId)
                    container.knowledgeRepo.getBase(kbId)?.let { base ->
                        container.knowledgeRepo.updateBaseMeta(
                            base.copy(
                                status = "READY",
                                nodeCount = createdNodes.size,
                                buildProgress = 1,
                                buildTotal = 1,
                                buildMessage = "已同步建库（${createdNodes.size} 节点）"
                            )
                        )
                    }
                    workingKbId = kbId
                    workingNodes = createdNodes
                    dao.upsertSession(session.copy(kbId = kbId, kbName = kbName))
                } else {
                    tempDocText = extracted
                }
            } else if (workingKbId != null) {
                val allNodes = container.knowledgeRepo.nodesOf(workingKbId)
                workingNodes = if (config.selectedNodeIds.isEmpty()) {
                    allNodes
                } else {
                    val expanded = KnowledgeRepository.collectSubtreeIds(allNodes, config.selectedNodeIds.toSet())
                    allNodes.filter { it.id in expanded }.ifEmpty { allNodes }
                }
            }

            val totalWanted = config.count.coerceIn(3, 50)
            val generated = mutableListOf<AiPracticeJsonParser.GeneratedQuestionDraft>()
            val batchSize = 10
            val batches = (totalWanted + batchSize - 1) / batchSize
            val types = config.types.mapNotNull { runCatching { QuestionType.valueOf(it) }.getOrNull() }
                .ifEmpty { listOf(QuestionType.SINGLE, QuestionType.MULTIPLE, QuestionType.JUDGE) }
            val diff = runCatching { PracticeDifficulty.valueOf(config.difficulty) }.getOrDefault(PracticeDifficulty.MEDIUM)

            val docChunks = tempDocText?.let { ChunkPlanner.plan(it, 3600, overlapLines = 4) }.orEmpty()

            for (b in 0 until batches) {
                val need = min(batchSize, totalWanted - generated.size)
                if (need <= 0) break
                runCatching { setForeground(foregroundInfo("正在生成第 ${b + 1}/$batches 批练习题…", b, batches)) }

                val existingStems = generated.map { it.stem.take(40) }
                val userPrompt = if (workingNodes.isNotEmpty()) {
                    // 轮转切片保证覆盖勾选的全部知识点
                    val sliceStart = (b * 8) % workingNodes.size
                    val pickedNodes = (0 until min(10, workingNodes.size)).map {
                        workingNodes[(sliceStart + it) % workingNodes.size]
                    }
                    buildKbPracticePrompt(pickedNodes, need, types, diff, existingStems)
                } else {
                    val chunk = docChunks.getOrNull(b % docChunks.size.coerceAtLeast(1))?.text ?: tempDocText.orEmpty().take(3600)
                    buildDocPracticePrompt(chunk, need, types, diff, existingStems)
                }

                val allowedIds = workingNodes.map { it.id }.toSet()
                val fallbackTag = workingNodes.firstOrNull()?.title ?: session.kbName
                val batchDrafts = callWithRetry(provider, userPrompt, allowedIds, fallbackTag, taskId)
                generated += batchDrafts.take(need)
            }

            if (generated.isEmpty()) {
                return fail(sessionId, "AI 未能生成有效题目，请调整范围或更换模型重试")
            }

            val entities = generated.mapIndexed { idx, d ->
                AiPracticeQuestion(
                    sessionId = sessionId,
                    orderIndex = idx,
                    type = d.type,
                    subtype = d.subtype,
                    stem = d.stem,
                    optionsJson = if (d.options.isEmpty()) null else JsonCodec.encodeOptions(d.options),
                    answer = d.answer,
                    analysis = d.analysis,
                    difficulty = diff.name,
                    knowledgeNodeIdsJson = if (d.knowledgeNodeIds.isEmpty()) null else JsonCodec.encodeIdList(d.knowledgeNodeIds),
                    knowledgeTagsJson = JsonCodec.encodeStringList(d.knowledgeTags)
                )
            }
            dao.deleteQuestionsBySession(sessionId)
            dao.insertQuestions(entities)

            val latestSession = dao.getSession(sessionId) ?: session
            dao.upsertSession(
                latestSession.copy(
                    kbId = workingKbId,
                    status = "IN_PROGRESS",
                    totalCount = entities.size,
                    answeredCount = 0,
                    correctCount = 0
                )
            )
            return Result.success()
        } catch (e: CancellationException) {
            dao.getSession(sessionId)?.let { cur ->
                dao.upsertSession(cur.copy(status = "CANCELED"))
            }
            throw e
        } catch (e: Exception) {
            return fail(sessionId, e.message ?: e.javaClass.simpleName)
        }
    }

    private suspend fun callWithRetry(
        provider: LlmProvider,
        userPrompt: String,
        allowedNodeIds: Set<Long>,
        fallbackTag: String,
        taskId: String
    ): List<AiPracticeJsonParser.GeneratedQuestionDraft> {
        val delays = longArrayOf(0L, 1200L, 2400L)
        var lastErr: Throwable? = null
        for (wait in delays) {
            if (wait > 0L) delay(wait)
            try {
                val res = container.llmClient.chatWithUsage(
                    provider = provider,
                    systemPrompt = Prompts.AI_PRACTICE_GENERATE_DEFAULT,
                    userPrompt = userPrompt,
                    jsonMode = true,
                    maxTokens = 4096,
                    reasoningEffort = ReasoningEffort.NONE,
                    usageContext = AiUsageContext(AiUsageCategory.AI_PRACTICE_GENERATE, taskId)
                )
                val parsed = AiPracticeJsonParser.parseQuestions(res.content, allowedNodeIds, fallbackTag)
                if (parsed.isNotEmpty()) return parsed
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastErr = e
                val msg = e.message.orEmpty()
                if (e is LlmException && listOf("400", "401", "403", "404").any { msg.contains("HTTP $it") || msg.contains("$it ") }) break
            }
        }
        throw lastErr ?: IllegalStateException("AI 出题失败")
    }

    private fun buildKbPracticePrompt(
        nodes: List<KnowledgeNode>,
        count: Int,
        types: List<QuestionType>,
        difficulty: PracticeDifficulty,
        avoidStems: List<String>
    ): String = buildString {
        appendLine("出题数量：精确 $count 道")
        appendLine("允许题型：${types.joinToString(", ") { it.name }}")
        appendLine("目标难度：${difficulty.label}（${difficulty.desc}）")
        if (avoidStems.isNotEmpty()) {
            appendLine("请避免与以下已出题干重复：${avoidStems.joinToString(" | ")}")
        }
        appendLine()
        appendLine("请围绕以下知识库节点命制题目，并在每题的 knowledgeNodeIds 中填入对应的数字 ID：")
        nodes.forEach { n ->
            appendLine("[节点ID=${n.id}] 标题：${n.title}")
            if (!n.summary.isNullOrBlank()) appendLine("摘要：${n.summary}")
            appendLine("内容：${n.contentMarkdown.take(500)}")
            appendLine()
        }
    }

    private fun buildDocPracticePrompt(
        docChunk: String,
        count: Int,
        types: List<QuestionType>,
        difficulty: PracticeDifficulty,
        avoidStems: List<String>
    ): String = buildString {
        appendLine("出题数量：精确 $count 道")
        appendLine("允许题型：${types.joinToString(", ") { it.name }}")
        appendLine("目标难度：${difficulty.label}（${difficulty.desc}）")
        if (avoidStems.isNotEmpty()) {
            appendLine("请避免与以下已出题干重复：${avoidStems.joinToString(" | ")}")
        }
        appendLine()
        appendLine("请基于以下参考文档内容出题（knowledgeNodeIds 填 []，knowledgeTags 务必写明每题考查的核心知识点名称）：")
        appendLine(docChunk)
    }

    private suspend fun selectProvider(): LlmProvider? {
        val dao = container.database.providerDao()
        return dao.getPrimary()?.takeIf { it.enabled } ?: dao.observeEnabled().first().firstOrNull()
    }

    private suspend fun fail(sessionId: String, msg: String): Result {
        val dao = container.database.aiPracticeDao()
        dao.getSession(sessionId)?.let { cur ->
            dao.upsertSession(cur.copy(status = "FAILED", title = "${cur.title} · $msg".take(120)))
        }
        return Result.failure()
    }

    private fun foregroundInfo(text: String, progress: Int, total: Int): ForegroundInfo {
        val nm = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "AI 定制出题", NotificationManager.IMPORTANCE_LOW)
        )
        val notification = Notification.Builder(applicationContext, CHANNEL_ID)
            .setContentTitle("刷了个题 · AI 定制出题")
            .setContentText(text)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .apply {
                if (total > 0) setProgress(total, progress.coerceIn(0, total), false)
                else setProgress(0, 0, true)
            }
            .build()
        return if (Build.VERSION.SDK_INT >= 29) {
            ForegroundInfo(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(NOTIFICATION_ID, notification)
        }
    }
}
