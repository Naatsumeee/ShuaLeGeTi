package com.examhelper.shua.data.ingest

import android.content.Context
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import com.examhelper.shua.data.ocr.MlKitOcrEngine
import com.examhelper.shua.data.parse.MarkdownToText
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.max

/** 提取进度回调 */
data class IngestProgress(
    val stage: String,     // "extract" / "ocr"
    val current: Int,
    val total: Int,
    val message: String
)

internal class OrderedPageAccumulator(firstPage: Int, prefix: String) {
    private val pending = HashMap<Int, String>()
    private var nextPage = firstPage
    private val text = StringBuilder(prefix)

    /** 返回本次连续推进到的最后一页；没有填上缺口时返回 null。 */
    fun put(page: Int, pageText: String): Int? = putDelta(page, pageText)?.first

    /** 返回 (连续推进到的最后一页, 本次新增的连续文本增量)，供 O(N) 追加落盘。 */
    fun putDelta(page: Int, pageText: String): Pair<Int, String>? {
        pending[page] = pageText
        var flushed: Int? = null
        val startLen = text.length
        while (pending.containsKey(nextPage)) {
            val current = pending.remove(nextPage).orEmpty()
            if (text.isNotEmpty() && text.last() != '\n') text.appendLine()
            text.appendLine("[[PG:$nextPage]]")
            text.appendLine(current)
            flushed = nextPage
            nextPage++
        }
        return flushed?.let { it to text.substring(startLen) }
    }

    fun snapshot(): String = text.toString()
}

data class PdfScanInfo(
    val totalPages: Int,
    val isLargeScan: Boolean
)

private data class RecognizedPdfPage(val page: Int, val text: String)

internal data class PdfTextLayer(
    val totalPages: Int,
    val textByPage: Map<Int, String>
)

/**
 * 统一文档入口：根据 Uri 与扩展名分流到 docx / PDF / Markdown / 纯文本 / 图片五条路径，
 * 全部产出纯文本。
 */
class DocumentIngestor(
    private val context: Context,
    private val ocrEngine: com.examhelper.shua.data.ocr.OcrProvider = com.examhelper.shua.data.ocr.MlKitOcrEngine()
) {

    /** Whether this ingest actually invoked OCR (as opposed to a text layer). */
    var usedOcr: Boolean = false
        private set

    /**
     * 每完成一页 OCR 就回调一次（页码从 1 起 + 当前累计文本）。
     * 优先使用 [onPageDelta] 以 O(N) 追加写盘。
     */
    var onPageDone: ((page: Int, partial: String) -> Unit)? = null

    /** 每完成一页连续 OCR 回调增量文本（页码 + 本次新增片段），避免 O(N²) 全量重写。 */
    var onPageDelta: ((page: Int, delta: String) -> Unit)? = null

    /** 续跑起点：此页码**之前**的页已经落盘，从 `page` 开始（1 起）。 */
    var resumeFrom: Int = 1

    /** 续跑时已经落盘的那部分文本 */
    var resumePrefix: String = ""

    /** 逻辑页码范围（1 起，含首尾）；`pageEnd = null` 表示到最后一页。 */
    var pageStart: Int = 1
    var pageEnd: Int? = null

    /** 是否提取题目配图（PDF 高清渲染 + 版面裁切 / Word 媒体提取）；默认关闭 */
    var extractImages: Boolean = false

    /** 提取出来的配图暂存目录（由调用方指定，通常为 AppStorage.importQuestionImagesDir） */
    val audit = com.examhelper.shua.data.ocr.PageAudit()
    private val uncertain = mutableSetOf<Int>()
    var imageOutputDir: java.io.File? = null

    suspend fun ingest(
        uri: Uri,
        onProgress: suspend (IngestProgress) -> Unit = {}
    ): String = withContext(Dispatchers.IO) {
        val name = queryDisplayName(uri) ?: ""
        val mime = context.contentResolver.getType(uri)
        val metadata = IngestFormatResolver.fromMetadata(name, mime)
        when (metadata) {
            IngestFormatResolver.Format.DOCX -> extractDocx(uri)
            IngestFormatResolver.Format.PPTX -> extractPptx(uri)
            IngestFormatResolver.Format.PDF -> ingestPdf(uri, onProgress)
            IngestFormatResolver.Format.LEGACY_DOC -> extractDoc(uri)
            IngestFormatResolver.Format.XLSX -> extractXlsx(uri, onProgress)
            IngestFormatResolver.Format.CSV -> extractCsv(uri, name, onProgress)
            IngestFormatResolver.Format.MARKDOWN -> extractPlainText(uri, true, onProgress)
            IngestFormatResolver.Format.TEXT -> extractPlainText(uri, false, onProgress)
            IngestFormatResolver.Format.IMAGE -> ingestImage(uri, onProgress)
            else -> {
                // 云盘/无扩展名：读一小段文件头再兜底。文本不能被误送进 OCR。
                val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                    ?: throw IllegalArgumentException("无法读取文件")
                when (val detected = IngestFormatResolver.fromBytes(bytes)) {
                    IngestFormatResolver.Format.DOCX -> extractDocxBytes(bytes)
                    IngestFormatResolver.Format.PPTX -> extractPptxBytes(bytes)
                    IngestFormatResolver.Format.LEGACY_DOC -> extractDocBytes(bytes)
                    IngestFormatResolver.Format.XLSX -> extractXlsxBytes(bytes, onProgress)
                    IngestFormatResolver.Format.CSV -> extractCsvBytes(bytes, name, onProgress)
                    IngestFormatResolver.Format.PDF -> {
                        // 已读出的字节不能直接交给 PdfRenderer；把 URI 重新走 PDF 路径。
                        ingestPdf(uri, onProgress)
                    }
                    IngestFormatResolver.Format.MARKDOWN ->
                        extractPlainTextBytes(bytes, true, onProgress)
                    IngestFormatResolver.Format.TEXT ->
                        extractPlainTextBytes(bytes, false, onProgress)
                    IngestFormatResolver.Format.IMAGE -> ingestImage(uri, onProgress)
                    else -> throw IllegalArgumentException(IngestFormatResolver.unsupportedMessage(name))
                }
            }
        }
    }

    /**
     * Markdown / 纯文本直接读取：不走 OCR，也不做 PDF 那种逐页标记。
     * Markdown 先做一次结构降级（详见 [MarkdownToText]），把 `## 章节`、`**粗体**`、
     * 表格竖线、围栏代码块交给下游解析器能吃的形态；LaTeX 数学区原样保留。
     */
    private suspend fun extractXlsx(uri: Uri, onProgress: suspend (IngestProgress) -> Unit): String {
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: throw IllegalArgumentException("无法读取文件")
        return extractXlsxBytes(bytes, onProgress)
    }

    internal suspend fun extractXlsxBytes(bytes: ByteArray, onProgress: suspend (IngestProgress) -> Unit): String {
        onProgress(IngestProgress("extract", 1, 1, "正在读取 Excel (.xlsx) 表格"))
        val sheets = try {
            XlsxTextExtractor.readSheets(bytes)
        } catch (e: Exception) {
            throw IllegalArgumentException("xlsx 解析失败：${e.message ?: e.javaClass.simpleName}", e)
        }
        if (sheets.isEmpty()) throw IllegalArgumentException("Excel 文件中没有可读内容")
        return when (val r = SpreadsheetQuestionParser.parseSheets(sheets)) {
            is SpreadsheetQuestionParser.SpreadsheetParseResult.Structured ->
                SpreadsheetQuestionParser.encodeStructuredPayload(r.questions)
            is SpreadsheetQuestionParser.SpreadsheetParseResult.FallbackText -> r.text
        }
    }

    private suspend fun extractCsv(uri: Uri, name: String, onProgress: suspend (IngestProgress) -> Unit): String {
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: throw IllegalArgumentException("无法读取文件")
        return extractCsvBytes(bytes, name, onProgress)
    }

    internal suspend fun extractCsvBytes(
        bytes: ByteArray,
        name: String,
        onProgress: suspend (IngestProgress) -> Unit
    ): String {
        onProgress(IngestProgress("extract", 1, 1, "正在读取 CSV/TSV 表格"))
        val raw = TextDecoder.decode(bytes)
        if (raw.isBlank()) throw IllegalArgumentException("文件中没有可读文本")
        val delim = if (name.lowercase().endsWith(".tsv")) '\t' else null
        val rows = CsvTableParser.parse(raw, delimiter = delim)
        if (rows.isEmpty()) throw IllegalArgumentException("表格中没有可读内容")
        return when (val r = SpreadsheetQuestionParser.parseSheets(listOf("Sheet1" to rows))) {
            is SpreadsheetQuestionParser.SpreadsheetParseResult.Structured ->
                SpreadsheetQuestionParser.encodeStructuredPayload(r.questions)
            is SpreadsheetQuestionParser.SpreadsheetParseResult.FallbackText -> r.text
        }
    }

    private suspend fun extractPlainText(
        uri: Uri,
        asMarkdown: Boolean,
        onProgress: suspend (IngestProgress) -> Unit
    ): String {
        onProgress(IngestProgress("extract", 1, 1, if (asMarkdown) "读取 Markdown 文本" else "读取文本文件"))
        val raw = readTextUtf8(uri)
        if (raw.isBlank()) throw IllegalArgumentException("文件中没有可读文本")
        return if (asMarkdown) MarkdownToText.normalize(raw) else raw
    }

    private suspend fun extractPlainTextBytes(
        bytes: ByteArray,
        asMarkdown: Boolean,
        onProgress: suspend (IngestProgress) -> Unit
    ): String {
        onProgress(IngestProgress("extract", 1, 1, if (asMarkdown) "读取 Markdown 文本" else "读取文本文件"))
        val raw = TextDecoder.decode(bytes)
        if (raw.isBlank()) throw IllegalArgumentException("文件中没有可读文本")
        return if (asMarkdown) MarkdownToText.normalize(raw) else raw
    }

    private fun readTextUtf8(uri: Uri): String {
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: throw IllegalArgumentException("无法读取文件")
        // 不能直接 String(bytes, UTF_8)：Windows 上的 .txt/.md 多为 GBK，
        // 按 UTF-8 硬解会得到成片 U+FFFD，表现为「文字完全错乱」的乱码。
        // TextDecoder 先看 BOM，再严格试 UTF-8，最后回退 GB18030，并顺带剥掉 BOM。
        return TextDecoder.decode(bytes)
    }

    private fun queryDisplayName(uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, null, null, null, null)?.use { c ->
            val idx = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && c.moveToFirst()) c.getString(idx) else null
        }
    }.getOrNull()

    // ---------- docx：zip + XML 文本抽取 ----------

    private fun extractDocx(uri: Uri): String {
        val input = context.contentResolver.openInputStream(uri)
            ?: throw IllegalArgumentException("无法读取文件")
        return try {
            input.use { stream -> extractDocxBytes(stream.readBytes()) }
        } catch (e: IllegalArgumentException) {
            throw e
        } catch (e: Exception) {
            throw IllegalArgumentException("docx 解析失败：${e.message ?: e.javaClass.simpleName}", e)
        }
    }

    /**
     * 纯函数入口：从 docx 的 zip 字节提取正文。
     *
     * 这样做有两个目的：
     * 1. 不依赖 Android `ContentResolver`，可以在纯 JVM 单测里把真实 docx 跑一遍；
     * 2. 出错时把「文件损坏 / 不是 zip / 缺少 document.xml」区分开，界面上能看到
     *    可行动的原因，而不是统一一句「没有找到文本内容」。
     */
    internal fun extractDocxBytes(bytes: ByteArray): String {
        val dir = imageOutputDir
        return if (extractImages && dir != null) {
            DocxTextExtractor.extractWithImages(bytes) { ext, imgBytes ->
                com.examhelper.shua.data.storage.QuestionImageStore.saveBytes(imgBytes, ext, dir)
            }
        } else {
            DocxTextExtractor.extract(bytes)
        }
    }

    /** 纯字节入口：只返回 `word/document.xml`，供 JVM 单测与本体复用。 */
    internal fun extractDocxDocumentXml(bytes: ByteArray): ByteArray? = DocxTextExtractor.readDocumentXml(bytes)

    // ---------- pptx：zip + DrawingML 文本/备注/配图抽取 ----------

    private fun extractPptx(uri: Uri): String {
        val input = context.contentResolver.openInputStream(uri)
            ?: throw IllegalArgumentException("无法读取文件")
        return try {
            input.use { stream -> extractPptxBytes(stream.readBytes()) }
        } catch (e: IllegalArgumentException) {
            throw e
        } catch (e: Exception) {
            throw IllegalArgumentException("pptx 解析失败：${e.message ?: e.javaClass.simpleName}", e)
        }
    }

    internal fun extractPptxBytes(bytes: ByteArray): String {
        val dir = imageOutputDir
        return if (extractImages && dir != null) {
            PptxTextExtractor.extractWithImages(bytes) { ext, imgBytes ->
                com.examhelper.shua.data.storage.QuestionImageStore.saveBytes(imgBytes, ext, dir)
            }
        } else {
            PptxTextExtractor.extract(bytes)
        }
    }

    // ---------- 旧版 .doc：纯 Kotlin OLE2/MS-DOC + 常见伪 .doc 兼容 ----------

    private fun extractDoc(uri: Uri): String {
        val input = context.contentResolver.openInputStream(uri)
            ?: throw IllegalArgumentException("无法读取文件")
        return try {
            input.use { stream -> extractDocBytes(stream.readBytes()) }
        } catch (e: IllegalArgumentException) {
            throw e
        } catch (e: Exception) {
            throw IllegalArgumentException(".doc 解析失败：${e.message ?: e.javaClass.simpleName}", e)
        }
    }

    internal fun extractDocBytes(bytes: ByteArray): String {
        val dir = imageOutputDir
        return if (extractImages && dir != null) {
            DocTextExtractor.extractWithImages(bytes) { ext, imgBytes ->
                com.examhelper.shua.data.storage.QuestionImageStore.saveBytes(imgBytes, ext, dir)
            }
        } else {
            DocTextExtractor.extract(bytes)
        }
    }

    // ---------- PDF：文字页直接抽文本，扫描页 OCR ----------

    private suspend fun ingestPdf(uri: Uri, onProgress: suspend (IngestProgress) -> Unit): String {
        PDFBoxResourceLoader.init(context.applicationContext)
        val file = cachePdf(uri)

        // 临时 PDF 必须保证删除：中途 OCR 抛异常时也要落到 finally，否则缓存会一直涨
        try {
            val baseStart = maxOf(pageStart.coerceAtLeast(1), resumeFrom)
            // 第一遍：PDFBox 只用来抽「有文字层」的页，单次打开 PDF 同时拿到总页数与文字层。
            val textLayer = runCatching { extractPdfTextLayer(file, baseStart, pageEnd) }
                .getOrElse {
                    file.delete()
                    throw IllegalArgumentException("无法打开 PDF：${it.message}", it)
                }
            val total = textLayer.totalPages
            val textByPage = textLayer.textByPage
            val sliceStart = pageStart.coerceIn(1, total.coerceAtLeast(1))
            val sliceEnd = (pageEnd ?: total).coerceIn(sliceStart, total.coerceAtLeast(1))
            val sliceTotal = (sliceEnd - sliceStart + 1).coerceAtLeast(1)
            val startPage = maxOf(sliceStart, resumeFrom).coerceIn(sliceStart, sliceEnd + 1)
            val accumulator = OrderedPageAccumulator(startPage, resumePrefix)
            val pagesToOcr = mutableListOf<Int>()
            val digitalPagesNeedFigures = mutableListOf<Pair<Int, String>>()
            val pendingDeltas = StringBuilder()
            var lastFlushed: Int? = null

            // 先把能用文字层读出的页放入有序缓冲。它们即使排在后段，也会等前面的
            // OCR 页补齐后才真正落盘，断点文件永远不会出现中间缺页。
            for (i in startPage..sliceEnd) {
                val pageText = textByPage[i].orEmpty().trim()
                if (audit.mode == 2 || audit.mode == 0 && i !in uncertain && pageText.length >= 20 && !TextDecoder.looksGarbled(pageText)) {
                    if (extractImages && imageOutputDir != null) {
                        digitalPagesNeedFigures += i to pageText
                    } else {
                        val rel = (i - sliceStart + 1).coerceAtLeast(1)
                        onProgress(IngestProgress("extract", rel, sliceTotal, "读取第 $i/$total 页"))
                        accumulator.putDelta(i, pageText)?.let { (page, delta) ->
                            lastFlushed = page
                            pendingDeltas.append(delta)
                        }
                    }
                } else {
                    pagesToOcr += i
                }
            }
            if (digitalPagesNeedFigures.isNotEmpty()) {
                val pfd = android.os.ParcelFileDescriptor.open(
                    file, android.os.ParcelFileDescriptor.MODE_READ_ONLY
                ) ?: throw IllegalArgumentException("无法打开 PDF 渲染器")
                try {
                    val renderer = PdfRenderer(pfd)
                    try {
                        for ((pageIdx, pageText) in digitalPagesNeedFigures) {
                            val rel = (pageIdx - sliceStart + 1).coerceAtLeast(1)
                            onProgress(IngestProgress("extract", rel, sliceTotal, "读取第 $pageIdx/$total 页（提取配图）"))
                            val enriched = extractDigitalPdfPageWithImages(renderer, pageIdx, pageText)
                            accumulator.putDelta(pageIdx, enriched)?.let { (page, delta) ->
                                lastFlushed = page
                                pendingDeltas.append(delta)
                            }
                        }
                    } finally {
                        renderer.close()
                    }
                } finally {
                    pfd.close()
                }
            }
            fun persistContiguous() {
                lastFlushed?.let { page ->
                    val delta = pendingDeltas.toString()
                    pendingDeltas.setLength(0)
                    onPageDelta?.invoke(page, delta)
                    onPageDone?.invoke(page, accumulator.snapshot())
                    lastFlushed = null
                }
            }
            persistContiguous()

            if (pagesToOcr.isNotEmpty()) {
                usedOcr = true
                onProgress(
                    IngestProgress(
                        "ocr", sliceTotal-pagesToOcr.size, sliceTotal,
                        if (ocrEngine.displayLanes > 1) {
                            "RapidOCR 已启动 ${ocrEngine.displayLanes} 路并行识别"
                        } else {
                            "准备识别扫描页"
                        }
                    )
                )
                val pfd = android.os.ParcelFileDescriptor.open(
                    file, android.os.ParcelFileDescriptor.MODE_READ_ONLY
                ) ?: throw IllegalArgumentException("无法打开 PDF 渲染器")
                try {
                    val renderer = try {
                        PdfRenderer(pfd)
                    } catch (t: Throwable) {
                        pfd.close()
                        throw IllegalArgumentException("无法打开 PDF：${t.message}", t)
                    }
                    try {
                        ocrPdfPages(
                            renderer = renderer,
                            pages = pagesToOcr,
                            startPage = sliceStart,
                            total = sliceTotal,
                            accumulator = accumulator,
                            onProgress = onProgress,
                            onFlushed = { page, delta ->
                                onPageDelta?.invoke(page, delta)
                                onPageDone?.invoke(page, accumulator.snapshot())
                            }
                        )
                    } finally {
                        renderer.close()
                    }
                } finally {
                    pfd.close()
                }
            }
            val result = accumulator.snapshot()
            if (result.isBlank()) throw IllegalArgumentException("PDF 中没有可识别的内容")
            return result
        } finally {
            file.delete()
        }
    }

    /**
     * 用 PDFBox 抽出各页文字层，返回 `页码(1 起) → 文本`。
     * 使用临时文件内存模式防大 PDF OOM。
     */
    private fun extractPdfTextLayer(
        file: java.io.File,
        resumeFrom: Int = 1,
        pageEnd: Int? = null
    ): PdfTextLayer {
        uncertain.clear()
        audit.verifyLayers.clear()
        val out = HashMap<Int, String>()
        var total = 0
        com.tom_roush.pdfbox.pdmodel.PDDocument.load(
            file,
            com.tom_roush.pdfbox.io.MemoryUsageSetting.setupTempFileOnly()
        ).use { doc ->
            total = doc.numberOfPages
            val start = resumeFrom.coerceIn(1, total + 1)
            val end = (pageEnd ?: total).coerceIn(start - 1, total)
            if (start <= end) {
                if (audit.mode == 1) return PdfTextLayer(total, out)
                var bodyChars = 0
                var invisible = 0
                var scan = false
                var pageArea = 1f
                val stripper = object: PDFTextStripper() {
                    // 使用绘制时的变换矩阵判断图片在纸面上的覆盖率，不解码图片。
                    override fun processOperator(
                        operator: com.tom_roush.pdfbox.contentstream.operator.Operator,
                        operands: MutableList<com.tom_roush.pdfbox.cos.COSBase>
                    ) {
                        if (operator.name == "Do" && !scan && audit.enabled && audit.mode == 0) {
                            val name = operands.firstOrNull() as? com.tom_roush.pdfbox.cos.COSName
                            val m = graphicsState.currentTransformationMatrix
                            val area = kotlin.math.abs(m.scaleX*m.scaleY - m.shearX*m.shearY)
                            if (name!=null && area>=pageArea*0.60f && runCatching { resources.isImageXObject(name) }.getOrDefault(false)) scan=true
                        }
                        super.processOperator(operator,operands)
                    }

                    override fun processTextPosition(t: com.tom_roush.pdfbox.text.TextPosition) {
                        if (graphicsState.textState.renderingMode.intValue()==3) invisible += t.unicode.orEmpty().length
                        if (t.yDirAdj in t.pageHeight*0.12f..t.pageHeight*0.88f) bodyChars += t.unicode.orEmpty().length
                        super.processTextPosition(t)
                    }
                }
                stripper.sortByPosition = true
                for (i in start..end) {
                    stripper.startPage = i
                    stripper.endPage = i
                    bodyChars = 0
                    invisible = 0
                    scan = false
                    val crop = doc.getPage(i-1).cropBox
                    pageArea = (crop.width * crop.height).coerceAtLeast(1f)
                    val text = runCatching { stripper.getText(doc) }.getOrDefault("")
                    out[i] = text
                    if (audit.enabled && audit.mode == 0) {
                        val hidden = invisible>0 && invisible*2>=text.trim().length
                        val trust = com.examhelper.shua.data.ocr.PageRules.trust(text.trim(),bodyChars,scan,out[i-1]?.length ?: 0)
                        if (!trust || hidden || scan) {
                            uncertain.add(i)
                            if ((hidden || scan) && text.isNotBlank()) audit.verifyLayers[i]=text
                        }
                    }
                }
            }
        }
        return PdfTextLayer(totalPages = total, textByPage = out)
    }

    private fun cachePdf(uri: Uri): java.io.File {
        val target = com.examhelper.shua.data.storage.AppStorage.newIngestPdf(context)
        try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                target.outputStream().use { input.copyTo(it) }
            } ?: throw IllegalArgumentException("无法读取 PDF")
        } catch (e: Throwable) {
            target.delete()
            throw e
        }
        return target
    }

    /**
     * 单 PdfRenderer 负责顺序渲染，固定数量 worker 负责并行 OCR。
     *
     * 页面通道容量为 0：渲染线程只有在有空闲 OCR worker 时才创建下一张位图，
     * 不会为了追求并发先把整本 PDF 渲成位图塞进内存。结果通道由单一 writer
     * 消费，并只在连续页都完成时推进 raw 与断点侧车。
     */
    private suspend fun ocrPdfPages(
        renderer: PdfRenderer,
        pages: List<Int>,
        startPage: Int,
        total: Int,
        accumulator: OrderedPageAccumulator,
        onProgress: suspend (IngestProgress) -> Unit,
        onFlushed: (Int, String) -> Unit
    ) = coroutineScope {
        val lanes = ocrEngine.concurrency.coerceIn(1, pages.size.coerceAtLeast(1))
        val pending = OcrPageQueue(pages, audit.throttle)
        val rendererLock = Mutex()
        val pageCount = renderer.pageCount
        val recognized = Channel<RecognizedPdfPage>(lanes)

        val writer = launch {
            var finished=total-pages.size
            for (result in recognized) {
                finished++
                accumulator.putDelta(result.page, result.text)?.let { (flushed, delta) ->
                    val rel = finished
                    onProgress(
                        IngestProgress(
                            "ocr",
                            rel,
                            total,
                            if (ocrEngine.displayLanes > 1) {
                                "RapidOCR 已完成 $rel/$total 页（${ocrEngine.displayLanes} 路）"
                            } else {
                                "OCR 第 $rel/$total 页"
                            }
                        )
                    )
                    onFlushed(flushed, delta)
                }
            }
        }

        val workers = List(lanes) {
            launch(Dispatchers.Default) {
                var reusable: Bitmap? = null
                try {
                    pending.consume(idle = {
                        reusable?.recycle()
                        reusable = null
                    }) { page ->
                        if (page - 1 >= pageCount) throw IllegalStateException("PDF 页数不一致：无法渲染第 $page 页")
                        val bitmap = rendererLock.withLock { renderPdfPage(renderer, page, reusable) }
                        reusable = bitmap
                        val text = try {
                            // PDF 渲染页方向固定正向，关闭 AngleNet 方向分类以节省每行一次推理
                            audit.page(page,bitmap,ocrEngine,false,render = { rect,stretch ->
                                rendererLock.withLock {
                                    renderer.openPage(page-1).use { pdf ->
                                        val scale=minOf(2f, 2400f/(rect.width*stretch), 256f/rect.height)
                                        val patch=Bitmap.createBitmap((rect.width*scale*stretch).toInt(),
                                            (rect.height*scale).toInt(),Bitmap.Config.ARGB_8888)
                                        try {
                                            patch.eraseColor(android.graphics.Color.WHITE)
                                            val matrix=android.graphics.Matrix().apply {
                                                setScale(scale*stretch*bitmap.width/pdf.width,scale*bitmap.height/pdf.height)
                                                postTranslate(-rect.left*scale*stretch,-rect.top*scale)
                                            }
                                            pdf.render(patch,null,matrix,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                            patch
                                        } catch(t:Throwable) { patch.recycle(); throw t }
                                    }
                                }
                            },consume = ::cropFiguresAndRebuildText)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (t: Throwable) {
                            val hint = if (ocrEngine.displayLanes > 1) {
                                "RapidOCR 并行识别失败，请到设置把 OCR 并发调回 1 路后重试"
                            } else {
                                "OCR 识别失败"
                            }
                            throw IllegalStateException("$hint：${t.message ?: t.javaClass.simpleName}", t)
                        }
                        if (audit.throttle()) {
                            bitmap.recycle()
                            reusable = null
                        }
                        recognized.send(RecognizedPdfPage(page, text))
                    }
                } finally {
                    reusable?.recycle()
                }
            }
        }

        try {
            workers.joinAll()
        } finally {
            recognized.close()
        }
        writer.join()
    }

    private fun renderPdfPage(renderer: PdfRenderer, pageIndex: Int, reusable: Bitmap? = null): Bitmap =
        renderer.openPage(pageIndex - 1).use { page ->
            // 开启配图提取时用 1800px 宽保证裁切清晰度，默认 1400px 兼顾速度与内存。
            val targetWidth = if (extractImages) 1800f else 1400f
            val scale = minOf(max(2f, targetWidth / page.width), kotlin.math.sqrt(6000000f / page.width / page.height), 8192f / max(page.width,page.height))
            val width = (page.width * scale).toInt().coerceAtLeast(1)
            val height = (page.height * scale).toInt().coerceAtLeast(1)
            val bitmap = pageBuffer(width, height, reusable)
            try {
                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                bitmap
            } catch (failure: Throwable) {
                bitmap.recycle()
                throw failure
            }
        }

    internal fun pageBuffer(width: Int, height: Int, reusable: Bitmap?): Bitmap {
        val target = if (reusable != null && !reusable.isRecycled &&
            reusable.width == width && reusable.height == height) reusable else {
            reusable?.recycle()
            Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        }
        // 透明内容会露出旧页，因此复用时也必须清成白色。
        target.eraseColor(android.graphics.Color.WHITE)
        return target
    }

    private fun cropFiguresAndRebuildText(
        bitmap: Bitmap,
        result: com.examhelper.shua.data.ocr.OcrPageResult
    ): String {
        val dir = imageOutputDir
        if (!extractImages || dir == null) return result.text
        val formulas = com.examhelper.shua.data.ocr.FormulaGuard.uncertain(result).filter { box ->
            box.width >= 16 && box.height >= 8 && result.layout.figureBoxes.none {
                com.examhelper.shua.data.ocr.FormulaGuard.overlaps(box, it)
            }
        }.take(12)
        if (result.layout.figureBoxes.isEmpty() && formulas.isEmpty()) return result.text
        val expandedBoxes = com.examhelper.shua.data.ocr.LayoutAnalyzer.expandFiguresWithOcrCaptions(
            figureBoxes = result.layout.figureBoxes,
            blocks = result.blocks,
            pageWidth = result.pageWidth,
            pageHeight = result.pageHeight
        )
        val figBlocks = cropFigureBlocks(bitmap, expandedBoxes + formulas, dir, avoidTextBlocks = result.blocks)
        if (figBlocks.isEmpty()) return result.text
        return MlKitOcrEngine.rebuildReadingOrder(
            blocks = result.blocks + figBlocks,
            pageWidth = result.pageWidth,
            layout = result.layout
        )
    }

    private fun cropFigureBlocks(
        bitmap: Bitmap,
        boxes: List<com.examhelper.shua.data.ocr.Box>,
        dir: java.io.File,
        avoidTextBlocks: List<com.examhelper.shua.data.ocr.OcrBlock> = emptyList()
    ): List<com.examhelper.shua.data.ocr.OcrBlock> {
        val out = mutableListOf<com.examhelper.shua.data.ocr.OcrBlock>()
        for (b in boxes) {
            val padX = (b.width * 0.025f).toInt().coerceIn(14, 36)
            val padTop = (b.height * 0.03f).toInt().coerceIn(16, 40)
            val padBottom = (b.height * 0.03f).toInt().coerceIn(16, 40)

            var left = (b.left - padX).coerceIn(0, bitmap.width - 1)
            var top = (b.top - padTop).coerceIn(0, bitmap.height - 1)
            var right = (b.right + padX).coerceIn(left + 1, bitmap.width)
            var bottom = (b.bottom + padBottom).coerceIn(top + 1, bitmap.height)

            if (avoidTextBlocks.isNotEmpty()) {
                for (tb in avoidTextBlocks) {
                    val tbox = tb.box ?: continue
                    val horizOverlap = minOf(tbox.right, right) > maxOf(tbox.left, left)
                    if (!horizOverlap) continue
                    // 仅避让完全处于图框上/下外部的正文块，不回缩图框内部已有文字
                    if (tbox.bottom <= b.top && tbox.bottom + 2 > top) {
                        top = (tbox.bottom + 2).coerceAtMost(b.top)
                    }
                    if (tbox.top >= b.bottom && tbox.top - 2 < bottom) {
                        bottom = (tbox.top - 2).coerceAtLeast(b.bottom)
                    }
                }
            }

            val w = right - left
            val h = bottom - top
            if (w < 32 || h < 32) continue
            val crop = Bitmap.createBitmap(bitmap, left, top, w, h)
            val fileName = try {
                com.examhelper.shua.data.storage.QuestionImageStore.saveBitmap(crop, dir)
            } finally {
                if (crop !== bitmap) crop.recycle()
            }
            out += com.examhelper.shua.data.ocr.OcrBlock(
                text = "[[IMG:$fileName]]",
                box = b
            )
        }
        return out
    }

    private suspend fun extractDigitalPdfPageWithImages(
        renderer: PdfRenderer,
        pageIndex: Int,
        pageText: String
    ): String {
        val dir = imageOutputDir ?: return pageText
        val bitmap = renderPdfPage(renderer, pageIndex)
        return try {
            val layout = ocrEngine.analyzeLayout(bitmap)
            if (layout.figureBoxes.isEmpty()) return pageText
            val figBlocks = cropFigureBlocks(bitmap, layout.figureBoxes, dir)
            if (figBlocks.isEmpty()) return pageText
            val ordered = figBlocks.sortedWith(compareBy({ it.box?.left ?: 0 }, { it.box?.top ?: 0 }))
            val lines = pageText.lines().toMutableList()
            // 按插图在页面中的纵向比例插入到最接近的正文行位置
            var inserted = 0
            ordered.forEach { blk ->
                val centerY = blk.box?.centerY ?: 0
                val ratio = (centerY.toFloat() / bitmap.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                val pos = (ratio * (lines.size - inserted)).toInt().coerceIn(0, lines.size)
                lines.add((pos + inserted).coerceIn(0, lines.size), blk.text)
                inserted++
            }
            lines.joinToString("\n")
        } finally {
            bitmap.recycle()
        }
    }

    // ---------- 图片 ----------

    /** 多图批量 OCR（已按页序落盘的预处理图片），复用 OrderedPageAccumulator 与并行 worker */
    suspend fun ingestImageBatch(
        files: List<java.io.File>,
        onProgress: suspend (IngestProgress) -> Unit = {}
    ): String = withContext(Dispatchers.IO) {
        if (files.isEmpty()) throw IllegalArgumentException("没有可识别的图片")
        usedOcr = true
        val total = files.size
        val startPage = resumeFrom.coerceIn(1, total + 1)
        val accumulator = OrderedPageAccumulator(startPage, resumePrefix)
        val pendingPages = (startPage..total).toList()
        if (pendingPages.isNotEmpty()) {
            onProgress(
                IngestProgress(
                    "ocr", startPage-1, total,
                    if (ocrEngine.displayLanes > 1) "正在并行识别 ${pendingPages.size} 张图片…" else "准备识别 ${pendingPages.size} 张图片"
                )
            )
            coroutineScope {
                val lanes = ocrEngine.concurrency.coerceIn(1, pendingPages.size.coerceAtLeast(1))
                val queue = OcrPageQueue(pendingPages, audit.throttle)
                val recognized = Channel<RecognizedPdfPage>(lanes)
                val writer = launch {
                    for (res in recognized) {
                        accumulator.putDelta(res.page, res.text)?.let { (flushed,delta) ->
                            onPageDelta?.invoke(flushed,delta)
                            onProgress(
                                IngestProgress(
                                    "ocr",
                                    flushed,
                                    total,
                                    "OCR 第 $flushed/$total 张图片"
                                )
                            )
                            onPageDone?.invoke(flushed, accumulator.snapshot())
                        }
                    }
                }
                val workers = List(lanes) {
                    launch(Dispatchers.Default) {
                        queue.consume { pageNum ->
                            val file = files[pageNum - 1]
                            val bitmap = decodeImageFile(file)
                                ?: throw IllegalArgumentException("无法解码第 $pageNum 张图片")
                            try {
                                val text = audit.page(pageNum,bitmap,ocrEngine,true,consume = ::cropFiguresAndRebuildText)
                                recognized.send(RecognizedPdfPage(pageNum, text))
                            } finally {
                                bitmap.recycle()
                            }
                        }
                    }
                }
                try {
                    workers.joinAll()
                } finally {
                    recognized.close()
                }
                writer.join()
            }
        }
        val result = accumulator.snapshot()
        if (result.isBlank()) throw IllegalArgumentException("图片中未识别到有效文字")
        result
    }

    private fun decodeImageFile(file: java.io.File): Bitmap? = runCatching {
        val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeFile(file.absolutePath, bounds)
        var sample = 1
        while (bounds.outWidth / sample > 2200 || bounds.outHeight / sample > 8192 || bounds.outWidth.toLong()*bounds.outHeight/sample/sample > 6000000) sample *= 2
        val opts = android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }
        android.graphics.BitmapFactory.decodeFile(file.absolutePath, opts)
    }.getOrNull()

    private suspend fun ingestImage(uri: Uri, onProgress: suspend (IngestProgress) -> Unit): String {
        onProgress(IngestProgress("ocr", 1, 1, "识别图片文字"))
        val bitmap = decodeImage(uri)
            ?: throw IllegalArgumentException("无法解码图片")
        usedOcr = true
        return try { audit.page(1,bitmap,ocrEngine,true,consume = ::cropFiguresAndRebuildText) } finally { bitmap.recycle() }
    }

    private fun decodeImage(uri: Uri): Bitmap? = runCatching {
        val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use {
            android.graphics.BitmapFactory.decodeStream(it, null, bounds)
        }
        var sample = 1
        // 上限 2200：RapidOcrEngine 的检测长边上限是 1920，
        // 解码时留一点余量（拍照常有边缘空白），再大只是白占内存。
        while (bounds.outWidth / sample > 2200 || bounds.outHeight / sample > 8192 || bounds.outWidth.toLong()*bounds.outHeight/sample/sample > 6000000) sample *= 2
        val opts = android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }
        context.contentResolver.openInputStream(uri)?.use {
            android.graphics.BitmapFactory.decodeStream(it, null, opts)
        }
        }.getOrNull()

    companion object {
        const val LARGE_SCAN_THRESHOLD_PAGES = 120
        private const val HALF_SPLIT_MAX_PAGES = 200
        private const val MAX_SLICE_PAGES = 80

        /**
         * 大 PDF 逻辑切分规则：
         * - 小于 200 页（如 121..199）：对半切分；
         * - 200 页及以上：按 `ceil(total / 80.0)` 均分，保证每块不超过 80 页。
         */
        fun computePdfPageSlices(totalPages: Int): List<IntRange> {
            if (totalPages <= 0) return emptyList()
            if (totalPages <= LARGE_SCAN_THRESHOLD_PAGES) return listOf(1..totalPages)
            val partCount = if (totalPages < HALF_SPLIT_MAX_PAGES) {
                2
            } else {
                kotlin.math.ceil(totalPages / MAX_SLICE_PAGES.toDouble()).toInt().coerceAtLeast(2)
            }
            val base = totalPages / partCount
            val remainder = totalPages % partCount
            val result = ArrayList<IntRange>(partCount)
            var cursor = 1
            for (i in 0 until partCount) {
                val len = base + if (i < remainder) 1 else 0
                val end = (cursor + len - 1).coerceAtMost(totalPages)
                result += cursor..end
                cursor = end + 1
            }
            return result
        }

        /** 快速检测是否为 >120 页且抽样 5 页文字层均稀疏/为空的纯图片扫描件 PDF。 */
        suspend fun inspectPdfForLargeScan(context: Context, uri: Uri): PdfScanInfo? =
            withContext(Dispatchers.IO) {
                runCatching {
                    PDFBoxResourceLoader.init(context.applicationContext)
                    val tmp = com.examhelper.shua.data.storage.AppStorage.newIngestPdf(context)
                    try {
                        context.contentResolver.openInputStream(uri)?.use { input ->
                            tmp.outputStream().use { input.copyTo(it) }
                        } ?: return@runCatching null
                        com.tom_roush.pdfbox.pdmodel.PDDocument.load(
                            tmp,
                            com.tom_roush.pdfbox.io.MemoryUsageSetting.setupTempFileOnly()
                        ).use { doc ->
                            val total = doc.numberOfPages
                            if (total <= LARGE_SCAN_THRESHOLD_PAGES) {
                                return@use PdfScanInfo(totalPages = total, isLargeScan = false)
                            }
                            val stripper = PDFTextStripper().apply { sortByPosition = true }
                            val samplePages = listOf(0.1, 0.3, 0.5, 0.7, 0.9)
                                .map { (total * it).toInt().coerceIn(1, total) }
                                .distinct()
                            val hasTextLayer = samplePages.any { p ->
                                stripper.startPage = p
                                stripper.endPage = p
                                val text = runCatching { stripper.getText(doc) }.getOrDefault("").trim()
                                text.length >= 20 && !TextDecoder.looksGarbled(text)
                            }
                            PdfScanInfo(totalPages = total, isLargeScan = !hasTextLayer)
                        }
                    } finally {
                        tmp.delete()
                    }
                }.getOrNull()
            }
    }
}

