package com.examhelper.shua

import com.examhelper.shua.ui.theme.VisibleSlot
import com.examhelper.shua.ui.theme.shouldSwapDown
import com.examhelper.shua.ui.theme.shouldSwapUp
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DragReorderGuardTest {

    @Test
    fun shouldSwapDown_requiresUpdatedLayoutOrderAndCenterCrossing() {
        val cur = VisibleSlot(index = 1, offset = 200, size = 100)
        val next = VisibleSlot(index = 2, offset = 310, size = 100)
        assertFalse(shouldSwapDown(350f, cur, next))
        assertTrue(shouldSwapDown(370f, cur, next))

        val staleNext = VisibleSlot(index = 0, offset = 50, size = 100)
        assertFalse(shouldSwapDown(370f, cur, staleNext))
    }

    @Test
    fun shouldSwapUp_requiresUpdatedLayoutOrderAndCenterCrossing() {
        val cur = VisibleSlot(index = 2, offset = 310, size = 100)
        val prev = VisibleSlot(index = 1, offset = 200, size = 100)
        assertFalse(shouldSwapUp(250f, cur, prev))
        assertTrue(shouldSwapUp(240f, cur, prev))

        val stalePrev = VisibleSlot(index = 3, offset = 420, size = 100)
        assertFalse(shouldSwapUp(240f, cur, stalePrev))
    }
}
