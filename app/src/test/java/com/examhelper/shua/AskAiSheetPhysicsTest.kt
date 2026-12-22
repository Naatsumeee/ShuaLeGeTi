package com.examhelper.shua

import com.examhelper.shua.ui.study.AskAiSheetPhysics
import com.examhelper.shua.ui.study.AskAiSheetPhysics.SheetSnapTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AskAiSheetPhysicsTest {

    @Test
    fun `low drag or downward fling dismisses sheet`() {
        assertEquals(SheetSnapTarget.Dismiss, AskAiSheetPhysics.resolveTarget(0.25f, 0f))
        assertEquals(SheetSnapTarget.Dismiss, AskAiSheetPhysics.resolveTarget(0.60f, 1500f))
    }

    @Test
    fun `high drag or upward fling expands fullscreen`() {
        assertEquals(SheetSnapTarget.Fullscreen, AskAiSheetPhysics.resolveTarget(0.82f, 0f))
        assertEquals(SheetSnapTarget.Fullscreen, AskAiSheetPhysics.resolveTarget(0.55f, -1500f))
    }

    @Test
    fun `mid drag settles freely at user height`() {
        val mid = AskAiSheetPhysics.resolveTarget(0.54f, 0f)
        assertTrue(mid is SheetSnapTarget.Free)
        assertEquals(0.54f, (mid as SheetSnapTarget.Free).fraction, 0.001f)
    }
}
