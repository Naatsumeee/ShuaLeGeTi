package com.examhelper.shua

import com.examhelper.shua.ui.theme.Latex
import com.examhelper.shua.ui.theme.KatexFonts
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.unit.sp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LatexKatexUpgradeTest {

    @Test
    fun inlinePairedScriptsHaveOneColumnRegardlessOfInputOrder() {
        for (source in listOf("x_i^2", "x^2_i", """\bar{x}_i^2""", """\bar{x}^2_i""")) {
            val formula = Latex.annotate(source, 13f)
            assertEquals("x2i", formula.text)
            val pair = formula.getStringAnnotations(Latex.SCRIPT_PAIR_TAG, 0, formula.length).single()
            assertEquals(1, pair.start)
            assertEquals(3, pair.end)
            assertEquals("1", pair.item)
            val accent = formula.getStringAnnotations(Latex.ACCENT_TAG, 0, formula.length)
            assertEquals(source.contains("bar"), accent.isNotEmpty())
            if (accent.isNotEmpty()) assertEquals(1, accent.single().end)
        }
        val single = Latex.annotate("x_i", 13f)
        assertTrue(single.getStringAnnotations(Latex.SCRIPT_PAIR_TAG, 0, single.length).isEmpty())
    }

    @Test
    fun `cdot maps to mathematical dot operator instead of latin middle dot`() {
        val annotated = Latex.annotate("""a \cdot b""", baseSp = 15f)
        assertTrue(annotated.text.contains('⋅'))
        assertFalse(annotated.text.contains('·'))
    }

    @Test
    fun `inline accents keep combining marks and nested frac bar never prints literal bar`() {
        val inlineBar = Latex.annotate("""\bar{x}^{2}""", baseSp = 15f)
        assertEquals("x2", inlineBar.text)
        assertEquals(0, inlineBar.getStringAnnotations(Latex.ACCENT_TAG, 0, 2).single().start)
        assertEquals(1, inlineBar.getStringAnnotations(Latex.ACCENT_TAG, 0, 2).single().end)
        assertTrue(inlineBar.spanStyles.any {
            it.start == 0 && it.end == 1 && it.item.fontFamily == KatexFonts.MathItalic &&
                it.item.fontStyle == FontStyle.Italic
        })
        assertTrue(inlineBar.spanStyles.any { it.start == 1 && (it.item.baselineShift?.multiplier ?: 0f) > 0f })

        val fracBar = Latex.annotate("""\frac{\bar{x}}{n}""", baseSp = 15f).text
        assertFalse("Should not leak literal command name 'bar'", fracBar.contains("bar"))
        assertTrue(fracBar.contains('x'))
        assertTrue(fracBar.contains('n'))
    }

    @Test
    fun slantedRelationsAndGreekVariantsResolveInAppAndPdf() {
        val math = """\alpha \geqslant \epsilon \leqslant \varphi"""
        val condensed = "α⩾ϵ⩽φ"
        assertEquals(condensed, Latex.annotate(math, 16f).text.replace(" ", ""))
        assertEquals(condensed, Latex.debugTree(math))
        val wrapped = "$" + math + "$"
        assertEquals(condensed, Latex.parseInlineMixed(wrapped).joinToString("") { it.text }.replace(" ", ""))
        assertTrue(Latex.annotate("x", 16f).spanStyles.any { it.item.fontSize == 16.sp })
    }

    @Test
    fun unsupportedOrIncompleteFormulaKeepsWholeOriginal() {
        for (math in listOf("""x+\unknown{y}""", """\frac{x}""", "x^{2", "x^", """\sqrt[3{x}""")) {
            val original = "$" + math + "$"
            assertEquals(original, Latex.annotate(math, 16f, original = original).text)
            assertEquals(original, Latex.parseInlineMixed(original).joinToString("") { it.text })
        }
        assertEquals("α", Latex.annotate("""x^\alpha""", 16f).text.substring(1))
    }

    @Test
    fun allDelimiterStylesRetainSourceAndSkipEscapedDollar() {
        val inline = """\(\bar{x}\)"""
        assertEquals("""\bar{x}""", Latex.mathAt(inline, 0)?.source)
        val display = """\[\hat{x}\]"""
        assertEquals(display, (Latex.splitTextAndMath(display).single() as Latex.TextPiece.Display).original)
        val withDollar = "\\text{a\\\$b}+x"
        assertEquals(withDollar, Latex.mathAt("$" + withDollar + "$", 0)?.source)
        assertEquals(null, Latex.mathAt("\\(x+1$", 0))
    }

    @Test
    fun `left right escaped braces and blackboard bold parse cleanly`() {
        val braced = Latex.annotate("""\left\{ x \in \mathbb{R} \right\}""", baseSp = 15f).text
        assertTrue(braced.contains('{'))
        assertTrue(braced.contains('}'))
        assertTrue(braced.contains('ℝ'))
        assertFalse(braced.contains("\\{"))
    }

    @Test
    fun `display parser distinguishes tilde and ddot accent kinds and bold txt`() {
        val nodes = Latex.parseNodes("""\tilde{x} + \ddot{y} + \mathbf{v}""")
        val accents = nodes.filterIsInstance<Latex.Node.Accent>()
        assertEquals(2, accents.size)
        assertEquals(6, accents[0].kind) // tilde
        assertEquals(7, accents[1].kind) // ddot
        val bold = nodes.filterIsInstance<Latex.Node.Txt>().firstOrNull { it.bold }
        assertTrue(bold != null && bold.text == "v")
    }
}
