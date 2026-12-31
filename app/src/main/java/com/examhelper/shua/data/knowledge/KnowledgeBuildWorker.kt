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
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.Serializable
import java.io.File
import java.util.UUID

@Serializable
internal data class KnowledgeBuildCheckpoint(
    val doneBatchKeys: List<String> = emptyList(),
    val chapterRootIds: Map<String, Long> = emptyMap()
)

/**
 * 后台知识库提炼 Worker：
 * - 多批次并发（最高 8 路，≤4 批直接并发，>4 批首块预热后全速并发）
 * - 按总规模动态约束每批合并节点数，防止超大题库碎片爆炸
 * - 逐批落盘断点侧车文件，意外崩溃或手动停止后可从断点无缝继续，不归零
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

        /** 根据总批数估算每批建议生成的合并节点上限，从源头控制大规模题库的图谱密度 */
        internal fun recommendedNodeCap(totalBatches: Int): Int = when {
            totalBatches >= 18 -> 3
            totalBatches >= 10 -> 4
            totalBatches >= 5 -> 5
            else -> 7
        }

        fun enqueue(
            context: Context,
            kbId: Long,
            sourceUri: String? = null,
            rawTextPath: String? = null,
            rebuild: Boolean = false,
            concurrency: Int = 4
        ) {
            val req = OneTimeWorkRequestBuilder<KnowledgeBuildWorker>()
                .setInputData(
                    workDataOf(
                        KEY_KB_ID to kbId,
                        KEY_SOURCE_URI to sourceUri,
                        KEY_RAW_TEXT_PATH to rawTextPath,
                        KEY_REBUILD to rebuild,
                        KEY_CONCURRENCY to concurrency.coerceIn(1, 8)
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

        /** 进程崩溃重启自愈：若库里停在 BUILDING 但 WorkManager 已无活任务，标记中断以便继续提炼 */
        fun reconcileStaleBuilds(context: Context) {
            val app = context.applicationContext
            val dao = (app as? ShuaApp)?.container?.database?.knowledgeDao() ?: return
            val wm = WorkManager.getInstance(app)
            runCatching {
                val bases = kotlinx.coroutines.runBlocking { dao.allBases() }
                bases.filter { it.status == "BUILDING" }.forEach { kb ->
                    val alive = runCatching {
                        wm.getWorkInfosForUniqueWork(uniqueName(kb.id)).get().any { !it.state.isFinished }
                    }.getOrDefault(false)
                    if (!alive) {
                        val cp = loadCheckpointFile(AppStorage.knowledgeCheckpointFile(app, kb.id))
                        val done = maxOf(kb.buildProgress, cp.doneBatchKeys.size)
                        kotlinx.coroutines.runBlocking {
                            dao.updateBase(
                                kb.copy(
                                    status = "CANCELED",
                                    buildProgress = done,
                                    buildMessage = if (kb.buildTotal > 0) "提炼曾中断（已完成 $done/${kb.buildTotal}），点「继续提炼」接着跑"
                                    else "上次提炼意外中断，点「继续提炼」重新开始",
                                    updatedAt = System.currentTimeMillis()
                                )
                            )
                        }
                    }
                }
            }
        }

        internal fun loadCheckpointFile(file: File): KnowledgeBuildCheckpoint =
            runCatching {
                if (!file.exists()) KnowledgeBuildCheckpoint()
                else JsonCodec.json.decodeFromString(KnowledgeBuildCheckpoint.serializer(), file.readText(Charsets.UTF_8))
            }.getOrDefault(KnowledgeBuildCheckpoint())

        internal fun saveCheckpointFile(file: File, cp: KnowledgeBuildCheckpoint) {
            runCatching {
                file.writeText(JsonCodec.json.encodeToString(KnowledgeBuildCheckpoint.serializer(), cp), Charsets.UTF_8)
            }
        }
    }

    private val container by lazy { ShuaApp.instance.container }
    private val writeLock = Mutex()

    override suspend fun doWork(): Result {
        if (!com.examhelper.shua.ShuaApp.instance.agreements.allowed()) return Result.retry()
        val kbId = inputData.getLong(KEY_KB_ID, -1L)
        if (kbId <= 0L) return Result.failure()

        val dao = container.database.knowledgeDao()
        val kbRepo = container.knowledgeRepo
        val kb = dao.getBase(kbId) ?: return Result.failure()
        val rebuild = inputData.getBoolean(KEY_REBUILD, false)
        val concurrency = inputData.getInt(KEY_CONCURRENCY, 4).coerceIn(1, 8)
        val cpFile = AppStorage.knowledgeCheckpointFile(applicationContext, kbId)

        try {
            runCatching { setForeground(foregroundInfo("准备提炼「${kb.name}」…", 0, 0)) }
            val provider = selectProvider()
                ?: return fail(kbId, "尚未配置可用大模型，请到设置页添加并启用模型")

            if (rebuild) {
                kbRepo.clearContentForRebuild(kbId)
                runCatching { cpFile.delete() }
            }

            val styleInstruction = KnowledgeStyles.buildStyleInstruction(kb.styleKey, kb.customStylePrompt)
            val taskId = "kb_${kbId}_${UUID.randomUUID()}"

            if (kb.sourceBankId != null) {
                buildFromBank(kb, provider, styleInstruction, concurrency, taskId, cpFile)
            } else {
                buildFromDocument(kb, provider, styleInstruction, concurrency, taskId, cpFile)
            }

            ensureNotCanceled(kbId)

            val allNodes = dao.nodesOf(kbId)
            if (allNodes.size in 4..140) {
                val cur = dao.getBase(kbId) ?: kb
                updateProgress(kbId, cur.buildTotal.coerceAtLeast(1), cur.buildTotal.coerceAtLeast(1), "正在建立知识点关联网络…")
                runCatching { extractCrossLinks(kbId, provider, taskId) }
            }

            runCatching { cpFile.delete() }
            val finalNodes = dao.nodesOf(kbId)
            val finalKb = dao.getBase(kbId) ?: kb
            if (finalKb.status != "CANCELED") {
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
            }
            return Result.success()
        } catch (e: CancellationException) {
            val cp = loadCheckpointFile(cpFile)
            dao.getBase(kbId)?.let { cur ->
                val done = maxOf(cur.buildProgress, cp.doneBatchKeys.size)
                dao.updateBase(
                    cur.copy(
                        status = "CANCELED",
                        buildProgress = done,
                        buildMessage = if (cur.buildTotal > 0) "已停止（已完成 $done/${cur.buildTotal}，可随时继续）" else "已停止提炼",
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
        taskId: String,
        cpFile: File
    ) {
        val bankId = kb.sourceBankId ?: return
        val questions = container.database.questionDao().getByBank(bankId)
        if (questions.isEmpty()) error("源题库暂无题目，无法建立知识库")

        val chapterGroups = linkedMapOf<String, MutableList<Question>>()
        questions.forEach { q ->
            val ch = q.chapter?.trim()?.takeIf { it.isNotEmpty() } ?: "综合考点"
            chapterGroups.getOrPut(ch) { mutableListOf() }.add(q)
        }

        data class BankBatch(val key: String, val chapter: String, val items: List<Question>)
        val batches = mutableListOf<BankBatch>()
        chapterGroups.forEach { (chapter, list) ->
            list.chunked(30).forEachIndexed { idx, sub ->
                batches += BankBatch(key = "b_${chapter.hashCode()}_$idx", chapter = chapter, items = sub)
            }
        }

        val total = batches.size
        val nodeCap = recommendedNodeCap(total)
        val checkpoint = loadCheckpointFile(cpFile)
        val doneKeys = checkpoint.doneBatchKeys.toMutableSet()
        val chapterRootIds = checkpoint.chapterRootIds.toMutableMap()
        val pending = batches.filter { it.key !in doneKeys }

        var done = doneKeys.size
        var successBatches = doneKeys.size
        var lastError: String? = null
        updateProgress(kb.id, done, total, "正在并发提炼 $done/$total 批（$concurrency 路）…")

        if (pending.isEmpty()) return

        suspend fun processOne(batch: BankBatch) {
            ensureNotCanceled(kb.id)
            val prompt = buildBankBatchPrompt(kb.name, batch.chapter, batch.items, styleInstruction, nodeCap)
            val parsed = callWithRetry(provider, prompt, taskId, kb.id)
            ensureNotCanceled(kb.id)
            writeLock.withLock {
                ensureNotCanceled(kb.id)
                val existingRootId = chapterRootIds[batch.chapter]
                val targetParentId = if (existingRootId != null) {
                    existingRootId
                } else if ((chapterGroups[batch.chapter]?.size ?: 0) > 30) {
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
                doneKeys += batch.key
                successBatches++
                done = doneKeys.size
                saveCheckpointFile(cpFile, KnowledgeBuildCheckpoint(doneKeys.toList(), chapterRootIds.toMap()))
                updateProgress(kb.id, done, total, "已完成 $done/$total 批（$concurrency 路并发）…")
                runCatching { setForeground(foregroundInfo("已完成 $done/$total 批…", done, total)) }
            }
        }

        // 多批且开启并发时先跑第 1 批预热前缀缓存，再全速并发其余批次
        val toRunParallel = if (pending.size <= 1 || concurrency <= 1) {
            pending
        } else {
            runCatching { processOne(pending.first()) }.onFailure {
                if (it is CancellationException) throw it
                lastError = it.message
            }
            pending.drop(1)
        }

        if (toRunParallel.isNotEmpty()) {
            val sem = Semaphore(concurrency)
            coroutineScope {
                toRunParallel.map { b ->
                    launch {
                        sem.withPermit {
                            runCatching { processOne(b) }.onFailure {
                                if (it is CancellationException) throw it
                                lastError = it.message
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
        taskId: String,
        cpFile: File
    ) {
        val cachedPath = inputData.getString(KEY_RAW_TEXT_PATH)?.takeIf { it.isNotBlank() }
        val defaultCache = AppStorage.knowledgeSourceFile(applicationContext, kb.id.toString())
        val text = when {
            cachedPath != null && File(cachedPath).exists() -> File(cachedPath).readText(Charsets.UTF_8)
            defaultCache.exists() -> defaultCache.readText(Charsets.UTF_8)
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
                runCatching { defaultCache.writeText(extracted, Charsets.UTF_8) }
                extracted
            }
        }

        if (text.isBlank()) error("文档未提取到有效文字内容")
        val chunks = ChunkPlanner.plan(text, 4800, overlapLines = 6)
        if (chunks.isEmpty()) error("文档分块为空")

        val total = chunks.size
        val nodeCap = recommendedNodeCap(total)
        val checkpoint = loadCheckpointFile(cpFile)
        val doneKeys = checkpoint.doneBatchKeys.toMutableSet()
        val pending = chunks.mapIndexed { idx, ch -> "d_$idx" to (idx to ch) }.filter { it.first !in doneKeys }

        var done = doneKeys.size
        var successChunks = doneKeys.size
        var lastError: String? = null
        updateProgress(kb.id, done, total, "正在并发提炼 $done/$total 段（$concurrency 路）…")

        if (pending.isEmpty()) return

        suspend fun processChunk(key: String, idx: Int, chunkText: String, section: String?) {
            ensureNotCanceled(kb.id)
            val prompt = buildDocChunkPrompt(kb.name, idx + 1, total, section, chunkText, styleInstruction, nodeCap)
            val parsed = callWithRetry(provider, prompt, taskId, kb.id)
            ensureNotCanceled(kb.id)
            writeLock.withLock {
                ensureNotCanceled(kb.id)
                container.knowledgeRepo.insertBatch(kb.id, null, parsed)
                doneKeys += key
                successChunks++
                done = doneKeys.size
                saveCheckpointFile(cpFile, KnowledgeBuildCheckpoint(doneKeys.toList()))
                updateProgress(kb.id, done, total, "已完成 $done/$total 段（$concurrency 路并发）…")
                runCatching { setForeground(foregroundInfo("已完成 $done/$total 段…", done, total)) }
            }
        }

        val toRunParallel = if (pending.size <= 1 || concurrency <= 1) {
            pending
        } else {
            val first = pending.first()
            runCatching { processChunk(first.first, first.second.first, first.second.second.text, first.second.second.section) }.onFailure {
                if (it is CancellationException) throw it
                lastError = it.message
            }
            pending.drop(1)
        }

        if (toRunParallel.isNotEmpty()) {
            val sem = Semaphore(concurrency)
            coroutineScope {
                toRunParallel.map { (key, pair) ->
                    launch {
                        sem.withPermit {
                            runCatching { processChunk(key, pair.first, pair.second.text, pair.second.section) }.onFailure {
                                if (it is CancellationException) throw it
                                lastError = it.message
                            }
                        }
                    }
                }.forEach { it.join() }
            }
        }

        if (successChunks == 0) {
            error(lastError ?: "文档知识提炼全部失败")
        }
    }

    private suspend fun ensureNotCanceled(kbId: Long) {
        if (isStopped) throw CancellationException("Worker stopped")
        val status = container.database.knowledgeDao().getBase(kbId)?.status
        if (status == "CANCELED") throw CancellationException("User canceled")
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
        taskId: String,
        kbId: Long
    ): KnowledgeJsonParser.ParsedKnowledgeBatch {
        val delays = longArrayOf(0L, 1200L, 2600L)
        var lastErr: Throwable? = null
        for (wait in delays) {
            if (wait > 0L) delay(wait)
            ensureNotCanceled(kbId)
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

    internal fun buildBankBatchPrompt(
        kbName: String,
        chapter: String,
        items: List<Question>,
        styleInstruction: String,
        nodeCap: Int
    ): String {
        val sb = StringBuilder()
        sb.appendLine("知识库名称：$kbName")
        sb.appendLine("节点规模控制：本批请高度合并同类考点，输出总节点数控制在 2~$nodeCap 个（宁精勿碎）。")
        sb.appendLine(styleInstruction)
        sb.appendLine()
        sb.appendLine("当前章节：$chapter")
        sb.appendLine("请基于以下题目提炼本章节的结构化知识点：")
        items.forEach { q ->
            sb.appendLine("- 题目ID=${q.id} [${q.type.name}${q.subtype?.let { "/$it" } ?: ""}]")
            if (!q.sharedStem.isNullOrBlank()) sb.appendLine("  共用材料：${q.sharedStem.take(180)}")
            sb.appendLine("  题干：${q.stem}")
            val opts = JsonCodec.decodeOptions(q.optionsJson)
            if (opts.isNotEmpty()) {
                sb.appendLine("  选项：${opts.joinToString(" | ") { "${it.key}.${it.text}" }}")
            }
            if (!q.answer.isNullOrBlank()) sb.appendLine("  答案：${q.answer}")
            if (!q.analysis.isNullOrBlank()) sb.appendLine("  原解析：${q.analysis.take(200)}")
        }
        return sb.toString()
    }

    internal fun buildDocChunkPrompt(
        kbName: String,
        chunkIndex: Int,
        totalChunks: Int,
        section: String?,
        chunkText: String,
        styleInstruction: String,
        nodeCap: Int
    ): String = buildString {
        appendLine("知识库名称：$kbName")
        appendLine("节点规模控制：本段请高度浓缩合并，输出总节点数控制在 2~$nodeCap 个（宁精勿碎）。")
        appendLine(styleInstruction)
        appendLine()
        appendLine("当前分段：第 $chunkIndex/$totalChunks 段")
        if (!section.isNullOrBlank()) appendLine("所属章节上下文：$section")
        appendLine("请把以下学习资料提炼为树状知识点并标出概念关联边：")
        appendLine(chunkText)
    }

    private suspend fun selectProvider(): LlmProvider? {
        val dao = container.database.providerDao()
        return dao.getPrimary()?.takeIf { it.enabled } ?: dao.observeEnabled().first().firstOrNull()
    }

    private suspend fun updateProgress(kbId: Long, done: Int, total: Int, msg: String) {
        val dao = container.database.knowledgeDao()
        dao.getBase(kbId)?.let { cur ->
            if (cur.status == "CANCELED") return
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
            if (cur.status != "CANCELED") {
                dao.updateBase(
                    cur.copy(
                        status = "FAILED",
                        buildMessage = message.take(180),
                        updatedAt = System.currentTimeMillis()
                    )
                )
            }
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
