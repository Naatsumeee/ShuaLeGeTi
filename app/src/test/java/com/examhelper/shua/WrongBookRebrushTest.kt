package com.examhelper.shua

import androidx.room.Room
import com.examhelper.shua.data.db.AppDatabase
import com.examhelper.shua.data.db.Question
import com.examhelper.shua.data.db.QuestionBank
import com.examhelper.shua.data.db.QuestionType
import com.examhelper.shua.data.db.StudyMode
import com.examhelper.shua.data.db.WrongRecord
import com.examhelper.shua.data.model.StudyFilter
import com.examhelper.shua.data.repo.StudyRepository
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
class WrongBookRebrushTest {

    private lateinit var db: AppDatabase
    private lateinit var repository: StudyRepository
    private var bankId: Long = 0
    private lateinit var q1: Question
    private lateinit var q2: Question

    @Before
    fun setUp() {
        runBlocking {
            db = Room.inMemoryDatabaseBuilder(
                RuntimeEnvironment.getApplication(),
                AppDatabase::class.java
            ).allowMainThreadQueries().build()
            repository = StudyRepository(db)
            bankId = db.bankDao().insert(QuestionBank(name = "错题测试库"))
            val ids = db.questionDao().insertAll(
                listOf(
                    Question(
                        bankId = bankId,
                        orderInBank = 0,
                        chapter = "第一章",
                        type = QuestionType.SINGLE,
                        stem = "题1",
                        answer = "A"
                    ),
                    Question(
                        bankId = bankId,
                        orderInBank = 1,
                        chapter = "第一章",
                        type = QuestionType.SINGLE,
                        stem = "题2",
                        answer = "B"
                    )
                )
            )
            val all = db.questionDao().getByIds(ids).associateBy { it.id }
            q1 = all.getValue(ids[0])
            q2 = all.getValue(ids[1])
            db.recordDao().upsertWrong(WrongRecord(questionId = q1.id, bankId = bankId))
            db.recordDao().upsertWrong(WrongRecord(questionId = q2.id, bankId = bankId))
        }
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun wrongRebrushKeepsQueueLockedUntilRoundFinishes() = runBlocking {
        val filter = StudyFilter(status = "WRONG", freshAnswer = true)
        val fp = filter.fingerprint()
        val initialQuestions = repository.filteredQuestions(bankId, filter)
        assertEquals(2, initialQuestions.size)

        val session1 = repository.currentSession(bankId, StudyMode.SEQUENTIAL, initialQuestions, fp)
        assertEquals(q1.id, session1.question?.id)
        assertEquals(2, session1.total)

        // 答对第一题：延迟标为已掌握，不得从队列移除
        repository.submitAnswer(
            question = q1,
            mode = StudyMode.SEQUENTIAL,
            userAnswer = "A",
            correct = true,
            runId = session1.roundId,
            deferMastered = true,
            isRebrush = true
        )
        assertFalse(db.recordDao().getWrong(q1.id)!!.mastered)

        repository.advance(bankId, StudyMode.SEQUENTIAL)
        val afterFirst = repository.filteredQuestions(bankId, filter)
        val session2 = repository.currentSession(bankId, StudyMode.SEQUENTIAL, afterFirst, fp)
        assertEquals(q2.id, session2.question?.id)
        assertEquals(2, session2.total)

        // 第二题答错：打上重刷未掌握标记
        repository.submitAnswer(
            question = q2,
            mode = StudyMode.SEQUENTIAL,
            userAnswer = "A",
            correct = false,
            runId = session2.roundId,
            deferMastered = true,
            isRebrush = true
        )
        assertTrue(db.recordDao().getWrong(q2.id)!!.rebrushFailed)

        // 本轮结束后统一标注第一题为已掌握
        repository.finalizeRoundMastered(listOf(q1.id))
        assertTrue(db.recordDao().getWrong(q1.id)!!.mastered)
        assertFalse(db.recordDao().getWrong(q2.id)!!.mastered)

        // 「重刷仍未掌握」特殊章节仅包含 q2
        val rebrushFilter = StudyFilter(chapters = listOf(StudyRepository.REBRUSH_UNMASTERED_CHAPTER))
        val rebrushQs = repository.filteredQuestions(bankId, rebrushFilter)
        assertEquals(listOf(q2.id), rebrushQs.map { it.id })
    }

    @Test
    fun randomSamplingRespectsLimitAndSupportsSeekingBackWithoutDroppingQuestions() = runBlocking {
        val extraIds = db.questionDao().insertAll(
            (3..5).map { idx ->
                Question(
                    bankId = bankId,
                    orderInBank = idx,
                    chapter = "第一章",
                    type = QuestionType.SINGLE,
                    stem = "题$idx",
                    answer = "A"
                )
            }
        )
        extraIds.forEach { id ->
            db.recordDao().upsertWrong(WrongRecord(questionId = id, bankId = bankId))
        }

        val sampleFilter = StudyFilter(status = "WRONG", freshAnswer = true, limit = 3, sampleSeed = 1001L)
        val fp = sampleFilter.fingerprint()
        val pool = repository.filteredQuestions(bankId, sampleFilter)
        assertEquals(5, pool.size)

        val s1 = repository.currentSession(bankId, StudyMode.RANDOM, pool, fp)
        assertEquals(3, s1.total)
        assertEquals(1, s1.indexInQueue)
        val firstId = s1.question!!.id

        repository.advance(bankId, StudyMode.RANDOM)
        repository.advance(bankId, StudyMode.RANDOM)
        val s3 = repository.currentSession(bankId, StudyMode.RANDOM, pool, fp)
        assertEquals(3, s3.indexInQueue)
        assertEquals(3, s3.total)
        assertTrue(s3.prevQuestion != null)

        // 随机模式跳回第 1 题：题目不丢失，且回到同一道题
        repository.seek(bankId, StudyMode.RANDOM, 0)
        val backToFirst = repository.currentSession(bankId, StudyMode.RANDOM, pool, fp)
        assertEquals(1, backToFirst.indexInQueue)
        assertEquals(firstId, backToFirst.question!!.id)
        assertEquals(3, backToFirst.total)

        // 更换 sampleSeed 触发新一轮抽题
        val newFilter = sampleFilter.copy(sampleSeed = 2002L).fingerprint()
        val newSession = repository.currentSession(bankId, StudyMode.RANDOM, pool, newFilter)
        assertEquals(3, newSession.total)
        assertEquals(1, newSession.indexInQueue)
        assertTrue(newSession.roundId != s1.roundId)
    }

    @Test
    fun masteryThresholdRequiresConsecutiveCorrectAnswersAndResetsOnWrong() = runBlocking {
        // 阈值 = 3：答对 1 次、2 次仍未掌握；中途答错清零；再连对 3 次后进入已掌握
        repository.submitAnswer(q1, StudyMode.SEQUENTIAL, "A", correct = true, masteryThreshold = 3)
        db.recordDao().getWrong(q1.id)!!.let {
            assertFalse(it.mastered)
            assertEquals(1, it.correctStreak)
        }

        repository.submitAnswer(q1, StudyMode.SEQUENTIAL, "A", correct = true, masteryThreshold = 3)
        db.recordDao().getWrong(q1.id)!!.let {
            assertFalse(it.mastered)
            assertEquals(2, it.correctStreak)
        }

        // 中途答错清零
        repository.submitAnswer(q1, StudyMode.SEQUENTIAL, "B", correct = false, masteryThreshold = 3)
        db.recordDao().getWrong(q1.id)!!.let {
            assertFalse(it.mastered)
            assertEquals(0, it.correctStreak)
        }

        repeat(2) {
            repository.submitAnswer(q1, StudyMode.SEQUENTIAL, "A", correct = true, masteryThreshold = 3)
            assertFalse(db.recordDao().getWrong(q1.id)!!.mastered)
        }
        repository.submitAnswer(q1, StudyMode.SEQUENTIAL, "A", correct = true, masteryThreshold = 3)
        db.recordDao().getWrong(q1.id)!!.let {
            assertTrue(it.mastered)
            assertEquals(3, it.correctStreak)
        }
    }

    @Test
    fun finalizeRoundMasteredRespectsThresholdAcrossRounds() = runBlocking {
        // 阈值 = 2：重刷一轮答对只累加连对数，两轮答对才进入已掌握
        repository.finalizeRoundMastered(listOf(q1.id), masteryThreshold = 2)
        db.recordDao().getWrong(q1.id)!!.let {
            assertFalse(it.mastered)
            assertEquals(1, it.correctStreak)
        }
        repository.finalizeRoundMastered(listOf(q1.id), masteryThreshold = 2)
        db.recordDao().getWrong(q1.id)!!.let {
            assertTrue(it.mastered)
            assertEquals(2, it.correctStreak)
        }
    }
}
