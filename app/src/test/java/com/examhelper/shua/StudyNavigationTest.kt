package com.examhelper.shua

import com.examhelper.shua.data.db.StudyMode
import com.examhelper.shua.ui.study.canMoveForward
import com.examhelper.shua.ui.study.clampDragOffset
import com.examhelper.shua.ui.study.computeFlipTarget
import com.examhelper.shua.ui.study.shouldShowAnswerCard
import com.examhelper.shua.ui.study.shouldUnfreezeCard
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class StudyNavigationTest {

    @Test
    fun answeredLastSequentialQuestionCanFinish() {
        assertTrue(
            canMoveForward(
                mode = StudyMode.SEQUENTIAL,
                answered = true,
                revealed = true,
                hasNext = false
            )
        )
    }

    @Test
    fun unansweredLastSequentialQuestionStaysBlocked() {
        assertFalse(
            canMoveForward(
                mode = StudyMode.SEQUENTIAL,
                answered = false,
                revealed = false,
                hasNext = false
            )
        )
    }

    @Test
    fun reciteAndRandomCanFinishTheirLastQuestion() {
        assertTrue(
            canMoveForward(
                mode = StudyMode.RECITE,
                answered = false,
                revealed = true,
                hasNext = false
            )
        )
        assertTrue(
            canMoveForward(
                mode = StudyMode.RANDOM,
                answered = true,
                revealed = true,
                hasNext = false
            )
        )
        assertTrue(
            canMoveForward(
                mode = StudyMode.SPEED,
                answered = true,
                revealed = true,
                hasNext = false
            )
        )
    }

    @Test
    fun answeredNeighborKeepsAnswerCardVisible() {
        assertTrue(
            shouldShowAnswerCard(
                interactive = false,
                answered = true,
                revealed = true
            )
        )
    }

    @Test
    fun unansweredNeighborDoesNotRevealAnswerCard() {
        assertFalse(
            shouldShowAnswerCard(
                interactive = false,
                answered = false,
                revealed = true
            )
        )
    }

    @Test
    fun reciteNeighborRevealsAnswerCardDuringTransition() {
        assertTrue(
            shouldShowAnswerCard(
                interactive = false,
                answered = false,
                revealed = true,
                mode = StudyMode.RECITE
            )
        )
    }

    @Test
    fun clampDragOffsetRespectsNextOnLeftAndPrevOnRight() {
        val w = 1000f
        assertEquals(-900f, clampDragOffset(-900f, w, canPrev = false, canNext = true))
        assertEquals(160f, clampDragOffset(400f, w, canPrev = false, canNext = true))
        assertEquals(-160f, clampDragOffset(-400f, w, canPrev = true, canNext = false))
        assertEquals(900f, clampDragOffset(900f, w, canPrev = true, canNext = false))
    }

    @Test
    fun computeFlipTargetNeverOvershootsPageWidth() {
        assertEquals(-1080f, computeFlipTarget(dir = 1, width = 1080f))
        assertEquals(1080f, computeFlipTarget(dir = -1, width = 1080f))
    }

    @Test
    fun shouldUnfreezeCardOnlyWhenLiveQuestionMatchesSnapshot() {
        assertFalse(shouldUnfreezeCard(frozen = false, snapCurId = 2L, liveQuestionId = 2L))
        assertFalse(shouldUnfreezeCard(frozen = true, snapCurId = 2L, liveQuestionId = 1L))
        assertFalse(shouldUnfreezeCard(frozen = true, snapCurId = null, liveQuestionId = 2L))
        assertTrue(shouldUnfreezeCard(frozen = true, snapCurId = 2L, liveQuestionId = 2L))
    }
}
