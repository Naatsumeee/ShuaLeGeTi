package com.examhelper.shua.ui.import_

import com.examhelper.shua.data.importjob.replaceTextAtomically
import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.pdf.PdfDocument
import android.media.ExifInterface
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.benjaminwan.ocrlibrary.DocumentScanner
import com.examhelper.shua.ShuaApp
import com.examhelper.shua.data.db.ImportJob
import com.examhelper.shua.data.importjob.ImportPipelineWorker
import com.examhelper.shua.data.ingest.DocumentQuadGeometry
import com.examhelper.shua.data.model.BankJsonImport
import com.examhelper.shua.data.model.JsonCodec
import com.examhelper.shua.data.model.ParsedLine
import com.examhelper.shua.data.model.ShuaBankFile
import com.examhelper.shua.data.model.ShuaQuestionJson
import com.examhelper.shua.data.model.toParsedQuestion
import com.examhelper.shua.data.parse.ParseReport
import com.examhelper.shua.data.parse.OptionNormalizer
import com.examhelper.shua.data.storage.AppStorage
import com.examhelper.shua.data.storage.OcrCache
import com.examhelper.shua.data.db.QuestionType
import com.examhelper.shua.data.model.QuestionOption
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

class ImportViewModel(application: Application) : AndroidViewModel(application) {

    enum class Stage { IDLE, CAMERA_CAPTURE, IMAGE_REVIEW, CHOOSING_PARSE, RUNNING, PREVIEW, SAVING }

    enum class ScanFilterMode(val nativeMode: Int, val label: String) {
        COLOR_WHITEBOARD(DocumentScanner.MODE_COLOR_WHITEBOARD, "彩色白底"),
        BW_SCAN(DocumentScanner.MODE_BW_SCAN, "黑白扫描"),
        ORIGINAL(DocumentScanner.MODE_ORIGINAL, "原图")
    }

    data class PendingImagePage(
        val id: String,
        val uri: Uri,
        val name: String,
        val rotationDeg: Int = 0,
        val quad: FloatArray? = null,
        val autoDetected: Boolean = false,
        val tilt: Float = 0f,
        val qualityWarning: String = "",
        val previewPath: String? = null,
        val processedThumbPath: String? = null
    )

    data class UiState(
        val stage: Stage = Stage.IDLE,
        val jobId: String? = null,
        val job: ImportJob? = null,
        val preview: List<ParsedLine> = emptyList(),
        val bankName: String = "",
        val targetBankId: Long? = null,
        val targetBankName: String = "",
        val insertAt: Int? = null,
        val insertChapter: String? = null,
        val pastedText: String = "",
        val pendingRawText: String? = null,
        val selectedPreviewIndices: Set<Int> = emptySet(),
        val sourceName: String = "",
        val pendingUri: Uri? = null,
        val pendingQueue: List<PendingQueueItem> = emptyList(),
        val largePdfPrompt: LargePdfPrompt? = null,
        val pendingImageBatchDir: String? = null,
        val pendingDraftJobId: String? = null,
        val imagePages: List<PendingImagePage> = emptyList(),
        val scanFilter: ScanFilterMode = ScanFilterMode.COLOR_WHITEBOARD,
        val autoDewarp: Boolean = true,
        val processingImages: Boolean = false,
        val editingQuadPageId: String? = null,
        val exportNotice: String? = null,
        val notice: String? = null,
        val error: String? = null,
        val providersReady: Boolean = false,
        /** 本次解析所用模型的 model 名（成本按它挑价目挡位：flash / v4-pro 差一个数量级） */
        val providerModel: String? = null,
        val parseReport: ParseReport? = null,
        val concurrency: Int = 4,
        /** 本次导入使用的 OCR 引擎 */
        val ocrEngine: String = com.examhelper.shua.data.settings.OcrEngine.RAPID_OCR,
        val pdfMode:Int=0,
        val checkFirst:Boolean=false,
        val overlapAi:Boolean=false,
        val rapidOcrConcurrency: Int = 1,
        val ocrTier: com.examhelper.shua.data.ocr.OcrTier = com.examhelper.shua.data.ocr.OcrTier.PRECISE,
        val ocrFingerprint: String? = null,
        val cachedOcrAt: Long? = null,
        val checkingOcrCache: Boolean = false,
        val ocrChoiceResolved: Boolean = false,
        val reuseCachedOcr: Boolean = false,
        val extractImages: Boolean = false,
        val dedupOnImport: Boolean = false,
        /** 当前批次队列总任务数（>1 时展示队列提示） */
        val queuedCount: Int = 0,
        /** 当前批次全部 job ID（保持原始队列顺序） */
        val batchJobIds: List<String> = emptyList(),
        /** 当前批次全部任务实时状态（供 RUNNING / PREVIEW 展示） */
        val batchJobs: List<ImportJob> = emptyList(),
        /** 分析过程日志（最新在下） */
        val log: List<String> = emptyList()
    ) {
        val isInsertMode: Boolean get() = targetBankId != null && insertAt != null
    }

    data class PendingQueueItem(
        val id: String = UUID.randomUUID().toString().take(8),
        val uri: Uri,
        val displayName: String,
        val pageStart: Int = 1,
        val pageEnd: Int? = null,
        val bankName: String = displayName.substringBeforeLast('.')
    )

    data class LargePdfPrompt(
        val uri: Uri,
        val displayName: String,
        val totalPages: Int,
        val slices: List<IntRange>,
        val replaceSingle: Boolean
    )

    private val strategy = application.getSharedPreferences("import_strategy", android.content.Context.MODE_PRIVATE)
    // Only overlap is a lasting preference. Manual review belongs to one import.
    private fun freshState() = UiState(overlapAi = strategy.getInt("mode", 0) == 2)
    private val _state = MutableStateFlow(freshState())
    val state: StateFlow<UiState> = _state

    private val container = (application as ShuaApp).container
    private val bankRepo = container.bankRepo
    private val providerDao = container.database.providerDao()
    private val jobDao = container.database.importJobDao()
    private val settings = container.settings
    private var ocrCacheCheckVersion = 0
    private var thumbRefreshJob: Job? = null
    private var observeJobHandle: Job? = null

    /** 活跃任务（题库页 banner 用） */
    val activeJobs = jobDao.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    init {
        viewModelScope.launch {
            val prefs = settings.settings.first()
            val providers = providerDao.observeAll().first()
            _state.value = _state.value.copy(
                concurrency = prefs.parseConcurrency,
                // 尊重设置页选的引擎，别把用户的选择覆盖成默认值
                ocrEngine = prefs.ocrEngine,
                rapidOcrConcurrency = prefs.rapidOcrConcurrency,
                ocrTier = prefs.ocrTier,
                providersReady = providers.any { it.enabled }
            )
            // 自动恢复进行中的任务（切走/重开后回来自动续上；不恢复批量新增临时任务）
            if (!_state.value.isInsertMode) {
                jobDao.observeAll().first()
                    .filter {
                        (it.stage == "INGEST" || it.stage == "PARSE") &&
                            !it.id.startsWith(ImportPipelineWorker.INSERT_JOB_PREFIX)
                    }
                    .maxByOrNull { it.createdAt }
                    ?.let { resumeJob(it.id) }
            }
        }
    }

    /** 恢复某个已有任务（从题库 banner 点入） */
    fun options(mode:Int, check:Boolean, overlap:Boolean = _state.value.overlapAi) {
        if (!check && mode != 2) strategy.edit().putInt("mode", if (overlap) 2 else 0).apply()
        _state.value = _state.value.copy(pdfMode=mode,checkFirst=check,overlapAi=overlap)
    }
    private fun persist(uri:Uri):Boolean = runCatching {
        getApplication<Application>().contentResolver.takePersistableUriPermission(uri,android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
        true
    }.getOrDefault(false)

    fun resumeJob(jobId: String) {
        viewModelScope.launch {
            val job = jobDao.getById(jobId) ?: return@launch
            val preview = readPreview(job)
            _state.value = _state.value.copy(
                stage = when (job.stage) {
                    "DONE","REVIEW" -> Stage.PREVIEW
                    "CANCELED" -> Stage.PREVIEW
                    "FAILED" -> Stage.PREVIEW
                    else -> Stage.RUNNING
                },
                jobId = jobId,
                job = job,
                preview = preview,
                bankName = job.bankName,
                targetBankId = job.targetBankId,
                targetBankName = job.targetBankId?.let { bankRepo.getBank(it)?.name }.orEmpty(),
                sourceName = job.sourceName,
                providerModel = resolveProviderModel(),
                parseReport = ParseReport.decode(job.parseReportJson),
                ocrFingerprint = null,
                cachedOcrAt = null,
                checkingOcrCache = false,
                ocrChoiceResolved = true,
                reuseCachedOcr = false
            )
            observeJob(jobId)
        }
    }

    /** 当前可用于解析的模型名（成本展示按它挑价目） */
    private suspend fun resolveProviderModel(): String? = runCatching {
        (providerDao.getPrimary() ?: providerDao.observeAll().first().firstOrNull { it.enabled })?.model
    }.getOrNull()

    /** 选好文件后：等待用户选择解析方式 */
    fun filePicked(uri: Uri, name: String) {
        _state.value = _state.value.copy(
            stage = Stage.CHOOSING_PARSE,
            pendingUri = uri,
            pendingQueue = emptyList(),
            largePdfPrompt = null,
            pendingImageBatchDir = null,
            pendingDraftJobId = null,
            exportNotice = null,
            sourceName = name,
            ocrFingerprint = null,
            cachedOcrAt = null,
            checkingOcrCache = true,
            ocrChoiceResolved = false,
            reuseCachedOcr = false,
            bankName = _state.value.bankName.ifBlank {
                _state.value.targetBankName.ifBlank { name.substringBeforeLast('.') }
            }
        )
        refreshOcrCache(uri, _state.value.ocrEngine)
        checkLargeScannedPdf(uri, name, replaceSingle = true)
    }

    /** 批量选择多个文件：按队列顺序串行导入 */
    fun filesPicked(items: List<Pair<Uri, String>>) {
        if (items.isEmpty()) return
        if (items.size == 1) {
            filePicked(items.first().first, items.first().second)
            return
        }
        val queue = items.map { (uri, name) ->
            PendingQueueItem(
                uri = uri,
                displayName = name,
                bankName = name.substringBeforeLast('.')
            )
        }
        _state.value = _state.value.copy(
            stage = Stage.CHOOSING_PARSE,
            pendingUri = null,
            pendingQueue = queue,
            largePdfPrompt = null,
            pendingImageBatchDir = null,
            pendingDraftJobId = null,
            exportNotice = null,
            sourceName = "批量导入（${queue.size} 个文件）",
            ocrFingerprint = null,
            cachedOcrAt = null,
            checkingOcrCache = false,
            ocrChoiceResolved = true,
            reuseCachedOcr = false
        )
        val firstPdf = queue.firstOrNull { it.displayName.lowercase().endsWith(".pdf") }
        if (firstPdf != null) {
            checkLargeScannedPdf(firstPdf.uri, firstPdf.displayName, replaceSingle = false)
        }
    }

    fun removeQueueItem(id: String) {
        val next = _state.value.pendingQueue.filterNot { it.id == id }
        if (next.isEmpty()) {
            _state.value = _state.value.copy(
                stage = Stage.IDLE,
                pendingQueue = emptyList(),
                sourceName = "",
                largePdfPrompt = null
            )
        } else {
            _state.value = _state.value.copy(
                pendingQueue = next,
                sourceName = "批量导入（${next.size} 个文件）"
            )
        }
    }

    private fun checkLargeScannedPdf(uri: Uri, displayName: String, replaceSingle: Boolean) {
        if (!displayName.lowercase().endsWith(".pdf")) return
        viewModelScope.launch {
            val info = com.examhelper.shua.data.ingest.DocumentIngestor
                .inspectPdfForLargeScan(getApplication(), uri) ?: return@launch
            if (!info.isLargeScan) return@launch
            val slices = com.examhelper.shua.data.ingest.DocumentIngestor.computePdfPageSlices(info.totalPages)
            if (slices.size <= 1) return@launch
            val s = _state.value
            val stillRelevant = if (replaceSingle) s.pendingUri == uri else s.pendingQueue.any { it.uri == uri }
            if (!stillRelevant) return@launch
            _state.value = s.copy(
                largePdfPrompt = LargePdfPrompt(
                    uri = uri,
                    displayName = displayName,
                    totalPages = info.totalPages,
                    slices = slices,
                    replaceSingle = replaceSingle
                )
            )
        }
    }

    /** 处理 >120 页纯扫描 PDF 三选一弹窗："whole" / "split" / "cancel" */
    fun resolveLargePdf(choice: String) {
        val prompt = _state.value.largePdfPrompt ?: return
        when (choice) {
            "whole" -> _state.value = _state.value.copy(largePdfPrompt = null)
            "split" -> {
                val baseName = _state.value.bankName.ifBlank { prompt.displayName.substringBeforeLast('.') }
                val sliceItems = prompt.slices.map { range ->
                    PendingQueueItem(
                        uri = prompt.uri,
                        displayName = "${prompt.displayName} · 第${range.first}-${range.last}页",
                        pageStart = range.first,
                        pageEnd = range.last,
                        bankName = baseName
                    )
                }
                val newQueue = if (prompt.replaceSingle) {
                    sliceItems
                } else {
                    _state.value.pendingQueue.flatMap { item ->
                        if (item.uri == prompt.uri) sliceItems else listOf(item)
                    }
                }
                _state.value = _state.value.copy(
                    largePdfPrompt = null,
                    pendingUri = null,
                    pendingQueue = newQueue,
                    sourceName = "已拆分（${newQueue.size} 块按序导入）",
                    checkingOcrCache = false,
                    ocrChoiceResolved = true,
                    reuseCachedOcr = false
                )
            }
            "cancel" -> {
                if (prompt.replaceSingle) {
                    _state.value = _state.value.copy(
                        largePdfPrompt = null,
                        pendingUri = null,
                        sourceName = "",
                        stage = Stage.IDLE,
                        checkingOcrCache = false
                    )
                } else {
                    val remaining = _state.value.pendingQueue.filterNot { it.uri == prompt.uri }
                    _state.value = _state.value.copy(
                        largePdfPrompt = null,
                        pendingQueue = remaining,
                        sourceName = if (remaining.isEmpty()) "" else "批量导入（${remaining.size} 个文件）",
                        stage = if (remaining.isEmpty()) Stage.IDLE else Stage.CHOOSING_PARSE
                    )
                }
            }
        }
    }

    fun openCameraCapture() {
        _state.value = _state.value.copy(stage = Stage.CAMERA_CAPTURE, error = null)
    }

    fun finishCameraCapture() {
        _state.value = _state.value.copy(
            stage = if (_state.value.imagePages.isNotEmpty()) Stage.IMAGE_REVIEW else Stage.IDLE
        )
    }

    /** 添加多张图片 / 拍照图片进入扫描预处理阶段 */
    fun addImages(uris: List<Uri>, names: List<String> = emptyList(), stayInCamera: Boolean = false) {
        if (uris.isEmpty()) return
        val newPages = uris.mapIndexed { idx, uri ->
            PendingImagePage(
                id = UUID.randomUUID().toString().take(12),
                uri = uri,
                name = names.getOrNull(idx)?.takeIf { it.isNotBlank() } ?: "图片 ${idx + 1}.jpg"
            )
        }
        _state.value = _state.value.copy(
            stage = if (stayInCamera) Stage.CAMERA_CAPTURE else Stage.IMAGE_REVIEW,
            pendingUri = null,
            pendingImageBatchDir = null,
            pendingDraftJobId = null,
            imagePages = _state.value.imagePages + newPages,
            error = null
        )
        viewModelScope.launch(Dispatchers.IO) {
            newPages.forEach { page ->
                val previewBmp = decodeUprightBitmap(page.uri, maxSide = 1280)
                if (previewBmp != null) {
                    val previewFile = AppStorage.newScanTempImage(getApplication())
                    runCatching {
                        previewFile.outputStream().use { previewBmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }
                    }
                    val quad = runCatching { DocumentScanner.detectQuad(previewBmp) }.getOrNull()
                    val pixels = IntArray(previewBmp.width * previewBmp.height)
                    previewBmp.getPixels(pixels, 0, previewBmp.width, 0, 0, previewBmp.width, previewBmp.height)
                    val quality = PhotoQuality.inspect(previewBmp.width, previewBmp.height, pixels)
                    previewBmp.recycle()
                    val currentState = _state.value
                    val resolvedQuad = quad ?: DocumentQuadGeometry.FULL_QUAD.copyOf()
                    val thumbPath = renderProcessedThumb(
                        previewPath = previewFile.absolutePath,
                        quad = resolvedQuad,
                        tilt = quality.degrees,
                        autoDewarp = currentState.autoDewarp,
                        rotationDeg = page.rotationDeg,
                        filter = currentState.scanFilter
                    )
                    withContext(Dispatchers.Main) {
                        _state.value = _state.value.copy(
                            imagePages = _state.value.imagePages.map {
                                if (it.id == page.id) {
                                    it.copy(
                                        quad = resolvedQuad,
                                        autoDetected = quad != null,
                                        tilt = quality.degrees,
                                        qualityWarning = quality.warning,
                                        previewPath = previewFile.absolutePath,
                                        processedThumbPath = thumbPath
                                    )
                                } else it
                            }
                        )
                    }
                }
            }
        }
    }

    fun moveImagePage(index: Int, delta: Int) {
        val list = _state.value.imagePages.toMutableList()
        val target = index + delta
        if (index !in list.indices || target !in list.indices) return
        val item = list.removeAt(index)
        list.add(target, item)
        _state.value = _state.value.copy(imagePages = list)
    }

    fun rotateImagePage(id: String) {
        _state.value = _state.value.copy(
            imagePages = _state.value.imagePages.map {
                if (it.id == id) {
                    it.copy(
                        rotationDeg = (it.rotationDeg + 90) % 360,
                        quad = it.quad?.let(DocumentQuadGeometry::rotate90Cw)
                    )
                } else it
            }
        )
        refreshPageThumb(id)
    }

    fun removeImagePage(id: String) {
        val next = _state.value.imagePages.filterNot { it.id == id }
        _state.value = _state.value.copy(
            imagePages = next,
            stage = if (next.isEmpty()) Stage.IDLE else Stage.IMAGE_REVIEW
        )
    }

    fun setScanFilter(mode: ScanFilterMode) {
        if (_state.value.scanFilter == mode) return
        _state.value = _state.value.copy(scanFilter = mode)
        refreshAllPageThumbs()
    }

    fun setAutoDewarp(enabled: Boolean) {
        if (_state.value.autoDewarp == enabled) return
        _state.value = _state.value.copy(autoDewarp = enabled)
        refreshAllPageThumbs()
    }

    fun openQuadEditor(id: String) {
        _state.value = _state.value.copy(editingQuadPageId = id)
    }

    fun closeQuadEditor() {
        _state.value = _state.value.copy(editingQuadPageId = null)
    }

    fun savePageQuad(id: String, quad: FloatArray, rotationDeg: Int) {
        val ordered = DocumentQuadGeometry.orderAndClamp(quad)
        _state.value = _state.value.copy(
            editingQuadPageId = null,
            autoDewarp = if (!DocumentQuadGeometry.isNearFullFrame(ordered)) true else _state.value.autoDewarp,
            imagePages = _state.value.imagePages.map {
                if (it.id == id) it.copy(quad = ordered, rotationDeg = rotationDeg) else it
            }
        )
        refreshPageThumb(id)
    }

    fun clearImageReview() {
        thumbRefreshJob?.cancel()
        val oldPages = _state.value.imagePages
        _state.value = _state.value.copy(
            stage = Stage.IDLE,
            imagePages = emptyList(),
            pendingImageBatchDir = null,
            pendingDraftJobId = null,
            editingQuadPageId = null,
            exportNotice = null,
            error = null
        )
        viewModelScope.launch(Dispatchers.IO) {
            oldPages.forEach { p ->
                p.previewPath?.let { runCatching { File(it).delete() } }
                p.processedThumbPath?.let { runCatching { File(it).delete() } }
            }
        }
    }

    private fun renderProcessedThumb(
        previewPath: String,
        quad: FloatArray?,
        tilt: Float,
        autoDewarp: Boolean,
        rotationDeg: Int,
        filter: ScanFilterMode
    ): String? = runCatching {
        val opts = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.ARGB_8888
            inPreferredColorSpace = android.graphics.ColorSpace.get(android.graphics.ColorSpace.Named.SRGB)
        }
        val src = BitmapFactory.decodeFile(previewPath, opts) ?: return null
        try {
            val activeQuad = if (autoDewarp) {
                quad?.takeIf { !DocumentQuadGeometry.isNearFullFrame(it) }
            } else null
            val (w, h) = DocumentQuadGeometry.targetSize(src.width, src.height, rotationDeg, activeQuad, maxSide = 480)
            val dst = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            try {
                if (!DocumentScanner.processPage(src, dst, activeQuad, filter.nativeMode, rotationDeg, if (autoDewarp) tilt else 0f)) {
                    return null
                }
                val file = AppStorage.newScanTempImage(getApplication())
                file.outputStream().use { dst.compress(Bitmap.CompressFormat.JPEG, 86, it) }
                file.absolutePath
            } finally {
                dst.recycle()
            }
        } finally {
            src.recycle()
        }
    }.getOrNull()

    private fun refreshPageThumb(pageId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val s = _state.value
            val page = s.imagePages.firstOrNull { it.id == pageId } ?: return@launch
            val previewPath = page.previewPath ?: return@launch
            val newThumb = renderProcessedThumb(
                previewPath = previewPath,
                quad = page.quad,
                tilt = page.tilt,
                autoDewarp = s.autoDewarp,
                rotationDeg = page.rotationDeg,
                filter = s.scanFilter
            ) ?: return@launch
            val oldThumb = page.processedThumbPath
            withContext(Dispatchers.Main) {
                _state.value = _state.value.copy(
                    imagePages = _state.value.imagePages.map {
                        if (it.id == pageId) it.copy(processedThumbPath = newThumb) else it
                    }
                )
            }
            if (oldThumb != null && oldThumb != newThumb) {
                runCatching { File(oldThumb).delete() }
            }
        }
    }

    private fun refreshAllPageThumbs() {
        thumbRefreshJob?.cancel()
        thumbRefreshJob = viewModelScope.launch(Dispatchers.IO) {
            val s = _state.value
            val updatedMap = mutableMapOf<String, String>()
            val oldThumbs = mutableListOf<String>()
            for (page in s.imagePages) {
                val previewPath = page.previewPath ?: continue
                val newThumb = renderProcessedThumb(
                    previewPath = previewPath,
                    quad = page.quad,
                    tilt = page.tilt,
                    autoDewarp = s.autoDewarp,
                    rotationDeg = page.rotationDeg,
                    filter = s.scanFilter
                )
                if (newThumb != null) {
                    updatedMap[page.id] = newThumb
                    page.processedThumbPath?.takeIf { it != newThumb }?.let(oldThumbs::add)
                }
            }
            if (updatedMap.isNotEmpty()) {
                withContext(Dispatchers.Main) {
                    _state.value = _state.value.copy(
                        imagePages = _state.value.imagePages.map { p ->
                            updatedMap[p.id]?.let { p.copy(processedThumbPath = it) } ?: p
                        }
                    )
                }
                oldThumbs.forEach { runCatching { File(it).delete() } }
            }
        }
    }

    /** 对预览图执行一次扫描处理（供四角微调弹窗切换「效果预览」） */
    suspend fun renderScanPreview(
        page: PendingImagePage,
        quad: FloatArray?,
        rotationDeg: Int,
        filter: ScanFilterMode
    ): Bitmap? = withContext(Dispatchers.IO) {
        val path = page.previewPath ?: return@withContext null
        val src = BitmapFactory.decodeFile(path) ?: return@withContext null
        try {
            val activeQuad = quad?.takeIf { !DocumentQuadGeometry.isNearFullFrame(it) }
            val (w, h) = DocumentQuadGeometry.targetSize(src.width, src.height, rotationDeg, activeQuad, maxSide = 960)
            val dst = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val ok = DocumentScanner.processPage(src, dst, activeQuad, filter.nativeMode, rotationDeg, if (_state.value.autoDewarp) page.tilt else 0f)
            if (ok) dst else { dst.recycle(); null }
        } finally {
            src.recycle()
        }
    }

    /** 批量执行扫描前置处理并写入临时目录（可选导出 PDF），随后进入选择解析方式 */
    fun confirmImagesAndNext(exportPdfUri: Uri? = null) {
        val s = _state.value
        if (s.processingImages || s.imagePages.isEmpty()) return
        _state.value = s.copy(processingImages = true, error = null)
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val draftId = s.pendingDraftJobId ?: UUID.randomUUID().toString().take(18)
                val dir = AppStorage.importImageBatchDir(getApplication(), draftId)
                dir.listFiles()?.forEach { it.delete() }
                val pdfDoc = if (exportPdfUri != null) PdfDocument() else null
                val paint = if (exportPdfUri != null) Paint(Paint.FILTER_BITMAP_FLAG) else null
                try {
                    s.imagePages.forEachIndexed { idx, page ->
                        val src = decodeUprightBitmap(page.uri, maxSide = 3000)
                            ?: throw IllegalArgumentException("无法读取第 ${idx + 1} 张图片")
                        try {
                            val corners = if (s.autoDewarp) {
                                page.quad?.takeIf { !DocumentQuadGeometry.isNearFullFrame(it) }
                            } else null
                            val (dstW, dstH) = DocumentQuadGeometry.targetSize(
                                src.width, src.height, page.rotationDeg, corners, maxSide = 2400
                            )
                            val dst = Bitmap.createBitmap(dstW, dstH, Bitmap.Config.ARGB_8888)
                            try {
                                check(DocumentScanner.processPage(
                                    srcBitmap = src,
                                    dstBitmap = dst,
                                    corners = corners,
                                    mode = s.scanFilter.nativeMode,
                                    rotationDeg = page.rotationDeg,
                                    tilt = if (s.autoDewarp) page.tilt else 0f
                                )) { "扫描处理失败，请检查原图" }
                                val outFile = File(dir, "%04d.jpg".format(idx + 1))
                                outFile.outputStream().use { dst.compress(Bitmap.CompressFormat.JPEG, 94, it) }
                                if (pdfDoc != null && paint != null) {
                                    val (pageW, pageH) = DocumentQuadGeometry.pdfPageSizePt(dst.width, dst.height)
                                    val pageInfo = PdfDocument.PageInfo.Builder(pageW, pageH, idx + 1).create()
                                    val pdfPage = pdfDoc.startPage(pageInfo)
                                    pdfPage.canvas.drawBitmap(dst, null, Rect(0, 0, pageW, pageH), paint)
                                    pdfDoc.finishPage(pdfPage)
                                }
                            } finally {
                                dst.recycle()
                            }
                        } finally {
                            src.recycle()
                        }
                    }
                    if (pdfDoc != null && exportPdfUri != null) {
                        val outStream = getApplication<Application>().contentResolver.openOutputStream(exportPdfUri)
                            ?: throw IllegalStateException("无法写入目标 PDF 文件")
                        outStream.use { pdfDoc.writeTo(it) }
                    }
                } finally {
                    pdfDoc?.close()
                }
                draftId to dir.absolutePath
            }.onSuccess { (draftId, dirPath) ->
                withContext(Dispatchers.Main) {
                    _state.value = _state.value.copy(
                        stage = Stage.CHOOSING_PARSE,
                        processingImages = false,
                        pendingDraftJobId = draftId,
                        pendingImageBatchDir = dirPath,
                        exportNotice = if (exportPdfUri != null) "已导出扫描 PDF（${s.imagePages.size} 页）" else null,
                        sourceName = "多图扫描 (${s.imagePages.size} 页).jpg",
                        bankName = _state.value.bankName.ifBlank {
                            _state.value.targetBankName.ifBlank { "拍照扫描题库" }
                        },
                        ocrFingerprint = null,
                        cachedOcrAt = null,
                        checkingOcrCache = false,
                        ocrChoiceResolved = true,
                        reuseCachedOcr = false
                    )
                }
            }.onFailure { e ->
                withContext(Dispatchers.Main) {
                    _state.value = _state.value.copy(
                        processingImages = false,
                        error = "图片预处理失败：${e.message}"
                    )
                }
            }
        }
    }

    private fun decodeUprightBitmap(uri: Uri, maxSide: Int): Bitmap? = runCatching {
        val resolver = getApplication<Application>().contentResolver
        val exifRot = resolver.openInputStream(uri)?.use { stream ->
            val exif = ExifInterface(stream)
            when (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90
                ExifInterface.ORIENTATION_ROTATE_180 -> 180
                ExifInterface.ORIENTATION_ROTATE_270 -> 270
                else -> 0
            }
        } ?: 0
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        val sample = DocumentQuadGeometry.computeInSampleSize(bounds.outWidth, bounds.outHeight, maxSide)
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
            inPreferredColorSpace = android.graphics.ColorSpace.get(android.graphics.ColorSpace.Named.SRGB)
        }
        val bmp = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) } ?: return null
        if (exifRot == 0) return bmp
        val m = Matrix().apply { postRotate(exifRot.toFloat()) }
        val rotated = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
        if (rotated !== bmp) bmp.recycle()
        rotated
    }.getOrNull()

    /** 从首页「继续添加题目」进入时，记住追加目标。 */
    fun prepareTarget(bankId: Long) {
        viewModelScope.launch {
            val bank = bankRepo.getBank(bankId) ?: return@launch
            _state.value = _state.value.copy(
                targetBankId = bankId,
                targetBankName = bank.name,
                bankName = bank.name
            )
        }
    }

    /** 从编辑页「在此批量新增」进入时，锁定目标题库、插入下标与目标章节。 */
    fun prepareInsertTarget(bankId: Long, insertAt: Int, insertChapter: String?) {
        val cleanChapter = insertChapter?.trim()?.takeIf { it.isNotEmpty() }
        _state.value = freshState().copy(
            targetBankId = bankId,
            insertAt = insertAt,
            insertChapter = cleanChapter,
            providersReady = _state.value.providersReady,
            concurrency = _state.value.concurrency,
            ocrEngine = _state.value.ocrEngine,
            ocrTier = _state.value.ocrTier,
            rapidOcrConcurrency = _state.value.rapidOcrConcurrency
        )
        viewModelScope.launch {
            val bank = bankRepo.getBank(bankId) ?: return@launch
            _state.value = _state.value.copy(
                targetBankName = bank.name,
                bankName = bank.name
            )
        }
    }

    fun updatePastedText(v: String) {
        _state.value = _state.value.copy(pastedText = v, error = null)
    }

    fun submitPastedText() {
        val raw = _state.value.pastedText
        if (raw.isBlank()) {
            _state.value = _state.value.copy(error = "请输入或粘贴题目文本 / JSON")
            return
        }
        val jsonAttempt = tryParsePastedJson(raw)
        if (jsonAttempt == null) {
            _state.value = _state.value.copy(
                stage = Stage.CHOOSING_PARSE,
                pendingRawText = raw,
                pendingUri = null,
                pendingImageBatchDir = null,
                pendingDraftJobId = null,
                exportNotice = null,
                sourceName = "粘贴文本.txt",
                ocrFingerprint = null,
                cachedOcrAt = null,
                checkingOcrCache = false,
                ocrChoiceResolved = true,
                reuseCachedOcr = false,
                extractImages = false,
                error = null
            )
            return
        }
        jsonAttempt.fold(
            onSuccess = { file ->
                val lines = stripChaptersForBatchInsert(file.questions.mapIndexed { idx, q -> q.toParsedLine(idx) })
                if (lines.isEmpty()) {
                    _state.value = _state.value.copy(error = "JSON 中未包含可导入的题目")
                } else {
                    _state.value = _state.value.copy(
                        stage = Stage.PREVIEW,
                        jobId = null,
                        job = null,
                        preview = lines,
                        selectedPreviewIndices = lines.indices.toSet(),
                        pastedText = "",
                        error = null
                    )
                }
            },
            onFailure = { e ->
                _state.value = _state.value.copy(error = "JSON 解析失败：${e.message ?: "格式错误"}")
            }
        )
    }

    fun togglePreviewSelection(index: Int) {
        val cur = _state.value.selectedPreviewIndices
        _state.value = _state.value.copy(
            selectedPreviewIndices = if (index in cur) cur - index else cur + index,
            error = null
        )
    }

    fun selectAllPreview() {
        _state.value = _state.value.copy(
            selectedPreviewIndices = _state.value.preview.indices.toSet(),
            error = null
        )
    }

    fun clearPreviewSelection() {
        _state.value = _state.value.copy(selectedPreviewIndices = emptySet())
    }

    fun updateBankName(v: String) {
        _state.value = _state.value.copy(bankName = v)
        _state.value.jobId?.let { jid ->
            viewModelScope.launch {
                jobDao.getById(jid)?.let { jobDao.upsert(it.copy(bankName = v)) }
            }
        }
    }

    fun cancelChoosing() {
        _state.value = freshState().copy(
            providersReady = _state.value.providersReady,
            concurrency = _state.value.concurrency,
            ocrEngine = _state.value.ocrEngine,
            ocrTier = _state.value.ocrTier,
            rapidOcrConcurrency = _state.value.rapidOcrConcurrency,
            targetBankId = _state.value.targetBankId,
            targetBankName = _state.value.targetBankName,
            insertAt = _state.value.insertAt,
            insertChapter = _state.value.insertChapter,
            pastedText = _state.value.pastedText,
            bankName = _state.value.targetBankName,
            exportNotice = null,
            ocrFingerprint = null,
            cachedOcrAt = null,
            checkingOcrCache = false,
            ocrChoiceResolved = true,
            reuseCachedOcr = false
        )
    }

    fun setExtractImages(enabled: Boolean) {
        _state.value = _state.value.copy(extractImages = enabled)
    }

    fun setDedupOnImport(enabled: Boolean) {
        _state.value = _state.value.copy(dedupOnImport = enabled)
    }

    /** 启动后台流水线（支持单文件、多文件批量队列、大 PDF 逻辑切片队列） */
    fun startPipeline(parseMode: String, ocrEngine: String = _state.value.ocrEngine) {
        val current = _state.value
        val queue = current.pendingQueue
        val uri = current.pendingUri
        val batchDir = current.pendingImageBatchDir
        val pendingRaw = current.pendingRawText
        if (queue.isEmpty() && uri == null && batchDir == null && pendingRaw == null) return
        if (queue.isEmpty() && current.pdfMode == 0 && (current.checkingOcrCache ||
                (current.cachedOcrAt != null && !current.ocrChoiceResolved))
        ) return
        val s = _state.value
        viewModelScope.launch {
            val provider = withContext(Dispatchers.IO) {
                providerDao.getPrimary() ?: providerDao.observeAll().first().firstOrNull { it.enabled }
            }
            val (effectiveParseMode, fallbackNotice) = ImportPipelineWorker.resolveEffectiveParseMode(
                requestedMode = parseMode,
                hasProvider = provider != null
            )
            val ocrConcurrency = if (ocrEngine == com.examhelper.shua.data.settings.OcrEngine.RAPID_OCR) {
                s.rapidOcrConcurrency
            } else 1

            // 多文件 / 大 PDF 切片队列分支：串行压入 IMPORT_QUEUE_NAME
            if (queue.isNotEmpty()) {
                val allSameUri = queue.map { it.uri }.distinct().size == 1 && queue.any { it.pageEnd != null }
                val sharedTargetBankId = s.targetBankId ?: if (allSameUri) {
                    withContext(Dispatchers.IO) {
                        val baseName = s.bankName.ifBlank { queue.first().bankName.ifBlank { "导入题库" } }
                        container.database.bankDao().insert(
                            com.examhelper.shua.data.db.QuestionBank(
                                name = baseName,
                                sourceFileName = queue.first().displayName.substringBefore(" · 第")
                            )
                        )
                    }
                } else null
                var firstJobId: String? = null
                val batchIds = mutableListOf<String>()
                queue.forEach { item ->
                    val jid = UUID.randomUUID().toString().take(18)
                    if (firstJobId == null) firstJobId = jid
                    batchIds += jid
                    val stagedPath = withContext(Dispatchers.IO) {
                        if (persist(item.uri)) return@withContext null
                        val ext = item.displayName.substringBefore(" · 第").substringAfterLast('.', "bin")
                        val target = AppStorage.importStagedSourceFile(getApplication(), jid, ext)
                        runCatching {
                            getApplication<Application>().contentResolver.openInputStream(item.uri)?.use { input ->
                                target.outputStream().use { input.copyTo(it) }
                            }
                            if (target.exists() && target.length() > 0) target.absolutePath else null
                        }.getOrNull()
                    }
                    val labelName = item.bankName.ifBlank { s.bankName.ifBlank { "导入题库" } }
                    jobDao.upsert(
                        ImportJob(
                            id = jid,
                            bankName = labelName,
                            sourceName = item.displayName,
                            targetBankId = sharedTargetBankId,
                            stage = "INGEST",
                            message = fallbackNotice ?: "排队等待处理…",
                            extractImages = s.extractImages
                        )
                    )
                    if(item.displayName.contains(".pdf",true) || item.displayName.substringAfterLast('.').lowercase() in listOf("jpg","jpeg","webp","png"))
                        com.examhelper.shua.data.importjob.ReviewStore(getApplication(),jid).initializeOptions(s.pdfMode + when {
                            s.checkFirst -> 10
                            s.overlapAi && s.pdfMode != 2 && effectiveParseMode == "ai" -> 20
                            else -> 0
                        }, s.ocrTier)
                    ImportPipelineWorker.enqueue(
                        context = getApplication(),
                        jobId = jid,
                        uri = item.uri,
                        bankName = labelName,
                        sourceName = item.displayName,
                        parseMode = effectiveParseMode,
                        providerId = provider?.id,
                        concurrency = s.concurrency,
                        ocrEngine = ocrEngine,
                        ocrConcurrency = ocrConcurrency,
                        ocrFingerprint = if(item.displayName.contains(".pdf",true)) withContext(Dispatchers.IO){OcrCache.fingerprint(getApplication(),item.uri)} else null,
                        imageBatchDir = null,
                        extractImages = s.extractImages,
                        dedupOnImport = s.dedupOnImport,
                        pageStart = item.pageStart,
                        pageEnd = item.pageEnd,
                        stagedSourcePath = stagedPath
                    )
                }
                val startJid = firstJobId ?: return@launch
                _state.value = _state.value.copy(
                    stage = Stage.RUNNING,
                    jobId = startJid,
                    queuedCount = batchIds.size,
                    batchJobIds = batchIds,
                    batchJobs = emptyList(),
                    targetBankId = sharedTargetBankId ?: s.targetBankId,
                    pendingQueue = emptyList(),
                    pendingUri = null,
                    largePdfPrompt = null,
                    pendingImageBatchDir = null,
                    pendingDraftJobId = null,
                    pendingRawText = null,
                    pastedText = "",
                    imagePages = emptyList(),
                    notice = fallbackNotice ?: "已将 ${batchIds.size} 个任务加入串行导入队列",
                    providerModel = provider?.model ?: _state.value.providerModel
                )
                observeBatch(batchIds)
                return@launch
            }

            // 单文件 / 图片批 / 粘贴文本流程
            val baseId = UUID.randomUUID().toString().take(18)
            val jobId = s.pendingDraftJobId ?: if (current.isInsertMode) {
                "${ImportPipelineWorker.INSERT_JOB_PREFIX}${baseId.take(14)}"
            } else baseId
            if (pendingRaw != null) {
                withContext(Dispatchers.IO) {
                    AppStorage.importRawFile(getApplication(), jobId).writeText(pendingRaw)
                }
            }
            val stagedPath = if (uri != null && s.sourceName.substringAfterLast('.').lowercase() in listOf("pdf","jpeg","png","webp","jpg")) {
                withContext(Dispatchers.IO) {
                    if (persist(uri)) return@withContext null
                    val target = AppStorage.importStagedSourceFile(getApplication(), jobId, s.sourceName.substringAfterLast('.',"bin"))
                    runCatching {
                        getApplication<Application>().contentResolver.openInputStream(uri)?.use { input ->
                            target.outputStream().use { input.copyTo(it) }
                        }
                        if (target.exists() && target.length() > 0) target.absolutePath else null
                    }.getOrNull()
                }
            } else null
            jobDao.upsert(
                ImportJob(
                    id = jobId, bankName = s.bankName.ifBlank { "导入题库" },
                    sourceName = s.sourceName, targetBankId = s.targetBankId,
                    stage = "INGEST",
                    message = fallbackNotice,
                    extractImages = s.extractImages
                )
            )
            if(batchDir!=null || uri!=null && (s.sourceName.contains(".pdf",true) || s.sourceName.substringAfterLast('.').lowercase() in listOf("jpg","jpeg","webp","png")))
                com.examhelper.shua.data.importjob.ReviewStore(getApplication(),jobId).initializeOptions(s.pdfMode + when {
                    s.checkFirst -> 10
                    s.overlapAi && s.pdfMode != 2 && effectiveParseMode == "ai" -> 20
                    else -> 0
                }, s.ocrTier)
            ImportPipelineWorker.enqueue(
                context = getApplication(),
                jobId = jobId, uri = uri,
                bankName = s.bankName.ifBlank { "导入题库" },
                sourceName = s.sourceName,
                parseMode = effectiveParseMode,
                providerId = provider?.id,
                concurrency = s.concurrency,
                ocrEngine = ocrEngine,
                ocrConcurrency = ocrConcurrency,
                ocrFingerprint = s.ocrFingerprint,
                reuseCachedOcr = s.reuseCachedOcr && s.cachedOcrAt != null,
                imageBatchDir = batchDir,
                extractImages = s.extractImages,
                dedupOnImport = s.dedupOnImport,
                stagedSourcePath = stagedPath
            )
            _state.value = _state.value.copy(
                stage = Stage.RUNNING,
                jobId = jobId,
                queuedCount = 1,
                pendingUri = null,
                pendingQueue = emptyList(),
                largePdfPrompt = null,
                pendingImageBatchDir = null,
                pendingDraftJobId = null,
                pendingRawText = null,
                pastedText = "",
                imagePages = emptyList(),
                notice = fallbackNotice ?: _state.value.notice,
                providerModel = provider?.model ?: _state.value.providerModel
            )
            observeJob(jobId)
        }
    }

    fun setOcrTier(tier: com.examhelper.shua.data.ocr.OcrTier) {
        if (tier == _state.value.ocrTier) return
        _state.value = _state.value.copy(ocrTier = tier)
        setOcrEngine(_state.value.ocrEngine)
    }

    fun setOcrEngine(v: String) {
        _state.value = _state.value.copy(
            ocrEngine = v,
            cachedOcrAt = null,
            checkingOcrCache = _state.value.pendingUri != null,
            ocrChoiceResolved = false,
            reuseCachedOcr = false
        )
        _state.value.pendingUri?.let { refreshOcrCache(it, v) }
    }

    fun resolveOcrCache(reuse: Boolean) {
        _state.value = _state.value.copy(
            ocrChoiceResolved = true,
            reuseCachedOcr = reuse && _state.value.cachedOcrAt != null
        )
    }

    private fun refreshOcrCache(uri: Uri, engine: String) {
        val version = ++ocrCacheCheckVersion
        val cacheKey = _state.value.ocrTier.cacheKey(engine)
        viewModelScope.launch {
            val fingerprint = _state.value.ocrFingerprint ?: withContext(Dispatchers.IO) { OcrCache.fingerprint(getApplication(), uri) }
            val cachedAt = withContext(Dispatchers.IO) {
                OcrCache.find(getApplication(), fingerprint, cacheKey)?.createdAt
            }
            if (version != ocrCacheCheckVersion || _state.value.pendingUri != uri) return@launch
            val hit = fingerprint != null && cachedAt != null
            _state.value = _state.value.copy(
                ocrFingerprint = fingerprint,
                cachedOcrAt = cachedAt,
                checkingOcrCache = false,
                ocrChoiceResolved = !hit,
                reuseCachedOcr = false
            )
        }
    }

    private fun observeBatch(jobIds: List<String>) {
        if (jobIds.size <= 1) {
            jobIds.firstOrNull()?.let(::observeJob)
            return
        }
        observeJobHandle?.cancel()
        observeJobHandle = viewModelScope.launch {
            val idSet = jobIds.toSet()
            var lastMessage: String? = null
            var loadedFinalPreview = false
            jobDao.observeAll().collect { all ->
                val byId = all.filter { it.id in idSet }.associateBy { it.id }
                val ordered = jobIds.mapNotNull(byId::get)
                if (ordered.isEmpty()) return@collect

                val anyActive = ordered.any { it.stage == "INGEST" || it.stage == "PARSE" }
                val currentActive = ordered.firstOrNull { it.stage == "INGEST" || it.stage == "PARSE" }
                    ?: ordered.last()
                val newLog = if (currentActive.message != null && currentActive.message != lastMessage) {
                    lastMessage = currentActive.message
                    val ts = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.getDefault())
                        .format(java.util.Date(currentActive.updatedAt))
                    _state.value.log + "$ts  [${currentActive.sourceName}] ${currentActive.message}"
                } else _state.value.log

                if (anyActive) {
                    loadedFinalPreview = false
                    _state.value = _state.value.copy(
                        jobId = currentActive.id,
                        job = currentActive,
                        batchJobs = ordered,
                        log = newLog,
                        stage = Stage.RUNNING
                    )
                } else {
                    val doneJobs = ordered.filter { it.stage == "DONE" }
                    val mergedPreview = if (!loadedFinalPreview) {
                        loadedFinalPreview = true
                        doneJobs.flatMap { readPreview(it) }
                    } else {
                        _state.value.preview
                    }
                    val allCanceled = ordered.all { it.stage == "CANCELED" }
                    _state.value = _state.value.copy(
                        job = ordered.firstOrNull { it.stage=="REVIEW" } ?: doneJobs.lastOrNull() ?: ordered.last(),
                        batchJobs = ordered,
                        preview = mergedPreview,
                        log = newLog,
                        stage = if (allCanceled && mergedPreview.isEmpty()) Stage.IDLE else Stage.PREVIEW
                    )
                }
            }
        }
    }

    private fun observeJob(jobId: String) {
        observeJobHandle?.cancel()
        observeJobHandle = viewModelScope.launch {
            var lastMessage: String? = null
            jobDao.observe(jobId).collect { job ->
                if (job == null) return@collect
                val prevSize = _state.value.preview.size
                val isTerminal = job.stage == "DONE" || job.stage == "FAILED" || job.stage == "CANCELED"
                // 运行期跳过全量 JSONL 解码（大 PDF 数千题时会严重拖慢主线程），仅终态读取
                val needRefresh = isTerminal && (job.parsedCount != prevSize || job.stage == "DONE")
                val rawPreview = if (needRefresh) readPreview(job) else _state.value.preview
                val preview = if (_state.value.isInsertMode && needRefresh) {
                    stripChaptersForBatchInsert(rawPreview)
                } else rawPreview
                val updatedSelection = if (_state.value.isInsertMode && preview.size > prevSize) {
                    _state.value.selectedPreviewIndices + (prevSize until preview.size)
                } else _state.value.selectedPreviewIndices
                val newLog = if (job.message != null && job.message != lastMessage) {
                    lastMessage = job.message
                    val ts = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.getDefault())
                        .format(java.util.Date(job.updatedAt))
                    _state.value.log + "$ts  ${job.message}"
                } else _state.value.log
                _state.value = _state.value.copy(
                    job = job,
                    preview = preview,
                    selectedPreviewIndices = updatedSelection,
                    parseReport = ParseReport.decode(job.parseReportJson),
                    log = newLog,
                    stage = when {
                        job.stage == "DONE" || job.stage=="REVIEW" -> Stage.PREVIEW
                        job.stage == "INGEST" || job.stage == "PARSE" -> Stage.RUNNING
                        job.stage == "FAILED" -> Stage.PREVIEW
                        job.stage == "CANCELED" -> Stage.PREVIEW
                        else -> _state.value.stage
                    }
                )
            }
        }
    }

    private suspend fun readPreview(job: ImportJob): List<ParsedLine> = withContext(Dispatchers.IO) {
        job.parsedPath?.let { JsonCodec.readParsedLines(File(it)) }?.sortedBy { it.chunkIndex * 100000 + it.indexInChunk }
            ?: emptyList()
    }

    /** 运行中刷新预览（增量） */
    fun refreshPreview() {
        val jid = _state.value.jobId ?: return
        viewModelScope.launch {
            val job = jobDao.getById(jid) ?: return@launch
            _state.value = _state.value.copy(preview = readPreview(job))
        }
    }

    /**
     * 取消当前任务，然后回到导入首页。
     *
     * 早先版本只写 `stage = "CANCELED"` 就结束了：`observeJob()` 的 when 里
     * CANCELED 落进 `else -> _state.value.stage`，界面于是永远停在「解析中」，
     * 用户的感觉就是「点了取消没反应」。这里主动把 stage 拨回 IDLE，
     * 并通过 [onCanceled] 让导航退回上一页。
     */
    fun cancelJob(onCanceled: (() -> Unit)? = null) {
        val batchIds = _state.value.batchJobIds
        val jid = _state.value.jobId
        val targetIds = if (batchIds.size > 1) batchIds else listOfNotNull(jid)
        if (targetIds.isEmpty()) return
        targetIds.forEach { ImportPipelineWorker.cancel(getApplication(), it) }
        viewModelScope.launch {
            targetIds.forEach { id ->
                jobDao.getById(id)?.let {
                    if (it.stage == "INGEST" || it.stage == "PARSE") {
                        jobDao.upsert(it.copy(stage = "CANCELED", message = "已取消（进度已保存，可继续）"))
                    }
                }
            }
            _state.value = freshState().copy(
                providersReady = _state.value.providersReady,
                concurrency = _state.value.concurrency,
                ocrEngine = _state.value.ocrEngine,
                ocrTier = _state.value.ocrTier,
                rapidOcrConcurrency = _state.value.rapidOcrConcurrency
            )
            onCanceled?.invoke()
        }
    }

    /** 取消后继续 / 失败段重跑（从 meta_*.json 恢复原始参数与页段） */
    fun restart(job:ImportJob, confirmed: Boolean = false, selected: Set<Int>? = null) {
        val jid=job.id
        val s = _state.value
        viewModelScope.launch {
            if(jobDao.getById(job.id)?.stage in listOf("INGEST","PARSE")) return@launch
            val meta = ImportPipelineWorker.loadMeta(getApplication(), jid) ?: run {
                _state.value = _state.value.copy(error = "任务配置已失效，请重新选择文件导入")
                return@launch
            }
            if (confirmed) withContext(Dispatchers.IO) {
                val dir = AppStorage.reviewDir(getApplication(),jid)
                val selection = File(dir,"retry-selection")
                if (selected == null) selection.delete()
                else run {
                    selection.replaceTextAtomically(selected.joinToString(","))
                }
                com.examhelper.shua.data.importjob.EarlyChunks.retryFailed(dir, selected)
            }
            jobDao.upsert(job.copy(stage="PARSE",message="等待解析",errorMessage=null))
            ImportPipelineWorker.enqueue(
                context = getApplication(),
                jobId = jid,
                uri = meta?.sourceUri?.let { Uri.parse(it) },
                bankName = job?.bankName ?: s.bankName,
                sourceName = job?.sourceName ?: "",
                parseMode = meta?.parseMode ?: "ai",
                providerId = meta?.providerId,
                concurrency = meta?.concurrency ?: s.concurrency,
                ocrEngine = meta?.ocrEngine ?: s.ocrEngine,
                ocrConcurrency = meta?.ocrConcurrency ?: 1,
                ocrFingerprint = meta?.ocrFingerprint,
                reuseCachedOcr = meta?.reuseCachedOcr ?: false,
                imageBatchDir = meta?.imageBatchDir,
                extractImages = meta?.extractImages ?: s.extractImages,
                dedupOnImport = meta?.dedupOnImport ?: s.dedupOnImport,
                pageStart = meta?.pageStart ?: 1,
                pageEnd = meta?.pageEnd,
                stagedSourcePath = meta?.stagedSourcePath
            )
        }
    }

    fun save(onDone: () -> Unit) {
        val s = _state.value
        val job = s.job
        if (s.stage == Stage.SAVING || s.job?.stage=="REVIEW" || s.batchJobs.any { it.stage=="REVIEW" }) return

        // 批量队列模式：所有已完成文件统一按队列顺序落库
        if (s.batchJobIds.size > 1 && s.batchJobs.isNotEmpty()) {
            val doneJobs = s.batchJobs.filter { it.stage == "DONE" }
            if (doneJobs.isEmpty()) {
                _state.value = s.copy(error = "没有可导入的已完成文件")
                return
            }
            viewModelScope.launch {
                _state.value = s.copy(stage = Stage.SAVING, error = null)
                runCatching {
                    for (bJob in doneJobs) {
                        val lines = readPreview(bJob)
                        if (lines.isEmpty()) continue
                        val parsed = lines.map { line ->
                            val pq = line.toParsedQuestion()
                            val (opts, ans) = OptionNormalizer.normalize(pq.options, pq.answer)
                            val (sopts, _) = OptionNormalizer.normalize(pq.sharedOptions, null)
                            pq.options.clear()
                            pq.options.addAll(opts)
                            pq.answer = ans
                            pq.sharedOptions.clear()
                            pq.sharedOptions.addAll(sopts)
                            pq
                        }
                        val allImages = parsed.flatMap { it.images }.distinct()
                        if (allImages.isNotEmpty()) {
                            com.examhelper.shua.data.storage.QuestionImageStore.promoteStagedImages(
                                getApplication(),
                                AppStorage.importQuestionImagesDir(getApplication(), bJob.id),
                                allImages
                            )
                        }
                        val targetId = bJob.targetBankId ?: s.targetBankId
                        val metaDedup = ImportPipelineWorker.loadMeta(getApplication(), bJob.id)?.dedupOnImport == true
                        if (targetId != null) {
                            val toAppend = if (metaDedup) {
                                val existing = container.database.questionDao().getByBank(targetId)
                                com.examhelper.shua.data.parse.QuestionDeduplicator
                                    .deduplicateQuestions(parsed, existing).first
                            } else parsed
                            if (toAppend.isNotEmpty()) bankRepo.appendQuestions(targetId, toAppend)
                        } else {
                            bankRepo.createBank(
                                bJob.bankName.ifBlank { "导入题库" },
                                bJob.sourceName.ifBlank { null },
                                parsed
                            )
                        }
                    }
                }.onSuccess {
                    s.batchJobs.forEach { bJob ->
                        cleanupJobFiles(bJob)
                        jobDao.delete(bJob.id)
                    }
                    onDone()
                }.onFailure {
                    _state.value = _state.value.copy(stage = Stage.PREVIEW, error = "批量导入失败：${it.message}")
                }
            }
            return
        }

        if (!s.isInsertMode && job == null) return
        val targetPreview = if (s.isInsertMode) {
            s.preview.filterIndexed { idx, _ -> idx in s.selectedPreviewIndices }
        } else s.preview
        if (s.isInsertMode && targetPreview.isEmpty()) {
            _state.value = s.copy(error = "请至少选择一道题目")
            return
        }
        viewModelScope.launch {
            _state.value = s.copy(stage = Stage.SAVING, error = null)
            runCatching {
                val parsed = targetPreview.map { line ->
                    val pq = line.toParsedQuestion()
                    // 落库前再过一次选项规范化
                    val (opts, ans) = OptionNormalizer.normalize(pq.options, pq.answer)
                    val (sopts, _) = OptionNormalizer.normalize(pq.sharedOptions, null)
                    pq.options.clear()
                    pq.options.addAll(opts)
                    pq.answer = ans
                    pq.sharedOptions.clear()
                    pq.sharedOptions.addAll(sopts)
                    pq
                }
                val allImages = parsed.flatMap { it.images }.distinct()
                val stagingId = s.jobId ?: job?.id
                if (allImages.isNotEmpty() && stagingId != null) {
                    com.examhelper.shua.data.storage.QuestionImageStore.promoteStagedImages(
                        getApplication(),
                        com.examhelper.shua.data.storage.AppStorage.importQuestionImagesDir(getApplication(), stagingId),
                        allImages
                    )
                }
                val targetId = s.targetBankId ?: job?.targetBankId
                if (s.isInsertMode && targetId != null && s.insertAt != null) {
                    bankRepo.insertQuestionsAt(targetId, s.insertAt, s.insertChapter, parsed)
                } else if (targetId != null) {
                    bankRepo.appendQuestions(targetId, parsed)
                } else {
                    bankRepo.createBank(s.bankName.ifBlank { job?.bankName ?: "导入题库" }, job?.sourceName?.ifBlank { null }, parsed)
                }
            }.onSuccess {
                if (job != null) {
                    cleanupJobFiles(job)
                    jobDao.delete(job.id)
                } else {
                    s.jobId?.let { AppStorage.deleteImportArtifacts(getApplication(), it) }
                }
                onDone()
            }.onFailure {
                _state.value = _state.value.copy(stage = Stage.PREVIEW, error = "导入失败：${it.message}")
            }
        }
    }

    /** 舍弃本次导入结果并清理任务与临时文件 */
    fun discardJob(onDone: () -> Unit) {
        val s = _state.value
        val jid = s.jobId ?: s.job?.id
        if (jid == null) {
            _state.value = freshState().copy(
                providersReady = s.providersReady,
                concurrency = s.concurrency,
                ocrEngine = s.ocrEngine,
                ocrTier = s.ocrTier,
                rapidOcrConcurrency = s.rapidOcrConcurrency,
                targetBankId = s.targetBankId,
                targetBankName = s.targetBankName,
                insertAt = s.insertAt,
                insertChapter = s.insertChapter
            )
            onDone()
            return
        }
        ImportPipelineWorker.cancel(getApplication(), jid)
        viewModelScope.launch {
            for(other in s.batchJobs.filter { it.id!=jid }) {
                ImportPipelineWorker.cancel(getApplication(),other.id)
                cleanupJobFiles(other)
                jobDao.delete(other.id)
            }
            val job = jobDao.getById(jid)
            if (job != null) cleanupJobFiles(job)
            com.examhelper.shua.data.storage.AppStorage.deleteImportArtifacts(getApplication(), jid)
            jobDao.delete(jid)
            _state.value = freshState().copy(
                providersReady = s.providersReady,
                concurrency = s.concurrency,
                ocrEngine = s.ocrEngine,
                ocrTier = s.ocrTier,
                rapidOcrConcurrency = s.rapidOcrConcurrency,
                targetBankId = s.targetBankId,
                targetBankName = s.targetBankName,
                insertAt = s.insertAt,
                insertChapter = s.insertChapter
            )
            onDone()
        }
    }

    private fun cleanupJobFiles(job: ImportJob) {
        job.rawTextPath?.let { File(it).delete() }
        job.parsedPath?.let { File(it).delete() }
        com.examhelper.shua.data.storage.AppStorage.deleteImportArtifacts(getApplication(), job.id)
    }

    /** 标准题库 JSON 或带配图 .qbk 题库包直接导入（批量新增模式下进入勾选预览，不直接落库） */
    fun importBankFile(uri: Uri) {
        val insertMode = _state.value.isInsertMode
        val stagingJobId = if (insertMode) {
            "${ImportPipelineWorker.INSERT_JOB_PREFIX}${UUID.randomUUID().toString().take(12)}"
        } else null
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val app = getApplication<Application>()
                val bytes = app.contentResolver.openInputStream(uri)
                    ?.use { it.readBytes() } ?: error("无法读取文件")
                val fallbackName = queryDisplayName(uri)?.substringBeforeLast('.').orEmpty()
                if (com.examhelper.shua.data.export.QbkArchive.isQbkZip(bytes)) {
                    val parsed = com.examhelper.shua.data.export.QbkArchive.read(bytes, fallbackName)
                    val destDir = if (stagingJobId != null) {
                        AppStorage.importQuestionImagesDir(app, stagingJobId)
                    } else {
                        AppStorage.questionImagesDir(app)
                    }
                    val remap = hashMapOf<String, String>()
                    parsed.images.forEach { (oldName, imgBytes) ->
                        val ext = oldName.substringAfterLast('.', "jpg")
                        val saved = com.examhelper.shua.data.storage.QuestionImageStore
                            .saveBytes(imgBytes, ext, destDir)
                        if (saved != null) remap[oldName] = saved
                    }
                    parsed.bank.copy(
                        questions = parsed.bank.questions.map { q ->
                            q.copy(images = q.images.mapNotNull { remap[it] })
                        }
                    )
                } else {
                    // 统一走 TextDecoder：带 BOM 的 JSON 会让 decodeFromString 直接抛
                    // 「Expected start of the object '{'」，而 GBK 存的中文题库会变乱码。
                    val text = com.examhelper.shua.data.ingest.TextDecoder.decode(bytes)
                    try {
                        com.examhelper.shua.data.model.JsonCodec.json
                            .decodeFromString<com.examhelper.shua.data.model.ShuaBankFile>(text)
                    } catch (e: Exception) {
                        // 不是本 App 导出的严格格式 → 走宽容解析，兼容 AI 直接生成的 JSON
                        com.examhelper.shua.data.model.BankJsonImport.parse(
                            text,
                            fallbackName = fallbackName
                        )
                    }
                }
            }.fold(
                onSuccess = { file ->
                    if (insertMode) {
                        val lines = stripChaptersForBatchInsert(
                            file.questions.mapIndexed { idx, q -> q.toParsedLine(idx) }
                        )
                        if (lines.isEmpty()) {
                            _state.value = _state.value.copy(error = "文件中没有可导入的题目")
                        } else {
                            _state.value = _state.value.copy(
                                stage = Stage.PREVIEW,
                                jobId = stagingJobId,
                                job = null,
                                preview = lines,
                                selectedPreviewIndices = lines.indices.toSet(),
                                error = null
                            )
                        }
                    } else {
                        val targetId = _state.value.targetBankId
                        if (targetId != null) {
                            bankRepo.appendBankFile(targetId, file)
                            _state.value = _state.value.copy(error = "已追加 ${file.questions.size} 题")
                        } else {
                            bankRepo.importBankFile(file)
                            _state.value = _state.value.copy(error = "已导入《${file.name}》${file.questions.size} 题")
                        }
                    }
                },
                onFailure = {
                    _state.value = _state.value.copy(error = "题库文件解析失败：${it.message}")
                }
            )
        }
    }

    fun clearError() {
        _state.value = _state.value.copy(error = null)
    }

    fun clearNotice() {
        _state.value = _state.value.copy(notice = null)
    }

    private fun queryDisplayName(uri: Uri): String? = runCatching {
        getApplication<Application>().contentResolver.query(uri, null, null, null, null)
            ?.use { c ->
                val idx = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && c.moveToFirst()) c.getString(idx) else null
            }
    }.getOrNull()
}

internal fun stripChaptersForBatchInsert(lines: List<ParsedLine>): List<ParsedLine> =
    lines.map { it.copy(chapter = null) }

internal fun tryParsePastedJson(raw: String): Result<ShuaBankFile>? {
    var trimmed = raw.trim()
    if (trimmed.startsWith("```")) {
        val lines = trimmed.lines()
        if (lines.size >= 2) {
            val end = if (lines.last().trim() == "```") lines.lastIndex else lines.size
            trimmed = lines.subList(1, end).joinToString("\n").trim()
        }
    }
    if (!trimmed.startsWith("{") && !trimmed.startsWith("[")) return null
    return runCatching {
        try {
            JsonCodec.json.decodeFromString<ShuaBankFile>(trimmed)
        } catch (_: Exception) {
            BankJsonImport.parse(trimmed, fallbackName = "批量新增")
        }
    }
}

private fun ShuaQuestionJson.toParsedLine(index: Int): ParsedLine = ParsedLine(
    chunkIndex = 0,
    indexInChunk = index,
    chapter = null,
    type = type,
    subtype = subtype,
    stem = stem,
    sharedStem = sharedStem,
    sharedOptions = sharedOptions,
    options = options,
    answer = answer,
    analysis = analysis,
    page = sourcePage,
    images = images
)
