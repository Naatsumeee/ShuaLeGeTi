package com.examhelper.shua

import com.examhelper.shua.data.ocr.Box
import com.examhelper.shua.data.ocr.MlKitOcrEngine
import com.examhelper.shua.data.ocr.OcrBlock
import com.examhelper.shua.data.ocr.PageLayout
import com.examhelper.shua.data.parse.QuestionImageTokens
import com.examhelper.shua.data.parse.TextQuestionParser
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class QuestionImageTokensTest {

    @Test
    fun `extractAndStrip removes tokens and preserves order`() {
        val raw = "1. 如图所示 [[IMG:qimg_1.jpg]] 下列哪项正确？\n[[IMG:qimg_2.png]]"
        val (clean, imgs) = QuestionImageTokens.extractAndStrip(raw)
        assertFalse(clean.contains("[[IMG:"))
        assertEquals(listOf("qimg_1.jpg", "qimg_2.png"), imgs)
    }

    @Test
    fun `TextQuestionParser binds pending and inline image tokens to questions`() {
        val text = """
            [[IMG:fig_before_1.jpg]]
            1. 下图所示细胞的分裂时期是
            [[IMG:fig_inline_1.jpg]]
            A. 前期
            B. 中期
            答案：B

            2. 另一道无图题
            A. 甲
            B. 乙
            答案：A
        """.trimIndent()

        val parsed = TextQuestionParser.parse(text)
        assertEquals(2, parsed.size)
        assertEquals(listOf("fig_before_1.jpg", "fig_inline_1.jpg"), parsed[0].images)
        assertFalse(parsed[0].stem.contains("[[IMG:"))
        assertTrue(parsed[1].images.isEmpty())
    }

    @Test
    fun `double column reading order places figure token inside right column`() {
        val layout = PageLayout(
            regions = emptyList(),
            columnCuts = listOf(500),
            tableBoxes = emptyList(),
            formulaBoxes = emptyList(),
            noiseBoxes = emptyList(),
            analyzed = true,
            figureBoxes = listOf(Box(550, 180, 900, 380))
        )
        val blocks = listOf(
            OcrBlock("1. 左栏第一题", Box(50, 100, 450, 140)),
            OcrBlock("2. 右栏第二题", Box(550, 100, 950, 140)),
            OcrBlock("[[IMG:fig_right.jpg]]", Box(550, 180, 900, 380)),
            OcrBlock("A. 右栏选项A", Box(550, 410, 950, 450))
        )
        val ordered = MlKitOcrEngine.rebuildReadingOrder(blocks, pageWidth = 1000, layout = layout)
        val lines = ordered.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val i1 = lines.indexOf("1. 左栏第一题")
        val i2 = lines.indexOf("2. 右栏第二题")
        val iImg = lines.indexOf("[[IMG:fig_right.jpg]]")
        val iOpt = lines.indexOf("A. 右栏选项A")
        assertTrue(i1 < i2 && i2 < iImg && iImg < iOpt)
    }
}
