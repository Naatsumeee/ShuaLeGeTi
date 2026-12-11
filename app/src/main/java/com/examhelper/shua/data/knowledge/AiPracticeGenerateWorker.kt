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
import com.examhelper.shua.data.db.KnowledgeNode
import com.examhelper.shua.data.db.LlmProvider
import com.examhelper.shua.data.db.Question
import com.examhelper.shua.data.db.QuestionBank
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlin.math.min

/**
 * 后台 AI 定制出题 Worker：
 * 1. 基于已有知识库选中节点或上传文档，按 1-200 题分批并发命题；
 * 2. 直接创建独立 QuestionBank（归属「AI出题 → 知识库名」二级文件夹，默认不占首页），
 *    每完成一批立即增量写库并更新进度，驱动等待页进度条与实时题目预览。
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
        const val MIN_COUNT = 1
        const val MAX_COUNT = 200
        private const val BATCH_SIZE = 10
        private const val MAX_CONCURRENCY = 3

        fun uniqueName(sessionId: String) = "ai_practice_$sessionId"

        internal fun formatPracticeStyleDirective(practiceStylePrompt: String?): String {
            val trimmed = practiceStylePrompt?.trim().orEmpty()
            if (trimmed.isEmpty()) return ""
            return buildString {
                appendLine("【最高优先级 · 用户自定义出题风格要求】")
                appendLine("以下自定义风格具有最高执行权重。除必须遵守 JSON 输出格式与内容准确无误外，若常规题型/难度默认倾向与下列要求存在侧重差异，必须优先服从并严格落实用户的自定义风格：")
                appendLine(trimmed)
                appendLine()
            }
        }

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

        /** 进程意外被杀重启后，清理卡在 GENERATING 但已无活跃 Worker 的出题任务，保留已落库题目。 */
        fun reconcileStaleSessions(context: Context) {
            runCatching {
                val app = context.applicationContext as? ShuaApp ?: return
                val wm = WorkManager.getInstance(app)
                val dao = app.container.database.aiPracticeDao()
                val questionDao = app.container.database.questionDao()
                kotlinx.coroutines.runBlocking {
                    dao.allSessions().filter { it.status == "GENERATING" }.forEach { s ->
                        val infos = runCatching { wm.getWorkInfosForUniqueWork(uniqueName(s.id)).get() }.getOrDefault(emptyList())
                        val active = infos.any {
                            it.state == androidx.work.WorkInfo.State.RUNNING ||
                                it.state == androidx.work.WorkInfo.State.ENQUEUED ||
                                it.state == androidx.work.WorkInfo.State.BLOCKED
                        }
                        if (!active) {
                            val savedId = s.savedBankId
                            val kept = savedId?.let { questionDao.countByBank(it) } ?: 0
                            if (savedId != null && kept > 0) {
                                dao.upsertSession(
                                    s.copy(
                                        status = "IN_PROGRESS",
                                        totalCount = kept,
                                        generatedCount = kept,
                                        progressMessage = "上次出题因进程退出中断，已保留已生成的 $kept 题"
                                    )
                                )
                            } else {
                                if (savedId != null) runCatching { app.container.bankRepo.deleteBank(savedId) }
                                dao.upsertSession(
                                    s.copy(
                                        status = "FAILED",
                                        savedBankId = null,
                                        totalCount = 0,
                                        generatedCount = 0,
                                        progressMessage = "上次出题因进程退出中断，请重新发起"
                                    )
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    private val container by lazy { ShuaApp.instance.container }

    override suspend fun doWork(): Result {
        val sessionId = inputData.getString(KEY_SESSION_ID) ?: return Result.failure()
        val dao = container.database.aiPracticeDao()
        val bankDao = container.database.bankDao()
        val questionDao = container.database.questionDao()
        val session = dao.getSession(sessionId) ?: return Result.failure()
        var targetBankId: Long? = session.savedBankId

        suspend fun updateProgress(
            msg: String,
            generated: Int,
            doneBatches: Int,
            totalBatches: Int,
            kbId: Long? = null,
            kbName: String? = null,
            savedBankId: Long? = null
        ) {
            val cur = dao.getSession(sessionId) ?: return
            if (cur.status == "CANCELED") return
            dao.upsertSession(
                cur.copy(
                    kbId = kbId ?: cur.kbId,
                    kbName = kbName ?: cur.kbName,
                    savedBankId = savedBankId ?: cur.savedBankId,
                    progressMessage = msg,
                    generatedCount = generated,
                    batchDone = doneBatches,
                    batchTotal = totalBatches
                )
            )
        }

        try {
            runCatching { setForeground(foregroundInfo("正在准备 AI 出题…", 0, 0)) }
            val provider = selectProvider() ?: return fail(sessionId, "尚未配置可用大模型，请到设置页添加并启用模型")
            val config = runCatching {
                JsonCodec.json.decodeFromString<AiPracticeConfig>(session.configJson)
            }.getOrDefault(AiPracticeConfig())

            val totalWanted = config.count.coerceIn(MIN_COUNT, MAX_COUNT)
            val batches = (totalWanted + BATCH_SIZE - 1) / BATCH_SIZE
            val taskId = "prac_${sessionId}_${UUID.randomUUID()}"
            var workingKbId = config.kbId
            var categoryName = session.kbName.ifBlank { "AI 定制出题" }
            var workingNodes: List<KnowledgeNode> = emptyList()
            var tempDocText: String? = null

            updateProgress("正在整理知识范围…", 0, 0, batches)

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

                val docTitle = config.docFileName?.substringBeforeLast('.')?.ifBlank { "上传文档" } ?: "上传文档"
                categoryName = docTitle

                if (config.saveDocAsKb) {
                    updateProgress("正在从文档沉淀知识库节点…", 0, 0, batches)
                    val kbId = container.knowledgeRepo.createBuildingBase(
                        name = docTitle,
                        description = "出题时自动沉淀的知识库",
                        sourceBankId = null,
                        sourceFileName = config.docFileName,
                        styleKey = config.styleKey,
                        customStylePrompt = config.customStylePrompt
                    )
                    AppStorage.knowledgeSourceFile(applicationContext, kbId.toString()).writeText(extracted, Charsets.UTF_8)
                    val chunks = ChunkPlanner.plan(extracted, 4200, overlapLines = 4).take(4)
                    val styleInst = KnowledgeStyles.buildStyleInstruction(config.styleKey, config.customStylePrompt)
                    chunks.forEachIndexed { idx, ch ->
                        val p = "知识库名称：$docTitle（第 ${idx + 1}/${chunks.size} 段）\n$styleInst\n\n${ch.text}"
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
                } else {
                    tempDocText = extracted
                }
            } else if (workingKbId != null) {
                container.knowledgeRepo.getBase(workingKbId)?.let { base ->
                    categoryName = base.name
                }
                val allNodes = container.knowledgeRepo.nodesOf(workingKbId)
                workingNodes = if (config.selectedNodeIds.isEmpty()) {
                    allNodes
                } else {
                    val expanded = KnowledgeRepository.collectSubtreeIds(allNodes, config.selectedNodeIds.toSet())
                    allNodes.filter { it.id in expanded }.ifEmpty { allNodes }
                }
            }

            val types = config.types.mapNotNull { runCatching { QuestionType.valueOf(it) }.getOrNull() }
                .ifEmpty { listOf(QuestionType.SINGLE, QuestionType.MULTIPLE, QuestionType.JUDGE) }
            val diff = runCatching { PracticeDifficulty.valueOf(config.difficulty) }.getOrDefault(PracticeDifficulty.MEDIUM)

            // 立即创建独立 AI 题库，便于每批出题增量落库并实时预览
            val now = System.currentTimeMillis()
            val stamp = SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(now))
            val bankId = targetBankId ?: bankDao.insert(
                QuestionBank(
                    name = "${categoryName} · ${diff.label} ($stamp)",
                    sourceFileName = "AI智能出题",
                    questionCount = 0,
                    createdAt = now,
                    updatedAt = now,
                    aiCategory = categoryName,
                    aiKbId = workingKbId,
                    showOnHome = false
                )
            )
            targetBankId = bankId
            updateProgress(
                msg = "正在启动命题（共 $batches 批，目标 $totalWanted 题）…",
                generated = 0,
                doneBatches = 0,
                totalBatches = batches,
                kbId = workingKbId,
                kbName = categoryName,
                savedBankId = bankId
            )

            val docChunks = tempDocText?.let { ChunkPlanner.plan(it, 3600, overlapLines = 4) }.orEmpty()
            val allowedIds = workingNodes.map { it.id }.toSet()
            val fallbackTag = workingNodes.firstOrNull()?.title ?: categoryName

            // 计算每批目标题数，避免并发总和超过 totalWanted
            val batchCounts = (0 until batches).map { idx ->
                val remaining = totalWanted - idx * BATCH_SIZE
                min(BATCH_SIZE, remaining)
            }

            val mutex = Mutex()
            val sem = Semaphore(min(MAX_CONCURRENCY, batches.coerceAtLeast(1)))
            val seenStemKeys = HashSet<String>()
            var insertedTotal = 0
            var completedBatches = 0
            var failedBatches = 0
            var firstError: Throwable? = null

            coroutineScope {
                batchCounts.mapIndexed { b, need ->
                    async(Dispatchers.IO) {
                        sem.withPermit {
                            if (dao.getSession(sessionId)?.status == "CANCELED") return@withPermit
                            val snapshotStems = mutex.withLock { seenStemKeys.take(24).toList() }
                            val userPrompt = if (workingNodes.isNotEmpty()) {
                                val sliceStart = (b * 8) % workingNodes.size
                                val pickedNodes = (0 until min(10, workingNodes.size)).map {
                                    workingNodes[(sliceStart + it) % workingNodes.size]
                                }
                                buildKbPracticePrompt(pickedNodes, need, types, diff, snapshotStems, config.practiceStylePrompt)
                            } else {
                                val chunk = docChunks.getOrNull(b % docChunks.size.coerceAtLeast(1))?.text
                                    ?: tempDocText.orEmpty().take(3600)
                                buildDocPracticePrompt(chunk, need, types, diff, snapshotStems, config.practiceStylePrompt)
                            }

                            try {
                                val batchDrafts = callWithRetry(provider, userPrompt, allowedIds, fallbackTag, taskId)
                                mutex.withLock {
                                    if (dao.getSession(sessionId)?.status == "CANCELED") return@withLock
                                    val roomLeft = (totalWanted - insertedTotal).coerceAtLeast(0)
                                    val fresh = batchDrafts.filter { d ->
                                        val key = d.stem.trim().take(36)
                                        key.isNotEmpty() && seenStemKeys.add(key)
                                    }.take(roomLeft)

                                    if (fresh.isNotEmpty()) {
                                        val startOrder = questionDao.nextOrder(bankId)
                                        val ts = System.currentTimeMillis()
                                        val entities = fresh.mapIndexed { idx, d ->
                                            Question(
                                                bankId = bankId,
                                                orderInBank = startOrder + idx,
                                                chapter = d.knowledgeTags.firstOrNull() ?: categoryName,
                                                type = d.type,
                                                subtype = d.subtype,
                                                stem = d.stem,
                                                optionsJson = if (d.options.isEmpty()) null else JsonCodec.encodeOptions(d.options),
                                                answer = d.answer,
                                                analysis = d.analysis,
                                                aiGenerated = true,
                                                deepSolved = d.analysis.isNotBlank(),
                                                createdAt = ts,
                                                knowledgeNodeIdsJson = if (d.knowledgeNodeIds.isEmpty()) null else JsonCodec.encodeIdList(d.knowledgeNodeIds),
                                                knowledgeTagsJson = JsonCodec.encodeStringList(d.knowledgeTags)
                                            )
                                        }
                                        questionDao.insertAll(entities)
                                        insertedTotal += entities.size
                                        bankDao.getById(bankId)?.let { bEntity ->
                                            bankDao.update(bEntity.copy(questionCount = insertedTotal, updatedAt = ts))
                                        }
                                    }
                                    completedBatches++
                                    val msg = "已完成 $completedBatches/$batches 批 · 已生成 $insertedTotal/$totalWanted 题"
                                    updateProgress(msg, insertedTotal, completedBatches, batches)
                                    runCatching { setForeground(foregroundInfo(msg, completedBatches, batches)) }
                                }
                            } catch (ce: CancellationException) {
                                throw ce
                            } catch (e: Exception) {
                                mutex.withLock {
                                    failedBatches++
                                    if (firstError == null) firstError = e
                                    val msg = "第 ${b + 1} 批异常（已生成 $insertedTotal/$totalWanted 题）"
                                    updateProgress(msg, insertedTotal, completedBatches, batches)
                                }
                            }
                        }
                    }
                }.awaitAll()
            }

            // 若中途已被取消，保留已生成题目或清理空题库
            val latestCheck = dao.getSession(sessionId)
            if (latestCheck?.status == "CANCELED") {
                if (insertedTotal == 0) {
                    container.bankRepo.deleteBank(bankId)
                }
                return Result.success()
            }

            if (insertedTotal == 0) {
                container.bankRepo.deleteBank(bankId)
                val reason = firstError?.message ?: "AI 未能生成有效题目，请调整范围或更换模型重试"
                return fail(sessionId, reason)
            }

            val latestSession = dao.getSession(sessionId) ?: session
            val finishMsg = if (failedBatches > 0) {
                "出题完成：共 $insertedTotal 题（$failedBatches 批失败），已存入「AI出题 / $categoryName」"
            } else {
                "出题完成：共 $insertedTotal 题，已存入「AI出题 / $categoryName」"
            }
            dao.upsertSession(
                latestSession.copy(
                    kbId = workingKbId,
                    kbName = categoryName,
                    savedBankId = bankId,
                    status = "IN_PROGRESS",
                    totalCount = insertedTotal,
                    generatedCount = insertedTotal,
                    batchDone = batches,
                    batchTotal = batches,
                    progressMessage = finishMsg
                )
            )
            return Result.success()
        } catch (e: CancellationException) {
            val savedId = targetBankId
            val keptCount = savedId?.let { questionDao.countByBank(it) } ?: 0
            if (savedId != null && keptCount == 0) {
                runCatching { container.bankRepo.deleteBank(savedId) }
            }
            dao.getSession(sessionId)?.let { cur ->
                dao.upsertSession(
                    cur.copy(
                        status = "CANCELED",
                        savedBankId = if (keptCount > 0) savedId else null,
                        totalCount = keptCount,
                        generatedCount = keptCount,
                        progressMessage = if (keptCount > 0) "已停止，保留已生成的 $keptCount 题" else "已取消生成"
                    )
                )
            }
            throw e
        } catch (e: Exception) {
            val savedId = targetBankId
            if (savedId != null && questionDao.countByBank(savedId) == 0) {
                runCatching { container.bankRepo.deleteBank(savedId) }
            }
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
        avoidStems: List<String>,
        practiceStylePrompt: String? = null
    ): String = buildString {
        append(formatPracticeStyleDirective(practiceStylePrompt))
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
        avoidStems: List<String>,
        practiceStylePrompt: String? = null
    ): String = buildString {
        append(formatPracticeStyleDirective(practiceStylePrompt))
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
            dao.upsertSession(cur.copy(status = "FAILED", progressMessage = msg.take(160)))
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
