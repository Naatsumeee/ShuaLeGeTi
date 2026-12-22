package com.examhelper.shua

import com.examhelper.shua.ui.study.StudyViewModel
import com.examhelper.shua.ui.study.StudyViewModel.Companion.StreakState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StreakRewardTest {

    @Test
    fun `resolveStreakMilestone fires at 3, 5, 10, 15 and nowhere else`() {
        assertNull(StudyViewModel.resolveStreakMilestone(0))
        assertNull(StudyViewModel.resolveStreakMilestone(1))
        assertNull(StudyViewModel.resolveStreakMilestone(2))
        assertEquals(3, StudyViewModel.resolveStreakMilestone(3))
        assertNull(StudyViewModel.resolveStreakMilestone(4))
        assertEquals(5, StudyViewModel.resolveStreakMilestone(5))
        assertNull(StudyViewModel.resolveStreakMilestone(6))
        assertNull(StudyViewModel.resolveStreakMilestone(9))
        assertEquals(10, StudyViewModel.resolveStreakMilestone(10))
        assertEquals(15, StudyViewModel.resolveStreakMilestone(15))
    }

    @Test
    fun `wrong answer before 10 resets streak to zero`() {
        var state = StreakState()
        repeat(9) {
            state = StudyViewModel.advanceStreak(state, true).first
        }
        assertEquals(9, state.streak)
        assertFalse(state.shieldReady)

        val (afterWrong, milestone) = StudyViewModel.advanceStreak(state, false)
        assertEquals(0, afterWrong.streak)
        assertFalse(afterWrong.paused)
        assertFalse(afterWrong.shieldReady)
        assertNull(milestone)
    }

    @Test
    fun `streak 10 grants one grace shield that pauses and resumes on next right answer`() {
        var state = StreakState()
        var lastMilestone: Int? = null
        repeat(10) {
            val (next, ms) = StudyViewModel.advanceStreak(state, true)
            state = next
            lastMilestone = ms
        }
        assertEquals(10, state.streak)
        assertEquals(10, lastMilestone)
        assertTrue(state.shieldReady)

        val (paused, wrongMs) = StudyViewModel.advanceStreak(state, false)
        assertEquals(0, paused.streak)
        assertTrue(paused.paused)
        assertEquals(10, paused.pausedStreak)
        assertFalse(paused.shieldReady)
        assertNull(wrongMs)

        val (resumed, resumeMs) = StudyViewModel.advanceStreak(paused, true)
        assertEquals(11, resumed.streak)
        assertFalse(resumed.paused)
        assertFalse(resumed.shieldReady)
        assertEquals(1, resumed.shieldCharge)
        assertNull(resumeMs)
    }

    @Test
    fun `two consecutive wrong answers after 10 clears grace shield`() {
        var state = StreakState()
        repeat(10) { state = StudyViewModel.advanceStreak(state, true).first }

        val paused = StudyViewModel.advanceStreak(state, false).first
        assertTrue(paused.paused)

        val cleared = StudyViewModel.advanceStreak(paused, false).first
        assertEquals(0, cleared.streak)
        assertFalse(cleared.paused)
        assertEquals(0, cleared.shieldCharge)
    }

    @Test
    fun `shield requires 10 more right answers to recharge after resume`() {
        var state = StreakState()
        repeat(10) { state = StudyViewModel.advanceStreak(state, true).first }
        state = StudyViewModel.advanceStreak(state, false).first // paused at 10
        state = StudyViewModel.advanceStreak(state, true).first  // resumed at 11, charge = 1

        // 8 more right answers -> charge = 9 (not yet recharged)
        repeat(8) { state = StudyViewModel.advanceStreak(state, true).first }
        assertEquals(19, state.streak)
        assertFalse(state.shieldReady)

        // Wrong before recharge -> clears
        val cleared = StudyViewModel.advanceStreak(state, false).first
        assertEquals(0, cleared.streak)
        assertFalse(cleared.paused)

        // Recharge test: 9 more right answers after resume -> charge = 10 -> ready
        var recharged = StreakState()
        repeat(10) { recharged = StudyViewModel.advanceStreak(recharged, true).first }
        recharged = StudyViewModel.advanceStreak(recharged, false).first
        recharged = StudyViewModel.advanceStreak(recharged, true).first // charge = 1
        repeat(9) { recharged = StudyViewModel.advanceStreak(recharged, true).first }
        assertEquals(20, recharged.streak)
        assertTrue(recharged.shieldReady)
    }

    @Test
    fun `null correctness keeps streak state unchanged`() {
        val state = StreakState(streak = 10, pausedStreak = 0, shieldCharge = 10)
        val (same, ms) = StudyViewModel.advanceStreak(state, null)
        assertEquals(state, same)
        assertNull(ms)
    }
}
