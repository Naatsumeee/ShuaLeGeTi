package com.examhelper.shua

import com.examhelper.shua.data.importjob.ReviewStore
import com.examhelper.shua.data.ocr.*
import com.examhelper.shua.data.storage.AppStorage
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class OcrRiskCalibrationTest {
    private val ctx = RuntimeEnvironment.getApplication()
    private val store = ReviewStore(ctx, "risk-calibration-test")
    @After fun clean() = AppStorage.deleteImportArtifacts(ctx, store.id)

    private fun row(y: Int, strong: Boolean = false) = OcrBlock(
        "题目文字", Box(10, y, 510, y + 30), disputed = strong
    )

    @Test fun benignEvidenceDoesNotAccumulateIntoSevereConflict() {
        val blocks = listOf(
            row(10, true).copy(restored = true),
            row(50, true).copy(weakAlternative = true),
            row(90).copy(suspect = true)
        )
        assertFalse(PageRules.pauseDispatch(PageRules.conflict(blocks)))
        assertFalse(PageRules.needsVerification(blocks))
    }

    @Test fun duplicateBoxesAndSameVisualRowAreNotMultipleConflicts() {
        val a = row(10, true)
        val duplicates = listOf(a, a, a.copy(box = Box(520, 11, 800, 40))) +
            (1..7).map { row(50 + it * 40) }
        assertFalse(PageRules.pauseDispatch(PageRules.conflict(duplicates)))
    }

    @Test fun multipleIndependentStrongRowsStillPauseAndVerify() {
        val blocks = (0..2).map { row(10 + it * 40, true) } +
            (3..9).map { row(10 + it * 40) }
        assertTrue(PageRules.pauseDispatch(PageRules.conflict(blocks)))
        assertTrue(PageRules.needsVerification(blocks))
        val unlocated = List(3) { OcrBlock("内容", null, disputed = true) }
        assertTrue(PageRules.pauseDispatch(PageRules.conflict(unlocated)))
    }

    @Test fun thresholdUsesDistinctRowsAndIncludesExactlyTwentyPercent() {
        fun page(count: Int) = (0 until count).map { row(10 + it * 40, it < 3) }
        assertTrue(PageRules.pauseDispatch(PageRules.conflict(page(15))))
        assertFalse(PageRules.pauseDispatch(PageRules.conflict(page(16))))
    }

    @Test fun manyNormalBlocksOnSameRowsDoNotInflateSevereRatio() {
        val rows = (0 until 10).map { row(10 + it * 40, it < 3) }
        val extraOptions = (3 until 9).map {
            OcrBlock("选项", Box(520, 10 + it * 40, 800, 40 + it * 40))
        }
        val blocks = rows + extraOptions
        assertEquals(16, blocks.size)
        assertFalse(PageRules.pauseDispatch(PageRules.conflict(blocks)))
    }

    @Test fun sameHeightInSeparateColumnsCountsAsSeparateLines() {
        val layout = PageLayout.NONE.copy(columnCuts = listOf(500))
        val blocks = listOf(
            OcrBlock("左一", Box(10, 10, 400, 40), disputed = true),
            OcrBlock("右一", Box(600, 10, 950, 40), disputed = true),
            OcrBlock("左二", Box(10, 60, 400, 90), disputed = true)
        )
        assertTrue(PageRules.pauseDispatch(PageRules.conflict(blocks, layout)))
        assertTrue(PageRules.needsVerification(blocks, layout))
    }

    @Test fun isolatedCriticalWarningRequiresReviewAndVerificationWithoutPausing() {
        val critical = row(10, true).copy(critical = true)
        val note = PageRules.conflict(listOf(critical))
        assertTrue(PageRules.requiresReview(note))
        assertFalse(PageRules.pauseDispatch(note))
        assertTrue(PageRules.needsVerification(listOf(critical)))
        assertFalse(PageRules.needsVerification(listOf(row(10, true).copy(weakAlternative = true))))
    }

    @Test fun restoredKeysStayVisibleWithoutForcingReviewAndStillGetVerified() {
        val blocks = (0..2).map { row(10 + it * 40, true).copy(critical = true, restored = true) }
        val note = PageRules.conflict(blocks)
        assertTrue(note.contains("已修正"))
        assertFalse(PageRules.requiresReview(note))
        assertFalse(PageRules.pauseDispatch(note))
        assertTrue(PageRules.needsVerification(blocks))
        val mixed = PageRules.conflict(blocks + row(150, true).copy(critical = true))
        assertTrue(PageRules.requiresReview(mixed))
        assertTrue(mixed.contains("1 行需重点核对"))
        assertFalse(PageRules.pauseDispatch(mixed))
    }

    @Test fun compoundReasonsAndDetailsPreserveSeparatePolicies() {
        val key = "!请核对数字、符号或否定词，1 行识别存疑"
        val severe = "!正文区域几乎未识别出文字"
        assertTrue(PageRules.requiresReview("普通提示 · $key|RapidOCR · 精准"))
        assertFalse(PageRules.pauseDispatch("普通提示 · $key|RapidOCR · 精准"))
        assertTrue(PageRules.pauseDispatch("$key · $severe|RapidOCR · 精准"))
        assertTrue(PageRules.requiresReview("$key · $severe|RapidOCR · 精准"))
        assertFalse(PageRules.requiresReview("建议检查 · 部分文字可信度低|RapidOCR"))
    }

    @Test fun emptyAndEquivalentRereadsAreNotDisagreements() {
        val original = "1. 不少于 3.5 mg"
        for (candidate in listOf(null, "", "  ", original, "１．不少于３．５ｍｇ")) {
            assertFalse("candidate=$candidate", LocalLineRepair.hasDisagreement(original, candidate, 3))
        }
        assertTrue(LocalLineRepair.hasDisagreement(original, "1. 少于 3.5 mg", 3))
    }

    @Test fun reviewStorePreservesRiskNotesButOnlyExplicitInspectionOpensReview() {
        store.options.writeText("0")
        store.note(1).writeText("普通提示 · !请核对数字、符号或否定词，1 行识别存疑|精准")
        assertFalse(store.assess("测试文字"))
        assertTrue(PageRules.requiresReview(store.notes().getValue(1)))
        assertFalse(PageRules.pauseDispatch(store.notes().getValue(1)))
        store.note(1).writeText("普通提示 · !正文区域几乎未识别出文字|精准")
        assertFalse(store.assess("测试文字"))
        assertTrue(PageRules.requiresReview(store.notes().getValue(1)))
        assertTrue(PageRules.pauseDispatch(store.notes().getValue(1)))
        store.note(1).writeText("建议检查 · 部分文字可信度低|精准")
        assertFalse(store.assess("测试文字"))
        for (code in 10..12) {
            store.options.writeText(code.toString())
            assertTrue(store.assess("测试文字"))
        }
        for (code in 20..21) {
            store.options.writeText(code.toString())
            assertFalse(store.assess("测试文字"))
        }
    }
}
