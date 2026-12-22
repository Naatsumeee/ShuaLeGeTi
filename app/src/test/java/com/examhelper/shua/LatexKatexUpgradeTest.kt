package com.examhelper.shua

import com.examhelper.shua.ui.theme.Latex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LatexKatexUpgradeTest {

    @Test
    fun `cdot maps to mathematical dot operator instead of latin middle dot`() {
        val annotated = Latex.annotate("""a \cdot b""", baseSp = 15f)
        assertTrue(annotated.text.contains('⋅'))
        assertFalse(annotated.text.contains('·'))
    }

    @Test
    fun `inline accents keep combining marks and nested frac bar never prints literal bar`() {
        val inlineBar = Latex.annotate("""\bar{x}""", baseSp = 15f).text
        assertTrue(inlineBar.contains("x"))
        assertTrue(inlineBar.contains('\u0304'))

        val fracBar = Latex.annotate("""\frac{\bar{x}}{n}""", baseSp = 15f).text
        assertFalse("Should not leak literal command name 'bar'", fracBar.contains("bar"))
        assertTrue(fracBar.contains('x'))
        assertTrue(fracBar.contains('n'))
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
