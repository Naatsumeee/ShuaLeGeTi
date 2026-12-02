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
import com.examhelper.shua.data.db.KnowledgeBase
import com.examhelper.shua.data.db.LlmProvider
import com.examhelper.shua.data.db.Question
import com.examhelper.shua.data.ingest.DocumentIngestor
import com.examhelper.shua.data.llm.AiUsageCategory
import com.examhelper.shua.data.llm.AiUsageContext
import com.examhelper.shua.data.llm.LlmClient
import com.examhelper.shua.data.llm.LlmException
import com.examhelper.shua.data.llm.Prompts
import com.examhelper.shua.data.llm.ReasoningEffort
import com.examhelper.shua.data.model.JsonCodec
import com.examhelper.shua.data.ocr.MlKitOcrEngine
import com.examhelper.shua.data.ocr.RapidOcrEngine
import com.examhelper.shua.data.parse.ChunkPlanner
import com.examhelper.shua.data.settings.OcrEngine
import com.examhelper.shua.data.storage.AppStorage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import java.util.UUID

/**
 * 后台知识库提炼 Worker：
 * 1. 支持从已有题库按章节分批提炼（同一章节自动挂在同一根章节点下，避免重复章节点）；
 * 2. 支持从外部文档（docx / PDF / OCR / md / txt）按文本分块提炼；
 * 3. 首块 warm-up 命中前缀缓存后，按并发池跑其余批次，最后补抽跨章概念神经连线。
 */
class KnowledgeBuildWorker(
    appContext: Context,
    params: androidx.work.WorkerParameters
) : CoroutineWorker(appContext, params) {

    companion object {
        const val KEY_KB_ID = "kbId"
        const val KEY_SOURCE_URI = "sourceUri"
        const val KEY_RAW_TEXT_PATH = "rawTextPath"
        const val KEY_REBUILD = "rebuild"
        const val KEY_CONCURRENCY = "concurrency"
        const val CHANNEL_ID = "knowledge_build"
        private const val NOTIFICATION_ID = 2021

        fun uniqueName(kbId: Long) = "kb_build_$kbId"

        fun enqueue(
            context: Context,
            kbId: Long,
            sourceUri: String? = null,
            rawTextPath: String? = null,
            rebuild: Boolean = false,
            concurrency: Int = 3
        ) {
            val req = OneTimeWorkRequestBuilder<KnowledgeBuildWorker>()
                .setInputData(
                    workDataOf(
                        KEY_KB_ID to kbId,
                        KEY_SOURCE_URI to sourceUri,
                        KEY_RAW_TEXT_PATH to rawTextPath,
                        KEY_REBUILD to rebuild,
                        KEY_CONCURRENCY to concurrency.coerceIn(1, 4)
                    )
                )
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .build()
            WorkManager.getInstance(context)
                .enqueueUniqueWork(uniqueName(kbId), ExistingWorkPolicy.REPLACE, req)
        }

        fun cancel(context: Context, kbId: Long) {
            WorkManager.getInstance(context).cancelUniqueWork(uniqueName(kbId))
        }
    }

    private val container by lazy { ShuaApp.instance.container }
    private val writeLock = Mutex()

    override suspend fun doWork(): Result {
        val kbId = inputData.getLong(KEY_KB_ID, -1L)
        if (kbId <= 0L) return Result.failure()

        val dao = container.database.knowledgeDao()
        val kbRepo = container.knowledgeRepo
        val kb = dao.getBase(kbId) ?: return Result.failure()
        val rebuild = inputData.getBoolean(KEY_REBUILD, false)
        val concurrency = inputData.getInt(KEY_CONCURRENCY, 3).coerceIn(1, 4)

        try {
            runCatching { setForeground(foregroundInfo("准备提炼「${kb.name}」…", 0, 0)) }
            val provider = selectProvider()
                ?: return fail(kbId, "尚未配置可用大模型，请到设置页添加并启用模型")

            if (rebuild) {
                kbRepo.clearContentForRebuild(kbId)
            }

            val styleInstruction = KnowledgeStyles.buildStyleInstruction(kb.styleKey, kb.customStylePrompt)
            val taskId = "kb_${kbId}_${UUID.randomUUID()}"

            if (kb.sourceBankId != null) {
                buildFromBank(kb, provider, styleInstruction, concurrency, taskId)
            } else {
                buildFromDocument(kb, provider, styleInstruction, concurrency, taskId)
            }

            // 全部节点入库后，补抽跨批/跨章横向神经连线
            val allNodes = dao.nodesOf(kbId)
            if (allNodes.size in 4..140) {
                updateProgress(kbId, kb.buildTotal.coerceAtLeast(1), kb.buildTotal.coerceAtLeast(1), "正在建立知识点关联网络…")
                runCatching { extractCrossLinks(kbId, provider, taskId) }
            }

            val finalNodes = dao.nodesOf(kbId)
            val finalKb = dao.getBase(kbId) ?: kb
            dao.updateBase(
                finalKb.copy(
                    status = "READY",
                    nodeCount = finalNodes.size,
                    buildProgress = finalKb.buildTotal.coerceAtLeast(1),
                    buildTotal = finalKb.buildTotal.coerceAtLeast(1),
                    buildMessage = "提炼完成：${finalNodes.size} 个知识点",
                    updatedAt = System.currentTimeMillis()
                )
            )
            notifyDone(kb.name, finalNodes.size)
            return Result.success()
        } catch (e: CancellationException) {
            dao.getBase(kbId)?.let { cur ->
                dao.updateBase(
                    cur.copy(
                        status = "CANCELED",
                        buildMessage = "已取消提炼",
                        updatedAt = System.currentTimeMillis()
                    )
                )
            }
            throw e
        } catch (e: Exception) {
            return fail(kbId, e.message ?: e.javaClass.simpleName)
        }
    }

    private suspend fun buildFromBank(
        kb: KnowledgeBase,
        provider: LlmProvider,
        styleInstruction: String,
        concurrency: Int,
        taskId: String
    ) {
        val bankId = kb.sourceBankId ?: return
        val questions = container.database.questionDao().getByBank(bankId)
        if (questions.isEmpty()) error("源题库暂无题目，无法建立知识库")

        // 按章节保序分批（每批最多 24 题）
        val chapterGroups = linkedMapOf<String, MutableList<Question>>()
        questions.forEach { q ->
            val ch = q.chapter?.trim()?.takeIf { it.isNotEmpty() } ?: "综合考点"
            chapterGroups.getOrPut(ch) { mutableListOf() }.add(q)
        }

        data class BankBatch(val chapter: String, val partIndex: Int, val items: List<Question>)
        val batches = mutableListOf<BankBatch>()
        chapterGroups.forEach { (chapter, list) ->
            val chunks = list.chunked(24)
            chunks.forEachIndexed { idx, sub ->
                batches += BankBatch(chapter, idx, sub)
            }
        }

        val total = batches.size
        updateProgress(kb.id, 0, total, "正在提炼 0/$total 批…")

        val chapterRootIds = HashMap<String, Long>()
        var done = 0
        var successBatches = 0
        var lastError: String? = null

        suspend fun processOne(batch: BankBatch) {
            val prompt = buildBankBatchPrompt(kb.name, batch.chapter, batch.items, styleInstruction)
            val parsed = callWithRetry(provider, prompt, taskId)
            writeLock.withLock {
                // 若某章节被拆成多批，保证挂在同一个章根节点下
                val existingRootId = chapterRootIds[batch.chapter]
                val targetParentId = if (existingRootId != null) {
                    existingRootId
                } else if (chapterGroups[batch.chapter]?.size.let { (it ?: 0) > 24 }) {
                    val rootBatch = KnowledgeJsonParser.ParsedKnowledgeBatch(
                        nodes = listOf(
                            KnowledgeJsonParser.NodeDraft(
                                tempId = "ch_${batch.chapter.hashCode()}",
                                parentTempId = null,
                                title = batch.chapter,
                                summary = "${batch.chapter}核心知识点汇总",
                                contentMarkdown = "本章节由源题库「${batch.chapter}」共 ${chapterGroups[batch.chapter]?.size ?: 0} 道题目提炼汇总。",
                                keywords = emptyList(),
                                sourceQuestionIds = emptyList()
                            )
                        ),
                        links = emptyList()
                    )
                    val inserted = container.knowledgeRepo.insertBatch(kb.id, null, rootBatch)
                    val rid = inserted.values.firstOrNull()
                    if (rid != null) chapterRootIds[batch.chapter] = rid
                    rid
                } else null

                container.knowledgeRepo.insertBatch(kb.id, targetParentId, parsed)
                successBatches++
                done++
                updateProgress(kb.id, done, total, "正在提炼 $done/$total 批…")
                runCatching { setForeground(foregroundInfo("正在提炼 $done/$total 批…", done, total)) }
            }
        }

        // Warm-up 第一批（利于命中前缀缓存）
        runCatching { processOne(batches.first()) }.onFailure {
            if (it is CancellationException) throw it
            lastError = it.message
            writeLock.withLock {
                done++
                updateProgress(kb.id, done, total, "正在提炼 $done/$total 批…")
            }
        }

        val remaining = batches.drop(1)
        if (remaining.isNotEmpty()) {
            val sem = Semaphore(concurrency)
            coroutineScope {
                remaining.map { b ->
                    launch {
                        sem.withPermit {
                            runCatching { processOne(b) }.onFailure {
                                if (it is CancellationException) throw it
                                lastError = it.message
                                writeLock.withLock {
                                    done++
                                    updateProgress(kb.id, done, total, "正在提炼 $done/$total 批…")
                                }
                            }
                        }
                    }
                }.forEach { it.join() }
            }
        }

        if (successBatches == 0) {
            error(lastError ?: "所有批次均提炼失败，请检查模型配置或网络")
        }
    }

    private suspend fun buildFromDocument(
        kb: KnowledgeBase,
        provider: LlmProvider,
        styleInstruction: String,
        concurrency: Int,
        taskId: String
    ) {
        val cachedPath = inputData.getString(KEY_RAW_TEXT_PATH)?.takeIf { it.isNotBlank() }
        val text = when {
            cachedPath != null && java.io.File(cachedPath).exists() ->
                java.io.File(cachedPath).readText(Charsets.UTF_8)
            else -> {
                val uriStr = inputData.getString(KEY_SOURCE_URI)?.takeIf { it.isNotBlank() }
                    ?: error("缺少源文档内容，请重新选择文件")
                val uri = Uri.parse(uriStr)
                val settings = container.settings.settings.first()
                val engine = if (settings.ocrEngine == OcrEngine.RAPID_OCR) {
                    RapidOcrEngine(applicationContext)
                } else {
                    MlKitOcrEngine()
                }
                val ingestor = DocumentIngestor(applicationContext, engine)
                updateProgress(kb.id, 0, 0, "正在识别/读取文档文本…")
                val extracted = ingestor.ingest(uri) { p ->
                    updateProgress(kb.id, p.current, p.total, p.message)
                    runCatching { setForeground(foregroundInfo(p.message, p.current, p.total)) }
                }
                // 缓存提取文本以便后续切换风格重生成直接复用，不再重复 OCR
                runCatching {
                    AppStorage.knowledgeSourceFile(applicationContext, kb.id.toString())
                        .writeText(extracted, Charsets.UTF_8)
                }
                extracted
            }
        }

        if (text.isBlank()) error("文档未提取到有效文字内容")
        val chunks = ChunkPlanner.plan(text, 4200, overlapLines = 6)
        if (chunks.isEmpty()) error("文档分块为空")

        val total = chunks.size
        updateProgress(kb.id, 0, total, "正在提炼 0/$total 段…")

        var done = 0
        var successChunks = 0
        var lastError: String? = null

        suspend fun processChunk(idx: Int, chunkText: String, section: String?) {
            val prompt = buildDocChunkPrompt(kb.name, idx + 1, total, section, chunkText, styleInstruction)
            val parsed = callWithRetry(provider, prompt, taskId)
            writeLock.withLock {
                container.knowledgeRepo.insertBatch(kb.id, null, parsed)
                successChunks++
                done++
                updateProgress(kb.id, done, total, "正在提炼 $done/$total 段…")
                runCatching { setForeground(foregroundInfo("正在提炼 $done/$total 段…", done, total)) }
            }
        }

        runCatching { processChunk(0, chunks.first().text, chunks.first().section) }.onFailure {
            if (it is CancellationException) throw it
            lastError = it.message
            writeLock.withLock {
                done++
                updateProgress(kb.id, done, total, "正在提炼 $done/$total 段…")
            }
        }

        val rest = chunks.drop(1)
        if (rest.isNotEmpty()) {
            val sem = Semaphore(concurrency)
            coroutineScope {
                rest.forEachIndexed { offset, chunk ->
                    launch {
                        sem.withPermit {
                            runCatching { processChunk(offset + 1, chunk.text, chunk.section) }.onFailure {
                                if (it is CancellationException) throw it
                                lastError = it.message
                                writeLock.withLock {
                                    done++
                                    updateProgress(kb.id, done, total, "正在提炼 $done/$total 段…")
                                }
                            }
                        }
                    }
                }
            }
        }

        if (successChunks == 0) {
            error(lastError ?: "文档知识提炼全部失败")
        }
    }

    private suspend fun extractCrossLinks(kbId: Long, provider: LlmProvider, taskId: String) {
        val nodes = container.database.knowledgeDao().nodesOf(kbId)
        if (nodes.size < 4) return
        val catalog = nodes.take(120).joinToString("\n") { n ->
            val sum = n.summary?.take(45).orEmpty()
            "${n.id} | ${n.title} | $sum"
        }
        val res = container.llmClient.chatWithUsage(
            provider = provider,
            systemPrompt = Prompts.KNOWLEDGE_CROSS_LINK_DEFAULT,
            userPrompt = "以下是知识库节点列表（id | 标题 | 摘要）：\n$catalog",
            jsonMode = true,
            maxTokens = 2048,
            reasoningEffort = ReasoningEffort.NONE,
            usageContext = AiUsageContext(AiUsageCategory.KNOWLEDGE_BUILD, taskId)
        )
        val validIds = nodes.map { it.id }.toSet()
        val drafts = KnowledgeJsonParser.parseCrossLinks(res.content, validIds)
        container.knowledgeRepo.replaceCrossLinks(kbId, drafts)
    }

    private suspend fun callWithRetry(
        provider: LlmProvider,
        userPrompt: String,
        taskId: String
    ): KnowledgeJsonParser.ParsedKnowledgeBatch {
        val delays = longArrayOf(0L, 1200L, 2600L)
        var lastErr: Throwable? = null
        for (wait in delays) {
            if (wait > 0L) delay(wait)
            try {
                val res = container.llmClient.chatWithUsage(
                    provider = provider,
                    systemPrompt = Prompts.KNOWLEDGE_BUILD_DEFAULT,
                    userPrompt = userPrompt,
                    jsonMode = true,
                    maxTokens = 4096,
                    reasoningEffort = ReasoningEffort.NONE,
                    usageContext = AiUsageContext(AiUsageCategory.KNOWLEDGE_BUILD, taskId)
                )
                return KnowledgeJsonParser.parseBatch(res.content)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastErr = e
                val msg = e.message.orEmpty()
                if (e is LlmException && listOf("400", "401", "403", "404").any { msg.contains("HTTP $it") || msg.contains("$it ") }) break
            }
        }
        throw lastErr ?: IllegalStateException("知识库提炼请求失败")
    }

    private fun buildBankBatchPrompt(
        kbName: String,
        chapter: String,
        items: List<Question>,
        styleInstruction: String
    ): String {
        val sb = StringBuilder()
        sb.appendLine("知识库名称：$kbName")
        sb.appendLine("当前章节：$chapter")
        sb.appendLine(styleInstruction)
        sb.appendLine()
        sb.appendLine("请基于以下题目提炼本章节的结构化知识点（注意合并同考点题目、保留公式与易错点）：")
        items.forEach { q ->
            sb.appendLine("- 题目ID=${q.id} [${q.type.name}${q.subtype?.let { "/$it" } ?: ""}]")
            if (!q.sharedStem.isNullOrBlank()) sb.appendLine("  共用材料：${q.sharedStem.take(220)}")
            sb.appendLine("  题干：${q.stem}")
            val opts = JsonCodec.decodeOptions(q.optionsJson)
            if (opts.isNotEmpty()) {
                sb.appendLine("  选项：${opts.joinToString(" | ") { "${it.key}.${it.text}" }}")
            }
            if (!q.answer.isNullOrBlank()) sb.appendLine("  答案：${q.answer}")
            if (!q.analysis.isNullOrBlank()) sb.appendLine("  原解析：${q.analysis.take(260)}")
        }
        return sb.toString()
    }

    private fun buildDocChunkPrompt(
        kbName: String,
        chunkIndex: Int,
        totalChunks: Int,
        section: String?,
        chunkText: String,
        styleInstruction: String
    ): String = buildString {
        appendLine("知识库名称：$kbName（第 $chunkIndex/$totalChunks 段）")
        if (!section.isNullOrBlank()) appendLine("所属章节上下文：$section")
        appendLine(styleInstruction)
        appendLine()
        appendLine("请把以下学习资料提炼为树状知识点（如果包含多个并列概念，请建立合适的父章节与子知识点并标出概念关联边）：")
        appendLine(chunkText)
    }

    private suspend fun selectProvider(): LlmProvider? {
        val dao = container.database.providerDao()
        return dao.getPrimary()?.takeIf { it.enabled } ?: dao.observeEnabled().first().firstOrNull()
    }

    private suspend fun updateProgress(kbId: Long, done: Int, total: Int, msg: String) {
        val dao = container.database.knowledgeDao()
        dao.getBase(kbId)?.let { cur ->
            dao.updateBase(
                cur.copy(
                    status = "BUILDING",
                    buildProgress = done,
                    buildTotal = total,
                    buildMessage = msg,
                    updatedAt = System.currentTimeMillis()
                )
            )
        }
    }

    private suspend fun fail(kbId: Long, message: String): Result {
        val dao = container.database.knowledgeDao()
        dao.getBase(kbId)?.let { cur ->
            dao.updateBase(
                cur.copy(
                    status = "FAILED",
                    buildMessage = message.take(180),
                    updatedAt = System.currentTimeMillis()
                )
            )
        }
        return Result.failure()
    }

    private fun foregroundInfo(text: String, progress: Int, total: Int): ForegroundInfo {
        val nm = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "知识库构建", NotificationManager.IMPORTANCE_LOW)
        )
        val notification = Notification.Builder(applicationContext, CHANNEL_ID)
            .setContentTitle("刷了个题 · 知识库提炼")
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

    private fun notifyDone(kbName: String, count: Int) {
        runCatching {
            val nm = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "知识库构建", NotificationManager.IMPORTANCE_LOW)
            )
            nm.notify(
                NOTIFICATION_ID + 1,
                Notification.Builder(applicationContext, CHANNEL_ID)
                    .setContentTitle("知识库已就绪：$kbName")
                    .setContentText("共提炼 $count 个知识点，回到应用查看大纲与神经图谱")
                    .setSmallIcon(R.drawable.ic_launcher_foreground)
                    .setAutoCancel(true)
                    .build()
            )
        }
    }
}
