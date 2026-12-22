package com.examhelper.shua

import com.examhelper.shua.ui.sound.Haptics
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HapticsSettleThrottleTest {

    @Test
    fun `shouldEmitSettle debounces within 160ms`() {
        assertTrue(Haptics.shouldEmitSettle(nowMs = 100L, lastMs = 0L))
        assertFalse(Haptics.shouldEmitSettle(nowMs = 200L, lastMs = 100L))
        assertFalse(Haptics.shouldEmitSettle(nowMs = 259L, lastMs = 100L))
        assertTrue(Haptics.shouldEmitSettle(nowMs = 260L, lastMs = 100L))
    }
}
