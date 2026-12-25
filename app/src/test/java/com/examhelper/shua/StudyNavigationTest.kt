package com.examhelper.shua

import com.examhelper.shua.data.db.Question
import com.examhelper.shua.data.db.QuestionType
import com.examhelper.shua.data.db.StudyMode
import com.examhelper.shua.data.repo.RoundAnswer
import com.examhelper.shua.ui.study.CustomCountResult
import com.examhelper.shua.ui.study.canMoveForward
import com.examhelper.shua.ui.study.clampDragOffset
import com.examhelper.shua.ui.study.computeFlipTarget
import com.examhelper.shua.ui.study.presetRandomCounts
import com.examhelper.shua.ui.study.restoreStudyCard
import com.examhelper.shua.ui.study.shouldShowAnswerCard
import com.examhelper.shua.ui.study.shouldUnfreezeCard
import com.examhelper.shua.ui.study.stepQueueIndex
import com.examhelper.shua.ui.study.studyFlameCenter
import com.examhelper.shua.ui.study.validateRandomCountInput
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StudyNavigationTest {

    @Test
    fun flameCentersOnTrackNarrowerThanItsInsets() {
        assertEquals(0f, studyFlameCenter(0f, 0.5f, 7f))
        assertEquals(5f, studyFlameCenter(10f, 0f, 7f))
        assertEquals(5f, studyFlameCenter(10f, 1f, 7f))
        assertEquals(6.5f, studyFlameCenter(13f, 1f, 7f))
        assertEquals(7f, studyFlameCenter(14f, 1f, 7f))
        assertEquals(8f, studyFlameCenter(15f, 1f, 7f))
        assertEquals(7f, studyFlameCenter(80f, 0f, 7f))
        assertEquals(73f, studyFlameCenter(80f, 1f, 7f))
    }

    @Test
    fun restoredNeighborKeepsItsAnswerAndShuffleWithoutQueueState() {
        val question = Question(
            id = 7, bankId = 1, orderInBank = 1, type = QuestionType.MULTIPLE, stem = "选择答案"
        )
        val state = restoreStudyCard(
            StudyMode.RANDOM, question, RoundAnswer("AC", null, 10L, 1L),
            shuffleEnabled = true, shuffleSeed = 42L
        )

        assertEquals(setOf("A", "C"), state.selected)
        assertNull(state.correct)
        assertTrue(shouldShowAnswerCard(false, state.answered, state.revealed, state.mode))
        assertTrue(state.optionShuffleEnabled)
        assertEquals(42L, state.optionShuffleSeed)
        assertNull(state.session)
        assertTrue(state.answeredQuestionIds.isEmpty())
        assertTrue(state.queueQuestionIds.isEmpty())
    }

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
    fun outgoingCardRetainsManuallyRevealedAnswerDuringSlide() {
        assertTrue(
            shouldShowAnswerCard(
                interactive = false,
                answered = false,
                revealed = true,
                outgoing = true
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

    @Test
    fun rapidStepQueueIndexNeverDropsStepsAndClampsAtBounds() {
        var idx = 0
        repeat(5) {
            idx = stepQueueIndex(idx, delta = 1, total = 10, allowFinish = false)
        }
        assertEquals(5, idx)

        repeat(3) {
            idx = stepQueueIndex(idx, delta = -1, total = 10, allowFinish = false)
        }
        assertEquals(2, idx)

        repeat(5) {
            idx = stepQueueIndex(idx, delta = -1, total = 10, allowFinish = false)
        }
        assertEquals(0, idx)

        assertEquals(10, stepQueueIndex(9, delta = 1, total = 10, allowFinish = true))
        assertEquals(9, stepQueueIndex(9, delta = 1, total = 10, allowFinish = false))
    }

    @Test
    fun randomCountPresetsAndValidationHandleAllCases() {
        assertEquals(listOf(10, 20, 30, 0), presetRandomCounts(35))
        assertEquals(listOf(5, 0), presetRandomCounts(8))
        assertEquals(listOf(0), presetRandomCounts(1))

        assertEquals(CustomCountResult.Empty, validateRandomCountInput("  ", 20))
        assertTrue(validateRandomCountInput("0", 20) is CustomCountResult.Invalid)
        assertTrue(validateRandomCountInput("-3", 20) is CustomCountResult.Invalid)
        assertTrue(validateRandomCountInput("12a", 20) is CustomCountResult.Invalid)
        assertTrue(validateRandomCountInput("99999999999999", 20) is CustomCountResult.Invalid)
        assertTrue(validateRandomCountInput("21", 20) is CustomCountResult.Invalid)
        assertEquals(CustomCountResult.Valid(1), validateRandomCountInput("1", 20))
        assertEquals(CustomCountResult.Valid(20), validateRandomCountInput("20", 20))
    }
}
