package com.examhelper.shua

import androidx.compose.ui.unit.dp
import com.examhelper.shua.ui.theme.ChineseTypography
import com.examhelper.shua.ui.theme.ChineseTypography.WJ
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChineseTypographyTest {

    @Test
    fun kinsokuProtectsNoLineStartAndNoLineEndPunctuation() {
        val out = ChineseTypography.applyKinsoku("题目如下（见图），请回答。")
        assertEquals("题目如下（${WJ}见图${WJ}）${WJ}，请回答${WJ}。", out)
    }

    @Test
    fun kinsokuAllowsBreakBetweenClosingCommaAndOpeningQuote() {
        val out = ChineseTypography.applyKinsoku("年，“全")
        // 逗号与左引号之间不插 WJ，允许在此合法换行；同时不让逗号落行首、不让左引号落行尾
        assertEquals("年${WJ}，“${WJ}全", out)
    }

    @Test
    fun blankFillParenthesesStayTogetherWithNbspAndJoiner() {
        val out = ChineseTypography.applyKinsoku("马克思主义是（   ）的科学理论(  )。")
        assertEquals(
            "马克思主义是（${WJ}\u00A0${WJ}\u00A0${WJ}\u00A0${WJ}）的科学理论(${WJ}\u00A0${WJ}\u00A0${WJ})${WJ}。",
            out
        )
    }

    @Test
    fun numbersUnitsAndShortCodesDoNotBreakMidToken() {
        assertEquals("1848${WJ}年", ChineseTypography.applyKinsoku("1848年"))
        assertEquals("37${WJ}.5${WJ}℃", ChineseTypography.applyKinsoku("37.5℃"))
        assertEquals("50${WJ}mg", ChineseTypography.applyKinsoku("50mg"))
        assertEquals("100${WJ}%", ChineseTypography.applyKinsoku("100%"))
        assertEquals("A1${WJ}型", ChineseTypography.applyKinsoku("A1型"))
        assertEquals("pH${WJ}值", ChineseTypography.applyKinsoku("pH值"))
        assertEquals("甲${WJ}—${WJ}—乙", ChineseTypography.applyKinsoku("甲——乙"))
        assertEquals("等${WJ}…${WJ}…", ChineseTypography.applyKinsoku("等……"))
    }

    @Test
    fun applyKinsokuIsIdempotent() {
        val samples = listOf(
            "马克思指出（见第3章）：“实践是检验真理的标准。”——1848年，100%正确。",
            "患者体温37.5℃，给予50mg药物，属于A1型题（   ）。",
            "普通句子，没有特殊符号。"
        )
        for (sample in samples) {
            val once = ChineseTypography.applyKinsoku(sample)
            val twice = ChineseTypography.applyKinsoku(once)
            assertEquals(once, twice)
        }
    }

    @Test
    fun splitParagraphsCleansBlankLinesAndPreservesIndent() {
        val raw = "\u3000\u3000第一段内容。\r\n\r\n  \r\n\u3000\u3000第二段内容。   \n第三段。"
        val paras = ChineseTypography.splitParagraphs(raw)
        assertEquals(
            listOf("\u3000\u3000第一段内容。", "\u3000\u3000第二段内容。", "第三段。"),
            paras
        )
    }

    @Test
    fun paragraphSpacingScalesWithCountAndFontSize() {
        assertEquals(0.dp, ChineseTypography.paragraphSpacing(1, 16f))
        val twoBody = ChineseTypography.paragraphSpacing(2, 16f)
        val multiBody = ChineseTypography.paragraphSpacing(3, 16f)
        assertTrue(twoBody > 0.dp)
        assertTrue(multiBody > twoBody)

        val twoSmall = ChineseTypography.paragraphSpacing(2, 12f)
        val multiSmall = ChineseTypography.paragraphSpacing(4, 12f)
        assertTrue(twoSmall > 0.dp)
        assertTrue(multiSmall > twoSmall)
    }
}
