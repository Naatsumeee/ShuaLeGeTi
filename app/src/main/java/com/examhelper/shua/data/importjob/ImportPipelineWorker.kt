package com.examhelper.shua.data.importjob

import android.app.Notification
import com.examhelper.shua.data.analytics.ImportSample
import com.examhelper.shua.data.analytics.UsageTracker
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.examhelper.shua.R
import com.examhelper.shua.ShuaApp
import com.examhelper.shua.data.db.ImportJob
import com.examhelper.shua.data.generate.Cost
import com.examhelper.shua.data.ingest.DocumentIngestor
import com.examhelper.shua.data.model.JsonCodec
import com.examhelper.shua.data.diagnostics.*
import com.examhelper.shua.data.model.ParsedLine
import com.examhelper.shua.data.parse.ChunkPlanner
import com.examhelper.shua.data.parse.ChunkWorkResult
import com.examhelper.shua.data.parse.FailedChunk
import com.examhelper.shua.data.parse.LlmQuestionParser
import com.examhelper.shua.data.parse.ParseReportBuilder
import com.examhelper.shua.data.parse.TextQuestionParser
import com.examhelper.shua.data.parse.runChunkScheduler
import com.examhelper.shua.data.storage.OcrCache
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.encodeToString
import java.io.File
import java.util.UUID

internal class EmptyModelResultException : IllegalStateException("模型未返回题目")

/**
 * 后台导入流水线：文件 →（docx/PDF/OCR）→ 原文 → 分块并行 AI/离线解析 → JSONL 落盘。
 * 前台服务通知常驻，切出应用/锁屏不中断；已完成分块落盘，重跑只补失败段。
 */
class ImportPipelineWorker(
    appContext: Context,
    params: androidx.work.WorkerParameters
) : CoroutineWorker(appContext, params) {

    companion object {
        const val KEY_JOB_ID = "jobId"
        const val KEY_URI = "uri"
        const val KEY_BANK_NAME = "bankName"
        const val KEY_SOURCE_NAME = "sourceName"
        const val KEY_PARSE_MODE = "parseMode" // "ai" / "offline"
        const val KEY_PROVIDER_ID = "providerId"
        const val KEY_CONCURRENCY = "concurrency"
        const val KEY_OCR_ENGINE = "ocrEngine" // "mlkit" / "rapidocr"
        const val KEY_OCR_CONCURRENCY = "ocrConcurrency"
        const val KEY_OCR_FINGERPRINT = "ocrFingerprint"
        const val KEY_REUSE_CACHED_OCR = "reuseCachedOcr"
        const val KEY_IMAGE_BATCH_DIR = "imageBatchDir"
        const val KEY_EXTRACT_IMAGES = "extractImages"
        const val KEY_DEDUP_ON_IMPORT = "dedupOnImport"
        const val KEY_PAGE_START = "pageStart"
        const val KEY_PAGE_END = "pageEnd"
        const val KEY_STAGED_SOURCE_PATH = "stagedSourcePath"
        const val IMPORT_QUEUE_NAME = "shua_import_queue"
        const val CHANNEL_ID = "import_pipeline"
        const val INSERT_JOB_PREFIX = "insert_"

        /** 预览框里保留的模型输出尾巴长度（字符） */
        private const val STREAM_TAIL_CHARS = 1200
        /** 流式尾巴落库的最小间隔：模型吐字极快，逐字写 Room 会把 IO 打满 */
        private const val STREAM_FLUSH_MS = 350L
        private val PAGE_MARKER = Regex("""\[\[PG:(\d+)]]""")

        /** 单份原始文本上限：超过后明确拒绝，避免“长时间无响应” */
        private const val MAX_RAW_TEXT_CHARS = 5_000_000

        const val NO_MODEL_FALLBACK_NOTICE = "未配置 AI 模型，已自动切换为离线正则解析"

        fun resolveEffectiveParseMode(requestedMode: String, hasProvider: Boolean): Pair<String, String?> =
            if (requestedMode == "ai" && !hasProvider) {
                "offline" to NO_MODEL_FALLBACK_NOTICE
            } else {
                requestedMode to null
            }

        @kotlinx.serialization.Serializable
        data class JobMeta(
            val sourceUri: String? = null,
            val stagedSourcePath: String? = null,
            val parseMode: String = "ai",
            val providerId: Long? = null,
            val concurrency: Int = 4,
            val ocrEngine: String = "rapidocr",
            val ocrConcurrency: Int = 1,
            val ocrFingerprint: String? = null,
            val reuseCachedOcr: Boolean = false,
            val imageBatchDir: String? = null,
            val extractImages: Boolean = false,
            val dedupOnImport: Boolean = false,
            val pageStart: Int = 1,
            val pageEnd: Int? = null
        )

        fun saveMeta(context: Context, jobId: String, meta: JobMeta) {
            runCatching {
                val file = com.examhelper.shua.data.storage.AppStorage.importMetaFile(context, jobId)
                file.writeText(JsonCodec.json.encodeToString(JobMeta.serializer(), meta), Charsets.UTF_8)
            }
        }

        fun loadMeta(context: Context, jobId: String): JobMeta? = runCatching {
            val file = com.examhelper.shua.data.storage.AppStorage.importMetaFile(context, jobId)
            if (!file.exists()) return null
            JsonCodec.json.decodeFromString(JobMeta.serializer(), file.readText(Charsets.UTF_8))
        }.getOrNull()

        fun enqueue(
            context: Context,
            jobId: String,
            uri: Uri?,
            bankName: String,
            sourceName: String,
            parseMode: String,
            providerId: Long?,
            concurrency: Int,
            ocrEngine: String = "mlkit",
            ocrConcurrency: Int = 1,
            ocrFingerprint: String? = null,
            reuseCachedOcr: Boolean = false,
            imageBatchDir: String? = null,
            extractImages: Boolean = false,
            dedupOnImport: Boolean = false,
            pageStart: Int = 1,
            pageEnd: Int? = null,
            stagedSourcePath: String? = null
        ): UUID {
            saveMeta(
                context,
                jobId,
                JobMeta(
                    sourceUri = uri?.toString(),
                    stagedSourcePath = stagedSourcePath,
                    parseMode = parseMode,
                    providerId = providerId,
                    concurrency = concurrency,
                    ocrEngine = ocrEngine,
                    ocrConcurrency = ocrConcurrency.coerceIn(0, 4),
                    ocrFingerprint = ocrFingerprint,
                    reuseCachedOcr = reuseCachedOcr,
                    imageBatchDir = imageBatchDir,
                    extractImages = extractImages,
                    dedupOnImport = dedupOnImport,
                    pageStart = pageStart.coerceAtLeast(1),
                    pageEnd = pageEnd
                )
            )
            val request = OneTimeWorkRequestBuilder<ImportPipelineWorker>()
                .addTag(jobId)
                .setInputData(
                    workDataOf(
                        KEY_JOB_ID to jobId,
                        KEY_URI to uri?.toString(),
                        KEY_BANK_NAME to bankName,
                        KEY_SOURCE_NAME to sourceName,
                        KEY_PARSE_MODE to parseMode,
                        KEY_PROVIDER_ID to providerId,
                        KEY_CONCURRENCY to concurrency,
                        KEY_OCR_ENGINE to ocrEngine,
                        KEY_OCR_CONCURRENCY to ocrConcurrency.coerceIn(0, 4),
                        KEY_OCR_FINGERPRINT to (ocrFingerprint ?: ""),
                        KEY_REUSE_CACHED_OCR to reuseCachedOcr,
                        KEY_IMAGE_BATCH_DIR to (imageBatchDir ?: ""),
                        KEY_EXTRACT_IMAGES to extractImages,
                        KEY_DEDUP_ON_IMPORT to dedupOnImport,
                        KEY_PAGE_START to pageStart.coerceAtLeast(1),
                        KEY_PAGE_END to (pageEnd ?: -1),
                        KEY_STAGED_SOURCE_PATH to (stagedSourcePath ?: "")
                    )
                )
                .setConstraints(Constraints.NONE)
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .build()
            // 单队列串行调度：防止批量多文件/大 PDF 切片并发抢占 RapidOCR 原生栈与通知栏
            WorkManager.getInstance(context)
                .enqueueUniqueWork(IMPORT_QUEUE_NAME, ExistingWorkPolicy.APPEND_OR_REPLACE, request)
            return request.id
        }

        fun cancel(context: Context, jobId: String) {
            WorkManager.getInstance(context).cancelAllWorkByTag(jobId)
        }

        /**
         * 进程被杀 / 系统清理后自愈：把库里还停在 INGEST、PARSE 的任务重新排上。
         * Stage 1 有 raw_*.part + meta_*.json/sourceUri 时也能从 donePages + 1 真正续跑。
         */
        fun reviveStale(context: Context, startedAt: Long) {
            val app = context.applicationContext
            val dao = (app as? ShuaApp)?.container?.database?.importJobDao() ?: return
            val wm = WorkManager.getInstance(app)
            runCatching {
                val jobs = kotlinx.coroutines.runBlocking { dao.activeJobs() }
                for (job in jobs) {
                    // A fresh row may be visible before saveMeta and enqueueUniqueWork.
                    // Only recover jobs left by a previous process.
                    if (job.createdAt >= startedAt || job.updatedAt >= startedAt) continue
                    val alive = runCatching {
                        wm.getWorkInfosByTag(job.id).get().any { !it.state.isFinished }
                    }.getOrDefault(true) // 查不到就当作还活着，宁可不补也别重复跑
                    if (alive) continue
                    if (kotlinx.coroutines.runBlocking { dao.getById(job.id) } != job) continue
                    val raw = com.examhelper.shua.data.storage.AppStorage.importRawFile(app, job.id)
                    val meta = loadMeta(app, job.id)
                    val hasSource = meta?.stagedSourcePath?.let { File(it).exists() } == true ||
                        !meta?.sourceUri.isNullOrBlank() ||
                        meta?.imageBatchDir?.let { File(it).isDirectory } == true
                    if (meta == null || (!raw.exists() && !hasSource)) {
                        kotlinx.coroutines.runBlocking {
                            dao.upsert(
                                job.copy(
                                    stage = "FAILED",
                                    errorMessage = "任务被系统中断，请重新选择文件导入",
                                    message = "任务被系统中断"
                                )
                            )
                        }
                        continue
                    }
                    enqueue(
                        context = app,
                        jobId = job.id,
                        uri = meta?.sourceUri?.let { Uri.parse(it) },
                        bankName = job.bankName,
                        sourceName = job.sourceName,
                        parseMode = meta?.parseMode ?: "ai",
                        providerId = meta?.providerId,
                        concurrency = meta?.concurrency ?: 4,
                        ocrEngine = meta?.ocrEngine ?: "rapidocr",
                        ocrConcurrency = meta?.ocrConcurrency ?: 1,
                        ocrFingerprint = meta?.ocrFingerprint,
                        reuseCachedOcr = meta?.reuseCachedOcr ?: false,
                        imageBatchDir = meta?.imageBatchDir,
                        extractImages = meta?.extractImages ?: job.extractImages,
                        dedupOnImport = meta?.dedupOnImport ?: false,
                        pageStart = meta?.pageStart ?: 1,
                        pageEnd = meta?.pageEnd,
                        stagedSourcePath = meta?.stagedSourcePath
                    )
                }
            }
        }
    }

    private val container by lazy { (applicationContext as? ShuaApp)?.container ?: ShuaApp.instance.container }

    private fun jobDao() = container.database.importJobDao()

    private fun rawFile(jobId: String) = com.examhelper.shua.data.storage.AppStorage.importRawFile(applicationContext, jobId)
    private fun parsedFile(jobId: String) = com.examhelper.shua.data.storage.AppStorage.importParsedFile(applicationContext, jobId)
    private val jobWriteLock = Mutex()

    override suspend fun doWork(): Result {
        if (!com.examhelper.shua.ShuaApp.instance.agreements.allowed()) return Result.retry()
        val jobId = inputData.getString(KEY_JOB_ID) ?: return Result.failure()
        val bankName = inputData.getString(KEY_BANK_NAME) ?: ""
        val sourceName = inputData.getString(KEY_SOURCE_NAME) ?: ""
        val parseMode = inputData.getString(KEY_PARSE_MODE) ?: "ai"
        val providerId = inputData.getLong(KEY_PROVIDER_ID, -1L)
        val concurrency = inputData.getInt(KEY_CONCURRENCY, 4).coerceIn(1, 8)
        val ocrEngine = inputData.getString(KEY_OCR_ENGINE) ?: "rapidocr"
        val review = ReviewStore(applicationContext,jobId)
        val tier = if (ocrEngine == "mlkit") com.examhelper.shua.data.ocr.OcrTier.PRECISE else review.tier
        val cacheEngine = tier.cacheKey(ocrEngine)
        val budget = DeviceBudget(applicationContext)
        val began = android.os.SystemClock.elapsedRealtime()
        val day = com.examhelper.shua.data.analytics.day(System.currentTimeMillis()).toString()
        val measure = UsageTracker.performanceGrant
        var samplePages = 0
        var sampleLanes = 1
        var overlapped = false
        var resumed = false
        var sampleMode = when {
            parseMode == "offline" -> ImportSample.Mode.OFFLINE
            review.overlapAi -> ImportSample.Mode.PIPELINE
            else -> ImportSample.Mode.SERIAL
        }
        val requestedOcrConcurrency = inputData.getInt(KEY_OCR_CONCURRENCY, 1).coerceIn(0, 4).let {
            if (it == 0) budget.level() else it
        }
        val rapidOcrConcurrency = if (
            ocrEngine != "mlkit" &&
            requestedOcrConcurrency > 1 &&
            com.examhelper.shua.data.ocr.RapidOcrRuntimeGuard
                .consumeInterrupted(applicationContext)
        ) {
            runCatching { container.settings.setRapidOcrConcurrency(1) }
            updateJob(jobId) {
                it.copy(message = "上次多路 RapidOCR 未正常结束，本次已自动切回 1 路")
            }
            1
        } else {
            requestedOcrConcurrency
        }
        val ocrFingerprint = inputData.getString(KEY_OCR_FINGERPRINT).orEmpty()
        val reuseCachedOcr = review.mode==0 && inputData.getBoolean(KEY_REUSE_CACHED_OCR, false)
        val extractImages = inputData.getBoolean(KEY_EXTRACT_IMAGES, false)
        val dedupOnImport = inputData.getBoolean(KEY_DEDUP_ON_IMPORT, false)
        val pageStart = inputData.getInt(KEY_PAGE_START, 1).coerceAtLeast(1)
        val rawPageEnd = inputData.getInt(KEY_PAGE_END, -1)
        val pageEnd = if (rawPageEnd > 0) rawPageEnd else null
        val isSliced = pageStart > 1 || pageEnd != null
        val cacheFingerprint = if (review.mode!=0) "" else if (isSliced && ocrFingerprint.isNotBlank()) {
            "${ocrFingerprint}_p${pageStart}-${pageEnd ?: "end"}"
        } else ocrFingerprint
        val stagedSourcePath = inputData.getString(KEY_STAGED_SOURCE_PATH)?.takeIf { it.isNotBlank() }
        var streamTailScope: CoroutineScope? = null
        suspend fun providerForJob() = if (providerId > 0) container.database.providerDao().getById(providerId)
            else container.database.providerDao().getPrimary()
                ?: container.database.providerDao().observeAll().first().firstOrNull { it.enabled }
        suspend fun currentPrompt() = container.settings.settings.first().customParsePrompt.ifBlank {
            com.examhelper.shua.data.llm.Prompts.PARSE_DEFAULT
        } +
            if(dedupOnImport) com.examhelper.shua.data.parse.QuestionDeduplicator.DEDUP_PROMPT_SUFFIX else ""
        fun prefetch(provider:com.examhelper.shua.data.db.LlmProvider,system:String): EarlyChunks {
            val profile = listOf(provider.id,provider.model,provider.baseUrl,provider.requestParamsJson,system).joinToString("\n") +
                if (review.hasTier && ocrEngine != "mlkit") "\nocr=${tier.receiptKey(ocrEngine)}" else ""
            val key = OcrCache.fingerprint(profile.toByteArray())
            check(!review.profile.exists() || review.profile.readText() == key) {
                "模型、提示词或请求参数已变化，已停止派发。请恢复原配置，或新建导入任务（会重新计费）。"
            }
            if (!review.profile.exists()) review.profile.replaceTextAtomically(key)
            return EarlyChunks(review.dir, profile, review.compact, review.grouped)
        }
        suspend fun reconcileUsage() {
            val records = container.database.aiUsageDao().forImport("import:$jobId")
            if (records.isNotEmpty()) updateJob(jobId) { job ->
                job.copy(cacheHitTokens=maxOf(job.cacheHitTokens,records.sumOf { it.cacheHitTokens }),
                    cacheMissTokens=maxOf(job.cacheMissTokens,records.sumOf { it.cacheMissTokens }),
                    outputTokens=maxOf(job.outputTokens,records.sumOf { it.outputTokens }))
            }
        }
        var activePrefetch:EarlyChunks? = null
        var ocrPlan: List<ChunkPlanner.Chunk>? = null
        var prefetchConfig:Pair<com.examhelper.shua.data.db.LlmProvider,String>? = null

        try {
            // 首次进入前台服务。失败通常意味着应用已经不在前台、系统拒绝拉起
            // dataSync 服务；这时任务仍会继续跑，但失去保活保护，一旦被冻结就中断。
            // 旧实现把它 runCatching 静默吞了 —— 用户看到的只是「卡住」，没有任何线索。
            val fgOk = runCatching { setForeground(foregroundInfo("准备导入…", 0, 0)) }.isSuccess
            if (!fgOk) {
                updateJob(jobId) { it.copy(message = "后台保活未启动，切出应用可能暂停") }
            }

            // ---------- 阶段 1：提取文本 ----------
            val raw = rawFile(jobId)
            val rawPart = com.examhelper.shua.data.storage.AppStorage.importRawPartFile(applicationContext, jobId)
            if (!raw.exists()) {
                val imageBatchDir = inputData.getString(KEY_IMAGE_BATCH_DIR)?.takeIf { it.isNotBlank() }
                val stagedFile = stagedSourcePath?.let { File(it) }?.takeIf { it.exists() }
                val uriStr = inputData.getString(KEY_URI)
                val sourceUri = if (stagedFile != null) Uri.fromFile(stagedFile) else uriStr?.let { Uri.parse(it) }
                if (imageBatchDir == null && sourceUri == null) {
                    return fail(jobId, "缺少文件来源")
                }
                updateJob(jobId) {
                    it.copy(stage = "INGEST", message = "正在识别文件内容", totalUnits = 0, doneUnits = 0)
                }
                val cachedText = if (!extractImages && reuseCachedOcr && cacheFingerprint.isNotBlank()) {
                    OcrCache.read(applicationContext, cacheFingerprint, cacheEngine)
                } else {
                    null
                }
                val text = if (cachedText != null) {
                    updateJob(jobId) {
                        it.copy(
                            message = "已复用 ${engineLabel(ocrEngine)} OCR 结果，跳过重复识别"
                        )
                    }
                    if (review.options.exists()) {
                        com.examhelper.shua.data.ocr.PageRules.split(cachedText).keys.forEach {
                            review.note(it).writeText("|历史缓存 · $ocrEngine")
                        }
                    }
                    cachedText
                } else {
                    val ocr = if (ocrEngine == "mlkit") {
                        com.examhelper.shua.data.ocr.MlKitOcrEngine()
                    } else {
                        com.examhelper.shua.data.ocr.RapidOcrEngine(
                            applicationContext,
                            rapidOcrConcurrency, budget::limited, tier
                        )
                    }
                    val guardStarted = ocrEngine != "mlkit" && ocr.displayLanes > 1
                    var ocrSucceeded = false
                    if (guardStarted) {
                        com.examhelper.shua.data.ocr.RapidOcrRuntimeGuard
                            .markStarted(applicationContext)
                    }
                    try {
                        // 增量追加写盘至 raw_*.part，仅完成后原子改名为 raw_*.txt；
                        // 修复旧版第 1 页就写 raw.txt 导致 !raw.exists() 断点续传成死代码的 Bug。
                        LocalDiagnostics.record(DiagnosticEvent.OCR_START)
                        val startTime = android.os.SystemClock.elapsedRealtime()
                        var baseline = -1
                        var baseTime = startTime
                        val ingestor = DocumentIngestor(applicationContext, ocr).apply {
                            audit.mode = review.mode
                            audit.enabled = review.options.exists()
                            audit.throttle = budget::limited
                            audit.saveRegions = review::saveRegions
                            audit.save = { n,entry -> review.note(n).writeText(entry) }
                            this.extractImages = extractImages
                            this.pageStart = pageStart
                            this.pageEnd = pageEnd
                            this.imageOutputDir = if (extractImages) {
                                com.examhelper.shua.data.storage.AppStorage.importQuestionImagesDir(applicationContext, jobId)
                            } else {
                                null
                            }
                        }
                        val progressFile = com.examhelper.shua.data.storage.AppStorage
                            .importOcrProgressFile(applicationContext, jobId)
                        val checkpoint = ImportCheckpoint(rawPart,progressFile,tier)
                        val (nextPage,prefix) = checkpoint.restore(pageStart)
                        if (prefix.isNotEmpty()) {
                            resumed = true
                            ingestor.resumeFrom = nextPage
                            ingestor.resumePrefix = prefix
                            for (n in pageStart until nextPage) {
                                val note = review.note(n)
                                if (note.exists()) ingestor.audit.notes[n] = note.readText().substringBefore('|')
                            }
                        }
                        fun severe() = ingestor.audit.notes.values.any(com.examhelper.shua.data.ocr.PageRules::pauseDispatch)
                        ingestor.onPageDelta = { page, delta ->
                            val bytes = checkpoint.commit(page,delta)
                            activePrefetch?.publish(bytes,severe())
                        }
                        val ingestProgress: suspend (com.examhelper.shua.data.ingest.IngestProgress) -> Unit = { event ->
                            val p = if(event.stage=="ocr" && event.total>0) {
                                samplePages = event.total
                                sampleLanes = ocr.displayLanes
                                val now=android.os.SystemClock.elapsedRealtime()
                                if(baseline<0){ baseline=event.current; baseTime=now }
                                val elapsed=(now-baseTime)/1000.0
                                val count=event.current-baseline
                                val avg=elapsed/count.coerceAtLeast(1)
                                val sec=(avg*(event.total-event.current)).toInt().coerceAtLeast(0)
                                val eta=if(count<3) "正在估算" else "预计剩余 "+sec/60+"分"+sec%60+"秒"
                                val improvements=ingestor.audit.notes.values.count { it.startsWith("+") }
                                val details="$ocrEngine · "+(if (budget.limited()) 1 else ocr.displayLanes)+" 路 · "+budget.status+" · 已运行 "+(now-startTime)/1000+" 秒 · "+("%.1f".format(avg))+" 秒/页 · 自动优化 "+improvements+" 页"
                                val earlyLabel = activePrefetch?.let { " · " + it.status(budget.limited()) }.orEmpty()
                                event.copy(message="OCR "+event.current+"/"+event.total+" 页 · "+event.current*100/event.total+"% · "+eta+earlyLabel+"\n"+details)
                            } else event
                            runCatching {
                                updateJob(jobId) {
                                    it.copy(
                                        stage = "INGEST",
                                        message = p.message,
                                        streamTail = activePrefetch?.preview(),
                                        totalUnits = p.total,
                                        doneUnits = p.current
                                    )
                                }
                            }
                            runCatching {
                                setForeground(foregroundInfo(p.message.substringBefore('\n'), p.current, p.total))
                            }
                        }
                        suspend fun readSource():String = if (imageBatchDir != null) {
                            val files = File(imageBatchDir).listFiles()?.filter { it.isFile }?.sortedBy { it.name }.orEmpty()
                            ingestor.ingestImageBatch(files, ingestProgress)
                        } else ingestor.ingest(sourceUri!!, ingestProgress)

                        val earlyProvider = if (review.overlapAi && parseMode=="ai" &&
                            !parsedFile(jobId).exists()) providerForJob() else null
                        val freshText = if (earlyProvider==null) readSource() else kotlinx.coroutines.coroutineScope {
                            val system=currentPrompt()
                            prefetchConfig = earlyProvider to system
                            val early=prefetch(earlyProvider,system)
                            activePrefetch=early
                            val client=LlmQuestionParser(container.llmClient,system,usageTaskId="import:$jobId")
                            if (!rawPart.exists()) rawPart.createNewFile()
                            if (prefix.isNotEmpty()) early.publish(rawPart.length(),severe())
                            val initial = jobDao().getById(jobId)
                            val initialHit = initial?.cacheHitTokens ?: 0L
                            val initialMiss = initial?.cacheMissTokens ?: 0L
                            val initialOut = initial?.outputTokens ?: 0L
                            val consumer = launch(Dispatchers.IO) {
                                early.run(rawPart,LlmQuestionParser.CHUNK_SIZE,concurrency,budget::limited,finished = {
                                    val u = client.snapshotUsage()
                                    updateJob(jobId) { job ->
                                        val draining = job.stage == "PARSE"
                                        job.copy(
                                            message = if (draining) early.waitingStatus() else job.message.withAiProgress(early.status(budget.limited())),
                                            doneUnits = if (draining) early.completed else job.doneUnits,
                                            parsedCount = if (draining) early.questions else job.parsedCount,
                                            streamTail = early.preview(),
                                            cacheHitTokens=initialHit+u.normalizedCacheHit(),
                                            cacheMissTokens=initialMiss+u.cacheMissTokens,
                                            outputTokens=initialOut+u.completionTokens)
                                    }
                                }) { index,input ->
                                    parseChunkWithRetry(client,earlyProvider,input,onDelta={ early.delta(index,it) })
                                }
                            }
                            val progress = launch(Dispatchers.IO) {
                                while (true) {
                                    kotlinx.coroutines.delay(600)
                                    if (early.active.get() == 0) continue
                                    val preview = early.preview()
                                    val status = early.status(budget.limited())
                                    updateJob(jobId) { job ->
                                        job.copy(streamTail = preview, message = if (job.stage == "PARSE")
                                            early.waitingStatus() else job.message.withAiProgress(status))
                                    }
                                }
                            }
                            val source = readSource()
                            overlapped = early.completed > 0
                            ocr.close()
                            val reviewNeeded = review.reviewRequested
                            if (!consumer.isCompleted && source.length <= MAX_RAW_TEXT_CHARS) {
                                if (!reviewNeeded) ocrPlan = review.plan(source)
                                val total = ocrPlan?.size ?: 0
                                updateJob(jobId) { job ->
                                    job.copy(stage = "PARSE", message = early.waitingStatus(),
                                        totalUnits = total, doneUnits = early.completed, parsedCount = early.questions)
                                }
                                runCatching { setForeground(foregroundInfo(early.waitingStatus(), early.completed, total)) }
                            }
                            early.close(source.takeUnless { reviewNeeded }, ocrPlan)
                            consumer.join()
                            progress.cancelAndJoin()
                            source
                        }
                        if (ingestor.usedOcr && cacheFingerprint.isNotBlank() && !extractImages && ingestor.audit.notes.values.all { it.isBlank() || it.startsWith("+") }) {
                            OcrCache.write(applicationContext, cacheFingerprint, cacheEngine, freshText)
                        }
                        ocrSucceeded = true
                        freshText
                    } finally {
                        ocr.close()
                        if (guardStarted) {
                            com.examhelper.shua.data.ocr.RapidOcrRuntimeGuard
                                .markFinished(applicationContext, ocrSucceeded)
                        }
                    }
                }
                if (text.length > MAX_RAW_TEXT_CHARS) {
                    return fail(jobId, "文本过长（${text.length} 字符），请拆分后再导入")
                }
                raw.replaceTextAtomically(text)
                rawPart.delete()
                reconcileUsage()
                LocalDiagnostics.record(DiagnosticEvent.OCR_END)
                if (!review.options.exists()) stagedFile?.delete()
            }

            if(review.options.exists() && !review.ready.exists()) {
                if(review.assess(raw.readText())) {
                    LocalDiagnostics.record(DiagnosticEvent.OCR_REVIEW)
                    updateJob(jobId) { it.copy(stage="REVIEW",streamTail=null,rawTextPath=raw.absolutePath,message="识别完成，请检查原文后继续解析") }
                    notifyDone(jobId,bankName,-1)
                    return Result.success()
                }
                review.ready.writeText("ok")
            }
            // ---------- 阶段 2：解析 ----------
            val parsed = parsedFile(jobId)
            val originalText = raw.readText()

            // 标准题库表头直出（.xlsx/.csv 命中表头时跳过 AI/正则，离线可用、零成本）
            val structuredFromSheet = com.examhelper.shua.data.ingest.SpreadsheetQuestionParser
                .decodeStructuredPayload(originalText)
            if (structuredFromSheet != null) {
                var sheetLines = structuredFromSheet
                var dedupRemoved = 0
                if (dedupOnImport) {
                    val targetId = runCatching { jobDao().getById(jobId)?.targetBankId }.getOrNull()
                    val existingFps = if (targetId != null) {
                        com.examhelper.shua.data.parse.QuestionDeduplicator.fingerprintsOfQuestions(
                            container.database.questionDao().getByBank(targetId)
                        )
                    } else emptySet()
                    val (deduped, removed) = com.examhelper.shua.data.parse.QuestionDeduplicator
                        .deduplicateLines(sheetLines, existingFps)
                    sheetLines = deduped
                    dedupRemoved = removed
                }
                parsed.writeText(JsonCodec.encodeParsedLines(sheetLines), Charsets.UTF_8)
                val dedupSuffix = if (dedupRemoved > 0) " · 已自动去重 $dedupRemoved 题" else ""
                updateJob(jobId) {
                    it.copy(
                        stage = "DONE",
                        totalUnits = 1,
                        doneUnits = 1,
                        parsedCount = sheetLines.size,
                        rawTextPath = raw.absolutePath,
                        parsedPath = parsed.absolutePath,
                        streamTail = null,
                        message = "表格表头直出解析完成 · 共 ${sheetLines.size} 题$dedupSuffix"
                    )
                }
                notifyDone(jobId, bankName, sheetLines.size)
                return Result.success()
            }

            val text = com.examhelper.shua.data.parse.AnswerGrid.forBinding(originalText)
            if (parseMode == "offline") {
                return runOfflineParse(jobId, bankName, text, raw, parsed)
            }

            // AI 并行分块解析：无可用模型时不报失败/0题，提示并自动回退到离线正则解析
            val provider = prefetchConfig?.first ?: runCatching { providerForJob() }.getOrNull()
            if (provider == null) {
                sampleMode = ImportSample.Mode.OFFLINE
                return runOfflineParse(
                    jobId = jobId,
                    bankName = bankName,
                    text = text,
                    raw = raw,
                    parsed = parsed,
                    fallbackNotice = NO_MODEL_FALLBACK_NOTICE
                )
            }

            val effectiveParsePrompt = prefetchConfig?.second ?: currentPrompt()
            val prepared = activePrefetch ?: prefetch(provider,effectiveParsePrompt)
            reconcileUsage()
            val chunkList = ocrPlan ?: review.plan(originalText)
            val chunks = chunkList.map { it.text }
            // Only trust legacy JSONL for segments without a durable result. A killed append
            // may have persisted just the first question of a segment.
            val prior = if (parsed.exists()) JsonCodec.readParsedLines(parsed) else emptyList()
            if (text != originalText) {
                // A pre-upgrade receipt/reservation for unsafe input must not be consumed
                // or automatically reissued under the sanitized text's new fingerprint.
                val previousIndices = prior.mapTo(mutableSetOf()) { it.chunkIndex }
                for (old in review.originalPlan(originalText)) {
                    if (prepared.unsafeLegacyInput(old, chunks[old.index], old.index in previousIndices)) {
                        return fail(jobId, "旧分段含未对齐的答案表，已保留进度并停止自动重发。请核对原文和已计费请求。")
                    }
                }
            }
            val kept = prior.groupBy { it.chunkIndex }.filterKeys { index ->
                index in chunks.indices && prepared.read(index,chunks[index]) == null
            }
            val doneChunks = kept.keys
            parsed.replaceTextAtomically(JsonCodec.encodeParsedLines(kept.values.flatten()))
            val selection = File(review.dir,"retry-selection")
            val selected = if (selection.exists()) selection.readText().split(',').map { it.toInt() }.toSet() else null
            val pending = chunks.indices.filter { it !in doneChunks && chunks[it].isNotBlank() }

            // 用量基数：断点续传时把**前几轮已经记下的**用量接过来。
            //
            // 旧实现直接在 DONE 时写 snapshotUsage()，而新建的 parser 计数器从 0 开始，
            // 续跑一次就把之前累计的数字整个覆盖掉 —— 用户看到「用量越跑越少」。
            // 现在统一写 base + 本轮增量。
            val existingJob = runCatching { jobDao().getById(jobId) }.getOrNull()
            val baseHit = existingJob?.cacheHitTokens ?: 0L
            val baseMiss = existingJob?.cacheMissTokens ?: 0L
            val baseOut = existingJob?.outputTokens ?: 0L

            // 余额快照：喂给「用量情况」的窗口累计（不再用于任务级「实扣」，
            // 那个数字因为计费延迟恒为 0，已废弃）
            runCatching {
                com.examhelper.shua.data.llm.UsageStats.sample(
                    container.balanceClient,
                    container.database.balanceSnapshotDao(),
                    provider
                )
            }

            val earlyDone = activePrefetch?.completed ?: 0
            val skippedEmpty = chunks.size - pending.size - doneChunks.size
            val initialDone = maxOf(earlyDone, doneChunks.size) + skippedEmpty
            updateJob(jobId) {
                it.copy(
                    stage = "PARSE", message = if (earlyDone > 0) "正在整理已解析的分段" else "AI 解析（${provider.name}）",
                    totalUnits = chunks.size, doneUnits = initialDone,
                    rawTextPath = raw.absolutePath, parsedPath = parsed.absolutePath,
                    streamTail = null
                )
            }
            runCatching { setForeground(foregroundInfo("AI 解析中 $initialDone/${chunks.size}", initialDone, chunks.size)) }


            val parser = LlmQuestionParser(
                container.llmClient,
                effectiveParsePrompt,
                usageTaskId = "import:$jobId"
            )
            var okCount = doneChunks.size
            var failCount = 0
            var parsedSoFar = JsonCodec.readParsedLines(parsed).size
            val failedChunks = mutableListOf<FailedChunk>()

            // 实时输出按分块分别保存再合成预览。多段并发时不能往同一个 StringBuilder
            // 里乱塞 token，否则第 1、3 段的半句话会交错成不可读的 JSON。
            val tailByChunk = Array(chunks.size) { StringBuilder() }
            val activeChunks = sortedSetOf<Int>()
            val tailLock = Any()
            val tailLastFlush = java.util.concurrent.atomic.AtomicLong(0)
            val tailScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
            streamTailScope = tailScope
            val tailWrites = Channel<String?>(Channel.CONFLATED)
            val tailWriter = tailScope.launch {
                for (snapshot in tailWrites) {
                    updateJob(jobId) { it.copy(streamTail = snapshot) }
                }
            }

            fun tailSnapshot(): String? = synchronized(tailLock) {
                val active = tailByChunk.indices.filter { tailByChunk[it].isNotEmpty() }
                if (active.isEmpty()) return@synchronized null
                val perChunk = (STREAM_TAIL_CHARS / active.size).coerceAtLeast(180)
                active.joinToString("\n\n") { index ->
                    "分段 ${index + 1}\n${tailByChunk[index].takeLast(perChunk)}"
                }.takeLast(STREAM_TAIL_CHARS)
            }

            fun pushTail(index: Int, delta: String) {
                val snapshot: String? = synchronized(tailLock) {
                    val buffer = tailByChunk[index]
                    buffer.append(delta)
                    if (buffer.length > STREAM_TAIL_CHARS * 2) {
                        buffer.delete(0, buffer.length - STREAM_TAIL_CHARS)
                    }
                    val now = System.currentTimeMillis()
                    // 节流：模型吐字极快，逐字写 Room 会把 IO 打满
                    if (now - tailLastFlush.get() < STREAM_FLUSH_MS) {
                        null
                    } else {
                        tailLastFlush.set(now)
                        val active = tailByChunk.indices.filter { tailByChunk[it].isNotEmpty() }
                        val perChunk = (STREAM_TAIL_CHARS / active.size.coerceAtLeast(1))
                            .coerceAtLeast(180)
                        active.joinToString("\n\n") { i ->
                            "分段 ${i + 1}\n${tailByChunk[i].takeLast(perChunk)}"
                        }.takeLast(STREAM_TAIL_CHARS)
                    }
                }
                if (snapshot != null) {
                    tailWrites.trySend(snapshot)
                }
            }

            suspend fun drainTail() {
                tailWrites.close()
                tailWriter.join()
                tailScope.cancel()
            }

            fun setChunkActive(index: Int, active: Boolean) {
                val activeLabel = synchronized(tailLock) {
                    if (active) activeChunks += index else activeChunks -= index
                    activeChunks.joinToString("、") { "第 ${it + 1} 段" }
                }
                if (activeLabel.isNotBlank() && active) {
                    tailScope.launch {
                        updateJob(jobId) {
                            it.copy(message = "AI 解析 ${provider.name}：正在生成 $activeLabel")
                        }
                    }
                }
            }

            val warmupRequired = doneChunks.isEmpty()
            runChunkScheduler(
                indices = pending,
                concurrency = concurrency,
                warmupRequired = warmupRequired,
                parse = { index ->
                    if (isStopped) throw kotlinx.coroutines.CancellationException("导入已取消")
                    setChunkActive(index, true)
                    val parseResult = try {
                        if (selected != null && index !in selected && prepared.read(index,chunks[index]) == null)
                            kotlin.Result.failure(IllegalStateException("本次未选择补发"))
                        else prepared.request(index,chunks[index]) {
                            parseChunkWithRetry(parser,provider,chunks[index],onDelta={ delta -> pushTail(index,delta) })
                        }
                    } finally {
                        setChunkActive(index, false)
                        val snapshot = tailSnapshot()
                        if (snapshot != null) {
                            tailWrites.trySend(snapshot)
                        }
                    }
                    parseResult.fold(
                        onSuccess = { dtoList ->
                            if (dtoList.isEmpty()) {
                                ChunkWorkResult(index, null, "模型未返回题目")
                            } else {
                                val section = chunkList.getOrNull(index)?.section
                                ChunkWorkResult(
                                    index,
                                    dtoList.mapIndexed { i, dto ->
                                        val bound = com.examhelper.shua.data.parse.QuestionImageTokens.cleanAndBind(
                                            com.examhelper.shua.data.model.ParsedQuestion(
                                                stem = dto.stem,
                                                sharedStem = dto.sharedStem,
                                                options = dto.options.toMutableList(),
                                                analysis = dto.analysis,
                                                images = dto.images.distinct().toMutableList()
                                            )
                                        )
                                        ParsedLine(
                                            chunkIndex = index,
                                            indexInChunk = i,
                                            // 章节名以本块的原文标题为准，防止模型把「第 X 章」前缀吞掉
                                            chapter = ChunkPlanner.resolveChapter(section, dto.chapter),
                                            type = LlmQuestionParser.mapType(dto.type).name,
                                            subtype = dto.subtype,
                                            stem = bound.stem,
                                            // 原文题号：章末集中答案表按题号索引，没有它就只能按顺序猜，
                                            // 遇到答案表跳号会整列错位（答案覆盖率极低的根因之一）
                                            number = dto.number ?: com.examhelper.shua.data.parse.AnswerBinder
                                                .leadingNumberOf(bound.stem),
                                            sharedStem = bound.sharedStem,
                                            sharedOptions = dto.sharedOptions,
                                            options = bound.options,
                                            answer = dto.answer,
                                            analysis = bound.analysis,
                                            page = dto.page,
                                            images = bound.images
                                        )
                                    }
                                )
                            }
                        },
                        onFailure = { error ->
                            if (error is kotlinx.coroutines.CancellationException) throw error
                            if (error is EmptyModelResultException) {
                                val offline = runCatching {
                                    TextQuestionParser.parse(chunks[index])
                                }.getOrDefault(emptyList())
                                if (offline.isNotEmpty()) {
                                    ChunkWorkResult(index, offlineLines(index, offline))
                                } else {
                                    ChunkWorkResult(
                                        index,
                                        null,
                                        "模型未返回题目，离线兜底也未识别到题目"
                                    )
                                }
                            } else {
                                ChunkWorkResult(index, null, error.message ?: "解析失败")
                            }
                        }
                    )
                },
                onResult = { result ->
                    val lines = result.lines
                    if (lines.isNullOrEmpty()) {
                        val chunk = chunkList.getOrNull(result.index)
                        val pages = chunk?.let { chunkPages(text, it) }.orEmpty()
                        failedChunks += FailedChunk(
                            chunkIndex = result.index,
                            pageFrom = pages.firstOrNull(),
                            pageTo = pages.lastOrNull(),
                            reason = result.error ?: "该段未解析出题目"
                        )
                        failCount++
                    } else {
                        parsed.appendText(JsonCodec.encodeParsedLines(lines))
                        parsedSoFar += lines.size
                        okCount++
                    }

                    val completed = okCount + failCount + skippedEmpty
                    updateJob(jobId) {
                        val u = parser.snapshotUsage()
                        it.copy(
                            doneUnits = maxOf(initialDone, completed),
                            parsedCount = maxOf(activePrefetch?.questions ?: 0, parsedSoFar),
                            // base + 本轮增量：断点续传不会把之前累计的用量冲掉
                            cacheHitTokens = baseHit + u.normalizedCacheHit().toLong(),
                            cacheMissTokens = baseMiss + u.cacheMissTokens.toLong(),
                            outputTokens = baseOut + u.completionTokens.toLong(),
                            message = if (completed < initialDone) "正在整理已解析的分段"
                                else "AI 解析 ${provider.name}：已处理 $completed/${chunks.size} 段" +
                                " · 成功 $okCount 段 · 失败 $failCount 段"
                        )
                    }
                    runCatching {
                        if (completed >= initialDone) setForeground(foregroundInfo("AI 解析已处理 $completed/${chunks.size} 段", completed, chunks.size))
                    }
                }
            )

            if (isStopped) {
                drainTail()
                if(review.previous.exists()) return fail(jobId,"已取消")
                updateJob(jobId) {
                    val u = parser.snapshotUsage()
                    it.copy(
                        stage = "CANCELED",
                        message = "已取消（可继续）",
                        streamTail = null,
                        // 取消也要保住已花掉的用量，否则用户看不到这段消费
                        cacheHitTokens = baseHit + u.normalizedCacheHit().toLong(),
                        cacheMissTokens = baseMiss + u.cacheMissTokens.toLong(),
                        outputTokens = baseOut + u.completionTokens.toLong()
                    )
                }
                return Result.failure()
            }

            // 跨块收口：同一道题被相邻分段重复解析的合并成一条；原文答案集中
            // 给在文末的，按题号回填到前面缺答案的题目上。
            selection.delete()
            if(review.previous.exists() && failCount>0) return fail(jobId,"重解析有失败段")
            var finalLines = JsonCodec.readParsedLines(parsed).sortedWith(compareBy({ it.chunkIndex }, { it.indexInChunk }))
            check(finalLines.size == parsedSoFar) { "分段写入不完整，已保留原始结果，请继续导入" }
            if(review.options.exists()) review.original.replaceTextAtomically(JsonCodec.encodeParsedLines(finalLines))
            parsed.replaceTextAtomically(JsonCodec.encodeParsedLines(finalLines))
            var totalParsed = finalLines.size
            var dedupRemoved = 0
            var coverage = com.examhelper.shua.data.parse.AnswerCoverage.audit(
                finalLines
            )
            if (okCount > 0) {
                var after = LlmQuestionParser.finalizeLines(finalLines, text)
                if (dedupOnImport) {
                    val targetId = runCatching { jobDao().getById(jobId)?.targetBankId }.getOrNull()
                    val existingFps = if (targetId != null) {
                        com.examhelper.shua.data.parse.QuestionDeduplicator.fingerprintsOfQuestions(
                            container.database.questionDao().getByBank(targetId)
                        )
                    } else emptySet()
                    val (deduped, removed) = com.examhelper.shua.data.parse.QuestionDeduplicator
                        .deduplicateLines(after, existingFps)
                    after = deduped
                    dedupRemoved = removed
                }
                if (after.size != finalLines.size || after.indices.any { after[it] != finalLines[it] }) {
                    parsed.replaceTextAtomically(JsonCodec.encodeParsedLines(after))
                    totalParsed = after.size
                }
                // finalizeLines 会丢掉空题干等无效行。后续校验必须看收口后的结果，
                // 不能再看旧的 JSONL 文件，否则会留下「DONE 0 题」的假成功。
                finalLines = after
                coverage = com.examhelper.shua.data.parse.AnswerCoverage.audit(after)
            }
            if (okCount == 0 && chunks.isNotEmpty()) {
                val report = ParseReportBuilder.build(
                    chunkList,
                    text,
                    JsonCodec.readParsedLines(parsed),
                    failedChunks
                )
                val streamSnapshot = tailSnapshot()
                val detail = failedChunks.firstOrNull()?.reason
                    ?.take(240)
                    ?.takeIf { it.isNotBlank() }
                    ?: "模型返回不可解析内容"
                drainTail()
                updateJob(jobId) {
                    it.copy(
                        stage = "FAILED",
                        errorMessage = "AI 解析全部失败（$detail）",
                        parseReportJson = report.encode(),
                        message = "AI 解析失败：成功 0 段 · 失败 $failCount 段",
                        streamTail = streamSnapshot
                    )
                }
                return fail(jobId, "AI 解析全部失败（$detail）")
            }
            if (finalLines.isEmpty()) {
                if(review.previous.exists()) return fail(jobId,"未识别到题目")
                runCatching { parsed.writeText("") }
                val report = ParseReportBuilder.build(chunkList, text, emptyList(), failedChunks)
                drainTail()
                updateJob(jobId) {
                    it.copy(
                        stage = "DONE",
                        totalUnits = chunks.size.coerceAtLeast(1),
                        doneUnits = chunks.size.coerceAtLeast(1),
                        parsedCount = 0,
                        rawTextPath = raw.absolutePath,
                        parsedPath = parsed.absolutePath,
                        parseReportJson = report.encode(),
                        message = "未识别到题目，可舍弃或确认导入",
                        streamTail = null
                    )
                }
                notifyDone(jobId, bankName, 0)
                return Result.success()
            }
            val report = ParseReportBuilder.build(chunkList, text, finalLines, failedChunks)
            // 收尾再采一次余额快照：这次采样意味着「任务结束时的余额」，
            // 供「用量情况」的窗口累计使用（任务级「实扣」已废弃，原因见 Cost.spentByBalance）
            runCatching {
                com.examhelper.shua.data.llm.UsageStats.sample(
                    container.balanceClient,
                    container.database.balanceSnapshotDao(),
                    provider,
                    minIntervalMs = 0
                )
            }
            val costYuan = runCatching {
                val u = parser.snapshotUsage()
                Cost.yuan(baseHit + u.normalizedCacheHit(), baseMiss + u.cacheMissTokens,
                    baseOut + u.completionTokens, provider.model)
            }.getOrNull()
            // 收尾：停掉流式尾巴的落库协程，并把预览框的内容清空
            // （任务已 DONE，预览框要显示的是「已解析题目」，不是模型的原始 JSON）
            drainTail()
            updateJob(jobId) {
                val u = parser.snapshotUsage()
                it.copy(
                    stage = "DONE", parsedCount = totalParsed,
                    streamTail = null,
                    parseReportJson = report.encode(),
                    cacheHitTokens = baseHit + u.normalizedCacheHit().toLong(),
                    cacheMissTokens = baseMiss + u.cacheMissTokens.toLong(),
                    outputTokens = baseOut + u.completionTokens.toLong(),
                    message = "解析完成：成功 $okCount 段 · 失败 $failCount 段 · $totalParsed 题" +
                        (if (dedupRemoved > 0) " · 已自动去重 $dedupRemoved 题" else "") +
                        " · 答案 ${coverage.answered}/${coverage.total}" +
                        coverage.lowCoverageChapters.take(3).takeIf { it.isNotEmpty() }
                            ?.joinToString(prefix = " · 整章低覆盖：", separator = "、") { it }
                            .orEmpty() +
                        if (failCount > 0) "（$failCount 段失败，可在预览后重新解析补齐）" else "" +
                        costYuan?.let { " · 参考成本 ${Cost.format(it)} 元" }.orEmpty()
                )
            }
            review.finish()
            notifyDone(jobId, bankName, totalParsed)
            return Result.success()
        } catch (e: kotlinx.coroutines.CancellationException) {
            streamTailScope?.cancel()
            kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                runCatching { reconcileUsage() }
                val restored=review.rollback()
                updateJob(jobId) { if(restored) it.copy(stage="DONE",message="已恢复上次预览") else it.copy(stage = "CANCELED", message = "已取消（进度已保存，可继续）") }
            }
            throw e
        } catch (e: Exception) {
            streamTailScope?.cancel()
            return fail(jobId, e.message ?: e.javaClass.simpleName)
        } finally {
            if (measure != null && samplePages > 0 && !resumed) kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                runCatching {
                    val job = jobDao().getById(jobId) ?: return@runCatching
                    val outcome = when (job.stage) {
                        "REVIEW" -> ImportSample.Outcome.REVIEW
                        "CANCELED" -> ImportSample.Outcome.CANCEL
                        "DONE" -> if (com.examhelper.shua.data.parse.ParseReport.decode(job.parseReportJson)
                            .failedChunks.isEmpty()) ImportSample.Outcome.DONE else ImportSample.Outcome.PARTIAL
                        else -> ImportSample.Outcome.FAILED
                    }
                    UsageTracker.imported(measure, day,ImportSample(sampleMode,ocrEngine=="mlkit",sampleLanes,samplePages,
                        android.os.SystemClock.elapsedRealtime()-began,outcome,budget.wasLimited,overlapped))
                }
            }
        }
    }

    private fun String?.withAiProgress(status: String): String {
        val message = orEmpty()
        val first = message.substringBefore('\n')
        return first.substringBefore(" · AI ") + " · " + status + message.drop(first.length)
    }

    private suspend fun fail(jobId: String, message: String): Result {
        LocalDiagnostics.record(DiagnosticEvent.OCR_ERROR)
        if (ReviewStore(applicationContext,jobId).rollback()) {
            updateJob(jobId) { it.copy(stage="DONE",message="已恢复上次预览：$message",streamTail=null) }
            return Result.success()
        }
        updateJob(jobId) { it.copy(stage = "FAILED", errorMessage = message) }
        // 业务失败已写入 Room，避免 WorkManager 连带取消队列中的下一份文件。
        return Result.success()
    }

    /** 网关明确限流才退避重试，超时或断流交由用户确认。 */
    private suspend fun parseChunkWithRetry(
        parser: LlmQuestionParser,
        provider: com.examhelper.shua.data.db.LlmProvider,
        chunk: String,
        onDelta: (String) -> Unit
    ): kotlin.Result<Answers> {
        return guardedParse {
            if (isStopped) throw kotlinx.coroutines.CancellationException("导入已取消")
            parser.parseChunkText(provider,chunk,onDelta)
        }
    }

    private fun offlineLines(
        chunkIndex: Int,
        questions: List<com.examhelper.shua.data.model.ParsedQuestion>
    ): List<ParsedLine> = questions.mapIndexed { i, q ->
        ParsedLine(
            chunkIndex = chunkIndex,
            indexInChunk = i,
            chapter = q.chapter,
            type = q.type.name,
            subtype = q.subtype,
            number = q.sourceNumber,
            stem = q.stem,
            sharedStem = q.sharedStem,
            sharedOptions = q.sharedOptions,
            options = q.options,
            answer = q.answer,
            analysis = q.analysis,
            page = q.sourcePage,
            images = q.images
        )
    }

    private suspend fun runOfflineParse(
        jobId: String,
        bankName: String,
        text: String,
        raw: File,
        parsed: File,
        fallbackNotice: String? = null
    ): Result {
        // 离线长文本的安全切块、重叠与去重统一放在 TextQuestionParser.parseLong，
        // 避免 Worker 与解析器各维护一份规则。短文本内部会直接走 parse。
        val offlineChunkList = ChunkPlanner.plan(text, TextQuestionParser.OFFLINE_CHUNK_SIZE, overlapLines = 18)
        val offlineChunks = offlineChunkList.size
        val offlineTotalUnits = offlineChunks + if (offlineChunks > 1) 1 else 0
        val prefix = fallbackNotice?.let { "$it · " }.orEmpty()
        updateJob(jobId) {
            it.copy(
                stage = "PARSE",
                message = if (offlineChunks > 1) "${prefix}离线解析中（$offlineChunks 段）" else "${prefix}离线解析中",
                totalUnits = offlineTotalUnits.coerceAtLeast(1),
                doneUnits = 0
            )
        }
        val offlineParsed = if (offlineChunks <= 1) {
            TextQuestionParser.parse(text)
        } else {
            val merged = mutableListOf<com.examhelper.shua.data.model.ParsedQuestion>()
            offlineChunkList.forEachIndexed { i, chunk ->
                if (isStopped) return Result.failure()
                merged += TextQuestionParser.parseLongChunk(chunk)
                updateJob(jobId) {
                    it.copy(
                        stage = "PARSE",
                        message = "${prefix}离线解析：已生成 ${i + 1}/$offlineChunks 段",
                        totalUnits = offlineTotalUnits,
                        doneUnits = i + 1
                    )
                }
                kotlinx.coroutines.yield()
            }
            updateJob(jobId) {
                it.copy(
                    stage = "PARSE",
                    message = "${prefix}离线解析：正在合并、去重并回填答案…",
                    totalUnits = offlineTotalUnits,
                    doneUnits = offlineChunks
                )
            }
            TextQuestionParser.mergeLongResults(merged, text)
        }
        val questions = offlineParsed
        if (questions.isEmpty()) {
            if(ReviewStore(applicationContext,jobId).previous.exists()) return fail(jobId,"未识别到题目")
            parsed.writeText("")
            updateJob(jobId) {
                it.copy(
                    stage = "DONE",
                    totalUnits = 1,
                    doneUnits = 1,
                    parsedCount = 0,
                    rawTextPath = raw.absolutePath,
                    parsedPath = parsed.absolutePath,
                    message = if (fallbackNotice != null) {
                        "未配置 AI 模型，已自动切换离线解析，但未识别到题目"
                    } else {
                        "未识别到题目，可舍弃或确认导入"
                    }
                )
            }
            notifyDone(jobId, bankName, 0)
            return Result.success()
        }
        kotlinx.coroutines.yield()
        parsed.writeText(
            questions.mapIndexed { i, q ->
                JsonCodec.json.encodeToString(
                    ParsedLine(
                        chunkIndex = 0, indexInChunk = i,
                        chapter = q.chapter, type = q.type.name, subtype = q.subtype,
                        number = q.sourceNumber,
                        stem = q.stem, sharedStem = q.sharedStem,
                        sharedOptions = q.sharedOptions, options = q.options,
                        answer = q.answer, analysis = q.analysis, page = q.sourcePage,
                        images = q.images
                    )
                )
            }.joinToString("\n")
        )
        updateJob(jobId) {
            it.copy(
                stage = "DONE",
                totalUnits = 1,
                doneUnits = 1,
                parsedCount = questions.size,
                rawTextPath = raw.absolutePath,
                parsedPath = parsed.absolutePath,
                message = if (fallbackNotice != null) {
                    "未配置 AI 模型，已自动使用离线正则解析完成"
                } else {
                    "离线解析完成"
                }
            )
        }
        ReviewStore(applicationContext,jobId).finish()
        notifyDone(jobId, bankName, questions.size)
        return Result.success()
    }

    private fun engineLabel(engine: String): String =
        if (engine.equals("mlkit", ignoreCase = true)) "ML Kit" else "RapidOCR"

    private fun chunkPages(rawText: String, chunk: ChunkPlanner.Chunk): List<Int> {
        val rawLines = rawText.lines()
        if (rawLines.isEmpty()) return emptyList()
        val from = chunk.startLine.coerceIn(0, rawLines.lastIndex)
        val to = chunk.endLine.coerceIn(from, rawLines.lastIndex)
        return rawLines.subList(from, to + 1)
            .flatMap { line ->
                PAGE_MARKER.findAll(line).mapNotNull { it.groupValues[1].toIntOrNull() }
            }
            .distinct()
            .sorted()
    }

    private suspend fun updateJob(jobId: String, mutate: (ImportJob) -> ImportJob) {
        jobWriteLock.withLock {
            runCatching {
                val dao = jobDao()
                dao.getById(jobId)?.let {
                    dao.upsert(mutate(it).copy(updatedAt = System.currentTimeMillis()))
                }
            }
        }
    }

    private fun foregroundInfo(text: String, progress: Int, total: Int): ForegroundInfo {
        val nm = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        // minSdk = 26，通知渠道必然可用，不需要版本判断
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "题库导入", NotificationManager.IMPORTANCE_LOW)
        )
        val notification = Notification.Builder(applicationContext, CHANNEL_ID)
            .setContentTitle("刷了个题 · 导入解析")
            .setContentText(text)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .apply {
                if (total > 0) {
                    setProgress(total, progress.coerceIn(0, total), false)
                } else setProgress(0, 0, true)
            }
            .build()
        // API 29 才有前台服务类型；26~28 仍要走两参构造
        return if (Build.VERSION.SDK_INT >= 29) {
            ForegroundInfo(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(NOTIFICATION_ID, notification)
        }
    }

    private fun notifyDone(jobId: String, bankName: String, count: Int) {
        runCatching {
            val nm = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "题库导入", NotificationManager.IMPORTANCE_LOW)
            )
            nm.notify(
                if(count<0) jobId.hashCode() else NOTIFICATION_ID + 1,
                Notification.Builder(applicationContext, CHANNEL_ID)
                    .setContentIntent(android.app.PendingIntent.getActivity(applicationContext,jobId.hashCode(),android.content.Intent(applicationContext,com.examhelper.shua.MainActivity::class.java).putExtra("reviewJob",jobId).addFlags(android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP),android.app.PendingIntent.FLAG_IMMUTABLE))
                    .setContentTitle(if(count<0) "识别结果待检查" else "解析完成：${count}题")
                    .setContentText(if(count<0) "《$bankName》请复核后继续" else "《$bankName》已就绪，点击回到应用确认导入")
                    .setSmallIcon(R.drawable.ic_launcher_foreground)
                    .setAutoCancel(true)
                    .build()
            )
        }
    }

    private val NOTIFICATION_ID = 1001
}
