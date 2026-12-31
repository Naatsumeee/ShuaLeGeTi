package com.examhelper.shua

import com.examhelper.shua.data.ocr.PageRules
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OcrReviewRequestedTest {
    @Test fun onlyExplicitReviewOptionCodesRequestReview() {
        for (code in 10..12) {
            assertTrue("optionCode=$code", PageRules.reviewRequested(code))
        }
        for (code in listOf(Int.MIN_VALUE, -1, 0, 1, 2, 3, 9, 13, Int.MAX_VALUE)) {
            assertFalse("optionCode=$code", PageRules.reviewRequested(code))
        }
    }
}
