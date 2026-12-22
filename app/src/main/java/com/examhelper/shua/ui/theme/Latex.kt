package com.examhelper.shua.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * LaTeX 公式渲染器（零第三方依赖，纯 Compose）。
 *
 * 分两条渲染路径，各司其职：
 *
 * 1. **行内公式**（正文里的 `$x^2$`）：必须与中文/英文同处一行并正常换行，
 *    所以只能产出 [AnnotatedString]，由 [annotate] 负责把公式源码压平成一串带上下标样式的文字。
 *    压平过程中分式写作 `a/b`、根式写作 `√(x)`——这是行内的固有取舍（KaTeX 之外的行内方案都如此）。
 *
 * 2. **行间公式**（独占一行的 `$$..$$`）：有完整的一行高度可用，由 [LatexView] 用真正的
 *    布局节点渲染——分式上下堆叠加横线、根号带上划线、矩阵/分段函数成表格、求和号上下限归位。
 *
 * 两条路径共用同一套符号表与命令解析规则，表现保持一致。
 *
 * 覆盖范围（题库/解析里真正会出现的子集）：
 * - 上下标 `x^2` `a_{n+1}` `10^{-3}` `x_i^2`：baselineShift + 缩小字号真实排版
 * - 分式 `\frac{a}{b}` `\dfrac` `\tfrac`：行间上下堆叠，行内压平为 a/b（必要时加括号）
 * - 根式 `\sqrt{x}` `\sqrt[3]{x}`：行间带根号线，行内 √(x)
 * - 求和/连乘/积分 `\sum_{i=1}^{n}` `\prod` `\int_{0}^{1}`：行间上下限归位
 * - 重音与划线 `\overline` `\underline` `\vec` `\bar` `\hat` `\dot` `\tilde`
 * - 环境 `\begin{cases}` `\begin{matrix}` `\begin{aligned}` `\begin{pmatrix}` `\begin{vmatrix}`
 * - 定界符 `\left( ... \right)` `\big(` `\Big[`：按内容放大
 * - 常用运算符/希腊字母/箭头/函数名（见 [symbols] 与 [functions]）
 * - 间距命令 `\,` `\:` `\;` `\!` `\quad` `\qquad` `\ `
 * - 样式 `\text{}` `\mathrm{}` `\mathbf{}` `\mathit{}` `\operatorname{}` `\mathbb{}`
 *
 * 未知命令一律原样输出（绝不吃字），未闭合的 `$` 也原样当文字，避免吞掉后半段。
 */
object Latex {

    // ------------------------------------------------------------------
    // 符号表
    // ------------------------------------------------------------------

    private val symbols: Map<String, String> = mapOf(
        // 运算
        "times" to "×", "div" to "÷", "pm" to "±", "mp" to "∓", "cdot" to "⋅",
        "ast" to "∗", "star" to "⋆", "circ" to "∘", "bullet" to "•",
        "oplus" to "⊕", "ominus" to "⊖", "otimes" to "⊗", "odot" to "⊙",
        // 关系
        "ge" to "≥", "geq" to "≥", "le" to "≤", "leq" to "≤", "ne" to "≠", "neq" to "≠",
        "approx" to "≈", "equiv" to "≡", "sim" to "∼", "simeq" to "≃", "cong" to "≅",
        "propto" to "∝", "ll" to "≪", "gg" to "≫", "doteq" to "≐",
        // 希腊字母
        "alpha" to "α", "beta" to "β", "gamma" to "γ", "delta" to "δ", "epsilon" to "ε",
        "varepsilon" to "ε", "zeta" to "ζ", "eta" to "η", "theta" to "θ", "vartheta" to "ϑ",
        "iota" to "ι", "kappa" to "κ", "lambda" to "λ", "mu" to "μ", "nu" to "ν", "xi" to "ξ",
        "pi" to "π", "varpi" to "ϖ", "rho" to "ρ", "varrho" to "ϱ", "sigma" to "σ",
        "varsigma" to "ς", "tau" to "τ", "upsilon" to "υ", "phi" to "φ", "varphi" to "φ",
        "chi" to "χ", "psi" to "ψ", "omega" to "ω",
        "Gamma" to "Γ", "Delta" to "Δ", "Theta" to "Θ", "Lambda" to "Λ", "Xi" to "Ξ",
        "Pi" to "Π", "Sigma" to "Σ", "Upsilon" to "Υ", "Phi" to "Φ", "Psi" to "Ψ", "Omega" to "Ω",
        // 箭头
        "to" to "→", "rightarrow" to "→", "leftarrow" to "←", "gets" to "←",
        "Rightarrow" to "⇒", "Leftarrow" to "⇐", "leftrightarrow" to "↔",
        "Leftrightarrow" to "⇔", "mapsto" to "↦", "uparrow" to "↑", "downarrow" to "↓",
        "longrightarrow" to "⟶", "Longrightarrow" to "⟹",
        // 集合与逻辑
        "in" to "∈", "notin" to "∉", "ni" to "∋", "subset" to "⊂", "supset" to "⊃",
        "subseteq" to "⊆", "supseteq" to "⊇", "cup" to "∪", "cap" to "∩",
        "emptyset" to "∅", "varnothing" to "∅", "forall" to "∀", "exists" to "∃",
        "neg" to "¬", "land" to "∧", "lor" to "∨", "therefore" to "∴", "because" to "∵",
        // 杂项
        "infty" to "∞", "degree" to "°", "angle" to "∠", "perp" to "⊥", "parallel" to "∥",
        "triangle" to "△", "square" to "□", "prime" to "′", "cdots" to "⋯",
        "ldots" to "…", "dots" to "…", "vdots" to "⋮", "ddots" to "⋱",
        "sum" to "∑", "prod" to "∏", "coprod" to "∐", "int" to "∫", "iint" to "∬",
        "oint" to "∮", "iiint" to "∭", "partial" to "∂", "nabla" to "∇",
        // 这几个在 bigOps 里（上下限叠在符号上下方渲染），缺了映射会原样吐出命令名
        "bigcup" to "⋃", "bigcap" to "⋂", "bigoplus" to "⨁", "bigotimes" to "⨂",
        "bigvee" to "⋁", "bigwedge" to "⋀",
        "percent" to "%", "ell" to "ℓ", "hbar" to "ℏ", "Re" to "ℜ", "Im" to "ℑ",
        "aleph" to "ℵ", "dagger" to "†", "S" to "§", "P" to "¶",
        "colon" to ":", "mid" to "∣", "nmid" to "∤", "backslash" to "\\",
        "langle" to "⟨", "rangle" to "⟩", "lfloor" to "⌊", "rfloor" to "⌋",
        "lceil" to "⌈", "rceil" to "⌉", "vert" to "|", "Vert" to "‖",
        "implies" to "⟹", "iff" to "⟺", "setminus" to "∖"
    )

    private fun toBlackboardBold(s: String): String = buildString(s.length) {
        for (ch in s) append(
            when (ch) {
                'R' -> "ℝ"; 'N' -> "ℕ"; 'Z' -> "ℤ"; 'Q' -> "ℚ"; 'C' -> "ℂ"
                'E' -> "𝔼"; 'P' -> "ℙ"; 'F' -> "𝔽"; 'H' -> "ℍ"
                else -> ch.toString()
            }
        )
    }

    private fun accentCombiningSuffix(name: String): String = when (name) {
        "bar", "overline" -> "\u0304"
        "vec" -> "\u20D7"
        "hat", "widehat" -> "\u0302"
        "dot" -> "\u0307"
        "ddot" -> "\u0308"
        "tilde", "widetilde" -> "\u0303"
        "underline" -> "\u0332"
        else -> ""
    }

    private fun accentKindOf(name: String): Int = when (name) {
        "overline" -> 0
        "underline" -> 1
        "vec" -> 2
        "dot" -> 3
        "bar" -> 4
        "hat", "widehat" -> 5
        "tilde", "widetilde" -> 6
        "ddot" -> 7
        else -> 4
    }

    private fun readDelimiter(c: Cursor): String {
        c.skipSpaces()
        if (c.eof()) return ""
        val d = c.take()
        if (d == '\\') {
            val dn = buildString { while (!c.eof() && c.peek()!!.isLetter()) append(c.take()) }
            return if (dn.isEmpty()) {
                if (c.eof()) "" else c.take().toString()
            } else {
                symbol(dn)
            }
        }
        return if (d == '.') "" else d.toString()
    }

    internal data class InlineMathContent(
        val text: AnnotatedString,
        val inlineContent: Map<String, InlineTextContent>
    )

    /** 函数名：正体排布，不斜体 */
    private val functions: Set<String> = setOf(
        "sin", "cos", "tan", "cot", "sec", "csc", "arcsin", "arccos", "arctan",
        "sinh", "cosh", "tanh", "coth", "log", "ln", "lg", "exp", "lim", "limsup",
        "liminf", "max", "min", "sup", "inf", "det", "dim", "gcd", "lcm", "deg",
        "arg", "ker", "hom", "mod", "bmod", "pmod", "Pr", "sgn"
    )

    /** 大运算符：行间公式里上下限要归到符号的上下方 */
    private val bigOps: Set<String> = setOf(
        "sum", "prod", "coprod", "int", "iint", "iiint", "oint", "bigcup", "bigcap",
        "bigoplus", "bigotimes", "bigvee", "bigwedge"
    )

    private fun symbol(name: String): String = symbols[name] ?: name

    // ------------------------------------------------------------------
    // 行内：压平成 AnnotatedString
    // ------------------------------------------------------------------

    /** PDF / 纯逻辑层行内数学片段（带字号缩放与基线偏移比例，不依赖 Compose） */
    internal data class FlatSpan(
        val text: String,
        val scriptOffset: Float = 0f,
        val scale: Float = 1f
    )

    internal sealed interface TextPiece {
        data class Inline(val text: String) : TextPiece
        data class Display(val math: String) : TextPiece
    }

    internal fun symbolText(name: String): String = symbol(name)

    internal fun parseNodes(source: String): List<Node> =
        parseSeq(Cursor(normalizeSource(source)), stopAtBrace = false, stopAtEnvEnd = null)

    internal fun splitTextAndMath(source: String, allowDisplay: Boolean = true): List<TextPiece> =
        splitSegments(source, allowDisplay).map { seg ->
            when (seg) {
                is Seg.Plain -> TextPiece.Inline(seg.text)
                is Seg.Display -> TextPiece.Display(seg.math)
            }
        }

    /** 将一段纯 LaTeX 源码压平为带上下标偏移信息的 FlatSpan 列表，供 PDF 行内混排使用。 */
    internal fun flattenToSpans(source: String): List<FlatSpan> {
        val out = mutableListOf<FlatSpan>()
        emitFlatSpans(Cursor(source), offset = 0f, scale = 1f, out = out)
        return out
    }

    /** 将含行内 `$...$` / `\(...\)`（及零散裸 LaTeX 命令）的混排文本转为 FlatSpan 列表。 */
    internal fun parseInlineMixed(raw: String): List<FlatSpan> {
        val text = normalizeSource(raw).replace("$$", "$")
        val out = mutableListOf<FlatSpan>()
        var i = 0
        val plainBuf = StringBuilder()

        fun flushPlain() {
            if (plainBuf.isNotEmpty()) {
                val chunk = convertBareLatexCommands(plainBuf.toString())
                if (chunk.isNotEmpty()) out += FlatSpan(chunk)
                plainBuf.setLength(0)
            }
        }

        while (i < text.length) {
            val ch = text[i]
            if (ch == '\\' && i + 1 < text.length && text[i + 1] == '$') {
                plainBuf.append('$')
                i += 2
                continue
            }
            if (ch != '$') {
                plainBuf.append(ch)
                i++
                continue
            }
            val close = text.indexOf('$', i + 1)
            if (close < 0) {
                plainBuf.append(text.substring(i))
                break
            }
            flushPlain()
            val math = text.substring(i + 1, close)
            if (math.isNotBlank()) {
                out += flattenToSpans(math)
            }
            i = close + 1
        }
        flushPlain()
        return out
    }

    private val bareLatexCmdRe = Regex("""\\([A-Za-z]+)""")

    private fun convertBareLatexCommands(s: String): String {
        if ('\\' !in s) return s
        // 先处理裸露的 \frac{a}{b} 与 \sqrt{x}，再替换常见符号命令
        var cur = s
        if ("\\frac" in cur || "\\dfrac" in cur || "\\tfrac" in cur || "\\sqrt" in cur || "\\text{" in cur) {
            cur = cur
                .replace(Regex("""\\[dt]?frac\{([^{}]+)\}\{([^{}]+)\}""")) { m ->
                    "${wrapOperand(plain(m.groupValues[1], false))}/${wrapOperand(plain(m.groupValues[2], false))}"
                }
                .replace(Regex("""\\sqrt\{([^{}]+)\}""")) { m ->
                    val inner = plain(m.groupValues[1], false)
                    if (inner.length > 1) "√($inner)" else "√$inner"
                }
                .replace(Regex("""\\text\{([^{}]+)\}"""), "$1")
        }
        return bareLatexCmdRe.replace(cur) { m ->
            val name = m.groupValues[1]
            symbols[name] ?: if (name in functions) name else m.value
        }
    }

    private fun emitFlatSpans(
        c: Cursor,
        offset: Float,
        scale: Float,
        out: MutableList<FlatSpan>
    ) {
        val buf = StringBuilder()
        fun flush() {
            if (buf.isNotEmpty()) {
                out += FlatSpan(buf.toString(), scriptOffset = offset, scale = scale)
                buf.setLength(0)
            }
        }
        while (!c.eof()) {
            when (val ch = c.peek()!!) {
                '\\' -> {
                    c.take()
                    val name = buildString { while (!c.eof() && c.peek()!!.isLetter()) append(c.take()) }
                    if (name.isEmpty()) {
                        if (!c.eof()) {
                            val raw = c.take()
                            buf.append(
                                when (raw) {
                                    '{', '}', '%', '_', '#', '$' -> raw.toString()
                                    ',', ':', ';', ' ', '&', '\\' -> " "
                                    '!' -> ""
                                    else -> raw.toString()
                                }
                            )
                        }
                    } else {
                        when {
                            name == "frac" || name == "dfrac" || name == "tfrac" -> {
                                val a = plain(readGroup(c), false)
                                val b = plain(readGroup(c), false)
                                buf.append(wrapOperand(a)).append('/').append(wrapOperand(b))
                            }
                            name == "binom" || name == "tbinom" || name == "dbinom" -> {
                                val top = plain(readGroup(c), false)
                                val bottom = plain(readGroup(c), false)
                                buf.append("C($top,$bottom)")
                            }
                            name == "sqrt" -> {
                                c.skipSpaces()
                                var index = ""
                                if (c.peek() == '[') {
                                    c.take()
                                    val sb = StringBuilder()
                                    while (!c.eof() && c.peek() != ']') sb.append(c.take())
                                    if (!c.eof()) c.take()
                                    index = plain(sb.toString(), false)
                                }
                                val body = plain(readGroup(c), false)
                                if (index.isNotEmpty()) buf.append(index)
                                buf.append('√')
                                buf.append(if (body.length > 1) "($body)" else body)
                            }
                            name == "text" || name == "mathrm" || name == "mbox" ||
                                name == "operatorname" || name == "textbf" || name == "mathbf" ||
                                name == "mathit" || name == "mathcal" || name == "mathbb" -> {
                                buf.append(plain(readGroup(c), false))
                            }
                            name == "overline" || name == "bar" || name == "vec" || name == "hat" ||
                                name == "dot" || name == "tilde" || name == "underline" || name == "widehat" -> {
                                buf.append(plain(readGroup(c), false))
                            }
                            name == "left" || name == "right" || name == "big" || name == "Big" ||
                                name == "bigg" || name == "Bigg" -> {
                                c.skipSpaces()
                                if (!c.eof()) {
                                    val d = c.take()
                                    if (d == '\\') {
                                        val dn = buildString { while (!c.eof() && c.peek()!!.isLetter()) append(c.take()) }
                                        if (dn.isEmpty() && !c.eof()) buf.append(c.take()) else buf.append(symbol(dn))
                                    } else if (d != '.') {
                                        buf.append(d)
                                    }
                                }
                            }
                            name == "quad" -> buf.append("  ")
                            name == "qquad" -> buf.append("    ")
                            name == "space" -> buf.append(' ')
                            name == "begin" || name == "end" || name == "color" -> { readGroup(c) }
                            name == "displaystyle" || name == "textstyle" || name == "limits" || name == "nolimits" -> Unit
                            functions.contains(name) -> buf.append(name)
                            else -> buf.append(symbol(name))
                        }
                    }
                }
                '^' -> {
                    c.take()
                    flush()
                    val body = readGroup(c)
                    val nextScale = (scale * 0.72f).coerceAtLeast(0.55f)
                    emitFlatSpans(Cursor(body), offset = offset + 0.36f * scale, scale = nextScale, out = out)
                }
                '_' -> {
                    c.take()
                    flush()
                    val body = readGroup(c)
                    val nextScale = (scale * 0.72f).coerceAtLeast(0.55f)
                    emitFlatSpans(Cursor(body), offset = offset - 0.22f * scale, scale = nextScale, out = out)
                }
                '{' -> {
                    c.take()
                    flush()
                    emitFlatSpans(c, offset, scale, out)
                }
                '}' -> {
                    c.take()
                    flush()
                    return
                }
                '&' -> {
                    c.take()
                    buf.append(' ')
                }
                else -> {
                    buf.append(c.take())
                }
            }
        }
        flush()
    }

    /** 把一段纯公式源码转成带上下标样式的 AnnotatedString（行内用） */
    fun annotate(
        source: String,
        baseSp: Float,
        italic: Boolean = true,
        mathFontFamily: FontFamily = KatexFonts.Main
    ): AnnotatedString = buildAnnotatedString {
        emitFlat(Cursor(source), baseSp, italic, mathFontFamily)
    }

    private class Cursor(val s: String) {
        var i = 0
        fun eof(): Boolean = i >= s.length
        fun peek(): Char? = if (eof()) null else s[i]
        fun peekAt(offset: Int): Char? {
            val j = i + offset
            return if (j < s.length) s[j] else null
        }
        fun take(): Char = s[i++]
        fun skipSpaces() {
            while (!eof() && s[i] == ' ') i++
        }
    }

    private fun AnnotatedString.Builder.emitFlat(
        c: Cursor,
        baseSp: Float,
        italic: Boolean,
        mathFont: FontFamily
    ) {
        while (!c.eof()) {
            when (val ch = c.peek()!!) {
                '\\' -> {
                    c.take()
                    commandFlat(c, baseSp, italic, mathFont)
                }
                '^' -> {
                    c.take()
                    scriptFlat(c, up = true, baseSp = baseSp, italic = italic, mathFont = mathFont)
                }
                '_' -> {
                    c.take()
                    scriptFlat(c, up = false, baseSp = baseSp, italic = italic, mathFont = mathFont)
                }
                '{' -> {
                    c.take()
                    emitFlat(c, baseSp, italic, mathFont)
                }
                '}' -> {
                    c.take()
                    return
                }
                '&' -> {
                    // 对齐符在行内没有意义，当空格
                    c.take()
                    append(' ')
                }
                else -> {
                    c.take()
                    if (italic && ch.isLetter() && ch.code < 128) {
                        withStyle(SpanStyle(fontStyle = FontStyle.Italic, fontFamily = mathFont)) {
                            append(ch)
                        }
                    } else {
                        withStyle(SpanStyle(fontFamily = mathFont)) { append(ch) }
                    }
                }
            }
        }
    }

    private fun AnnotatedString.Builder.commandFlat(
        c: Cursor,
        baseSp: Float,
        italic: Boolean,
        mathFont: FontFamily
    ) {
        val name = buildString { while (!c.eof() && c.peek()!!.isLetter()) append(c.take()) }
        if (name.isEmpty()) {
            // \, \; \{ \} \% \_ \\ 之类的单字符命令
            if (c.eof()) return
            val raw = c.take()
            append(
                when (raw) {
                    '{' -> "{"
                    '}' -> "}"
                    ',' -> "\u2009"   // 细空格
                    ':' -> "\u2005"
                    ';' -> "\u2004"
                    '!' -> ""
                    ' ' -> " "
                    '%' -> "%"
                    '_' -> "_"
                    '&' -> " "
                    '#' -> "#"
                    '\\' -> " "       // 行内换行当空格
                    else -> raw.toString()
                }
            )
            return
        }
        when {
            name == "frac" || name == "dfrac" || name == "tfrac" -> {
                val a = plain(readGroup(c), italic)
                val b = plain(readGroup(c), italic)
                append(wrapOperand(a))
                append('/')
                append(wrapOperand(b))
            }
            name == "binom" || name == "tbinom" || name == "dbinom" -> {
                val top = plain(readGroup(c), italic)
                val bottom = plain(readGroup(c), italic)
                append("C($top,$bottom)")
            }
            name == "sqrt" -> {
                var index = ""
                if (c.peek() == '[') {
                    c.take()
                    val sb = StringBuilder()
                    while (!c.eof() && c.peek() != ']') sb.append(c.take())
                    if (!c.eof()) c.take()
                    index = plain(sb.toString(), italic)
                }
                val body = plain(readGroup(c), italic)
                if (index.isNotEmpty()) append(index)
                append('√')
                append(if (body.length > 1) "($body)" else body)
            }
            name == "text" || name == "mathrm" || name == "mbox" || name == "operatorname" -> {
                withStyle(SpanStyle(fontFamily = mathFont, fontStyle = FontStyle.Normal)) {
                    append(plain(readGroup(c), italic = false))
                }
            }
            name == "textbf" || name == "mathbf" -> {
                withStyle(SpanStyle(fontFamily = mathFont, fontStyle = FontStyle.Normal, fontWeight = FontWeight.Bold)) {
                    append(plain(readGroup(c), italic = false))
                }
            }
            name == "mathbb" -> {
                withStyle(SpanStyle(fontFamily = KatexFonts.Ams, fontStyle = FontStyle.Normal)) {
                    append(toBlackboardBold(plain(readGroup(c), italic = false)))
                }
            }
            name == "mathit" || name == "mathcal" -> {
                withStyle(SpanStyle(fontFamily = KatexFonts.MathItalic, fontStyle = FontStyle.Italic)) {
                    append(plain(readGroup(c), italic))
                }
            }
            name == "overline" || name == "bar" || name == "vec" || name == "hat" ||
                name == "dot" || name == "ddot" || name == "tilde" || name == "widetilde" ||
                name == "underline" || name == "widehat" -> {
                val body = plain(readGroup(c), italic)
                val suffix = accentCombiningSuffix(name)
                withStyle(SpanStyle(fontFamily = KatexFonts.MathItalic, fontStyle = if (italic) FontStyle.Italic else FontStyle.Normal)) {
                    append(body)
                }
                if (suffix.isNotEmpty()) {
                    withStyle(SpanStyle(fontFamily = KatexFonts.Main, fontStyle = FontStyle.Normal)) {
                        append(suffix)
                    }
                }
            }
            name == "left" || name == "right" || name == "big" || name == "Big" ||
                name == "bigg" || name == "Bigg" -> {
                val d = readDelimiter(c)
                if (d.isNotEmpty()) {
                    withStyle(SpanStyle(fontFamily = mathFont, fontStyle = FontStyle.Normal)) {
                        append(d)
                    }
                }
            }
            name == "quad" -> append("\u2003")
            name == "qquad" -> append("\u2003\u2003")
            name == "space" -> append(' ')
            name == "begin" || name == "end" -> {
                // 行内不支持环境，吃掉环境名并把内部当普通公式继续
                readGroup(c)
            }
            name == "displaystyle" || name == "textstyle" || name == "limits" ||
                name == "nolimits" || name == "!" -> Unit
            name == "color" -> {
                readGroup(c) // 颜色名丢掉，正文颜色统一由调用方决定
            }
            functions.contains(name) -> {
                withStyle(SpanStyle(fontFamily = mathFont, fontStyle = FontStyle.Normal)) {
                    append(name)
                }
            }
            else -> withStyle(SpanStyle(fontFamily = mathFont, fontStyle = FontStyle.Normal)) {
                append(symbol(name))
            }
        }
    }

    private fun AnnotatedString.Builder.scriptFlat(
        c: Cursor,
        up: Boolean,
        baseSp: Float,
        italic: Boolean,
        mathFont: FontFamily
    ) {
        val body = readGroup(c)
        val small = (baseSp * 0.72f).coerceAtLeast(7f)
        // BaselineShift 入参是相对字号的倍数，不是 TextUnit
        val shift = if (up) 0.34f else -0.28f
        withStyle(
            SpanStyle(
                fontSize = small.sp,
                baselineShift = BaselineShift(shift),
                fontFamily = mathFont
            )
        ) {
            append(annotate(body, small, italic, mathFont))
        }
    }

    /** 读取一个分组（`{...}` 或单个原子），返回其源码 */
    private fun readGroup(c: Cursor): String {
        c.skipSpaces()
        if (c.peek() != '{') {
            if (c.eof()) return ""
            val ch = c.take()
            return if (ch == '\\') {
                buildString { while (!c.eof() && c.peek()!!.isLetter()) append(c.take()) }
            } else ch.toString()
        }
        c.take()
        val sb = StringBuilder()
        var depth = 1
        while (!c.eof()) {
            val ch = c.take()
            when (ch) {
                '{' -> { depth++; sb.append(ch) }
                '}' -> { depth--; if (depth == 0) break else sb.append(ch) }
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    /** 取纯文字形态（用于分式压平与括号判断） */
    private fun plain(src: String, italic: Boolean): String {
        val c = Cursor(src)
        val sb = StringBuilder()
        while (!c.eof()) {
            when (val ch = c.peek()!!) {
                '\\' -> {
                    c.take()
                    sb.append(commandPlain(c, italic))
                }
                '{', '}' -> c.take()
                '^' -> { c.take(); sb.append(supPlain(readGroup(c))) }
                '_' -> { c.take(); sb.append(subPlain(readGroup(c))) }
                else -> { c.take(); sb.append(ch) }
            }
        }
        return sb.toString()
    }

    private fun commandPlain(c: Cursor, italic: Boolean): String {
        val name = buildString { while (!c.eof() && c.peek()!!.isLetter()) append(c.take()) }
        if (name.isEmpty()) return if (c.eof()) "" else c.take().toString()
        return when {
            name == "frac" || name == "dfrac" || name == "tfrac" -> {
                val a = plain(readGroup(c), italic)
                val b = plain(readGroup(c), italic)
                "${wrapOperand(a)}/${wrapOperand(b)}"
            }
            name == "binom" || name == "tbinom" || name == "dbinom" -> {
                val top = plain(readGroup(c), italic)
                val bottom = plain(readGroup(c), italic)
                "C($top,$bottom)"
            }
            name == "sqrt" -> {
                c.skipSpaces()
                var idx = ""
                if (c.peek() == '[') {
                    c.take()
                    val sb = StringBuilder()
                    while (!c.eof() && c.peek() != ']') sb.append(c.take())
                    if (!c.eof()) c.take()
                    idx = plain(sb.toString(), italic)
                }
                idx + "√" + plain(readGroup(c), italic)
            }
            name == "text" || name == "mathrm" || name == "mbox" || name == "operatorname" ||
                name == "textbf" || name == "mathbf" ->
                plain(readGroup(c), false)
            name == "mathbb" -> toBlackboardBold(plain(readGroup(c), false))
            name == "overline" || name == "bar" || name == "vec" || name == "hat" ||
                name == "widehat" || name == "dot" || name == "ddot" || name == "tilde" ||
                name == "widetilde" || name == "underline" -> {
                plain(readGroup(c), italic) + accentCombiningSuffix(name)
            }
            name == "left" || name == "right" || name == "big" || name == "Big" ||
                name == "bigg" || name == "Bigg" -> readDelimiter(c)
            name == "quad" -> " "
            name == "qquad" -> "  "
            functions.contains(name) -> name
            else -> symbol(name)
        }
    }

    private val supMap = mapOf(
        '0' to '⁰', '1' to '¹', '2' to '²', '3' to '³', '4' to '⁴',
        '5' to '⁵', '6' to '⁶', '7' to '⁷', '8' to '⁸', '9' to '⁹',
        'n' to 'ⁿ', 'i' to 'ⁱ', '+' to '⁺', '-' to '⁻', 'x' to 'ˣ', 'o' to 'º'
    )
    private val subMap = mapOf(
        '0' to '₀', '1' to '₁', '2' to '₂', '3' to '₃', '4' to '₄',
        '5' to '₅', '6' to '₆', '7' to '₇', '8' to '₈', '9' to '₉',
        '+' to '₊', '-' to '₋', 'n' to 'ₙ', 'i' to 'ᵢ', 'k' to 'ₖ', 'x' to 'ₓ'
    )

    private fun supPlain(t: String): String =
        if (t.isNotEmpty() && t.all { supMap.containsKey(it) }) t.map { supMap.getValue(it) }.joinToString("")
        else "^$t"

    private fun subPlain(t: String): String =
        if (t.isNotEmpty() && t.all { subMap.containsKey(it) }) t.map { subMap.getValue(it) }.joinToString("")
        else "_$t"

    private fun wrapOperand(t: String): String =
        if (t.length > 1 && t.any { it == '+' || it == '-' || it == ' ' }) "($t)" else t

    // ------------------------------------------------------------------
    // 行间：节点树 + 真布局
    // ------------------------------------------------------------------

    internal sealed interface Node {
        /** 普通文字；[roman] 为 true 表示正体（\text、函数名） */
        data class Txt(
            val text: String,
            val roman: Boolean = false,
            val bold: Boolean = false,
            val blackboard: Boolean = false
        ) : Node
        data class Seq(val items: List<Node>) : Node
        data class Frac(val num: List<Node>, val den: List<Node>) : Node
        data class Root(val index: List<Node>?, val body: List<Node>) : Node
        /** 上下标：base 是底，sup / sub 至少有一个非空 */
        data class Script(val base: List<Node>, val sup: List<Node>?, val sub: List<Node>?) : Node
        data class BigOp(val name: String, val sub: List<Node>?, val sup: List<Node>?) : Node
        data class Delim(val open: String, val body: List<Node>, val close: String) : Node
        /** kind: 0=上划线 1=下划线 2=向量箭头 3=上点 4=上横 5=上尖 */
        data class Accent(val kind: Int, val body: List<Node>) : Node
        /** 间距，单位是 base 字号的倍数 */
        data class Gap(val em: Float) : Node
        /** 环境：kind 0=cases 1=matrix 2=aligned 3=pmatrix 4=vmatrix 5=bmatrix */
        data class Env(val kind: Int, val rows: List<List<List<Node>>>) : Node
    }

    private fun parseSeq(c: Cursor, stopAtBrace: Boolean, stopAtEnvEnd: String?): List<Node> {        val out = mutableListOf<Node>()
        val text = StringBuilder()

        fun flushText() {
            if (text.isNotEmpty()) {
                out += Node.Txt(text.toString())
                text.clear()
            }
        }

        fun push(node: Node) {
            flushText()
            out += node
        }

        while (!c.eof()) {
            val ch = c.peek()!!
            if (stopAtBrace && ch == '}') {
                c.take()
                break
            }
            if (stopAtEnvEnd != null && ch == '\\') {
                // 检测 \end{env}
                val save = c.i
                c.take()
                val name = buildString { while (!c.eof() && c.peek()!!.isLetter()) append(c.take()) }
                if (name == "end") {
                    val env = readGroup(c).trim()
                    if (env == stopAtEnvEnd) return out
                }
                c.i = save
            }

            when (ch) {
                '\\' -> {
                    c.take()
                    val name = buildString { while (!c.eof() && c.peek()!!.isLetter()) append(c.take()) }
                    if (name.isEmpty()) {
                        val raw = if (c.eof()) "" else c.take().toString()
                        when (raw) {
                            "," -> push(Node.Gap(0.17f))
                            ":" -> push(Node.Gap(0.22f))
                            ";" -> push(Node.Gap(0.28f))
                            "!" -> Unit
                            " " -> push(Node.Gap(0.25f))
                            "\\" -> push(Node.Gap(0.5f)) // 非环境里的换行当大间距
                            "{" -> text.append('{')
                            "}" -> text.append('}')
                            "%" -> text.append('%')
                            "_" -> text.append('_')
                            "&" -> text.append(' ')
                            "#" -> text.append('#')
                            else -> text.append(raw)
                        }
                    } else {
                        parseCommand(c, name)?.let { push(it) }
                    }
                }
                '^' -> {
                    c.take()
                    val sup = parseAtom(c)
                    attachScript(out, sup = sup, sub = null, flush = ::flushText, push = ::push)
                }
                '_' -> {
                    c.take()
                    val sub = parseAtom(c)
                    attachScript(out, sup = null, sub = sub, flush = ::flushText, push = ::push)
                }
                '{' -> {
                    c.take()
                    val inner = parseSeq(c, stopAtBrace = true, stopAtEnvEnd = null)
                    push(Node.Seq(inner))
                }
                '}' -> {
                    c.take()
                    if (stopAtBrace) break
                }
                '&' -> {
                    c.take()
                    push(Node.Gap(0.35f))
                }
                '~' -> {
                    c.take()
                    push(Node.Gap(0.3f))
                }
                ' ' -> {
                    c.take()
                    // 数学模式里空格不产生宽度，但连续空格给一点视觉呼吸
                    if (c.peek() == ' ') push(Node.Gap(0.2f))
                }
                else -> {
                    c.take()
                    text.append(ch)
                }
            }
        }
        flushText()
        return out
    }

    private fun attachScript(
        out: MutableList<Node>,
        sup: List<Node>?,
        sub: List<Node>?,
        flush: () -> Unit,
        push: (Node) -> Unit
    ) {
        // 必须先把缓冲区里的文本落地再判断「底数是谁」。
        // 否则 `\int_{0}^{1} x^{2}` 里 x 还在 text 缓冲里，`^{2}` 会误以为
        // 底数还是前面那个积分号，把积分上限 1 覆盖成 2 —— 这就是
        // 「∫₀¹x²dx 渲染成 ∫₀²x dx、∑_{i=1}^{n}i² 渲染成 ∑_{i=1}^{2}i」的根因。
        flush()
        val last = out.lastOrNull()
        // 大运算符（∫ ∑ ∏ ⋃ …）的上下限要贴着符号本身，渲染成符号上下方的小字，
        // 而不是退化成右侧并列的普通上下标。
        if (last is Node.BigOp) {
            out[out.size - 1] = last.copy(
                sup = sup ?: last.sup,
                sub = sub ?: last.sub
            )
            return
        }
        if (last is Node.Script) {
            out[out.size - 1] = last.copy(
                sup = sup ?: last.sup,
                sub = sub ?: last.sub
            )
            return
        }
        if (last != null) {
            out.removeAt(out.size - 1)
            out += Node.Script(listOf(last), sup, sub)
        } else {
            out += Node.Script(emptyList(), sup, sub)
        }
    }

    /** 解析一个原子作为上下标的内容（`{}` 分组或单个字符） */
    private fun parseAtom(c: Cursor): List<Node> {
        c.skipSpaces()
        if (c.eof()) return emptyList()
        if (c.peek() == '{') {
            c.take()
            return parseSeq(c, stopAtBrace = true, stopAtEnvEnd = null)
        }
        val ch = c.take()
        if (ch == '\\') {
            val name = buildString { while (!c.eof() && c.peek()!!.isLetter()) append(c.take()) }
            if (name.isEmpty()) return listOf(Node.Txt(if (c.eof()) "" else c.take().toString()))
            val tmp = mutableListOf<Node>()
            parseCommandInto(tmp, c, name)
            return tmp
        }
        return listOf(Node.Txt(ch.toString()))
    }

    private fun parseCommandInto(out: MutableList<Node>, c: Cursor, name: String) {
        parseCommand(c, name)?.let { out += it }
    }

    private fun parseCommand(c: Cursor, name: String): Node? {
        return when {
            name == "frac" || name == "dfrac" || name == "tfrac" -> {
                val a = groupNodes(c)
                val b = groupNodes(c)
                Node.Frac(a, b)
            }
            name == "binom" || name == "tbinom" || name == "dbinom" -> {
                val top = groupNodes(c)
                val bottom = groupNodes(c)
                Node.Env(3, listOf(listOf(top), listOf(bottom)))
            }
            name == "sqrt" -> {
                var index: List<Node>? = null
                c.skipSpaces()
                if (c.peek() == '[') {
                    c.take()
                    val sb = StringBuilder()
                    while (!c.eof() && c.peek() != ']') sb.append(c.take())
                    if (!c.eof()) c.take()
                    index = parseSeq(Cursor(sb.toString()), stopAtBrace = false, stopAtEnvEnd = null)
                }
                Node.Root(index, groupNodes(c))
            }
            name == "text" || name == "mathrm" || name == "mbox" || name == "operatorname" ->
                Node.Txt(plain(readGroup(c), italic = false), roman = true)
            name == "textbf" || name == "mathbf" ->
                Node.Txt(plain(readGroup(c), italic = false), roman = true, bold = true)
            name == "mathbb" ->
                Node.Txt(toBlackboardBold(plain(readGroup(c), italic = false)), roman = true, blackboard = true)
            name == "mathit" || name == "mathcal" ->
                Node.Txt(plain(readGroup(c), italic = true))
            name == "overline" -> Node.Accent(0, groupNodes(c))
            name == "underline" -> Node.Accent(1, groupNodes(c))
            name == "vec" -> Node.Accent(2, groupNodes(c))
            name == "dot" -> Node.Accent(3, groupNodes(c))
            name == "bar" -> Node.Accent(4, groupNodes(c))
            name == "hat" || name == "widehat" -> Node.Accent(5, groupNodes(c))
            name == "tilde" || name == "widetilde" -> Node.Accent(6, groupNodes(c))
            name == "ddot" -> Node.Accent(7, groupNodes(c))
            name == "left" || name == "right" || name == "big" || name == "Big" ||
                name == "bigg" || name == "Bigg" || name == "middle" -> {
                val d = readDelimiter(c)
                if (d.isEmpty()) null else Node.Txt(d, roman = true)
            }
            name == "quad" -> Node.Gap(1.0f)
            name == "qquad" -> Node.Gap(2.0f)
            name == "space" -> Node.Gap(0.3f)
            name == "begin" -> parseEnv(c)
            name == "end" -> {
                readGroup(c)
                null
            }
            name == "displaystyle" || name == "textstyle" || name == "limits" ||
                name == "nolimits" -> null
            name == "color" -> {
                readGroup(c)
                null
            }
            bigOps.contains(name) -> Node.BigOp(name, null, null)
            functions.contains(name) -> Node.Txt(name, roman = true)
            else -> Node.Txt(symbol(name), roman = true)
        }
    }

    private fun groupNodes(c: Cursor): List<Node> {
        c.skipSpaces()
        if (c.peek() != '{') {
            return parseAtom(c)
        }
        c.take()
        return parseSeq(c, stopAtBrace = true, stopAtEnvEnd = null)
    }

    private fun parseEnv(c: Cursor): Node? {
        val env = readGroup(c).trim()
        val kind = when (env) {
            "cases" -> 0
            "matrix", "smallmatrix" -> 1
            "aligned", "align", "gathered", "array" -> 2
            "pmatrix" -> 3
            "vmatrix" -> 4
            "bmatrix" -> 5
            else -> 1
        }
        // 收集到 \end{env} 为止的原始源码
        val start = c.i
        var end = -1
        val marker = "\\end{$env}"
        var scan = start
        while (scan < c.s.length) {
            if (c.s.startsWith(marker, scan)) {
                end = scan
                break
            }
            scan++
        }
        val body = if (end >= 0) {
            c.i = end + marker.length
            c.s.substring(start, end)
        } else {
            c.i = c.s.length
            c.s.substring(start)
        }
        // 行用 \\ 切，单元格用 & 切
        val rows = body
            .split(Regex("""\\\\"""))
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .map { row ->
                row.split('&').map { cell ->
                    val cp = Cursor(cell.trim())
                    parseSeq(cp, stopAtBrace = false, stopAtEnvEnd = null)
                }
            }
        return Node.Env(kind, rows)
    }

    // ---------------- 渲染 ----------------

    private fun normalizeSource(src: String): String {
        var s = src
        // \( ... \) 与 \[ ... \] 是等价写法
        s = s.replace("\\(", "\$").replace("\\)", "\$")
        s = s.replace("\\[", "\$\$").replace("\\]", "\$\$")
        return s
    }

    /**
     * 仅供单元测试：把公式源码的解析结果摊平成可断言的文本。
     *
     * 上下标写成 `底^(上)` / `底_(下)`，大运算符写成 `∫_(下限)^(上限)`。
     * 之所以要这个入口：上下标挂错底数是纯解析层的问题，只有拿到节点树才能稳定断言，
     * 光看截图放大肉眼比对既慢又容易漏（∫₀¹x²dx 曾被渲染成 ∫₀²x dx 正是这么漏掉的）。
     */
    internal fun debugTree(source: String): String =
        flat(parseSeq(Cursor(normalizeSource(source)), stopAtBrace = false, stopAtEnvEnd = null))

    private fun flat(nodes: List<Node>): String = buildString {
        nodes.forEach { n ->
            when (n) {
                is Node.Txt -> append(n.text)
                is Node.Seq -> append(flat(n.items))
                is Node.Frac -> append("(").append(flat(n.num)).append(")/(").append(flat(n.den)).append(")")
                is Node.Root -> {
                    append("√")
                    n.index?.let { append("[").append(flat(it)).append("]") }
                    append("(").append(flat(n.body)).append(")")
                }
                is Node.Script -> {
                    append(flat(n.base))
                    n.sup?.let { append("^(").append(flat(it)).append(")") }
                    n.sub?.let { append("_(").append(flat(it)).append(")") }
                }
                is Node.BigOp -> {
                    append(symbol(n.name))
                    n.sub?.let { append("_(").append(flat(it)).append(")") }
                    n.sup?.let { append("^(").append(flat(it)).append(")") }
                }
                is Node.Delim -> append(n.open).append(flat(n.body)).append(n.close)
                is Node.Accent -> append("acc").append(n.kind).append("(").append(flat(n.body)).append(")")
                is Node.Gap -> append(" ")
                is Node.Env -> append("env").append(n.kind)
                    .append(n.rows.joinToString(",", "[", "]") { row ->
                        row.joinToString("|") { cell -> flat(cell) }
                    })
            }
        }
    }

    /** 行间公式：用真布局渲染（单行不挤压，超宽可左右滑动并带底部导航条） */
    @Composable
    fun LatexView(
        source: String,
        modifier: Modifier = Modifier,
        style: TextStyle = MaterialTheme.typography.bodyLarge,
        color: Color = MaterialTheme.colorScheme.onSurface,
        mathFontFamily: FontFamily = KatexFonts.Main,
        center: Boolean = true
    ) {
        val baseSp = if (style.fontSize.isSp) style.fontSize.value else 16f
        val nodes = remember(source) {
            val c = Cursor(normalizeSource(source))
            parseSeq(c, stopAtBrace = false, stopAtEnvEnd = null)
        }
        val scrollState = rememberScrollState()
        var viewportPx by remember { mutableIntStateOf(0) }
        val scope = rememberCoroutineScope()
        val canScroll = scrollState.maxValue > 0

        Column(
            modifier = modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .onSizeChanged { viewportPx = it.width }
                    .horizontalScroll(scrollState),
                contentAlignment = if (center && !canScroll) Alignment.Center else Alignment.CenterStart
            ) {
                RenderNodes(nodes, baseSp, style, color, mathFontFamily)
            }
            if (canScroll && viewportPx > 0) {
                LatexScrollBar(
                    value = scrollState.value,
                    maxValue = scrollState.maxValue,
                    viewportPx = viewportPx,
                    accentColor = color,
                    onDragTo = { target ->
                        scope.launch { scrollState.scrollTo(target) }
                    }
                )
            }
        }
    }

    @Composable
    private fun LatexScrollBar(
        value: Int,
        maxValue: Int,
        viewportPx: Int,
        accentColor: Color,
        onDragTo: (Int) -> Unit
    ) {
        val totalPx = (viewportPx + maxValue).coerceAtLeast(1)
        val thumbFraction = (viewportPx.toFloat() / totalPx).coerceIn(0.18f, 1f)
        val progress = if (maxValue <= 0) 0f else (value.toFloat() / maxValue).coerceIn(0f, 1f)
        val density = LocalDensity.current
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(10.dp)
                .pointerInput(maxValue) {
                    detectHorizontalDragGestures { change, dragAmount ->
                        change.consume()
                        val trackW = size.width.toFloat().coerceAtLeast(1f)
                        val deltaRatio = dragAmount / trackW
                        val next = (value + (deltaRatio * maxValue).roundToInt()).coerceIn(0, maxValue)
                        onDragTo(next)
                    }
                },
            contentAlignment = Alignment.CenterStart
        ) {
            val trackPx = with(density) { maxWidth.toPx() }
            val thumbPx = (trackPx * thumbFraction).coerceAtLeast(with(density) { 24.dp.toPx() })
            val travelPx = (trackPx - thumbPx).coerceAtLeast(0f)
            val offsetX = (travelPx * progress).roundToInt()
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .clip(CircleShape)
                    .background(accentColor.copy(alpha = 0.12f))
            )
            Box(
                Modifier
                    .offset { IntOffset(offsetX, 0) }
                    .width(with(density) { thumbPx.toDp() })
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(accentColor.copy(alpha = 0.45f))
            )
        }
    }

    @Composable
    private fun RenderNodes(
        nodes: List<Node>,
        baseSp: Float,
        style: TextStyle,
        color: Color,
        mathFont: FontFamily
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            nodes.forEach { node ->
                RenderNode(node, baseSp, style, color, mathFont)
            }
        }
    }

    @Composable
    private fun RenderNode(
        node: Node,
        baseSp: Float,
        style: TextStyle,
        color: Color,
        mathFont: FontFamily
    ) {
        when (node) {
            is Node.Txt -> {
                val annotated = buildAnnotatedString {
                    val binaryOps = setOf('=', '+', '-', '±', '∓', '×', '÷', '⋅', '≤', '≥', '≠', '≈', '≡', '→', '⇒', '↔', '⇔')
                    node.text.forEachIndexed { idx, ch ->
                        val isAsciiLetter = ch.code in 0x41..0x5A || ch.code in 0x61..0x7A
                        val isOp = ch in binaryOps
                        if (isOp && idx > 0 && node.text[idx - 1] != ' ') append("\u2009")
                        when {
                            node.blackboard -> withStyle(SpanStyle(fontFamily = KatexFonts.Ams, fontStyle = FontStyle.Normal)) { append(ch) }
                            node.bold -> withStyle(SpanStyle(fontFamily = mathFont, fontStyle = FontStyle.Normal, fontWeight = FontWeight.Bold)) { append(ch) }
                            !node.roman && isAsciiLetter -> withStyle(SpanStyle(fontFamily = KatexFonts.MathItalic, fontStyle = FontStyle.Italic)) { append(ch) }
                            else -> withStyle(SpanStyle(fontFamily = mathFont, fontStyle = FontStyle.Normal)) { append(ch) }
                        }
                        if (isOp && idx + 1 < node.text.length && node.text[idx + 1] != ' ') append("\u2009")
                    }
                }
                Text(
                    text = annotated,
                    style = style.copy(
                        fontFamily = mathFont,
                        fontSize = baseSp.sp,
                        fontStyle = FontStyle.Normal
                    ),
                    color = color,
                    maxLines = 1,
                    softWrap = false
                )
            }

            is Node.Seq -> RenderNodes(node.items, baseSp, style, color, mathFont)

            is Node.Frac -> Column(
                modifier = Modifier
                    .width(IntrinsicSize.Max)
                    .padding(horizontal = 1.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(1.dp)
            ) {
                RenderNodes(node.num, baseSp * 0.92f, style, color, mathFont)
                HorizontalDivider(
                    modifier = Modifier.fillMaxWidth(),
                    thickness = 1.dp,
                    color = color.copy(alpha = 0.7f)
                )
                RenderNodes(node.den, baseSp * 0.92f, style, color, mathFont)
            }

            is Node.Root -> RenderRoot(node, baseSp, style, color, mathFont)

            is Node.Script -> Row(verticalAlignment = Alignment.CenterVertically) {
                if (node.base.isNotEmpty()) {
                    RenderNodes(node.base, baseSp, style, color, mathFont)
                }
                Column(
                    verticalArrangement = Arrangement.spacedBy((baseSp * 0.12f).dp)
                ) {
                    if (node.sup != null) {
                        RenderNodes(node.sup, baseSp * 0.68f, style, color, mathFont)
                    } else if (node.sub != null) {
                        Spacer(Modifier.height((baseSp * 0.52f).dp))
                    }
                    if (node.sub != null) {
                        RenderNodes(node.sub, baseSp * 0.68f, style, color, mathFont)
                    } else if (node.sup != null) {
                        Spacer(Modifier.height((baseSp * 0.48f).dp))
                    }
                }
            }

            is Node.BigOp -> Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                node.sup?.let { RenderNodes(it, baseSp * 0.62f, style, color, mathFont) }
                Text(
                    symbol(node.name),
                    style = style.copy(
                        fontFamily = mathFont,
                        fontSize = (baseSp * 1.55f).sp,
                        fontStyle = FontStyle.Normal
                    ),
                    color = color
                )
                node.sub?.let { RenderNodes(it, baseSp * 0.62f, style, color, mathFont) }
            }

            is Node.Delim -> Row(verticalAlignment = Alignment.CenterVertically) {
                if (node.open.isNotEmpty()) {
                    Text(
                        node.open,
                        style = style.copy(
                            fontFamily = mathFont,
                            fontSize = (baseSp * 1.42f).sp,
                            fontStyle = FontStyle.Normal
                        ),
                        color = color
                    )
                }
                Box(Modifier.padding(horizontal = 1.dp)) {
                    RenderNodes(node.body, baseSp, style, color, mathFont)
                }
                if (node.close.isNotEmpty()) {
                    Text(
                        node.close,
                        style = style.copy(
                            fontFamily = mathFont,
                            fontSize = (baseSp * 1.42f).sp,
                            fontStyle = FontStyle.Normal
                        ),
                        color = color
                    )
                }
            }

            is Node.Accent -> {
                val topPad = if (node.kind == 1) 0.dp else (baseSp * 0.24f).dp
                val botPad = if (node.kind == 1) (baseSp * 0.14f).dp else 0.dp
                Box(
                    modifier = Modifier
                        .padding(top = topPad, bottom = botPad, start = 0.5.dp, end = 0.5.dp)
                        .drawWithContent {
                            drawContent()
                            val sw = (baseSp * 0.068f).dp.toPx().coerceAtLeast(1.4f)
                            val w = size.width
                            val h = size.height
                            val yTop = -sw * 0.8f
                            val yBot = h + sw * 0.6f
                            val cx = w * 0.5f
                            when (node.kind) {
                                0, 4 -> drawLine(color, Offset(0f, yTop), Offset(w, yTop), strokeWidth = sw, cap = StrokeCap.Round)
                                1 -> drawLine(color, Offset(0f, yBot), Offset(w, yBot), strokeWidth = sw, cap = StrokeCap.Round)
                                2 -> {
                                    drawLine(color, Offset(0f, yTop), Offset(w, yTop), strokeWidth = sw, cap = StrokeCap.Round)
                                    val ah = sw * 2.2f
                                    val p = Path().apply {
                                        moveTo(w - ah, yTop - ah * 0.7f)
                                        lineTo(w, yTop)
                                        lineTo(w - ah, yTop + ah * 0.7f)
                                    }
                                    drawPath(p, color, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
                                }
                                3 -> drawCircle(color, radius = sw * 0.95f, center = Offset(cx, yTop))
                                7 -> {
                                    val gap = sw * 2.1f
                                    drawCircle(color, radius = sw * 0.8f, center = Offset(cx - gap, yTop))
                                    drawCircle(color, radius = sw * 0.8f, center = Offset(cx + gap, yTop))
                                }
                                5 -> {
                                    val peak = sw * 2.6f
                                    val p = Path().apply {
                                        moveTo(0.5f, yTop + peak * 0.25f)
                                        lineTo(cx, yTop - peak * 0.75f)
                                        lineTo(w - 0.5f, yTop + peak * 0.25f)
                                    }
                                    drawPath(p, color, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
                                }
                                6 -> {
                                    val amp = sw * 1.4f
                                    val p = Path().apply {
                                        moveTo(0f, yTop)
                                        cubicTo(w * 0.30f, yTop - amp * 2f, w * 0.70f, yTop + amp * 2f, w, yTop)
                                    }
                                    drawPath(p, color, style = Stroke(sw, cap = StrokeCap.Round))
                                }
                            }
                        }
                ) {
                    RenderNodes(node.body, baseSp, style, color, mathFont)
                }
            }

            is Node.Gap -> Spacer(Modifier.width((baseSp * node.em).dp))

            is Node.Env -> RenderEnv(node, baseSp, style, color, mathFont)
        }
    }

    /**
     * 根式渲染（`\sqrt{...}` 与 `\sqrt[n]{...}`）：
     *
     * 旧实现的两个缺陷：
     * 1. 处在 `horizontalScroll` 内时父级 `maxWidth = Constraints.Infinity`，而根式内部 `Column`
     *    未限制宽度，导致 `HorizontalDivider` 的 `fillMaxWidth()` 在无界约束下退化为 `minWidth = 8.dp`，
     *    于是长根式的顶线只有最左边短短一截；
     * 2. 左边根号用的是固定字号的 `Text("√")`，当被开方数含分式、求和或积分时，根号高度远小于内容高度，
     *    且根指数 `n` 平铺在中心基线上。
     *
     * 现改为包裹被开方数容器后在 `drawBehind` 中按真实测量出的 `size.width × size.height`
     * 一笔画成完整根号折线与贯通全宽的顶线（vinculum），并将根指数抬升至根号左钩凹槽上方。
     */
    @Composable
    private fun RenderRoot(
        node: Node.Root,
        baseSp: Float,
        style: TextStyle,
        color: Color,
        mathFont: FontFamily
    ) {
        val radWidthDp = (baseSp * 0.62f).coerceAtLeast(9f).dp
        val topPadDp = 3.5.dp
        val strokeDp = 1.2.dp

        Row(verticalAlignment = Alignment.CenterVertically) {
            if (node.index != null) {
                Box(
                    modifier = Modifier
                        .offset(x = (baseSp * 0.16f).dp, y = (-baseSp * 0.36f).dp)
                ) {
                    RenderNodes(
                        nodes = node.index,
                        baseSp = (baseSp * 0.60f).coerceAtLeast(8f),
                        style = style,
                        color = color,
                        mathFont = mathFont
                    )
                }
            }
            Box(
                modifier = Modifier
                    .drawBehind {
                        val strokePx = strokeDp.toPx()
                        val radW = radWidthDp.toPx()
                        val topY = strokePx * 0.75f
                        val bottomY = (size.height - strokePx * 0.8f).coerceAtLeast(topY + 4f)
                        val hookStartX = strokePx * 0.6f
                        val hookPeakX = radW * 0.22f
                        val hookPeakY = topY + (bottomY - topY) * 0.54f
                        val hookStartY = (hookPeakY + (bottomY - topY) * 0.08f).coerceAtMost(bottomY)
                        val valleyX = radW * 0.48f
                        val apexX = radW

                        val path = Path().apply {
                            moveTo(hookStartX, hookStartY)
                            lineTo(hookPeakX, hookPeakY)
                            lineTo(valleyX, bottomY)
                            lineTo(apexX, topY)
                            lineTo(size.width, topY)
                        }
                        drawPath(
                            path = path,
                            color = color.copy(alpha = 0.88f),
                            style = Stroke(
                                width = strokePx,
                                cap = StrokeCap.Round,
                                join = StrokeJoin.Round
                            )
                        )
                    }
                    .padding(
                        start = radWidthDp + 2.dp,
                        top = topPadDp,
                        end = 2.dp,
                        bottom = 1.dp
                    )
            ) {
                RenderNodes(node.body, baseSp, style, color, mathFont)
            }
        }
    }

    @Composable
    private fun RenderEnv(
        env: Node.Env,
        baseSp: Float,
        style: TextStyle,
        color: Color,
        mathFont: FontFamily
    ) {
        val brace = when (env.kind) {
            0 -> "{" to ""
            3 -> "(" to ")"
            4 -> "|" to "|"
            5 -> "[" to "]"
            else -> "" to ""
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (brace.first.isNotEmpty()) {
                Text(
                    brace.first,
                    style = style.copy(
                        fontFamily = mathFont,
                        fontSize = (baseSp * (1.2f + env.rows.size * 0.22f)).sp,
                        fontStyle = FontStyle.Normal
                    ),
                    color = color
                )
            }
            Column(
                modifier = Modifier.padding(horizontal = 3.dp),
                horizontalAlignment = if (env.kind == 2) Alignment.Start else Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(if (env.kind == 0) 3.dp else 5.dp)
            ) {
                env.rows.forEach { row ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        row.forEachIndexed { idx, cell ->
                            if (idx > 0) Spacer(Modifier.width((baseSp * 0.9f).dp))
                            if (env.kind == 2) {
                                // aligned：按 & 分列，右列左对齐，整体不居中
                                Box(contentAlignment = Alignment.CenterStart) {
                                    RenderNodes(cell, baseSp, style, color, mathFont)
                                }
                            } else {
                                RenderNodes(cell, baseSp, style, color, mathFont)
                            }
                        }
                    }
                }
            }
            if (brace.second.isNotEmpty()) {
                Text(
                    brace.second,
                    style = style.copy(
                        fontFamily = mathFont,
                        fontSize = (baseSp * (1.2f + env.rows.size * 0.22f)).sp,
                        fontStyle = FontStyle.Normal
                    ),
                    color = color
                )
            }
        }
    }

    // ------------------------------------------------------------------
    // 对外主入口：混排文本（正文 + 行内公式 + 行间公式）
    // ------------------------------------------------------------------

    private sealed interface Seg {
        data class Plain(val text: String) : Seg
        data class Display(val math: String) : Seg
    }

    private fun splitSegments(source: String, allowDisplay: Boolean): List<Seg> {
        var s = normalizeSource(source)
        // 不允许行间公式时，`$$x$$` 退化成行内 `$x$`——否则两个 `$` 会被当成空公式，
        // 后面的公式体反而变成裸露的源码显示出来。
        if (!allowDisplay) s = s.replace("$$", "$")
        if ('$' !in s) return listOf(Seg.Plain(s))
        val out = mutableListOf<Seg>()
        val plain = StringBuilder()
        var i = 0

        fun flush() {
            if (plain.isNotEmpty()) {
                out += Seg.Plain(plain.toString())
                plain.clear()
            }
        }

        while (i < s.length) {
            val ch = s[i]
            if (ch == '\\' && i + 1 < s.length && s[i + 1] == '$') {
                plain.append('$')
                i += 2
                continue
            }
            if (ch != '$') {
                plain.append(ch)
                i++
                continue
            }
            val display = allowDisplay && i + 1 < s.length && s[i + 1] == '$'
            val open = if (display) i + 2 else i + 1
            val closeToken = if (display) "$$" else "$"
            val close = s.indexOf(closeToken, open)
            if (close < 0) {
                // 未闭合：原样当文字，避免吞掉后半段
                plain.append(s.substring(i))
                i = s.length
                continue
            }
            val math = s.substring(open, close)
            if (display || (allowDisplay && isLongOrComplexFormula(math))) {
                flush()
                out += Seg.Display(math)
            } else {
                // 行内公式保持在段落文字里，用 `$..$` 包回去，稍后由 annotateMixed 处理
                plain.append('$').append(math).append('$')
            }
            i = close + closeToken.length
        }
        flush()
        return out
    }

    private fun isLongOrComplexFormula(math: String): Boolean {
        if (math.length >= 28) return true
        return "\\frac" in math || "\\dfrac" in math || "\\tfrac" in math ||
            "\\sqrt" in math || "\\sum" in math || "\\prod" in math ||
            "\\int" in math || "\\begin{" in math
    }

    /** 把「普通文字 + 行内 `$公式$`」压成一条 AnnotatedString，保证能正常换行并保护中英文标点边界 */
    private fun annotateMixed(
        text: String,
        baseSp: Float,
        mathFont: FontFamily,
        mathColor: Color
    ): AnnotatedString = buildAnnotatedString {
        var i = 0
        val buf = StringBuilder()
        var lastAppended: Char? = null

        fun flushBuf() {
            if (buf.isNotEmpty()) {
                val safe = ChineseTypography.applyKinsoku(buf.toString())
                if (safe.isNotEmpty()) {
                    val prev = lastAppended
                    val first = safe.first()
                    if (prev != null && !prev.isWhitespace() && prev != ChineseTypography.WJ &&
                        ChineseTypography.isNoLineStart(first) && !ChineseTypography.isNoLineEnd(prev)
                    ) {
                        append(ChineseTypography.WJ)
                    }
                    append(safe)
                    lastAppended = safe.last()
                }
                buf.clear()
            }
        }

        while (i < text.length) {
            val ch = text[i]
            if (ch == '\\' && i + 1 < text.length && text[i + 1] == '$') {
                buf.append('$')
                i += 2
                continue
            }
            if (ch != '$') {
                buf.append(ch)
                i++
                continue
            }
            val close = text.indexOf('$', i + 1)
            if (close < 0) {
                buf.append(text.substring(i))
                break
            }
            flushBuf()
            val prev = lastAppended
            if (prev != null && ChineseTypography.isNoLineEnd(prev)) {
                append(ChineseTypography.WJ)
            }
            val mathAnnotated = annotate(text.substring(i + 1, close), baseSp, true, mathFont)
            pushStyle(SpanStyle(color = mathColor))
            append(mathAnnotated)
            pop()
            if (mathAnnotated.isNotEmpty()) {
                lastAppended = mathAnnotated.last()
            }
            i = close + 1
        }
        flushBuf()
    }

    /**
     * 混排渲染：普通文字按 [style] 输出，行内公式与正文同处一行，
     * 行间公式（`$$..$$`）单独成行并居中；多段落自动拆分为独立段落并附加阅读段间距。
     *
     * @param allowDisplay 是否把 `$$..$$` 当行间公式单独成行。选项、按钮、标签这类
     *        高度受限的场景必须传 false——否则一个 `$$` 就会把整行撑成两行并居中错位。
     */
    @Composable
    fun LatexText(
        text: String,
        modifier: Modifier = Modifier,
        style: TextStyle = MaterialTheme.typography.bodyLarge,
        color: Color = MaterialTheme.colorScheme.onSurface,
        mathFontFamily: FontFamily = KatexFonts.Main,
        maxLines: Int = Int.MAX_VALUE,
        textAlign: TextAlign? = null,
        allowDisplay: Boolean = true,
        paragraphSpacing: Dp = Dp.Unspecified
    ) {
        val segs = remember(text, allowDisplay) { splitSegments(text, allowDisplay) }
        val baseSp = if (style.fontSize.isSp) style.fontSize.value else 15f
        val resolvedStyle = ChineseTypography.applyStyle(style)
        val overflow = if (maxLines < Int.MAX_VALUE) TextOverflow.Ellipsis else TextOverflow.Clip

        // 行数受限的预览场景：保持单 Text 渲染以确保 maxLines 截断生效
        if (maxLines < Int.MAX_VALUE && segs.size == 1 && segs[0] is Seg.Plain) {
            val body = (segs[0] as Seg.Plain).text
            if ('$' !in body) {
                val safe = remember(body) { ChineseTypography.applyKinsoku(body) }
                Text(
                    text = safe,
                    modifier = modifier,
                    style = resolvedStyle,
                    color = color,
                    maxLines = maxLines,
                    overflow = overflow,
                    textAlign = textAlign
                )
            } else {
                Text(
                    text = remember(body, baseSp) {
                        annotateMixed(body, baseSp, mathFontFamily, color)
                    },
                    modifier = modifier,
                    style = resolvedStyle,
                    color = color,
                    maxLines = maxLines,
                    overflow = overflow,
                    textAlign = textAlign
                )
            }
            return
        }

        // 将普通文本按段落拆分，消除空行并统一管理段间距
        val items = remember(segs) {
            buildList {
                segs.forEach { seg ->
                    when (seg) {
                        is Seg.Plain -> {
                            val paras = ChineseTypography.splitParagraphs(seg.text)
                            if (paras.isEmpty()) {
                                if (seg.text.isNotBlank()) add(Seg.Plain(seg.text))
                            } else {
                                paras.forEach { add(Seg.Plain(it)) }
                            }
                        }
                        is Seg.Display -> add(seg)
                    }
                }
            }
        }

        if (items.size == 1 && items[0] is Seg.Plain) {
            val body = (items[0] as Seg.Plain).text
            if ('$' !in body) {
                val safe = remember(body) { ChineseTypography.applyKinsoku(body) }
                Text(
                    text = safe,
                    modifier = modifier,
                    style = resolvedStyle,
                    color = color,
                    maxLines = maxLines,
                    overflow = overflow,
                    textAlign = textAlign
                )
                return
            }
            Text(
                text = remember(body, baseSp) {
                    annotateMixed(body, baseSp, mathFontFamily, color)
                },
                modifier = modifier,
                style = resolvedStyle,
                color = color,
                maxLines = maxLines,
                overflow = overflow,
                textAlign = textAlign
            )
            return
        }

        val plainCount = items.count { it is Seg.Plain }
        val gap = if (paragraphSpacing != Dp.Unspecified) {
            paragraphSpacing
        } else {
            ChineseTypography.paragraphSpacing(plainCount.coerceAtLeast(items.size), baseSp)
                .coerceAtLeast(6.dp)
        }

        Column(
            modifier = modifier,
            verticalArrangement = Arrangement.spacedBy(gap)
        ) {
            items.forEach { seg ->
                when (seg) {
                    is Seg.Plain -> {
                        if ('$' !in seg.text) {
                            val safe = remember(seg.text) { ChineseTypography.applyKinsoku(seg.text) }
                            Text(
                                text = safe,
                                style = resolvedStyle,
                                color = color,
                                maxLines = maxLines,
                                overflow = overflow,
                                textAlign = textAlign
                            )
                        } else {
                            Text(
                                text = remember(seg.text, baseSp) {
                                    annotateMixed(seg.text, baseSp, mathFontFamily, color)
                                },
                                style = resolvedStyle,
                                color = color,
                                maxLines = maxLines,
                                overflow = overflow,
                                textAlign = textAlign
                            )
                        }
                    }
                    is Seg.Display -> LatexView(
                        source = seg.math,
                        style = resolvedStyle,
                        color = color,
                        mathFontFamily = mathFontFamily
                    )
                }
            }
        }
    }
}
