package com.examhelper.shua

import com.examhelper.shua.ui.study.StudyViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
}
