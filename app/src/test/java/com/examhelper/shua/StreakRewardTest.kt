package com.examhelper.shua

import com.examhelper.shua.ui.study.StudyViewModel
import com.examhelper.shua.ui.study.StudyViewModel.Companion.StreakState
import com.examhelper.shua.ui.study.StudyViewModel.Companion.StreakTier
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
    fun `resolveStreakTier progresses at 3, 10, 20, 30 and caps after 30`() {
        assertEquals(StreakTier.NONE, StudyViewModel.resolveStreakTier(0))
        assertEquals(StreakTier.NONE, StudyViewModel.resolveStreakTier(2))
        assertEquals(StreakTier.TIER_1, StudyViewModel.resolveStreakTier(3))
        assertEquals(StreakTier.TIER_1, StudyViewModel.resolveStreakTier(9))
        assertEquals(StreakTier.TIER_2, StudyViewModel.resolveStreakTier(10))
        assertEquals(StreakTier.TIER_2, StudyViewModel.resolveStreakTier(19))
        assertEquals(StreakTier.TIER_3, StudyViewModel.resolveStreakTier(20))
        assertEquals(StreakTier.TIER_3, StudyViewModel.resolveStreakTier(29))
        assertEquals(StreakTier.TIER_4, StudyViewModel.resolveStreakTier(30))
        assertEquals(StreakTier.TIER_4, StudyViewModel.resolveStreakTier(35))
        assertEquals(StreakTier.TIER_4, StudyViewModel.resolveStreakTier(100))
    }

    @Test
    fun `wrong answer without shield card resets streak to zero`() {
        var state = StreakState()
        repeat(4) {
            state = StudyViewModel.advanceStreak(state, true).first
        }
        assertEquals(4, state.streak)
        assertEquals(0, state.shieldCount)

        val (afterWrong, milestone) = StudyViewModel.advanceStreak(state, false)
        assertEquals(0, afterWrong.streak)
        assertEquals(0, afterWrong.shieldCount)
        assertFalse(afterWrong.lastShieldSaved)
        assertNull(milestone)
    }

    @Test
    fun `every 5 right answers grants one stackable shield card and wrong consumes one keeping streak`() {
        var state = StreakState()
        val milestones = mutableListOf<Int?>()
        repeat(10) {
            val (next, ms) = StudyViewModel.advanceStreak(state, true)
            state = next
            milestones += ms
        }
        assertEquals(10, state.streak)
        assertEquals(2, state.shieldCount)
        assertEquals(listOf(3, 5, 10), milestones.filterNotNull())

        // Wrong consumes 1 shield card and keeps streak = 10
        val (saved1, ms1) = StudyViewModel.advanceStreak(state, false)
        assertEquals(10, saved1.streak)
        assertEquals(1, saved1.shieldCount)
        assertTrue(saved1.lastShieldSaved)
        assertNull(ms1)

        // Second wrong consumes the 2nd shield card and keeps streak = 10
        val (saved2, ms2) = StudyViewModel.advanceStreak(saved1, false)
        assertEquals(10, saved2.streak)
        assertEquals(0, saved2.shieldCount)
        assertTrue(saved2.lastShieldSaved)
        assertNull(ms2)

        // Third wrong has no shield cards -> resets to 0
        val (cleared, ms3) = StudyViewModel.advanceStreak(saved2, false)
        assertEquals(0, cleared.streak)
        assertEquals(0, cleared.shieldCount)
        assertFalse(cleared.lastShieldSaved)
        assertNull(ms3)
    }

    @Test
    fun `shield card is not duplicated after saving at milestone 5`() {
        var state = StreakState()
        repeat(5) { state = StudyViewModel.advanceStreak(state, true).first }
        assertEquals(5, state.streak)
        assertEquals(1, state.shieldCount)

        // Wrong consumes the card, streak stays 5
        state = StudyViewModel.advanceStreak(state, false).first
        assertEquals(5, state.streak)
        assertEquals(0, state.shieldCount)

        // Next right advances to 6, must NOT re-grant milestone 5 card
        val (after6, ms6) = StudyViewModel.advanceStreak(state, true)
        assertEquals(6, after6.streak)
        assertEquals(0, after6.shieldCount)
        assertNull(ms6)
    }

    @Test
    fun `null correctness keeps streak state unchanged and clears transient save flag`() {
        val state = StreakState(streak = 10, shieldCount = 2, lastShieldSaved = true)
        val (same, ms) = StudyViewModel.advanceStreak(state, null)
        assertEquals(10, same.streak)
        assertEquals(2, same.shieldCount)
        assertFalse(same.lastShieldSaved)
        assertNull(ms)
    }
}
