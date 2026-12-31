package com.examhelper.shua

import androidx.room.Room
import com.examhelper.shua.data.db.AppDatabase
import com.examhelper.shua.data.db.AttemptRecord
import com.examhelper.shua.data.db.FavoriteRecord
import com.examhelper.shua.data.db.KillRecord
import com.examhelper.shua.data.db.Question
import com.examhelper.shua.data.db.QuestionBank
import com.examhelper.shua.data.db.QuestionType
import com.examhelper.shua.data.db.StudyMode
import com.examhelper.shua.data.db.WrongRecord
import com.examhelper.shua.data.repo.BankRepository
import com.examhelper.shua.data.repo.StudyRepository
import com.examhelper.shua.data.settings.SettingsStore
import com.examhelper.shua.data.repo.LocalDataRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
class Round1CoreFixTest {

    private lateinit var db: AppDatabase
    private lateinit var bankRepo: BankRepository
    private lateinit var localRepo: LocalDataRepository

    @Before
    fun setup() {
        db = Room.inMemoryDatabaseBuilder(
            RuntimeEnvironment.getApplication(),
            AppDatabase::class.java
        ).allowMainThreadQueries().build()
        bankRepo = BankRepository(db)
        localRepo = LocalDataRepository(db, bankRepo)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun autoKillPreferenceIsOptInPerBank() = runBlocking {
        val store = SettingsStore(RuntimeEnvironment.getApplication())
        assertTrue(71L !in store.settings.first().autoKillBanks)
        store.setAutoKill(71, true)
        store.setAutoKill(72, true)
        store.setAutoKill(71, false)
        assertEquals(setOf(72L), store.settings.first().autoKillBanks)
        store.setAutoKill(72, false)
        assertTrue(store.settings.first().autoKillBanks.isEmpty())
    }

    @Test
    fun onlyFirstGradedObjectiveAnswerCanAutoKill() = runBlocking {
        val repo = StudyRepository(db)
        val bank = db.bankDao().insert(QuestionBank(name = "首答"))
        db.questionDao().insertAll((0..9).map {
            Question(bankId = bank, orderInBank = it, type = QuestionType.SINGLE, stem = "题$it", answer = "A")
        })
        val qs = bankRepo.getQuestions(bank)
        val standard = StudyMode.SEQUENTIAL
        for ((i, mode) in listOf(standard, StudyMode.RANDOM, StudyMode.SPEED).withIndex()) {
            val q = qs[i]
            repo.submitAnswer(q, mode, "A", true, autoKill = true)
            assertEquals(bank, db.recordDao().getKill(q.id)?.bankId)
            repo.reviveKill(q.id)
            repo.submitAnswer(q, mode, "A", true, autoKill = true)
            assertTrue(!repo.isKilled(q.id))
        }
        repo.submitAnswer(qs[3], standard, "B", false, autoKill = true)
        repo.submitAnswer(qs[4], StudyMode.EXAM, "A", true, autoKill = true)
        repo.submitAnswer(qs[5], StudyMode.RECITE, "A", true, selfRated = true, autoKill = true)
        repo.submitAnswer(qs[6], standard, "A", true)
        repo.submitAnswer(qs[7], standard, "A", true, selfRated = true, autoKill = true)
        for (q in qs.slice(3..7)) {
            assertTrue(!repo.isKilled(q.id))
            repo.submitAnswer(q, StudyMode.SPEED, "A", true, autoKill = true)
            assertTrue(!repo.isKilled(q.id))
        }
        repo.submitAnswer(qs[8].copy(answer = null), standard, "A", false, correctKnown = false, autoKill = true)
        assertTrue(!repo.isKilled(qs[8].id))
        repo.submitAnswer(qs[8], standard, "A", true, autoKill = true)
        assertTrue(repo.isKilled(qs[8].id))
        repo.submitAnswer(qs[9], standard, "A", true, isRebrush = true, autoKill = true)
        assertTrue(!repo.isKilled(qs[9].id))
    }

    @Test
    fun ungradedExamDoesNotConsumeFirstChance() = runBlocking {
        val repo = StudyRepository(db)
        val bank = db.bankDao().insert(QuestionBank(name = "无参考答案"))
        db.questionDao().insertAll(listOf(Question(bankId = bank, orderInBank = 0, type = QuestionType.SINGLE, stem = "题")))
        val q = bankRepo.getQuestions(bank).single()
        repo.submitAnswer(q, StudyMode.EXAM, "B", false, correctKnown = false)
        assertNull(db.recordDao().getWrong(q.id))
        assertTrue(!db.recordDao().hasGradedAttempt(q.id))
        repo.submitAnswer(q.copy(answer = "A"), StudyMode.SEQUENTIAL, "A", true, autoKill = true)
        assertTrue(repo.isKilled(q.id))
    }

    @Test
    fun deletePreservesLockedOrderAndCursorAcrossGroupAndChild() = runBlocking {
        val repo = StudyRepository(db)
        val group = db.bankDao().insert(QuestionBank(name = "组"))
        val bank = db.bankDao().insert(QuestionBank(name = "子库", groupId = group))
        db.questionDao().insertAll((0..3).map {
            Question(bankId = bank, orderInBank = it, type = QuestionType.SINGLE, stem = "题$it", answer = "A")
        })
        val qs = bankRepo.getQuestions(bank)
        val mode = StudyMode.RANDOM
        val session = repo.currentSession(group, mode, qs)
        val order = session.queueQuestions
        repo.seek(group, mode, 1)
        repo.currentSession(bank, StudyMode.SEQUENTIAL, order)
        repo.seek(bank, StudyMode.SEQUENTIAL, 2)
        suspend fun resume() = repo.currentSession(group, mode, bankRepo.getQuestions(bank))
        assertTrue(!bankRepo.deleteQuestion(group, order[1].id))
        assertTrue(bankRepo.deleteQuestion(bank, order[1].id))
        assertEquals(session.roundId, resume().roundId)
        assertEquals(order[2].id, resume().question?.id)
        assertEquals(1, db.progressDao().get(bank, StudyMode.SEQUENTIAL)?.currentIndex)
        assertEquals(listOf(order[0].id, order[2].id, order[3].id), resume().queueQuestions.map { it.id })
        repo.seek(group, mode, 2)
        assertTrue(bankRepo.deleteQuestion(bank, order[3].id))
        assertEquals(order[2].id, resume().question?.id)
        assertTrue(bankRepo.deleteQuestion(bank, order[0].id))
        assertEquals(order[2].id, resume().question?.id)
        assertTrue(bankRepo.deleteQuestion(bank, order[2].id))
        assertNull(db.progressDao().get(group, mode))
        assertNull(db.progressDao().get(bank, StudyMode.SEQUENTIAL))
    }

    @Test
    fun `deleteQuestions removes selected rows cleans records and compacts order`() = runBlocking {
        val bankA = db.bankDao().insert(QuestionBank(name = "A库", questionCount = 4))
        val bankB = db.bankDao().insert(QuestionBank(name = "B库", questionCount = 1))
        val idsA = db.questionDao().insertAll(
            (0 until 4).map { i ->
                Question(bankId = bankA, orderInBank = i, type = QuestionType.SINGLE, stem = "A-$i", answer = "A")
            }
        )
        val idB = db.questionDao().insertAll(
            listOf(Question(bankId = bankB, orderInBank = 0, type = QuestionType.SINGLE, stem = "B-0", answer = "A"))
        ).single()

        val deletedIds = listOf(idsA[0], idsA[2])
        deletedIds.forEach { qid ->
            db.recordDao().insertAttempt(
                AttemptRecord(bankId = bankA, questionId = qid, mode = StudyMode.SEQUENTIAL, userAnswer = "B", correct = false)
            )
            db.recordDao().upsertWrong(WrongRecord(questionId = qid, bankId = bankA))
            db.recordDao().addFavorite(FavoriteRecord(questionId = qid, bankId = bankA))
            db.recordDao().addKill(KillRecord(questionId = qid, bankId = bankA))
        }
        // 传入其他题库题目 ID 也不得误删
        val count = bankRepo.deleteQuestions(bankA, deletedIds + idB)
        assertEquals(2, count)

        val remainingA = db.questionDao().getByBank(bankA)
        assertEquals(listOf("A-1", "A-3"), remainingA.map { it.stem })
        assertEquals(listOf(0, 1), remainingA.map { it.orderInBank })
        assertEquals(2, db.bankDao().getById(bankA)?.questionCount)
        assertEquals(1, db.questionDao().getByBank(bankB).size)

        deletedIds.forEach { qid ->
            assertNull(db.questionDao().getById(qid))
            assertNull(db.recordDao().getWrong(qid))
            assertNull(db.recordDao().getFavorite(qid))
            assertNull(db.recordDao().getKill(qid))
        }
        assertTrue(db.recordDao().attemptsByBank(bankA).isEmpty())
    }

    @Test
    fun `non content bank mutations do not overwrite createdAt or updatedAt`() = runBlocking {
        val created = 1_650_000_000_000L
        val updated = 1_660_000_000_000L
        val groupId = db.bankDao().insert(QuestionBank(name = "组", isGroup = true, createdAt = created, updatedAt = updated))
        val b1 = db.bankDao().insert(QuestionBank(name = "库1", createdAt = created, updatedAt = updated))
        val b2 = db.bankDao().insert(QuestionBank(name = "库2", createdAt = created + 1000, updatedAt = updated + 1000))

        db.bankDao().setSortOrders(listOf(b2, b1))
        db.bankDao().setPinned(b1, true)
        db.bankDao().setArchived(b1, true)
        db.bankDao().setGroup(b1, groupId)
        db.bankDao().clearGroup(groupId)

        val after1 = db.bankDao().getById(b1)!!
        val after2 = db.bankDao().getById(b2)!!
        assertEquals(created, after1.createdAt)
        assertEquals(updated, after1.updatedAt)
        assertEquals(created + 1000, after2.createdAt)
        assertEquals(updated + 1000, after2.updatedAt)
    }

    @Test
    fun `shua backup and restore preserves bank timestamps and wrong correctStreak`() = runBlocking {
        val origCreated = 1_680_123_456_000L
        val origUpdated = 1_680_999_888_000L
        val bankId = db.bankDao().insert(
            QuestionBank(
                name = "时间戳恢复库",
                questionCount = 1,
                createdAt = origCreated,
                updatedAt = origUpdated
            )
        )
        val qid = db.questionDao().insertAll(
            listOf(Question(bankId = bankId, orderInBank = 0, type = QuestionType.SINGLE, stem = "测试题", answer = "A"))
        ).single()
        db.recordDao().upsertWrong(
            WrongRecord(questionId = qid, bankId = bankId, wrongCount = 3, correctStreak = 2, mastered = false)
        )

        val (bytes, _) = localRepo.exportShuaPackageBytes(context = null)
        localRepo.importShuaPackageBytes(bytes, context = null)

        val restoredBank = db.bankDao().observeAll().first().single()
        assertEquals(origCreated, restoredBank.createdAt)
        assertEquals(origUpdated, restoredBank.updatedAt)
        val restoredWrong = db.recordDao().allWrong().single()
        assertEquals(2, restoredWrong.correctStreak)
        assertEquals(3, restoredWrong.wrongCount)
    }
}
