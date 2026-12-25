package com.examhelper.shua.data.pdf

import com.examhelper.shua.data.db.KnowledgeBase
import com.examhelper.shua.data.db.KnowledgeLink
import com.examhelper.shua.data.db.KnowledgeNode
import com.examhelper.shua.data.knowledge.KnowledgeStyles
import com.examhelper.shua.data.model.JsonCodec
import com.examhelper.shua.data.model.PdfAnswerMode
import com.examhelper.shua.data.model.PdfAnswerPlacement
import com.examhelper.shua.data.model.PdfExportOptions
import com.examhelper.shua.data.model.PdfQuestion
import com.examhelper.shua.data.model.WrongBookExport
import com.examhelper.shua.data.repo.KnowledgeRepository
import com.examhelper.shua.ui.theme.Latex
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType0Font
import java.io.ByteArrayOutputStream
import java.io.InputStream
import kotlin.math.max

/** 错题本、题库与知识库大纲共用的 PDF 排版器；内置删减字库缺字降级、中文避头标点、Markdown 表格与 LaTeX 公式渲染。 */
object WrongBookPdfRenderer {
    internal const val TOP_MARGIN = 76.34647f
    private const val SIDE_MARGIN = 48f
    private const val BOTTOM_MARGIN = 48f
    private const val HEADER_Y = 36f
    private const val FOOTER_Y = 22f
    private const val TITLE_SIZE = 20f
    private const val BODY_SIZE = 12f
    private const val LINE_GAP = 5f

    /** 中文与西文避头标点（不应孤立落在行首）。 */
    private val NO_LINE_START_PUNCT: Set<Int> = setOf(
        '，', '。', '！', '？', '；', '：', '、', '）', '》', '】', '」', '』', '”', '’', '·',
        ',', '.', '!', '?', ';', ':', ')', ']', '}', '%', '‰', '—', '…'
    ).map { it.code }.toSet()

    private val TABLE_SEP_RE = Regex("""^\s*\|?[\s:|-]+\|?\s*$""")
    private val HEADING_RE = Regex("""^\s*(#{1,6})\s+(.+)$""")
    private val BULLET_RE = Regex("""^\s*[-*+]\s+(.+)$""")
    private val ORDERED_RE = Regex("""^\s*(\d+[.、)])\s+(.+)$""")
    private val FENCE_RE = Regex("""^\s*(```|~~~).*$""")
    private val BOLD_SPAN_RE = Regex("""(\*\*|__)(.+?)\1""")
    private val ITALIC_SPAN_RE = Regex("""(?<!\*)\*([^*\n]+)\*(?!\*)""")
    private val CODE_SPAN_RE = Regex("""`([^`\n]+)`""")
    private val LINK_SPAN_RE = Regex("""\[([^\]]+)]\([^)]*\)""")
    private val TAG_SPAN_RE = Regex("""</?[A-Za-z][^>]*>""")

    private val SYMBOL_FALLBACKS: Map<Int, String> = mapOf(
        '\u2022'.code to "·", // •
        '\u25CF'.code to "·", // ●
        '\u25CB'.code to "o", // ○
        '\u25AA'.code to "-", // ▪
        '\u25B8'.code to ">", // ▸
        '\u25B6'.code to ">", // ▶
        '\u2713'.code to "√", // ✓
        '\u2714'.code to "√", // ✔
        '\u2717'.code to "×", // ✗
        '\u2718'.code to "×", // ✘
        '\u2605'.code to "*", // ★
        '\u2606'.code to "*", // ☆
        '\u2014'.code to "-", // —
        '\u2013'.code to "-", // –
        '\u2026'.code to "...", // …
        '\u2190'.code to "<-", // ←
        '\u2194'.code to "<->", // ↔
        '\u21D2'.code to "->", // ⇒
        '\u21D4'.code to "<->", // ⇔
        '\u2208'.code to "in", // ∈
        '\u2209'.code to "not in", // ∉
        '\u2282'.code to "sub", // ⊂
        '\u2200'.code to "for all", // ∀
        '\u2203'.code to "exists", // ∃
        '\u221E'.code to "inf", // ∞
        '\u2248'.code to "≈", // ≈
        '\u2260'.code to "!=", // ≠
        '⩽'.code to "≤",
        '⩾'.code to "≥",
        '≦'.code to "≤",
        '≧'.code to "≥",
        'ϵ'.code to "ε",
        'ϕ'.code to "φ",
        '\u2211'.code to "Σ", // ∑
        '\u220F'.code to "Π", // ∏
        '\u222B'.code to "∫", // ∫
        '\u2202'.code to "∂", // ∂
        '\u2205'.code to "Ø", // ∅
        '\u2103'.code to "°C", // ℃
        '\u2109'.code to "°F", // ℉
        '\u00B2'.code to "^2", // ²
        '\u00B3'.code to "^3", // ³
        '\u00B9'.code to "^1", // ¹
        '\u207B'.code to "-", // ⁻
        '\u207A'.code to "+"  // ⁺
    )

    internal sealed class OutlineBlock {
        data class SubHeading(val level: Int, val text: String) : OutlineBlock()
        data class Paragraph(val text: String) : OutlineBlock()
        data class ListItem(val marker: String, val text: String) : OutlineBlock()
        data class Quote(val text: String) : OutlineBlock()
        data class Table(val headers: List<String>, val rows: List<List<String>>) : OutlineBlock()
        data class MathBlock(val math: String) : OutlineBlock()
    }

    internal data class StyledSegment(
        val text: String,
        val bold: Boolean = false,
        val scriptOffset: Float = 0f,
        val scale: Float = 1f
    )

    /** 解析 Markdown 正文为段落、列表、引用、小标题、真表格与独立行间公式块。 */
    internal fun parseMarkdownBlocks(raw: String): List<OutlineBlock> {
        val lines = raw.replace("\r\n", "\n").lines()
        val out = mutableListOf<OutlineBlock>()
        val paraBuf = StringBuilder()
        var inFence = false
        var i = 0

        fun flushParagraph() {
            val text = paraBuf.toString().trim()
            if (text.isNotEmpty()) out += OutlineBlock.Paragraph(text)
            paraBuf.setLength(0)
        }

        while (i < lines.size) {
            val line = lines[i]
            val trimmed = line.trim()

            if (FENCE_RE.matches(line)) {
                flushParagraph()
                inFence = !inFence
                i++
                continue
            }
            if (inFence) {
                if (trimmed.isNotEmpty()) out += OutlineBlock.Quote(line.trimEnd())
                i++
                continue
            }

            // 独立行间公式块：$$...$$ 或 \[...\]（单行或多行）
            if (trimmed.startsWith("$$") || trimmed.startsWith("\\[")) {
                flushParagraph()
                val isBracket = trimmed.startsWith("\\[")
                val openLen = 2
                val closeTok = if (isBracket) "\\]" else "$$"
                val afterOpen = trimmed.substring(openLen)
                val sameLineClose = afterOpen.indexOf(closeTok)
                if (sameLineClose >= 0) {
                    val math = afterOpen.substring(0, sameLineClose).trim()
                    if (math.isNotEmpty()) out += OutlineBlock.MathBlock(math)
                    val trailing = afterOpen.substring(sameLineClose + closeTok.length).trim()
                    if (trailing.isNotEmpty()) out += OutlineBlock.Paragraph(trailing)
                    i++
                } else {
                    val buf = StringBuilder()
                    if (afterOpen.isNotBlank()) buf.appendLine(afterOpen)
                    i++
                    while (i < lines.size) {
                        val cur = lines[i]
                        val closeIdx = cur.indexOf(closeTok)
                        if (closeIdx >= 0) {
                            val before = cur.substring(0, closeIdx)
                            if (before.isNotBlank()) buf.append(before)
                            i++
                            break
                        }
                        buf.appendLine(cur)
                        i++
                    }
                    val math = buf.toString().trim()
                    if (math.isNotEmpty()) out += OutlineBlock.MathBlock(math)
                }
                continue
            }

            // Markdown 表格：当前行含 | 且下一行为分隔线 |---|---|
            if (line.contains('|') && i + 1 < lines.size && TABLE_SEP_RE.matches(lines[i + 1]) && lines[i + 1].contains('-')) {
                flushParagraph()
                val headers = splitTableRow(line)
                i += 2
                val rows = mutableListOf<List<String>>()
                while (i < lines.size && lines[i].contains('|') && lines[i].trim().isNotEmpty()) {
                    if (!TABLE_SEP_RE.matches(lines[i])) {
                        rows += splitTableRow(lines[i])
                    }
                    i++
                }
                if (headers.isNotEmpty()) {
                    val colCount = max(headers.size, rows.maxOfOrNull { it.size } ?: 0)
                    val normHeader = List(colCount) { idx -> headers.getOrElse(idx) { "" } }
                    val normRows = rows.map { r -> List(colCount) { idx -> r.getOrElse(idx) { "" } } }
                    out += OutlineBlock.Table(normHeader, normRows)
                }
                continue
            }

            if (trimmed.isEmpty()) {
                flushParagraph()
                i++
                continue
            }

            val hMatch = HEADING_RE.matchEntire(line)
            if (hMatch != null) {
                flushParagraph()
                out += OutlineBlock.SubHeading(hMatch.groupValues[1].length, hMatch.groupValues[2].trim())
                i++
                continue
            }

            if (trimmed.startsWith(">")) {
                flushParagraph()
                val quoteLines = mutableListOf<String>()
                while (i < lines.size && lines[i].trim().startsWith(">")) {
                    quoteLines += lines[i].trim().removePrefix(">").trim()
                    i++
                }
                val qText = quoteLines.filter { it.isNotEmpty() }.joinToString(" ")
                if (qText.isNotEmpty()) out += OutlineBlock.Quote(qText)
                continue
            }

            val bMatch = BULLET_RE.matchEntire(line)
            if (bMatch != null) {
                flushParagraph()
                out += OutlineBlock.ListItem("•", bMatch.groupValues[1].trim())
                i++
                continue
            }

            val oMatch = ORDERED_RE.matchEntire(line)
            if (oMatch != null) {
                flushParagraph()
                out += OutlineBlock.ListItem(oMatch.groupValues[1], oMatch.groupValues[2].trim())
                i++
                continue
            }

            if (paraBuf.isNotEmpty()) {
                val lastChar = paraBuf[paraBuf.length - 1]
                val firstChar = trimmed.first()
                if (lastChar.code < 128 && firstChar.code < 128) paraBuf.append(' ')
            }
            paraBuf.append(trimmed)
            i++
        }
        flushParagraph()
        return out
    }

    private fun splitTableRow(raw: String): List<String> {
        val t = raw.trim().removePrefix("|").removeSuffix("|")
        return t.split('|').map { it.trim() }
    }

    /** 清理 Markdown 行内语法并解析行内 LaTeX（保留 `**加粗**` 与上下标偏移）。 */
    internal fun parseInlineSegments(raw: String, forceBold: Boolean = false): List<StyledSegment> {
        val cleaned = raw
            .replace(LINK_SPAN_RE, "$1")
            .replace(CODE_SPAN_RE, "$1")
            .replace(TAG_SPAN_RE, "")
            .replace(ITALIC_SPAN_RE, "$1")

        val baseSpans = mutableListOf<Pair<String, Boolean>>()
        if (forceBold) {
            baseSpans += cleaned.replace(BOLD_SPAN_RE, "$2") to true
        } else {
            var cursor = 0
            BOLD_SPAN_RE.findAll(cleaned).forEach { m ->
                if (m.range.first > cursor) {
                    baseSpans += cleaned.substring(cursor, m.range.first) to false
                }
                baseSpans += m.groupValues[2] to true
                cursor = m.range.last + 1
            }
            if (cursor < cleaned.length) {
                baseSpans += cleaned.substring(cursor) to false
            }
        }

        val out = mutableListOf<StyledSegment>()
        baseSpans.forEach { (chunk, bold) ->
            if (chunk.isEmpty()) return@forEach
            Latex.parseInlineMixed(chunk).forEach { span ->
                if (span.text.isNotEmpty()) {
                    out += StyledSegment(
                        text = span.text,
                        bold = bold,
                        scriptOffset = span.scriptOffset,
                        scale = span.scale
                    )
                }
            }
        }
        return out.ifEmpty { listOf(StyledSegment("", bold = forceBold)) }
    }

    fun render(
        title: String,
        bankName: String,
        export: WrongBookExport,
        options: PdfExportOptions,
        sansFont: InputStream,
        serifFont: InputStream,
        notice: String? = null
    ): ByteArray {
        require(export.questions.isNotEmpty()) { "没有可导出的错题" }
        return PDDocument().use { doc ->
            val sans = PDType0Font.load(doc, sansFont)
            val serif = PDType0Font.load(doc, serifFont)
            val writer = Writer(doc, sans, serif, title, bankName, notice)
            writer.newQuestionPage(firstPage = true)

            export.questions.forEachIndexed { i, q ->
                writer.renderMixedText(
                    raw = "${i + 1}. ${q.stem}",
                    forceBold = true,
                    size = BODY_SIZE,
                    lineHeight = BODY_SIZE + LINE_GAP,
                    indent = 0f,
                    allowDisplayMath = true
                )
                q.imagePaths.forEach { imgPath -> writer.drawImage(imgPath) }
                q.options.forEach { opt ->
                    writer.renderMixedText(
                        raw = opt,
                        forceBold = false,
                        size = BODY_SIZE,
                        lineHeight = BODY_SIZE + LINE_GAP,
                        indent = 0f,
                        allowDisplayMath = false
                    )
                }
                if (options.includeAnswers && options.placement == PdfAnswerPlacement.AFTER_EACH) {
                    val ansText = q.answer?.takeIf { it.isNotBlank() } ?: "无"
                    writer.renderMixedText(
                        raw = "【答案】$ansText",
                        forceBold = false,
                        size = BODY_SIZE,
                        lineHeight = BODY_SIZE + LINE_GAP,
                        indent = 0f,
                        allowDisplayMath = false
                    )
                    if (options.mode != PdfAnswerMode.ANSWER_ONLY) {
                        val analysis = analysisFor(q, options.mode)
                        if (analysis.isNullOrBlank()) {
                            writer.line("【解析】无")
                        } else {
                            writer.renderMarkdownOrMath(
                                prefix = "【解析】",
                                raw = analysis,
                                size = BODY_SIZE,
                                lineHeight = BODY_SIZE + LINE_GAP,
                                indent = 0f
                            )
                        }
                    }
                }
                writer.space(8f)
            }

            if (options.includeAnswers && options.placement == PdfAnswerPlacement.AT_END) {
                writer.newAnswerPage()
                writer.heading("答案与解析")
                export.questions.forEachIndexed { i, q ->
                    val ansText = q.answer?.takeIf { it.isNotBlank() } ?: "无"
                    writer.renderMixedText(
                        raw = "${i + 1}.【答案】$ansText",
                        forceBold = false,
                        size = BODY_SIZE,
                        lineHeight = BODY_SIZE + LINE_GAP,
                        indent = 0f,
                        allowDisplayMath = false
                    )
                    if (options.mode != PdfAnswerMode.ANSWER_ONLY) {
                        val analysis = analysisFor(q, options.mode)
                        if (analysis.isNullOrBlank()) {
                            writer.line("【解析】无")
                        } else {
                            writer.renderMarkdownOrMath(
                                prefix = "【解析】",
                                raw = analysis,
                                size = BODY_SIZE,
                                lineHeight = BODY_SIZE + LINE_GAP,
                                indent = 0f
                            )
                        }
                    }
                    writer.space(6f)
                }
            }
            writer.close()
            ByteArrayOutputStream().use { out ->
                doc.save(out)
                out.toByteArray()
            }
        }
    }

    private fun analysisFor(q: PdfQuestion, mode: PdfAnswerMode): String? = when (mode) {
        PdfAnswerMode.DEEP -> q.analysis?.takeIf { q.deepSolved && it.isNotBlank() }
        PdfAnswerMode.MINIMAL -> q.analysis?.takeIf { q.minimalSolved && it.isNotBlank() }
            ?.replace("\r\n", "\n")
            ?.lineSequence()
            ?.map { it.trim().trimStart('#', '-', '*', ' ') }
            ?.firstOrNull { it.isNotBlank() }
        PdfAnswerMode.ANSWER_ONLY -> null
    }

    /** 导出知识库树状大纲为现代阅读笔记风格 A4 PDF（支持真实表格边框、中文避头标点、加粗与 LaTeX 公式）。 */
    fun renderKnowledgeOutline(
        kb: KnowledgeBase,
        nodes: List<KnowledgeNode>,
        links: List<KnowledgeLink>,
        sansFont: InputStream,
        serifFont: InputStream
    ): ByteArray {
        require(nodes.isNotEmpty()) { "知识库暂无可导出的知识点" }
        val rows = KnowledgeRepository.flattenTree(nodes, emptySet())
        val nodeById = nodes.associateBy { it.id }
        val linksByFrom = links.groupBy { it.fromNodeId }
        val styleLabels = KnowledgeStyles.displayLabel(kb.styleKey, kb.customStylePrompt)
        val metaLine = buildString {
            append("风格：").append(styleLabels)
            append("  ·  共 ").append(nodes.size).append(" 个知识点")
            if (kb.description.isNotBlank()) append("  ·  ").append(kb.description)
        }
        return PDDocument().use { doc ->
            val sans = PDType0Font.load(doc, sansFont)
            val serif = PDType0Font.load(doc, serifFont)
            val writer = Writer(doc, sans, serif, kb.name, kb.name, notice = null)
            writer.newQuestionPage(firstPage = true)
            writer.mutedLine(metaLine, size = 10f)
            writer.space(4f)
            writer.horizontalDivider(indent = 0f, accent = true)
            writer.space(10f)

            rows.forEachIndexed { idx, row ->
                val node = row.node
                val indent = (row.depth.coerceAtMost(4) * 12f)

                when (row.depth) {
                    0 -> {
                        if (idx > 0) writer.space(10f)
                        writer.chapterHeading(node.title)
                    }
                    1 -> {
                        writer.space(6f)
                        writer.sectionHeading(node.title, indent = indent)
                    }
                    else -> {
                        writer.space(4f)
                        writer.itemHeading(node.title, indent = indent)
                    }
                }

                val bodyIndent = if (row.depth == 0) 0f else indent + 6f

                if (!node.summary.isNullOrBlank()) {
                    writer.calloutBlock(
                        prefix = "核心摘要：",
                        text = node.summary.trim(),
                        indent = bodyIndent
                    )
                }

                if (node.contentMarkdown.isNotBlank()) {
                    writer.renderOutlineBlocks(parseMarkdownBlocks(node.contentMarkdown), bodyIndent)
                }

                val keywords = JsonCodec.decodeStringList(node.keywordsJson)
                if (keywords.isNotEmpty()) {
                    writer.mutedLine(
                        "关键词：${keywords.joinToString("  ·  ")}",
                        size = 9.5f,
                        indent = bodyIndent
                    )
                    writer.space(2f)
                }
                val outLinks = linksByFrom[node.id].orEmpty()
                if (outLinks.isNotEmpty()) {
                    val refs = outLinks.mapNotNull { l ->
                        nodeById[l.toNodeId]?.title?.let { target -> "${l.relationLabel}：$target" }
                    }
                    if (refs.isNotEmpty()) {
                        writer.mutedLine(
                            "关联知识点：${refs.joinToString("；")}",
                            size = 9.5f,
                            indent = bodyIndent
                        )
                    }
                }
                writer.space(if (row.depth == 0) 8f else 6f)
            }

            writer.close()
            ByteArrayOutputStream().use { out ->
                doc.save(out)
                out.toByteArray()
            }
        }
    }

    private data class FontRun(
        val font: PDType0Font,
        val text: String,
        val scriptOffset: Float = 0f,
        val scale: Float = 1f
    )

    private data class MeasuredChar(
        val font: PDType0Font,
        val text: String,
        val cp: Int,
        val width: Float,
        val scriptOffset: Float = 0f,
        val scale: Float = 1f
    )

    private class SafeFontResolver(
        private val sans: PDType0Font,
        private val serif: PDType0Font
    ) {
        private val sansCache = HashMap<Int, Boolean>()
        private val serifCache = HashMap<Int, Boolean>()

        private fun canEncode(font: PDType0Font, cp: Int): Boolean {
            val cache = if (font === sans) sansCache else serifCache
            return cache.getOrPut(cp) {
                val ch = String(Character.toChars(cp))
                runCatching {
                    font.encode(ch)
                    font.getStringWidth(ch)
                    true
                }.getOrDefault(false)
            }
        }

        private fun placeholderFor(primary: PDType0Font, secondary: PDType0Font): Pair<PDType0Font, String> {
            val box = '\u25A1'.code // □
            return when {
                canEncode(primary, box) -> primary to "□"
                canEncode(secondary, box) -> secondary to "□"
                canEncode(primary, '?'.code) -> primary to "?"
                canEncode(secondary, '?'.code) -> secondary to "?"
                else -> primary to " "
            }
        }

        /** 将任意 Unicode 文本转为当前字体绝对可编码的 FontRun 列表，杜绝删减字库抛异常。 */
        fun resolveRuns(
            raw: String,
            preferBold: Boolean,
            scriptOffset: Float = 0f,
            scale: Float = 1f
        ): List<FontRun> {
            val primary = if (preferBold) sans else serif
            val secondary = if (preferBold) serif else sans
            val runs = mutableListOf<FontRun>()
            var curFont: PDType0Font? = null
            val curText = StringBuilder()

            fun append(font: PDType0Font, text: String) {
                if (text.isEmpty()) return
                if (curFont !== font) {
                    if (curFont != null && curText.isNotEmpty()) {
                        runs += FontRun(curFont!!, curText.toString(), scriptOffset, scale)
                        curText.setLength(0)
                    }
                    curFont = font
                }
                curText.append(text)
            }

            fun appendStringSafe(str: String): Boolean {
                val pieces = mutableListOf<Pair<PDType0Font, String>>()
                var idx = 0
                while (idx < str.length) {
                    val cp = str.codePointAt(idx)
                    val ch = String(Character.toChars(cp))
                    when {
                        canEncode(primary, cp) -> pieces += primary to ch
                        canEncode(secondary, cp) -> pieces += secondary to ch
                        else -> return false
                    }
                    idx += Character.charCount(cp)
                }
                pieces.forEach { (f, s) -> append(f, s) }
                return true
            }

            var i = 0
            while (i < raw.length) {
                val cp = raw.codePointAt(i)
                i += Character.charCount(cp)
                when (cp) {
                    '\r'.code, '\n'.code, 0x200B, 0x200C, 0x200D, 0xFEFF -> continue
                    '\t'.code -> {
                        appendStringSafe("    ")
                        continue
                    }
                    0x00A0 -> {
                        appendStringSafe(" ")
                        continue
                    }
                }
                if (cp < 0x20) continue

                val ch = String(Character.toChars(cp))
                when {
                    canEncode(primary, cp) -> append(primary, ch)
                    canEncode(secondary, cp) -> append(secondary, ch)
                    else -> {
                        val mapped = SYMBOL_FALLBACKS[cp]
                        if (mapped == null || !appendStringSafe(mapped)) {
                            val (pf, ps) = placeholderFor(primary, secondary)
                            append(pf, ps)
                        }
                    }
                }
            }
            if (curFont != null && curText.isNotEmpty()) {
                runs += FontRun(curFont!!, curText.toString(), scriptOffset, scale)
            }
            return runs
        }

        fun resolveSegments(segments: List<StyledSegment>): List<FontRun> =
            segments.flatMap { seg ->
                resolveRuns(seg.text, preferBold = seg.bold, scriptOffset = seg.scriptOffset, scale = seg.scale)
            }

        fun measureWidth(runs: List<FontRun>, size: Float): Float =
            runs.sumOf { run ->
                runCatching { run.font.getStringWidth(run.text) / 1000.0 * (size * run.scale) }.getOrDefault(0.0)
            }.toFloat()

        fun wrap(raw: String, preferBold: Boolean, size: Float, maxWidth: Float): List<List<FontRun>> =
            wrapRuns(resolveRuns(raw, preferBold), size, maxWidth)

        fun wrapSegments(segments: List<StyledSegment>, size: Float, maxWidth: Float): List<List<FontRun>> =
            wrapRuns(resolveSegments(segments), size, maxWidth)

        /** 按宽度折行并执行中文避头标点保护（不让 ，。！？；：、）》】 孤立出现在行首）。 */
        private fun wrapRuns(resolved: List<FontRun>, size: Float, maxWidth: Float): List<List<FontRun>> {
            if (resolved.isEmpty()) return listOf(emptyList())
            val chars = ArrayList<MeasuredChar>()
            resolved.forEach { run ->
                val effSize = size * run.scale
                var idx = 0
                while (idx < run.text.length) {
                    val cp = run.text.codePointAt(idx)
                    val ch = String(Character.toChars(cp))
                    idx += Character.charCount(cp)
                    val w = runCatching { run.font.getStringWidth(ch) / 1000f * effSize }.getOrDefault(effSize * 0.5f)
                    chars += MeasuredChar(run.font, ch, cp, w, run.scriptOffset, run.scale)
                }
            }
            if (chars.isEmpty()) return listOf(emptyList())

            val lines = mutableListOf<List<FontRun>>()
            var cur = mutableListOf<MeasuredChar>()
            var curW = 0f

            fun commit(items: List<MeasuredChar>) {
                if (items.isEmpty()) return
                val grouped = mutableListOf<FontRun>()
                var f: PDType0Font? = null
                var off = 0f
                var sc = 1f
                val sb = StringBuilder()
                items.forEach { mc ->
                    if (f !== mc.font || off != mc.scriptOffset || sc != mc.scale) {
                        if (f != null && sb.isNotEmpty()) {
                            grouped += FontRun(f!!, sb.toString(), off, sc)
                            sb.setLength(0)
                        }
                        f = mc.font
                        off = mc.scriptOffset
                        sc = mc.scale
                    }
                    sb.append(mc.text)
                }
                if (f != null && sb.isNotEmpty()) grouped += FontRun(f!!, sb.toString(), off, sc)
                lines += grouped
            }

            chars.forEach { mc ->
                if (cur.isNotEmpty() && curW + mc.width > maxWidth) {
                    if (mc.cp in NO_LINE_START_PUNCT && cur.size >= 2 && cur.last().cp !in NO_LINE_START_PUNCT) {
                        val carried = cur.removeAt(cur.lastIndex)
                        commit(cur)
                        cur = mutableListOf(carried, mc)
                        curW = carried.width + mc.width
                    } else {
                        commit(cur)
                        cur = mutableListOf(mc)
                        curW = mc.width
                    }
                } else {
                    cur += mc
                    curW += mc.width
                }
            }
            if (cur.isNotEmpty()) commit(cur)
            return lines.ifEmpty { listOf(emptyList()) }
        }
    }

    /** 2D 数学公式盒子度量（基线位于距顶 ascent、距底 descent 处）。 */
    private data class MathBox(val width: Float, val ascent: Float, val descent: Float) {
        val height: Float get() = ascent + descent
    }

    private class Writer(
        private val doc: PDDocument,
        sans: PDType0Font,
        serif: PDType0Font,
        private val title: String,
        private val bankName: String,
        private val notice: String?
    ) {
        private val resolver = SafeFontResolver(sans, serif)
        private var page: PDPage? = null
        private var stream: PDPageContentStream? = null
        /** 当前排版的顶部游标（PDF 坐标向上递增，任何文字或色块都在 y 以下绘制，杜绝块与文字重叠）。 */
        private var y = 0f

        private fun setInk(s: PDPageContentStream) = s.setNonStrokingColor(0.14f, 0.13f, 0.12f)
        private fun setMutedInk(s: PDPageContentStream) = s.setNonStrokingColor(0.42f, 0.39f, 0.36f)
        private fun setAccentFill(s: PDPageContentStream) = s.setNonStrokingColor(0.85f, 0.47f, 0.34f)
        private fun setTableHeaderFill(s: PDPageContentStream) = s.setNonStrokingColor(0.955f, 0.942f, 0.922f)
        private fun setTableZebraFill(s: PDPageContentStream) = s.setNonStrokingColor(0.985f, 0.980f, 0.970f)
        private fun setCalloutFill(s: PDPageContentStream) = s.setNonStrokingColor(0.975f, 0.962f, 0.948f)
        private fun setMathBgFill(s: PDPageContentStream) = s.setNonStrokingColor(0.980f, 0.974f, 0.964f)
        private fun setBorderStroke(s: PDPageContentStream) = s.setStrokingColor(0.78f, 0.75f, 0.70f)
        private fun setAccentStroke(s: PDPageContentStream) = s.setStrokingColor(0.85f, 0.47f, 0.34f)
        private fun setInkStroke(s: PDPageContentStream) = s.setStrokingColor(0.14f, 0.13f, 0.12f)

        fun newQuestionPage(firstPage: Boolean = false) = newPage(firstPage, title)

        fun newAnswerPage() = newPage(firstPage = false, pageTitle = "答案与解析")

        private fun newPage(firstPage: Boolean, pageTitle: String) {
            closeStream()
            page = PDPage(PDRectangle.A4).also { doc.addPage(it) }
            stream = PDPageContentStream(doc, page)
            y = page!!.mediaBox.height - TOP_MARGIN
            if (firstPage) title(pageTitle) else header()
            notice?.takeIf { it.isNotBlank() }?.let { line(it) }
            footer(doc.numberOfPages)
        }

        private fun drawRuns(runs: List<FontRun>, size: Float, x: Float, baselineY: Float, muted: Boolean = false) {
            if (runs.isEmpty()) return
            withStream { s ->
                if (muted) setMutedInk(s) else setInk(s)
                var curX = x
                runs.forEach { run ->
                    val runSize = size * run.scale
                    val runY = baselineY + size * run.scriptOffset
                    s.beginText()
                    s.setFont(run.font, runSize)
                    s.newLineAtOffset(curX, runY)
                    s.showText(run.text)
                    s.endText()
                    curX += runCatching { run.font.getStringWidth(run.text) / 1000f * runSize }.getOrDefault(0f)
                }
            }
        }

        private fun title(text: String) {
            val maxW = page!!.mediaBox.width - SIDE_MARGIN * 2
            val lines = resolver.wrapSegments(parseInlineSegments(text, forceBold = true), TITLE_SIZE, maxW)
            lines.forEach { runs ->
                drawRuns(runs, TITLE_SIZE, SIDE_MARGIN, y - TITLE_SIZE * 0.85f)
                y -= TITLE_SIZE + 8f
            }
            y -= 8f
        }

        private fun header() {
            if (bankName.isBlank()) return
            val runs = resolver.resolveSegments(parseInlineSegments(bankName, forceBold = true))
            drawRuns(runs, 9f, SIDE_MARGIN, page!!.mediaBox.height - HEADER_Y, muted = true)
        }

        private fun footer(pageNumber: Int) {
            val runs = resolver.resolveRuns(pageNumber.toString(), preferBold = false)
            val width = resolver.measureWidth(runs, 9f)
            drawRuns(runs, 9f, (page!!.mediaBox.width - width) / 2f, FOOTER_Y, muted = true)
        }

        fun heading(text: String) = line(text, bold = true)

        fun line(text: String, bold: Boolean = false, size: Float = BODY_SIZE, indent: Float = 0f) {
            val lineHeight = size + LINE_GAP
            if (text.isBlank()) {
                y -= lineHeight
                return
            }
            val startX = SIDE_MARGIN + indent
            val maxW = (page!!.mediaBox.width - SIDE_MARGIN - startX).coerceAtLeast(120f)
            val lines = resolver.wrapSegments(parseInlineSegments(text, forceBold = bold), size, maxW)
            lines.forEach { part ->
                ensureSpace(lineHeight)
                drawRuns(part, size, startX, y - size * 0.85f)
                y -= lineHeight
            }
        }

        /** 渲染混排文本（自动识别行间 `$$...$$` / `\[...\]` 与行内 `$...$` / `\(...\)`）。 */
        fun renderMixedText(
            raw: String,
            forceBold: Boolean,
            size: Float,
            lineHeight: Float,
            indent: Float,
            allowDisplayMath: Boolean
        ) {
            raw.replace("\r\n", "\n").lines().forEach { oneLine ->
                if (oneLine.isBlank()) {
                    y -= lineHeight * 0.6f
                    return@forEach
                }
                val pieces = Latex.splitTextAndMath(oneLine, allowDisplay = allowDisplayMath)
                pieces.forEach { piece ->
                    when (piece) {
                        is Latex.TextPiece.Inline -> {
                            val t = piece.text.trim()
                            if (t.isNotEmpty()) {
                                richLine(
                                    segments = parseInlineSegments(t, forceBold = forceBold),
                                    size = size,
                                    lineHeight = lineHeight,
                                    indent = indent
                                )
                            }
                        }
                        is Latex.TextPiece.Display -> {
                            drawMathBlock(piece.math, indent = indent, baseSize = (size * 1.05f).coerceIn(10.5f, 13f))
                        }
                    }
                }
            }
        }

        /** 用于题库/错题本解析区：保留 Markdown 表格、列表、引用与行内/行间 LaTeX。 */
        fun renderMarkdownOrMath(
            prefix: String,
            raw: String,
            size: Float,
            lineHeight: Float,
            indent: Float
        ) {
            val blocks = parseMarkdownBlocks(raw)
            if (blocks.isEmpty()) {
                line("${prefix}无", size = size, indent = indent)
                return
            }
            var prefixConsumed = prefix.isEmpty()
            blocks.forEach { block ->
                val pfx = if (!prefixConsumed) {
                    prefixConsumed = true
                    prefix
                } else ""
                when (block) {
                    is OutlineBlock.Paragraph -> renderMixedText(
                        raw = pfx + block.text,
                        forceBold = false,
                        size = size,
                        lineHeight = lineHeight,
                        indent = indent,
                        allowDisplayMath = true
                    )
                    is OutlineBlock.SubHeading -> {
                        if (pfx.isNotEmpty()) line(pfx, size = size, indent = indent)
                        richLine(parseInlineSegments(block.text, forceBold = true), size = size, lineHeight = lineHeight, indent = indent)
                    }
                    is OutlineBlock.ListItem -> {
                        if (pfx.isNotEmpty()) line(pfx, size = size, indent = indent)
                        hangingListItem(block.marker, parseInlineSegments(block.text), size = size, lineHeight = lineHeight, indent = indent + 4f)
                    }
                    is OutlineBlock.Quote -> {
                        if (pfx.isNotEmpty()) line(pfx, size = size, indent = indent)
                        calloutBlock("", block.text, indent = indent, accent = false)
                    }
                    is OutlineBlock.Table -> {
                        if (pfx.isNotEmpty()) line(pfx, size = size, indent = indent)
                        space(3f)
                        drawTable(block.headers, block.rows, indent = indent)
                    }
                    is OutlineBlock.MathBlock -> {
                        if (pfx.isNotEmpty()) line(pfx, size = size, indent = indent)
                        drawMathBlock(block.math, indent = indent, baseSize = size)
                    }
                }
            }
        }

        fun renderOutlineBlocks(blocks: List<OutlineBlock>, bodyIndent: Float) {
            blocks.forEach { block ->
                when (block) {
                    is OutlineBlock.SubHeading -> {
                        space(4f)
                        richLine(
                            segments = parseInlineSegments(block.text, forceBold = true),
                            size = if (block.level <= 2) 11.8f else 11f,
                            lineHeight = 18f,
                            indent = bodyIndent
                        )
                        space(3f)
                    }
                    is OutlineBlock.Paragraph -> {
                        renderMixedText(
                            raw = block.text,
                            forceBold = false,
                            size = 10.8f,
                            lineHeight = 17.5f,
                            indent = bodyIndent,
                            allowDisplayMath = true
                        )
                        space(5f)
                    }
                    is OutlineBlock.ListItem -> {
                        hangingListItem(
                            marker = block.marker,
                            segments = parseInlineSegments(block.text),
                            size = 10.8f,
                            lineHeight = 17.2f,
                            indent = bodyIndent + 4f
                        )
                        space(3f)
                    }
                    is OutlineBlock.Quote -> {
                        calloutBlock(
                            prefix = "",
                            text = block.text,
                            indent = bodyIndent,
                            accent = false
                        )
                    }
                    is OutlineBlock.Table -> {
                        space(4f)
                        drawTable(
                            headers = block.headers,
                            rows = block.rows,
                            indent = bodyIndent
                        )
                        space(6f)
                    }
                    is OutlineBlock.MathBlock -> {
                        space(3f)
                        drawMathBlock(block.math, indent = bodyIndent, baseSize = 11.5f)
                        space(4f)
                    }
                }
            }
        }

        fun mutedLine(text: String, size: Float = 10f, indent: Float = 0f) {
            if (text.isBlank()) return
            val lineHeight = size * 1.52f
            val startX = SIDE_MARGIN + indent
            val maxW = (page!!.mediaBox.width - SIDE_MARGIN - startX).coerceAtLeast(120f)
            val lines = resolver.wrapSegments(parseInlineSegments(text, forceBold = false), size, maxW)
            lines.forEach { part ->
                ensureSpace(lineHeight)
                drawRuns(part, size, startX, y - size * 0.85f, muted = true)
                y -= lineHeight
            }
        }

        fun richLine(
            segments: List<StyledSegment>,
            size: Float = 10.8f,
            lineHeight: Float = size * 1.58f,
            indent: Float = 0f
        ) {
            val startX = SIDE_MARGIN + indent
            val maxW = (page!!.mediaBox.width - SIDE_MARGIN - startX).coerceAtLeast(120f)
            val lines = resolver.wrapSegments(segments, size, maxW)
            lines.forEach { part ->
                ensureSpace(lineHeight)
                drawRuns(part, size, startX, y - size * 0.85f)
                y -= lineHeight
            }
        }

        /** 列表项悬挂缩进：项目符号/序号在左侧固定，续行与正文首字对齐。 */
        fun hangingListItem(
            marker: String,
            segments: List<StyledSegment>,
            size: Float = 10.8f,
            lineHeight: Float = size * 1.58f,
            indent: Float = 0f
        ) {
            val markerRuns = resolver.resolveRuns(marker, preferBold = true)
            val markerW = resolver.measureWidth(markerRuns, size).coerceAtLeast(10f) + 5f
            val markerX = SIDE_MARGIN + indent
            val textX = markerX + markerW
            val maxW = (page!!.mediaBox.width - SIDE_MARGIN - textX).coerceAtLeast(100f)
            val lines = resolver.wrapSegments(segments, size, maxW)
            lines.forEachIndexed { idx, part ->
                ensureSpace(lineHeight)
                val baseline = y - size * 0.85f
                if (idx == 0) {
                    drawRuns(markerRuns, size, markerX, baseline, muted = false)
                }
                drawRuns(part, size, textX, baseline)
                y -= lineHeight
            }
        }

        /** 一级章节标题：左侧暖赤陶色竖条 + 粗体标题 + 底部细分割线（带防孤立标题护栏）。 */
        fun chapterHeading(text: String) {
            val size = 14.5f
            val lineHeight = 21f
            val textX = SIDE_MARGIN + 10f
            val maxW = (page!!.mediaBox.width - SIDE_MARGIN - textX).coerceAtLeast(140f)
            val lines = resolver.wrapSegments(parseInlineSegments(text, forceBold = true), size, maxW)
            val blockHeight = lines.size * lineHeight + 14f
            ensureSpace(blockHeight + 28f)
            val topY = y - 1f
            lines.forEach { part ->
                drawRuns(part, size, textX, y - size * 0.85f)
                y -= lineHeight
            }
            val barBottomY = y + (lineHeight - size) * 0.6f
            withStream { s ->
                setAccentFill(s)
                s.addRect(SIDE_MARGIN, barBottomY, 3.2f, (topY - barBottomY).coerceAtLeast(size))
                s.fill()
            }
            y -= 4f
            horizontalDivider(indent = 0f, accent = false)
            y -= 8f
        }

        /** 二级小节标题 */
        fun sectionHeading(text: String, indent: Float) {
            val size = 12.2f
            val lineHeight = 18.8f
            val dotX = SIDE_MARGIN + indent
            val textX = dotX + 10f
            val maxW = (page!!.mediaBox.width - SIDE_MARGIN - textX).coerceAtLeast(120f)
            val lines = resolver.wrapSegments(parseInlineSegments(text, forceBold = true), size, maxW)
            ensureSpace(lines.size * lineHeight + 24f)
            val firstBaseline = y - size * 0.85f
            withStream { s ->
                setAccentFill(s)
                s.addRect(dotX, firstBaseline + size * 0.22f, 4.2f, 4.2f)
                s.fill()
            }
            lines.forEach { part ->
                drawRuns(part, size, textX, y - size * 0.85f)
                y -= lineHeight
            }
            y -= 4f
        }

        /** 三级及更深子节点标题 */
        fun itemHeading(text: String, indent: Float) {
            val size = 11.2f
            val lineHeight = 17.2f
            val startX = SIDE_MARGIN + indent
            val maxW = (page!!.mediaBox.width - SIDE_MARGIN - startX).coerceAtLeast(120f)
            val lines = resolver.wrapSegments(parseInlineSegments("· $text", forceBold = true), size, maxW)
            ensureSpace(lines.size * lineHeight + 18f)
            lines.forEach { part ->
                drawRuns(part, size, startX, y - size * 0.85f)
                y -= lineHeight
            }
            y -= 3f
        }

        /** 摘要 / 引用块：浅暖纸底 + 左侧细竖线 + 上下充裕留白，绝不与上下文字重叠。 */
        fun calloutBlock(prefix: String, text: String, indent: Float, accent: Boolean = true) {
            val size = 10.3f
            val lineHeight = 16.0f
            val padX = 9f
            val padTop = 7f
            val padBottom = 7f
            val boxX = SIDE_MARGIN + indent
            val boxW = (page!!.mediaBox.width - SIDE_MARGIN - boxX).coerceAtLeast(140f)
            val segs = buildList {
                if (prefix.isNotEmpty()) add(StyledSegment(prefix, bold = true))
                addAll(parseInlineSegments(text))
            }
            val lines = resolver.wrapSegments(segs, size, boxW - padX * 2 - 4f)
            val textBlockH = (lines.size - 1).coerceAtLeast(0) * lineHeight + size * 1.15f
            val boxH = textBlockH + padTop + padBottom
            ensureSpace(boxH + 10f)

            val topY = y
            val bottomY = topY - boxH
            withStream { s ->
                setCalloutFill(s)
                s.addRect(boxX, bottomY, boxW, boxH)
                s.fill()
                if (accent) setAccentFill(s) else s.setNonStrokingColor(0.68f, 0.65f, 0.60f)
                s.addRect(boxX, bottomY, 2.5f, boxH)
                s.fill()
            }
            var lineTop = topY - padTop
            lines.forEach { part ->
                drawRuns(part, size, boxX + padX + 2.5f, lineTop - size * 0.85f)
                lineTop -= lineHeight
            }
            y = bottomY - 10f
        }

        fun horizontalDivider(indent: Float, accent: Boolean) {
            ensureSpace(8f)
            val startX = SIDE_MARGIN + indent
            val endX = page!!.mediaBox.width - SIDE_MARGIN
            val lineY = y - 2f
            withStream { s ->
                if (accent) setAccentStroke(s) else setBorderStroke(s)
                s.setLineWidth(if (accent) 0.9f else 0.5f)
                s.moveTo(startX, lineY)
                s.lineTo(endX, lineY)
                s.stroke()
            }
            y = lineY - 4f
        }

        // ------------------------------------------------------------------
        // 行间 LaTeX 公式：2D 盒模型度量 + 真实 PDF 矢量绘制（分式线/根号线/上下限/矩阵）
        // ------------------------------------------------------------------

        fun drawMathBlock(mathSource: String, indent: Float, baseSize: Float = 11.5f) {
            val trimmed = mathSource.trim()
            if (trimmed.isEmpty()) return
            val nodes = Latex.parseNodes(trimmed)
            if (nodes.isEmpty()) return

            val boxX = SIDE_MARGIN + indent
            val availW = (page!!.mediaBox.width - SIDE_MARGIN - boxX).coerceAtLeast(160f)
            val padX = 12f
            val padY = 8f
            val innerMaxW = (availW - padX * 2).coerceAtLeast(120f)

            val natural = measureSeq(nodes, baseSize)
            val fitSize = if (natural.width > innerMaxW && natural.width > 1f) {
                (baseSize * (innerMaxW / natural.width)).coerceAtLeast(7.2f)
            } else {
                baseSize
            }
            val measured = if (fitSize != baseSize) measureSeq(nodes, fitSize) else natural
            val boxH = measured.height + padY * 2
            ensureSpace(boxH + 10f)

            val topY = y
            val bottomY = topY - boxH
            withStream { s ->
                setMathBgFill(s)
                s.addRect(boxX, bottomY, availW, boxH)
                s.fill()
            }
            val startX = boxX + ((availW - measured.width) / 2f).coerceAtLeast(padX)
            val baselineY = topY - padY - measured.ascent
            drawSeq(nodes, fitSize, startX, baselineY)
            y = bottomY - 9f
        }

        private fun measureSeq(nodes: List<Latex.Node>, size: Float): MathBox {
            if (nodes.isEmpty()) return MathBox(0f, size * 0.8f, size * 0.25f)
            var w = 0f
            var asc = size * 0.78f
            var desc = size * 0.22f
            nodes.forEach { n ->
                val b = measureNode(n, size)
                w += b.width
                if (b.ascent > asc) asc = b.ascent
                if (b.descent > desc) desc = b.descent
            }
            return MathBox(w, asc, desc)
        }

        private fun measureNode(node: Latex.Node, size: Float): MathBox = when (node) {
            is Latex.Node.Txt -> {
                val runs = resolver.resolveRuns(node.text, preferBold = false)
                MathBox(resolver.measureWidth(runs, size), size * 0.82f, size * 0.24f)
            }
            is Latex.Node.Seq -> measureSeq(node.items, size)
            is Latex.Node.Gap -> MathBox(node.em * size, size * 0.7f, size * 0.2f)
            is Latex.Node.Frac -> {
                val subSize = (size * 0.84f).coerceAtLeast(6.8f)
                val numB = measureSeq(node.num, subSize)
                val denB = measureSeq(node.den, subSize)
                val barPad = 3f
                val axis = size * 0.28f
                val gap = 2.4f
                val w = max(numB.width, denB.width) + barPad * 2
                val asc = axis + gap + numB.height
                val desc = (gap + denB.height - axis).coerceAtLeast(size * 0.35f)
                MathBox(w, asc, desc)
            }
            is Latex.Node.Root -> {
                val bodyB = measureSeq(node.body, size)
                val hookW = size * 0.65f
                val idxW = node.index?.let { measureSeq(it, (size * 0.62f).coerceAtLeast(6f)).width + 1.5f } ?: 0f
                val topPad = 2.6f
                MathBox(idxW + hookW + bodyB.width + 2.5f, bodyB.ascent + topPad + 1f, bodyB.descent)
            }
            is Latex.Node.Script -> {
                val baseB = measureSeq(node.base, size)
                val sSize = (size * 0.70f).coerceAtLeast(6.2f)
                val supB = node.sup?.let { measureSeq(it, sSize) }
                val subB = node.sub?.let { measureSeq(it, sSize) }
                val rightW = max(supB?.width ?: 0f, subB?.width ?: 0f)
                val asc = if (supB != null) max(baseB.ascent, size * 0.42f + supB.ascent) else baseB.ascent
                val desc = if (subB != null) max(baseB.descent, size * 0.22f + subB.descent) else baseB.descent
                MathBox(baseB.width + rightW + 1f, asc, desc)
            }
            is Latex.Node.BigOp -> {
                val opSize = size * 1.35f
                val sym = Latex.symbolText(node.name)
                val opW = resolver.measureWidth(resolver.resolveRuns(sym, preferBold = false), opSize)
                val limSize = (size * 0.68f).coerceAtLeast(6.2f)
                val supB = node.sup?.let { measureSeq(it, limSize) }
                val subB = node.sub?.let { measureSeq(it, limSize) }
                val w = max(opW, max(supB?.width ?: 0f, subB?.width ?: 0f)) + 3f
                val opAsc = opSize * 0.72f
                val opDesc = opSize * 0.28f
                val asc = opAsc + (supB?.let { it.height + 1.8f } ?: 0f)
                val desc = opDesc + (subB?.let { it.height + 1.8f } ?: 0f)
                MathBox(w, asc, desc)
            }
            is Latex.Node.Delim -> {
                val bodyB = measureSeq(node.body, size)
                val openW = if (node.open.isEmpty() || node.open == ".") 0f
                else resolver.measureWidth(resolver.resolveRuns(node.open, false), size) + 2f
                val closeW = if (node.close.isEmpty() || node.close == ".") 0f
                else resolver.measureWidth(resolver.resolveRuns(node.close, false), size) + 2f
                MathBox(openW + bodyB.width + closeW, bodyB.ascent, bodyB.descent)
            }
            is Latex.Node.Accent -> {
                val bodyB = measureSeq(node.body, size)
                val extraAsc = if (node.kind != 1) 3.5f else 0f
                val extraDesc = if (node.kind == 1) 3.0f else 0f
                MathBox(bodyB.width + 1f, bodyB.ascent + extraAsc, bodyB.descent + extraDesc)
            }
            is Latex.Node.Env -> {
                val cellSize = (size * 0.90f).coerceAtLeast(7f)
                val colCount = node.rows.maxOfOrNull { it.size } ?: 1
                val colWidths = FloatArray(colCount)
                var totalH = 0f
                node.rows.forEachIndexed { rIdx, row ->
                    var rowH = cellSize * 1.15f
                    row.forEachIndexed { cIdx, cell ->
                        val cb = measureSeq(cell, cellSize)
                        if (cb.width > colWidths[cIdx]) colWidths[cIdx] = cb.width
                        if (cb.height > rowH) rowH = cb.height
                    }
                    totalH += rowH + if (rIdx < node.rows.lastIndex) 4f else 0f
                }
                val colGap = 10f
                val contentW = colWidths.sum() + (colCount - 1).coerceAtLeast(0) * colGap
                val hasLeft = node.kind in setOf(0, 3, 4, 5)
                val hasRight = node.kind in setOf(3, 4, 5)
                val w = contentW + (if (hasLeft) 8f else 0f) + (if (hasRight) 8f else 0f)
                val half = totalH / 2f
                MathBox(w, half + size * 0.28f, (half - size * 0.28f).coerceAtLeast(size * 0.3f))
            }
        }

        private fun drawSeq(nodes: List<Latex.Node>, size: Float, startX: Float, baselineY: Float): Float {
            var x = startX
            nodes.forEach { n ->
                val b = measureNode(n, size)
                drawNode(n, size, x, baselineY, b)
                x += b.width
            }
            return x
        }

        private fun drawNode(node: Latex.Node, size: Float, x: Float, baselineY: Float, box: MathBox) {
            when (node) {
                is Latex.Node.Txt -> {
                    drawRuns(resolver.resolveRuns(node.text, preferBold = false), size, x, baselineY)
                }
                is Latex.Node.Seq -> drawSeq(node.items, size, x, baselineY)
                is Latex.Node.Gap -> Unit
                is Latex.Node.Frac -> {
                    val subSize = (size * 0.84f).coerceAtLeast(6.8f)
                    val numB = measureSeq(node.num, subSize)
                    val denB = measureSeq(node.den, subSize)
                    val axisY = baselineY + size * 0.28f
                    val gap = 2.4f
                    val numX = x + (box.width - numB.width) / 2f
                    val denX = x + (box.width - denB.width) / 2f
                    val numBaseline = axisY + gap + numB.descent
                    val denBaseline = axisY - gap - denB.ascent
                    drawSeq(node.num, subSize, numX, numBaseline)
                    drawSeq(node.den, subSize, denX, denBaseline)
                    withStream { s ->
                        setInkStroke(s)
                        s.setLineWidth(0.6f)
                        s.moveTo(x + 1.5f, axisY)
                        s.lineTo(x + box.width - 1.5f, axisY)
                        s.stroke()
                    }
                }
                is Latex.Node.Root -> {
                    val bodyB = measureSeq(node.body, size)
                    val hookW = size * 0.65f
                    var curX = x
                    node.index?.let { idxNodes ->
                        val idxSize = (size * 0.62f).coerceAtLeast(6f)
                        val idxB = measureSeq(idxNodes, idxSize)
                        drawSeq(idxNodes, idxSize, curX, baselineY + bodyB.ascent * 0.45f)
                        curX += idxB.width + 1.5f
                    }
                    val topBarY = baselineY + bodyB.ascent + 2.2f
                    val botY = baselineY - bodyB.descent * 0.6f
                    val midY = baselineY + bodyB.ascent * 0.38f
                    val bodyStartX = curX + hookW
                    withStream { s ->
                        setInkStroke(s)
                        s.setLineWidth(0.65f)
                        s.moveTo(curX, midY)
                        s.lineTo(curX + hookW * 0.35f, midY)
                        s.lineTo(curX + hookW * 0.62f, botY)
                        s.lineTo(bodyStartX, topBarY)
                        s.lineTo(bodyStartX + bodyB.width + 1.5f, topBarY)
                        s.stroke()
                    }
                    drawSeq(node.body, size, bodyStartX + 1f, baselineY)
                }
                is Latex.Node.Script -> {
                    val baseB = measureSeq(node.base, size)
                    drawSeq(node.base, size, x, baselineY)
                    val sSize = (size * 0.70f).coerceAtLeast(6.2f)
                    val sx = x + baseB.width + 0.5f
                    node.sup?.let { drawSeq(it, sSize, sx, baselineY + size * 0.42f) }
                    node.sub?.let { drawSeq(it, sSize, sx, baselineY - size * 0.22f) }
                }
                is Latex.Node.BigOp -> {
                    val opSize = size * 1.35f
                    val sym = Latex.symbolText(node.name)
                    val opRuns = resolver.resolveRuns(sym, preferBold = false)
                    val opW = resolver.measureWidth(opRuns, opSize)
                    drawRuns(opRuns, opSize, x + (box.width - opW) / 2f, baselineY - size * 0.08f)
                    val limSize = (size * 0.68f).coerceAtLeast(6.2f)
                    node.sup?.let { supNodes ->
                        val supB = measureSeq(supNodes, limSize)
                        val supBaseline = baselineY + opSize * 0.72f + 1.8f + supB.descent
                        drawSeq(supNodes, limSize, x + (box.width - supB.width) / 2f, supBaseline)
                    }
                    node.sub?.let { subNodes ->
                        val subB = measureSeq(subNodes, limSize)
                        val subBaseline = baselineY - opSize * 0.28f - 1.8f - subB.ascent
                        drawSeq(subNodes, limSize, x + (box.width - subB.width) / 2f, subBaseline)
                    }
                }
                is Latex.Node.Delim -> {
                    var curX = x
                    if (node.open.isNotEmpty() && node.open != ".") {
                        val runs = resolver.resolveRuns(node.open, false)
                        drawRuns(runs, size, curX, baselineY)
                        curX += resolver.measureWidth(runs, size) + 2f
                    }
                    curX = drawSeq(node.body, size, curX, baselineY)
                    if (node.close.isNotEmpty() && node.close != ".") {
                        val runs = resolver.resolveRuns(node.close, false)
                        drawRuns(runs, size, curX + 1f, baselineY)
                    }
                }
                is Latex.Node.Accent -> {
                    val bodyB = measureSeq(node.body, size)
                    drawSeq(node.body, size, x + 0.5f, baselineY)
                    withStream { s ->
                        setInkStroke(s)
                        s.setLineWidth(0.55f)
                        when (node.kind) {
                            1 -> { // underline
                                val uy = baselineY - bodyB.descent - 1.5f
                                s.moveTo(x, uy); s.lineTo(x + bodyB.width, uy); s.stroke()
                            }
                            2 -> { // vec arrow
                                val ay = baselineY + bodyB.ascent + 2.0f
                                s.moveTo(x, ay); s.lineTo(x + bodyB.width, ay)
                                s.moveTo(x + bodyB.width - 2.5f, ay + 1.6f)
                                s.lineTo(x + bodyB.width, ay)
                                s.lineTo(x + bodyB.width - 2.5f, ay - 1.6f)
                                s.stroke()
                            }
                            else -> { // overline / bar / hat / dot
                                val oy = baselineY + bodyB.ascent + 2.0f
                                s.moveTo(x + 0.5f, oy); s.lineTo(x + bodyB.width - 0.5f, oy); s.stroke()
                            }
                        }
                    }
                }
                is Latex.Node.Env -> {
                    val cellSize = (size * 0.90f).coerceAtLeast(7f)
                    val colCount = node.rows.maxOfOrNull { it.size } ?: 1
                    val colWidths = FloatArray(colCount)
                    val rowMetrics = node.rows.map { row ->
                        var rAsc = cellSize * 0.8f
                        var rDesc = cellSize * 0.25f
                        row.forEachIndexed { cIdx, cell ->
                            val cb = measureSeq(cell, cellSize)
                            if (cb.width > colWidths[cIdx]) colWidths[cIdx] = cb.width
                            if (cb.ascent > rAsc) rAsc = cb.ascent
                            if (cb.descent > rDesc) rDesc = cb.descent
                        }
                        rAsc to rDesc
                    }
                    val hasLeft = node.kind in setOf(0, 3, 4, 5)
                    val hasRight = node.kind in setOf(3, 4, 5)
                    val topEdge = baselineY + box.ascent
                    val botEdge = baselineY - box.descent
                    withStream { s ->
                        setInkStroke(s)
                        s.setLineWidth(0.75f)
                        if (hasLeft) {
                            val lx = x + 3f
                            s.moveTo(lx, topEdge); s.lineTo(lx, botEdge)
                            if (node.kind == 5 || node.kind == 0) {
                                s.moveTo(lx, topEdge); s.lineTo(lx + 3.5f, topEdge)
                                s.moveTo(lx, botEdge); s.lineTo(lx + 3.5f, botEdge)
                            }
                            s.stroke()
                        }
                        if (hasRight) {
                            val rx = x + box.width - 3f
                            s.moveTo(rx, topEdge); s.lineTo(rx, botEdge)
                            if (node.kind == 5) {
                                s.moveTo(rx, topEdge); s.lineTo(rx - 3.5f, topEdge)
                                s.moveTo(rx, botEdge); s.lineTo(rx - 3.5f, botEdge)
                            }
                            s.stroke()
                        }
                    }
                    val colGap = 10f
                    var curTop = topEdge
                    val contentStartX = x + if (hasLeft) 8f else 0f
                    node.rows.forEachIndexed { rIdx, row ->
                        val (rAsc, rDesc) = rowMetrics[rIdx]
                        val rowBase = curTop - rAsc
                        var cx = contentStartX
                        row.forEachIndexed { cIdx, cell ->
                            drawSeq(cell, cellSize, cx, rowBase)
                            cx += colWidths[cIdx] + colGap
                        }
                        curTop -= (rAsc + rDesc + 4f)
                    }
                }
            }
        }

        /** 真线框 Markdown 表格渲染：淡灰表头底色、细边框、自动列宽分配、单元格折行与跨页自动续表头。 */
        fun drawTable(headers: List<String>, rows: List<List<String>>, indent: Float) {
            val colCount = headers.size
            if (colCount == 0) return
            val tableX = SIDE_MARGIN + indent
            val totalW = (page!!.mediaBox.width - SIDE_MARGIN - tableX).coerceAtLeast(180f)
            val fontSize = 9.6f
            val lineHeight = 14.2f
            val padX = 6f
            val padY = 5.5f

            val minColW = (totalW / colCount * 0.45f).coerceIn(34f, 68f)
            val naturalWidths = FloatArray(colCount) { c ->
                val hW = resolver.measureWidth(resolver.resolveSegments(parseInlineSegments(headers[c], forceBold = true)), fontSize)
                val maxBodyW = rows.maxOfOrNull { r ->
                    resolver.measureWidth(resolver.resolveSegments(parseInlineSegments(r.getOrElse(c) { "" })), fontSize)
                } ?: 0f
                (max(hW, maxBodyW) + padX * 2 + 4f).coerceIn(minColW, totalW * 0.55f)
            }
            val sumNat = naturalWidths.sum().coerceAtLeast(1f)
            val colWidths = FloatArray(colCount) { c ->
                (naturalWidths[c] / sumNat) * totalW
            }

            fun layoutRow(cells: List<String>, isHeader: Boolean): Pair<List<List<List<FontRun>>>, Float> {
                val wrappedCells = List(colCount) { c ->
                    val segs = parseInlineSegments(cells.getOrElse(c) { "" }, forceBold = isHeader)
                    val availW = (colWidths[c] - padX * 2).coerceAtLeast(20f)
                    resolver.wrapSegments(segs, fontSize, availW)
                }
                val maxLines = wrappedCells.maxOfOrNull { it.size }?.coerceAtLeast(1) ?: 1
                val rowH = (maxLines - 1) * lineHeight + fontSize * 1.15f + padY * 2
                return wrappedCells to rowH
            }

            fun drawSingleRow(
                wrappedCells: List<List<List<FontRun>>>,
                rowH: Float,
                isHeader: Boolean,
                zebra: Boolean
            ) {
                val topY = y
                val bottomY = topY - rowH
                withStream { s ->
                    if (isHeader) {
                        setTableHeaderFill(s)
                        s.addRect(tableX, bottomY, totalW, rowH)
                        s.fill()
                    } else if (zebra) {
                        setTableZebraFill(s)
                        s.addRect(tableX, bottomY, totalW, rowH)
                        s.fill()
                    }
                    setBorderStroke(s)
                    s.setLineWidth(0.55f)
                    s.moveTo(tableX, topY)
                    s.lineTo(tableX + totalW, topY)
                    s.moveTo(tableX, bottomY)
                    s.lineTo(tableX + totalW, bottomY)
                    var cx = tableX
                    for (c in 0..colCount) {
                        s.moveTo(cx, topY)
                        s.lineTo(cx, bottomY)
                        if (c < colCount) cx += colWidths[c]
                    }
                    s.stroke()
                }
                var cx = tableX
                for (c in 0 until colCount) {
                    val cellLines = wrappedCells[c]
                    var baselineY = topY - padY - fontSize * 0.85f
                    cellLines.forEach { runs ->
                        drawRuns(runs, fontSize, cx + padX, baselineY)
                        baselineY -= lineHeight
                    }
                    cx += colWidths[c]
                }
                y = bottomY
            }

            val (headerCells, headerH) = layoutRow(headers, isHeader = true)
            val firstRowH = rows.firstOrNull()?.let { layoutRow(it, isHeader = false).second } ?: 0f
            if (y - headerH - firstRowH < BOTTOM_MARGIN) {
                newQuestionPage()
            }
            drawSingleRow(headerCells, headerH, isHeader = true, zebra = false)

            rows.forEachIndexed { rIdx, row ->
                val (rowCells, rowH) = layoutRow(row, isHeader = false)
                if (y - rowH < BOTTOM_MARGIN) {
                    newQuestionPage()
                    drawSingleRow(headerCells, headerH, isHeader = true, zebra = false)
                }
                drawSingleRow(rowCells, rowH, isHeader = false, zebra = rIdx % 2 == 1)
            }
            y -= 8f
        }

        fun space(height: Float) {
            y -= height
        }

        fun drawImage(path: String) {
            val file = java.io.File(path)
            if (!file.isFile) return
            val pdImg = runCatching {
                val bytes = file.readBytes()
                com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject.createFromByteArray(
                    doc, bytes, file.name
                )
            }.getOrNull() ?: return
            val imgW = pdImg.width.toFloat().coerceAtLeast(1f)
            val imgH = pdImg.height.toFloat().coerceAtLeast(1f)
            val contentW = page!!.mediaBox.width - SIDE_MARGIN * 2
            val maxW = contentW * 0.85f
            val maxH = 220f
            val scale = minOf(maxW / imgW, maxH / imgH, 0.75f)
            val drawW = (imgW * scale).coerceAtLeast(12f)
            val drawH = (imgH * scale).coerceAtLeast(12f)
            ensureSpace(drawH + 8f)
            val drawX = SIDE_MARGIN + (contentW - drawW) / 2f
            withStream { s ->
                s.drawImage(pdImg, drawX, y - drawH, drawW, drawH)
            }
            y -= drawH + 8f
        }

        private fun ensureSpace(needed: Float) {
            if (y >= BOTTOM_MARGIN + needed) return
            newQuestionPage()
        }

        private fun withStream(block: (PDPageContentStream) -> Unit) {
            stream?.let(block)
        }

        private fun closeStream() {
            stream?.close()
            stream = null
        }

        fun close() = closeStream()
    }
}
