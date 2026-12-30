package com.examhelper.shua.data.ocr

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import com.benjaminwan.ocrlibrary.LayoutEngine
import com.examhelper.shua.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.Closeable

/**
 * RapidOCR（PP-OCRv5 ONNX，离线高精度引擎）。
 * 模型内置 assets（det/cls/rec/版面 + 字典），原生库来自 rapidocr-src/OcrLibrary。
 *
 * 识别流程分两步：
 * 1. 版面分析（PP-DocLayout-S）先看清这页是单栏还是双栏、表格/公式在哪、页眉页脚在哪；
 * 2. 文字识别（PP-OCRv5 det+cls+rec）拿到每个文本块，再按版面结论重排阅读顺序。
 *
 * 版面模型是可选的：assets 里缺文件或加载失败时 [layoutEngineAvailable] 为 false，
 * 自动退回旧的双栏启发式，不影响出题。
 */
class RapidOcrEngine(
    context: Context,
    concurrency: Int = RapidOcrConcurrency.DEFAULT,
    private val limited: () -> Boolean = { false },
    val tier: OcrTier = OcrTier.PRECISE
) : OcrProvider, Closeable {

    private val appContext = context.applicationContext
    private val level: Int = RapidOcrConcurrency.clamp(concurrency)
    override val concurrency: Int = RapidOcrConcurrency.pipelineSlotsForLevel(level)
    override val displayLanes: Int = level

    private val lock = Any()
    private val permit = Semaphore(this.concurrency)
    @Volatile
    private var sharedWorker: RapidOcrWorker? = null
    @Volatile
    private var closed = false

    /** 版面分析模型是否可用（供导入页显示引擎能力） */
    val layoutEngineAvailable: Boolean
        get() = getOrCreateWorker().layoutEngineAvailable

    override suspend fun recognize(bitmap: Bitmap, detectOrientation: Boolean): OcrPageResult {
        val worker = getOrCreateWorker()
        return permit.withPermit {
            withContext(Dispatchers.Default) { worker.recognize(bitmap, detectOrientation, if (limited()) 2 else 0, tier) }
        }
    }

    internal suspend fun readLine(bitmap: Bitmap) = permit.withPermit {
        withContext(Dispatchers.Default) { getOrCreateWorker().readLine(bitmap) }
    }

    override suspend fun analyzeLayout(bitmap: Bitmap): PageLayout {
        val worker = getOrCreateWorker()
        return withContext(Dispatchers.Default) { worker.analyzeLayout(bitmap) }
    }

    private fun getOrCreateWorker(): RapidOcrWorker {
        sharedWorker?.let { return it }
        synchronized(lock) {
            sharedWorker?.let { return it }
            check(!closed) { "RapidOCR 已释放" }
            val created = RapidOcrWorker(
                appContext = appContext,
                dbThreads = RapidOcrConcurrency.dbThreadsForLevel(level),
                recWorkers = RapidOcrConcurrency.recWorkersForLevel(level),
                layoutThreads = 2
            )
            sharedWorker = created
            return created
        }
    }

    override fun close() {
        val toClose = synchronized(lock) {
            if (closed) return
            closed = true
            sharedWorker.also { sharedWorker = null }
        }
        toClose?.close()
    }
}

/**
 * 页面共用一套会话。DbNet / LayoutNet / AngleNet 分别串行，AngleNet 按需加载。
 * CRNN 在单个会话内按行并行，压力期间限制线程数，不重建模型。
 */
private class RapidOcrWorker(
    private val appContext: Context,
    private val dbThreads: Int,
    private val recWorkers: Int,
    private val layoutThreads: Int
) : Closeable {
    private val engine = com.benjaminwan.ocrlibrary.OcrEngine(
        appContext,
        threads = dbThreads,
        recWorkers = recWorkers
    ).apply {
        padding = 50
        boxScoreThresh = 0.5f
        boxThresh = 0.2f
        unClipRatio = 1.8f
        doAngle = true
        mostAngle = true
    }

    private val layoutEngine: LayoutEngine? = runCatching {
        LayoutEngine(appContext, layoutThreads).takeIf { it.available }
    }.getOrNull()

    val layoutEngineAvailable: Boolean get() = layoutEngine != null

    fun analyzeLayout(bitmap: Bitmap): PageLayout = LayoutAnalyzer.analyze(layoutEngine, bitmap)

    fun readLine(bitmap: Bitmap) = engine.readLine(bitmap)

    suspend fun recognize(bitmap: Bitmap, detectOrientation: Boolean, recLimit: Int, tier: OcrTier): OcrPageResult = withContext(Dispatchers.Default) {
        // 第一步：版面分析。给出页眉页脚、表格、公式的位置。
        // 注意栏缝**不**由它决定——段落粒度的框会把双栏并成一整块，
        // 栏缝必须等 OCR 行块出来后再算（见下面 withGutters）。
        val layoutStart = if (BuildConfig.DEBUG) android.os.SystemClock.elapsedRealtime() else 0L
        val rawLayout = LayoutAnalyzer.analyze(layoutEngine, bitmap)
        if (BuildConfig.DEBUG) Log.d("OcrProfileTiming", "tier=${tier.name} layoutMs=${android.os.SystemClock.elapsedRealtime()-layoutStart} detSide=${tier.detectionLongEdge}")

        // 跳过调试框图克隆与绘制（直接走 nativeDetectFast），省去每页 11MB Bitmap 分配与拷贝
        val result = engine.detectBoxes(
            bitmap,
            maxSideLen = tier.detectionLongEdge, // DB input only; CRNN still crops from the original.
            doAngle = detectOrientation,
            recLimit = recLimit,
            reviewPolicy = tier.nativePolicy
        )
        val blocks = result.textBlocks.map { tb ->
            val xs = tb.boxPoint.map { it.x }
            val ys = tb.boxPoint.map { it.y }
            val review = LineReview.check(tb.text,tb.alternate,tb.alternateScores)
            val retained = FormulaGuard.normalize(review.text)
            // A spacing gap or weak interior glyph needs a review target even
            // when it wasn't selected for the fast profile's bounded second read.
            val fastRisk = tier == OcrTier.FAST && (
                tb.gap && tb.charScores.size >= 4 ||
                    tb.charScores.size >= 3 && tb.charScores.indices.any { j ->
                        j in 1 until tb.charScores.lastIndex && tb.charScores[j] < .65f
                    })
            OcrBlock(
                text = retained,
                restored = review.restored,
                disputed = review.uncertain,
                weakAlternative = review.uncertain && !review.restored && tb.boxScore >= .8f &&
                    LineReview.weakAlternative(tb.text, tb.charScores, tb.alternate, tb.alternateScores),
                clippedNumber = review.uncertain && tb.boxScore >= .9f &&
                    LocalLineRepair.clippedAlternative(tb.text, tb.alternate, tb.charScores, tb.alternateScores),
                notationOnly = review.uncertain && LocalLineRepair.notationOnly(retained, tb.alternate),
                critical = LocalLineRepair.unresolvedKey(tb.text, tb.alternate, review),
                irregular = tb.angleIndex != 1 && tb.gap,
                weakInterior = tb.angleIndex != 1 &&
                    (tb.text == tb.alternate && tb.charScores.size == tb.text.length &&
                        tb.charScores.indices.any { j ->
                            j >= 3 && j < tb.text.lastIndex && tb.text[j].isLetterOrDigit() &&
                                tb.charScores[j] < .56f
                        }),
                suspect = fastRisk || review.uncertain || tb.boxScore < .60f || tb.charScores.count { it < .65f } > tb.charScores.size/5,
                box = Box.of(
                    xs.minOrNull() ?: 0, ys.minOrNull() ?: 0,
                    xs.maxOrNull() ?: 0, ys.maxOrNull() ?: 0
                )
            )
        }

        // 第二步：用 OCR 行块重算栏缝，覆盖版面模型给的（通常是空的）结论
        val layout = MlKitOcrEngine.resolveColumns(blocks,bitmap.width,
            LayoutAnalyzer.withGutters(rawLayout,blocks.mapNotNull { it.box },bitmap.width))

        if (BuildConfig.DEBUG) {
            Log.d(
                "ShuaLayout",
                "page ${bitmap.width}x${bitmap.height} analyzed=${layout.analyzed} " +
                    "cols=${layout.columnCount} cuts=${layout.columnCuts} " +
                    "blocks=${blocks.size} " +
                    "table=${layout.tableBoxes.size} formula=${layout.formulaBoxes.size} " +
                    "noise=${layout.noiseBoxes.size}"
            )
        }

        OcrPageResult(
            poor = result.textBlocks.let { lines ->
                val total = lines.sumOf { it.charScores.size }
                (total >= 10 && lines.sumOf { it.charScores.count { c -> c < 0.65f } } > total/5) ||
                    (lines.size >= 5 && lines.count { it.boxScore < 0.60f } > lines.size/2)
            },
            text = MlKitOcrEngine.rebuildReadingOrder(blocks, bitmap.width, layout),
            blocks = blocks,
            pageWidth = bitmap.width,
            pageHeight = bitmap.height,
            layout = layout
        )
    }

    override fun close() {
        runCatching { engine.close() }
        runCatching { layoutEngine?.close() }
    }
}

object RapidOcrConcurrency {
    const val DEFAULT = 1
    const val MAX = 4

    fun clamp(value: Int): Int = value.coerceIn(DEFAULT, MAX)
    fun ocrThreadsPerLane(lanes: Int): Int = when (clamp(lanes)) {
        1 -> 4
        2 -> 2
        else -> 1
    }
    fun layoutThreadsPerLane(lanes: Int): Int = if (clamp(lanes) <= 2) 2 else 1

    fun dbThreadsForLevel(level: Int, cpuCores: Int = Runtime.getRuntime().availableProcessors()): Int {
        val cores = cpuCores.coerceAtLeast(1)
        // 真机实测 DbNet 在 CPU EP 2 线程最快（1143ms/pg），避免调度小核拖慢屏障同步
        return 2.coerceAtMost(cores)
    }

    fun recWorkersForLevel(level: Int, cpuCores: Int = Runtime.getRuntime().availableProcessors()): Int {
        val cores = cpuCores.coerceAtLeast(1)
        val desired = when (clamp(level)) {
            1 -> 4
            2 -> 4 // 在单页线程预算上只开启双页流水线
            3 -> 5
            else -> 6
        }
        return desired.coerceAtMost(cores)
    }

    fun pipelineSlotsForLevel(level: Int): Int = if (clamp(level) <= 1) 1 else 2
}

/**
 * 多路原生 OCR 如果直接 SIGABRT，Java finally 来不及执行。这里在进程内记下
 * 活跃进程 PID；下一次新进程看到旧 PID 就知道上次并行识别没有正常收尾。
 */
object RapidOcrRuntimeGuard {
    private const val PREFS = "rapid_ocr_runtime"
    private const val KEY_ACTIVE_PID = "active_pid"
    private const val KEY_FAILED = "parallel_failed"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun markStarted(context: Context) {
        prefs(context).edit()
            .putInt(KEY_ACTIVE_PID, android.os.Process.myPid())
            .commit()
    }

    fun markFinished(context: Context, success: Boolean) {
        prefs(context).edit()
            .remove(KEY_ACTIVE_PID)
            .putBoolean(KEY_FAILED, prefs(context).getBoolean(KEY_FAILED, false) || !success)
            .apply()
    }

    fun consumeInterrupted(context: Context): Boolean {
        val p = prefs(context)
        val activePid = p.getInt(KEY_ACTIVE_PID, 0)
        if (activePid != 0 && activePid != android.os.Process.myPid()) {
            p.edit().remove(KEY_ACTIVE_PID).putBoolean(KEY_FAILED, true).apply()
        }
        return p.getBoolean(KEY_FAILED, false)
    }

    fun clearFailure(context: Context) {
        prefs(context).edit().remove(KEY_FAILED).apply()
    }
}
