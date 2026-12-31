package com.examhelper.shua.data.ocr

/** Never infer superscripts from a baseline digit or an OCR disagreement. */
internal object FormulaGuard {
    private const val elevated = "⁰¹²³⁴⁵⁶⁷⁸⁹⁻⁺"
    private val power = Regex("""(?<![a-zA-Z0-9_.])([xyzXYZ]|10)([⁻⁺]?[⁰¹²³⁴⁵⁶⁷⁸⁹]{1,3})(?![⁰¹²³⁴⁵⁶⁷⁸⁹⁻⁺a-zA-Z0-9])""")
    private val difficult = Regex("""[√∫∮∑∏⎡⎣⎤⎦⎛⎞⎧⎨⎩⁄]|\\(?:frac|sqrt|begin|int)\b|[0-9xyz]\s*\^\s*(?:[?？]|$)""")
    private val tokens = Regex("""\d+(?:[.．]\d+)?|[⁰¹²³⁴⁵⁶⁷⁸⁹⁻⁺₀-₉α-ωΑ-Ωµ±+−=<>≥≤≠^×÷%°℃∓∂∫√∑∏\u0300-\u036f-]|(?:[μµmunpdk]?g|[μµm]?mol|[μµm]?L|ml|IU|mEq|mmHg|单位)(?![a-zA-Z])""")

    fun complex(text: String) = difficult.containsMatchIn(text)

    // Only collapse redundant degree signs after an explicit number. A bare C could be
    // a choice label or a variable; never infer a missing degree sign or change a dose.
    private val celsius = Regex("""(?<=[0-9０-９])([ \t]*)(?:°{1,2}℃|°{1,2}C)(?![a-zA-Z])""")
    fun units(text: String): String =
        if ('°' !in text || '$' in text) text else celsius.replace(text) { it.groupValues[1] + "℃" }

    // Only a measured body temperature with an explicit preceding cue. A lone
    // option C, chemical notation and equations must not gain a degree symbol.
    private val bodyTemperature = Regex("""(体温(?:记录)?(?:为|是|达|升至|降至|[:：])?[ \t]*[34][0-9](?:\.[0-9])?)C(?=$|[，。；、！？,; \t])""")
    fun normalize(input: String): String {
        val folded = units(input)
        val text = if ("体温" in folded && 'C' in folded && '$' !in folded && !complex(folded))
            bodyTemperature.replace(folded) { it.groupValues[1] + "℃" } else folded
        if ('$' in text || complex(text) || text.none { it in elevated }) return text
        return power.replace(text) { m ->
            val exponent = m.groupValues[2].map { "0123456789-+"[elevated.indexOf(it)] }.joinToString("")
            "$" + m.groupValues[1] + "^{" + exponent + "}$"
        }
    }

    fun sensitiveChange(a: String, b: String): Boolean {
        fun signature(s: String): List<String> {
            val folded = buildString {
                for (c in units(s)) if (!c.isWhitespace()) append(if (c in '！'..'～') c - 0xfee0 else c)
            }
            return tokens.findAll(folded).map { it.value }.toList()
        }
        return signature(a) != signature(b)
    }

    fun overlaps(box: Box, formula: Box) =
        minOf(box.right, formula.right) > maxOf(box.left, formula.left) &&
            minOf(box.bottom, formula.bottom) > maxOf(box.top, formula.top)

    fun uncertain(page: OcrPageResult): List<Box> {
        val boxes = page.layout.formulaBoxes.filter { formula ->
            val inside = page.blocks.filter { it.box?.let { b -> overlaps(b, formula) } == true }
            inside.size != 1 || inside.any { it.suspect || complex(it.text) ||
                formula.height > it.box!!.height * 1.4 || normalize(it.text) == it.text && '^' !in it.text }
        }
        val unboxed = page.blocks.filter { complex(it.text) }.mapNotNull { it.box }
            .filter { b -> boxes.none { overlaps(it,b) } }
        return (boxes + unboxed).distinct()
    }
}
