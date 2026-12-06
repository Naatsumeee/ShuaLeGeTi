package com.examhelper.shua.ui.theme

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 中文排印与断行规则：
 * 1. API 33+ 启用系统级严格中文禁则 + 词组断行（[CjkLineBreak] + [Hyphens.None]）；
 * 2. 全版本通过零宽连字符 [WJ]（`\u2060`）保护避头/避尾标点、填空括号与常见数字单位，
 *    避免行尾出现孤立标点或无意义断词；
 * 3. 多段落题干拆分为独立段落并自适应段间距。
 */
object ChineseTypography {
    const val WJ: Char = '\u2060'

    val CjkLineBreak: LineBreak = LineBreak(
        strategy = LineBreak.Strategy.HighQuality,
        strictness = LineBreak.Strictness.Strict,
        wordBreak = LineBreak.WordBreak.Phrase
    )

    /** 避尾标点：不应孤立留在行末 */
    private val NO_LINE_END: Set<Char> = setOf(
        '（', '(', '「', '『', '《', '【', '[', '“', '‘', '〈', '〔', '｛', '{'
    )

    /** 避头标点：不应孤立落在行首（不含直引号 `"` / `'`，避免误伤开引号） */
    private val NO_LINE_START: Set<Char> = setOf(
        '，', '。', '、', '；', '：', '？', '！',
        '）', ')', '」', '』', '》', '】', ']', '”', '’', '〉', '〕', '｝', '}',
        '…', '—', '·', '％', '%', '‰', '℃', '°',
        ',', '.', ';', ':', '?', '!'
    )

    private val BLANK_PARENS_RE = Regex("""([（(])([ \t\u00A0\u3000]{0,12})([）)])""")
    private val NUMBER_UNIT_RE = Regex(
        """(\d+(?:\.\d+)?)(?=[%％‰℃°年月日天时分秒次个项倍题页章条型级类种元万亿]|(?:mL|ml|mg|kg|cm|mm|μm|um|nm|kPa|mmHg|mol|Hz|kHz|MHz|kV|mV|mA|kW|km|m|g|L|s|h|K|V|A|W|Ω)\b)"""
    )
    private val CODE_SUFFIX_RE = Regex("""(?<![A-Za-z])([A-Za-z]{1,4}\d{0,2})([型级类值期区组法])""")

    fun isNoLineEnd(ch: Char): Boolean = ch in NO_LINE_END

    fun isNoLineStart(ch: Char): Boolean = ch in NO_LINE_START

    /** 在未显式指定断行/连字符策略时，附加中文严格禁则样式。 */
    fun applyStyle(style: TextStyle): TextStyle {
        val lb = if (style.lineBreak == LineBreak.Unspecified) CjkLineBreak else style.lineBreak
        val hy = if (style.hyphens == Hyphens.Unspecified) Hyphens.None else style.hyphens
        return if (lb == style.lineBreak && hy == style.hyphens) style
        else style.copy(lineBreak = lb, hyphens = hy)
    }

    /**
     * 对纯文本（非 LaTeX 源码）注入零宽连字保护（幂等）：
     * - 填空括号 `（  ）` / `(  )` 整块防拆行；
     * - 数字+短单位（如 `1848年`、`37.5℃`、`50mg`、`100%`）与短编号（如 `A1型`、`pH值`）防断词；
     * - 避头标点前、避尾标点后插 `WJ`，并保留 `，“` 之间的合法换行点。
     */
    fun applyKinsoku(plain: String): String {
        if (plain.isEmpty()) return plain

        // 1. 填空括号整块防拆
        var s = BLANK_PARENS_RE.replace(plain) { m ->
            val inner = m.groupValues[2].replace(' ', '\u00A0').replace('\t', '\u00A0')
            buildString {
                append(m.groupValues[1])
                for (c in inner) {
                    append(WJ)
                    append(c)
                }
                append(WJ)
                append(m.groupValues[3])
            }
        }

        // 2. 数字+短单位、字母编号+单字后缀防断词
        s = NUMBER_UNIT_RE.replace(s) { m -> "${m.groupValues[1]}$WJ" }
        s = CODE_SUFFIX_RE.replace(s) { m -> "${m.groupValues[1]}$WJ${m.groupValues[2]}" }

        // 3. 避头/避尾标点单遍保护
        val out = StringBuilder(s.length + 16)
        for (i in s.indices) {
            val ch = s[i]
            if (ch in NO_LINE_START && out.isNotEmpty()) {
                val prev = out[out.length - 1]
                if (!prev.isWhitespace() && prev != WJ && prev !in NO_LINE_END) {
                    out.append(WJ)
                }
            }
            out.append(ch)
            if (ch in NO_LINE_END && i + 1 < s.length) {
                val next = s[i + 1]
                if (!next.isWhitespace() && next != WJ) {
                    out.append(WJ)
                }
            }
        }
        return out.toString()
    }

    /** 将多行文本拆分为独立非空段落，保留段首缩进（仅 trimEnd）。 */
    fun splitParagraphs(text: String): List<String> {
        if (text.isEmpty()) return emptyList()
        return text
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .split('\n')
            .map { it.trimEnd() }
            .filter { it.isNotBlank() }
    }

    /** 根据段落数量与字号计算阅读友好的段间距。 */
    fun paragraphSpacing(paragraphCount: Int, baseSp: Float): Dp {
        if (paragraphCount <= 1) return 0.dp
        return if (baseSp >= 15f) {
            if (paragraphCount >= 3) 11.dp else 8.dp
        } else {
            if (paragraphCount >= 3) 8.dp else 6.dp
        }
    }
}
