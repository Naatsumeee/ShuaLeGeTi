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
