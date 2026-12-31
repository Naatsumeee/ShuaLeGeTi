package com.examhelper.shua

import com.examhelper.shua.data.importjob.ReviewDraft
import com.examhelper.shua.data.ocr.Box
import com.examhelper.shua.data.ocr.FormulaGuard
import com.examhelper.shua.data.ocr.LineReview
import com.examhelper.shua.data.ocr.LocalLineRepair
import com.examhelper.shua.data.ocr.PageRules
import com.examhelper.shua.data.ocr.PhotoQuality
import com.examhelper.shua.data.ocr.OcrBlock
import com.examhelper.shua.data.ocr.OcrPageResult
import com.examhelper.shua.data.ocr.PageLayout
import com.examhelper.shua.data.ocr.ReviewRegion
import org.junit.Assert.*
import org.junit.Test

/** Regressions for evidence-preserving review. No Android runtime or OCR model is needed. */
class PhotoReviewDTest {
    @Test fun retryCoordinatesReturnToOriginalPhotoForReviewAndFigures() {
        val page = OcrPageResult("题干", listOf(OcrBlock("题干", Box(20, 40, 100, 80))), 200, 400,
            layout = PageLayout.NONE.copy(figureBoxes = listOf(Box(40, 100, 160, 200)),
                formulaBoxes = listOf(Box(20, 40, 100, 80))))
        val restored = PhotoQuality.restore(page, 100, 200, 0f)
        assertEquals(Box(10, 20, 50, 40), restored.blocks.single().box)
        assertEquals(Box(20, 50, 80, 100), restored.layout.figureBoxes.single())
        assertEquals(Box(10, 20, 50, 40), restored.layout.formulaBoxes.single())
        assertEquals(100, restored.pageWidth)
        assertEquals(200, restored.pageHeight)
        val rotated = PhotoQuality.restore(page, 100, 200, 3f)
        val box = rotated.blocks.single().box!!
        assertTrue(box.left in 0..100 && box.right in 0..100 && box.left < box.right)
        assertTrue(box.top in 0..200 && box.bottom in 0..200 && box.top < box.bottom)
    }

    @Test fun explicitUnicodeSuperscriptsAreNormalizedWithoutTouchingProtectedText() {
        assertEquals("\$x^{2}\$", FormulaGuard.normalize("x²"))
        assertEquals("\$10^{-3}\$", FormulaGuard.normalize("10⁻³"))
        for (text in listOf("\$x^2\$", "剂量 10 mg/kg", "H₂O", "x²√y", "积分 ∫x² dx")) {
            assertEquals(text, FormulaGuard.normalize(text))
        }
    }

    @Test fun complexMathAndSensitiveChangesRequireReview() {
        for (text in listOf("√x", "∫x dx", "∑x")) assertTrue(FormulaGuard.complex(text))
        assertFalse(FormulaGuard.complex("剂量 0.5 mg"))
        for ((a, b) in listOf("0.05mg" to "0.5mg", "-2℃" to "2℃",
            "α=1" to "β=1", "1mg" to "1μg")) {
            assertTrue("$a -> $b", FormulaGuard.sensitiveChange(a, b))
        }
        assertFalse(FormulaGuard.sensitiveChange("剂量为 1mg", "剂量为1mg"))
    }

    @Test fun regionReplacementNeedsOneExactLineAndPreservesEverythingElse() {
        val page = "第一题\n原始行\n[[IMG:formula]]\n第二题"
        assertEquals("第一题\n新的行\n[[IMG:formula]]\n第二题",
            ReviewRegion.replaceUnique(page, "原始行", "新的行"))
        assertNull(ReviewRegion.replaceUnique("原始行\n原始行", "原始行", "新的行"))
        assertNull(ReviewRegion.replaceUnique(page, "原始", "新的行"))
        assertNull(ReviewRegion.replaceUnique(page, "原始行", ""))
        assertNull(ReviewRegion.replaceUnique(page, "原始行", "甲\n乙"))
        assertNull(ReviewRegion.replaceUnique(page, "原始行", "[[IMG:other]]"))
    }

    @Test fun aSecondReadCannotSilentlyChangeDoseOrExponent() {
        for ((original, candidate) in listOf(
            "剂量为0.05mg" to "剂量为0.5mg",
            "温度-2℃" to "温度2℃",
            "浓度1×10^3" to "浓度1×10^8",
            "参考答案：B" to "参考答案：D"
        )) {
            val result = LineReview.check(original, candidate, FloatArray(candidate.length) { .99f })
            assertEquals(original, result.text)
            assertFalse(result.restored)
            assertTrue(result.uncertain)
        }
        assertTrue(LocalLineRepair.critical("剂量0.05mg", "剂量0.5mg"))
        assertTrue(LocalLineRepair.critical("-2℃", "2℃"))
        assertTrue(LocalLineRepair.critical("答案：B", "答案：D"))
    }

    @Test fun retryCannotReplaceAUserEditOrDropItsImage() {
        val old = mapOf(1 to "正文 [[IMG:formula-1]]", 2 to "原页", 3 to "另一页")
        val draft = ReviewDraft("source", mapOf(2 to "用户修订"), mapOf(
            1 to "重读文字", 2 to "重读文字", 3 to "更新文字"
        ))
        assertEquals(mapOf(3 to "更新文字"), draft.eligible(old))
    }

    @Test fun batchRetryDoesNotAcceptChangedDoseNumberOrAnswer() {
        val original = mapOf(1 to "剂量为0.05mg", 2 to "答案：B", 3 to "没有变更关键数字")
        val draft = ReviewDraft("source", emptyMap(), mapOf(
            1 to "剂量为0.5mg", 2 to "答案：D", 3 to "没有改变关键数字"
        ))
        assertEquals(mapOf(3 to "没有改变关键数字"), draft.eligible(original))
    }

    @Test fun normalizedRegionStaysInsideSource() {
        assertEquals(ReviewRegion(0f, 0.1f, 0.5f, 1f),
            ReviewRegion.from(Box(-30, 20, 100, 300), 200, 200, false))
        assertNull(ReviewRegion.from(Box(100, 50, 100, 75), 200, 200, false))
        assertNull(ReviewRegion.from(Box(-30, -30, -2, -2), 200, 200, false))
        assertNull(ReviewRegion.from(Box(0, 0, 100, 100), 0, 200, false))
    }

    @Test fun criticalWarningDoesNotCauseUnrelatedEarlyChunksToPause() {
        val warning = "!请核对数字、符号或否定词，1 行识别存疑"
        assertFalse(PageRules.pauseDispatch(warning))
        assertTrue(PageRules.pauseDispatch("$warning · !正文区域几乎未识别出文字"))
    }
}
