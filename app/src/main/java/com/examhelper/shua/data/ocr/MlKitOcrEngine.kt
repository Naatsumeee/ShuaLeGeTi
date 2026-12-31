package com.examhelper.shua.data.ocr

import android.graphics.Bitmap
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** OCR 识别出的文本块（带位置，用于分栏重排） */
data class OcrBlock(
    val text: String,
    val box: Box?,
    val suspect: Boolean = false,
    val restored: Boolean = false,
    val disputed: Boolean = false,
    val irregular: Boolean = false,
    val weakInterior: Boolean = false,
    val critical: Boolean = false,
    val weakAlternative: Boolean = false,
    val clippedNumber: Boolean = false,
    val notationOnly: Boolean = false
)

data class OcrPageResult(
    /** 分栏重排后的全文 */
    val text: String,
    val blocks: List<OcrBlock>,
    val pageWidth: Int,
    val pageHeight: Int,
    /** 版面分析结论；不做版面分析的引擎（ML Kit）保持 [PageLayout.NONE] */
    val poor:Boolean = false,
    val layout: PageLayout = PageLayout.NONE
)

suspend fun <T> Task<T>.awaitTask(): T = suspendCancellableCoroutine { cont ->
    addOnSuccessListener { if (cont.isActive) cont.resume(it) }
    addOnFailureListener { if (cont.isActive) cont.resumeWithException(it) }
}

/** OCR 引擎统一接口（ML Kit / RapidOCR） */
interface OcrProvider {
    /** 内部流水线并发槽位数；ML Kit 固定单路，RapidOCR 由并发策略决定。 */
    val concurrency: Int get() = 1
    /** 向用户展示的并发档位（1~4 路），与内部流水线协程槽位数 [concurrency] 解耦。 */
    val displayLanes: Int get() = concurrency
    suspend fun recognize(bitmap: Bitmap, detectOrientation: Boolean = true): OcrPageResult
    suspend fun analyzeLayout(bitmap: Bitmap): PageLayout = PageLayout.NONE
    fun close() = Unit
}

/**
 * ML Kit 中文 OCR（bundled，完全离线）。
 * 关键点：识别后做双栏阅读顺序重排（扫描版试卷常为左右双栏）。
 */
class MlKitOcrEngine : OcrProvider {

    private var recognizerInstance: TextRecognizer? = null
    private val recognizer: TextRecognizer
        get() = recognizerInstance ?: TextRecognition
            .getClient(ChineseTextRecognizerOptions.Builder().build())
            .also { recognizerInstance = it }

    override fun close() {
        recognizerInstance?.close()
        recognizerInstance = null
    }

    // Keep the original line rectangles for independent checks, without paragraph merging.
    internal suspend fun linesForReview(bitmap: Bitmap): List<OcrBlock> {
        val text = recognizer.process(InputImage.fromBitmap(bitmap, 0)).awaitTask()
        return text.textBlocks.flatMap { block ->
            block.lines.mapNotNull { line ->
                line.boundingBox?.let { OcrBlock(line.text, Box.of(it.left, it.top, it.right, it.bottom)) }
            }
        }
    }

    override suspend fun recognize(bitmap: Bitmap, detectOrientation: Boolean): OcrPageResult {
        val text: Text = recognizer.process(InputImage.fromBitmap(bitmap, 0)).awaitTask()
        val blocks = text.textBlocks.mapNotNull { b ->
            OcrBlock(
                FormulaGuard.units(b.text),
                b.boundingBox?.let { Box.of(it.left, it.top, it.right, it.bottom) }
            )
        }
        val layout = resolveColumns(blocks,bitmap.width,PageLayout.NONE)
        return OcrPageResult(
            layout = layout,
            text = rebuildReadingOrder(blocks, bitmap.width,layout),
            blocks = blocks,
            pageWidth = bitmap.width,
            pageHeight = bitmap.height
        )
    }

    companion object {
        /**
         * 阅读顺序重排。
         *
         * 有版面分析结果时（layout.analyzed == true）用模型给出的栏边界切栏：
         * 这才是准确的做法——旧启发式「块在页宽一半的哪一侧」在真实试卷上错得离谱，
         * 实测某页 60 个文本块里有 25 个被判成跨栏，导致左右两栏正文交错乱序。
         *
         * 没有版面分析时退回旧的双栏启发式（保持兼容：ML Kit 引擎没有版面模型）。
         */
        fun rebuildReadingOrder(
            blocks: List<OcrBlock>,
            pageWidth: Int,
            layout: PageLayout = PageLayout.NONE
        ): String {
            if (blocks.isEmpty()) return ""

            // 页眉里的「第X章」是整章唯一的章号来源；书名和页码仍然丢弃。
            val chapterHeaders = if (layout.noiseBoxes.isEmpty()) emptyList()
            else blocks.filter { b ->
                b.box != null &&
                    LayoutAnalyzer.isNoise(b.box!!, layout) &&
                    LayoutAnalyzer.isChapterHeader(b.text)
            }.sortedWith(compareBy({ it.box!!.top }, { it.box!!.left }))
                .map { it.text.trim() }
                .distinct()
            val headerSet = chapterHeaders.toHashSet()
            val kept = if (layout.noiseBoxes.isEmpty()) blocks
            else blocks.filter { b ->
                b.box == null || (!LayoutAnalyzer.isNoise(b.box!!, layout) && b.text.trim() !in headerSet)
            }
            if (kept.isEmpty()) return chapterHeaders.joinToString("\n")

            if (pageWidth <= 0) return kept.joinToString("\n") { it.text }

            val rows = visualRows(kept)
            val out = mutableListOf<String>()
            val section = mutableListOf<OcrBlock>()
            fun flush() {
                if (section.isEmpty()) return
                val local = if (section.size >= 4 && section.size < kept.size) {
                    val cuts = LayoutAnalyzer.detectGutters(section.mapNotNull { it.box }, pageWidth)
                    layout.copy(columnCuts = cuts, analyzed = true, repairedOptions = false)
                } else layout
                out += orderedByLayout(section, resolveColumns(section, pageWidth, local))
                section.clear()
            }
            var i = 0
            while (i < rows.size) {
                val row = rows[i++]
                val first = row.first().text.trim()
                if (first == "题号" && row.size > 1 || first == "答案" && row.size >= 3 &&
                    row.drop(1).all { answerCell.matches(it.text.trim()) }) {
                    flush()
                    val header = row.joinToString(" ") { it.text }
                    val vertical = "答案" in header
                    // A fully merged header can hide multiple pairs. Split only if all
                    // columns are independently supported by aligned number/answer rows.
                    if (vertical && row.size == 2 && first == "题号" && row.last().text.trim() == "答案") {
                        val recovered = repeatedPairs(rows, i, row)
                        if (recovered != null) {
                            out += recovered
                            i += recovered.size - 1
                            continue
                        }
                    }
                    val table = mutableListOf(header)
                    while (i < rows.size) {
                        val next = rows[i]
                        val cells = next.map { it.text.trim() }
                        if (vertical) {
                            if (cells.size != row.size || cells.size % 2 != 0 ||
                                cells.chunked(2).any { it[0].toIntOrNull() == null || !answerCell.matches(it[1]) }) break
                        } else if (cells.first() != "答案") break
                        if (next.size == row.size && row.size > 1 && next.indices.any { k ->
                            val x = next[k].box!!.centerX
                            row.indices.any { j -> kotlin.math.abs(x - row[j].box!!.centerX) <
                                kotlin.math.abs(x - row[k].box!!.centerX) }
                        }) {
                            // Keep ambiguous cells on separate lines so text binding cannot silently zip them.
                            table += cells.joinToString("\n")
                            i++
                            break
                        }
                        table += cells.joinToString(" ")
                        i++
                        if (!vertical) break
                    }
                    val raw = table.joinToString("\n")
                    // Preserve the header for validation across page boundaries and unlabelled grids.
                    out += raw
                } else if (row.size == 1 && (row.single().box!!.width >= pageWidth * .72 ||
                        com.examhelper.shua.data.parse.AnswerSheet.isRegionStart(first) ||
                        LayoutAnalyzer.isChapterHeader(first) && kotlin.math.abs(row.single().box!!.centerX - pageWidth/2) < pageWidth/8)) {
                    flush()
                    out += first
                } else section.addAll(row)
            }
            flush()
            out.addAll(kept.filter { it.box == null }.map { it.text })
            return prependChapterHeaders(chapterHeaders, out.joinToString("\n"))
        }

        private fun repeatedPairs(rows: List<List<OcrBlock>>, start: Int, header: List<OcrBlock>): List<String>? {
            val anchors = rows.getOrNull(start) ?: return null
            if (anchors.size !in 4..16 || anchors.size % 2 != 0) return null
            fun aligned(a: OcrBlock, b: OcrBlock) = kotlin.math.abs(a.box!!.centerX - b.box!!.centerX) <=
                maxOf(a.box.height, b.box.height)
            if (!header.indices.all { aligned(header[it], anchors[it]) }) return null
            val table = mutableListOf(List(anchors.size / 2) { "题号 答案" }.joinToString(" "))
            for (k in start until rows.size) {
                val row = rows[k]
                if (row.none { it.text.trim().toIntOrNull() != null }) break
                if (row.size != anchors.size || !row.indices.all { aligned(row[it], anchors[it]) }) return null
                if (row.chunked(2).any { it[0].text.trim().toIntOrNull() == null ||
                        !answerCell.matches(it[1].text.trim()) }) return null
                table += row.joinToString(" ") { it.text.trim() }
            }
            if (table.size < 3) return null
            val pairs = mutableListOf<Pair<Int,String>>()
            com.examhelper.shua.data.parse.AnswerGrid.normalize(table.joinToString("\n"), pairs)
            return table.takeIf { pairs.size == (table.size-1) * anchors.size / 2 &&
                pairs.zipWithNext().all { (a,b) -> a.first+1 == b.first } }
        }

        private val answerCell = Regex("""[A-H]{1,8}|正确|错误|对|错""")

        private val stem = Regex("""^\s*[（(]?\d{1,4}\s*[.)）．、]""")
        private val label = Regex("""(?:^|\s|(?<=[\d\u4e00-\u9fff]))([A-F])\s*(?:[.．、:：)）]|(?=\d|[\u4e00-\u9fff]))""")

        // 空白带有可能落在同行的 C 和 D 之间。右侧存在独立题目时优先保留栏序。
        internal fun resolveColumns(blocks:List<OcrBlock>, width:Int, layout:PageLayout):PageLayout {
            if (layout.repairedOptions) return layout
            val cuts = LayoutAnalyzer.threeColumnCuts(blocks.mapNotNull { it.box }, width)
            if (cuts.size == 2) {
                val triple = layout.copy(columnCuts = cuts)
                val numbers = blocks.filter { it.box != null }.sortedBy { it.box!!.top }
                    .groupBy { LayoutAnalyzer.columnOf(it.box!!, triple) }
                    .toSortedMap().values.map { column ->
                        column.mapNotNull { stem.find(it.text)?.value?.filter(Char::isDigit)?.toIntOrNull() }
                    }
                if (numbers.size == 3 && numbers.all { it.size >= 2 } &&
                    numbers.flatten().zipWithNext().all { (a, b) -> b == a + 1 }) return triple
            }
            val proposed = if (layout.analyzed) layout.columnCuts
                else LayoutAnalyzer.detectGutters(blocks.mapNotNull { it.box }, width)
            // 通栏选项或题干会填平投影。只有两侧各有独立连续题号才重建被遮住的栏缝。
            val recovered = numberedGutter(blocks, width)
            val candidate = layout.copy(columnCuts=if (recovered!=null) listOf(recovered) else proposed)
            if (recovered!=null) return candidate
            val cut = proposed.singleOrNull() ?: return candidate
            val right = blocks.filter { (it.box?.left ?: -1) >= cut }
            if (right.any { stem.containsMatchIn(it.text) }) return candidate
            val left = blocks.filter { (it.box?.right ?: Int.MAX_VALUE) <= cut }
            val options = right.mapNotNull { block ->
                val first = label.find(block.text.trim())?.takeIf { it.range.first == 0 }
                first?.let { block to it.groupValues[1].single() }
            }
            if (options.size < 2 || options.size * 3 < right.size * 2 || options.any { it.second == 'A' })
                return candidate
            val continuations = options.count { (block, letter) ->
                left.any { other ->
                    sameLine(block.box!!,other.box!!) &&
                        label.findAll(other.text.trim()).any { it.groupValues[1].single() == letter-1 }
                }
            }
            return if (continuations >= 2 && continuations * 3 >= options.size * 2)
                candidate.copy(columnCuts=emptyList(), repairedOptions=true)
            else candidate
        }

        private fun prependChapterHeaders(headers: List<String>, body: String): String =
            (headers + body.takeIf { it.isNotBlank() }).filterNotNull().joinToString("\n")

        private fun numberedGutter(blocks:List<OcrBlock>, width:Int): Int? {
            val numbered = blocks.mapNotNull { b ->
                val rect = b.box ?: return@mapNotNull null
                val number = stem.find(b.text)?.value?.filter { it.isDigit() }?.toIntOrNull()
                    ?: return@mapNotNull null
                number to rect
            }.sortedBy { it.second.top }
            val left = numbered.filter { it.second.left < width * .25 && it.second.right < width * .55 }
            val right = numbered.filter { it.second.left in (width * .41).toInt()..(width * .68).toInt() }
            if (left.size < 2 || right.size < 2) return null
            val boundary = right.minOf { it.second.left }
            val parallel = left.filter { (_,r) -> r.right < boundary && r.centerY in
                (right.first().second.top-r.height*4)..(right.last().second.bottom+r.height*4) }
            if (parallel.size < 2 || parallel.last().first >= right.first().first) return null
            if (listOf(parallel,right).any { col -> col.zipWithNext().any { (a,b) -> a.first>=b.first } }) return null
            val gap = boundary - parallel.maxOf { it.second.right }
            if (gap < width*.015) return null
            // 栏内短题干不代表该栏很窄，尽量在右栏起点的左侧留一个小边距。
            return boundary - minOf(gap/2, width/35)
        }

        /** 通栏内容按纵向位置划分区段，每段独立从左向右读栏。 */
        private fun orderedByLayout(blocks: List<OcrBlock>, layout: PageLayout): String {
            if (layout.columnCuts.isEmpty()) return sortByLines(blocks).joinToString("\n") { it.text }
            val out = mutableListOf<String>()
            val columns = List(layout.columnCount) { mutableListOf<OcrBlock>() }
            fun flush() {
                for (column in columns) {
                    out.addAll(column.map { it.text })
                    column.clear()
                }
            }
            for (row in visualRows(blocks)) {
                val spanning = row.any {
                    val box = it.box!!
                    LayoutAnalyzer.columnAt(box.left,layout) != LayoutAnalyzer.columnAt(box.right-1,layout)
                }
                val positions = row.map { LayoutAnalyzer.columnOf(it.box!!,layout) }
                val labels = row.flatMap { b -> label.findAll(b.text).map { it.groupValues[1].single() } }
                val across = positions.distinct().size>1 && labels.size>=3 &&
                    labels.first()=='A' && labels.zipWithNext().all { (a,b) -> b==a+1 } &&
                    row.none { stem.containsMatchIn(it.text) }
                if (spanning || across) {
                    flush()
                    out.addAll(row.map { it.text })
                } else {
                    row.forEachIndexed { i,block -> columns[positions[i]].add(block) }
                }
            }
            flush()
            out.addAll(blocks.filter { it.box==null }.map { it.text })
            return out.joinToString("\n")
        }

        /**
         * 行聚类排序：先把块聚成"视觉行"，行内按 left 从左到右，行间按 top 从上到下。
         *
         * 修复的 bug：同一行并排的两个选项（如 "A. 支气管哮喘    B. 高血压"）在 OCR 结果里
         * 每块 top 常有 1~2px 抖动，若直接用 compareBy(top, left) 全量排序，会退化成
         * "B. 高血压 / A. 支气管哮喘" 这种按列优先的错乱，导致选项内容与答案字母错位。
         */
        private fun sortByLines(blocks: List<OcrBlock>): List<OcrBlock> {
            return visualRows(blocks).flatten() + blocks.filter { it.box==null }
        }

        internal fun visualRows(blocks: List<OcrBlock>): List<List<OcrBlock>> {
            val withBox = blocks.filter { it.box != null }
            val rows = mutableListOf<MutableList<OcrBlock>>()
            for (b in withBox.sortedBy { it.box!!.centerY }) {
                val box = b.box!!
                val row = rows.firstOrNull { r -> r.any { sameLine(it.box!!, box) } }
                if (row != null) row.add(b) else rows.add(mutableListOf(b))
            }
            return rows.sortedBy { r -> r.minOf { it.box!!.top } }
                .map { r -> r.sortedBy { it.box!!.left } }
        }

        /** 两块视为同一行：纵向重叠超过较矮者高度的一半 */
        private fun sameLine(a: Box, b: Box): Boolean {
            val overlap = minOf(a.bottom, b.bottom) - maxOf(a.top, b.top)
            if (overlap <= 0) return false
            return overlap.toFloat() >= minOf(a.height, b.height) * 0.5f
        }
    }
}
