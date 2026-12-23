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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class ArchivedBankFilteringTest {

    private lateinit var db: AppDatabase

    @Before
    fun setup() {
        db = Room.inMemoryDatabaseBuilder(
            RuntimeEnvironment.getApplication(),
            AppDatabase::class.java
        ).allowMainThreadQueries().build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `wrongbook and stats exclude archived banks while backup and search keep them`() = runBlocking {
        val bankDao = db.bankDao()
        val qDao = db.questionDao()
        val rDao = db.recordDao()

        val activeBankId = bankDao.insert(QuestionBank(name = "在用题库", archived = false))
        val archivedBankId = bankDao.insert(QuestionBank(name = "已归档题库", archived = true))

        val activeQ = qDao.insertAll(
            listOf(Question(bankId = activeBankId, orderInBank = 0, type = QuestionType.SINGLE, stem = "活跃题目关键字"))
        ).first()
        val archivedQ = qDao.insertAll(
            listOf(Question(bankId = archivedBankId, orderInBank = 0, type = QuestionType.SINGLE, stem = "归档题目关键字"))
        ).first()

        val now = 1_700_000_000_000L
        rDao.insertAttempt(AttemptRecord(questionId = activeQ, bankId = activeBankId, mode = StudyMode.SEQUENTIAL, userAnswer = "A", correct = true, correctKnown = true, answeredAt = now))
        rDao.insertAttempt(AttemptRecord(questionId = archivedQ, bankId = archivedBankId, mode = StudyMode.SEQUENTIAL, userAnswer = "B", correct = false, correctKnown = true, answeredAt = now))

        rDao.upsertWrong(WrongRecord(questionId = activeQ, bankId = activeBankId, wrongCount = 1, mastered = false, flagged = true, lastWrongAt = now))
        rDao.upsertWrong(WrongRecord(questionId = archivedQ, bankId = archivedBankId, wrongCount = 2, mastered = false, flagged = true, lastWrongAt = now))
        rDao.upsertWrong(WrongRecord(questionId = archivedQ + 100, bankId = archivedBankId, wrongCount = 1, mastered = true, lastWrongAt = now))

        rDao.addFavorite(FavoriteRecord(questionId = activeQ, bankId = activeBankId, createdAt = now))
        rDao.addFavorite(FavoriteRecord(questionId = archivedQ, bankId = archivedBankId, createdAt = now))

        rDao.addKill(KillRecord(questionId = activeQ, bankId = activeBankId, killedAt = now))
        rDao.addKill(KillRecord(questionId = archivedQ, bankId = archivedBankId, killedAt = now))

        // 错题本 5 个观察流均排除归档题库
        assertEquals(listOf(activeQ), rDao.observeWrongBook().first().map { it.questionId })
        assertEquals(emptyList<Long>(), rDao.observeMasteredWrong().first().map { it.questionId })
        assertEquals(listOf(activeQ), rDao.observeFlaggedWrong().first().map { it.questionId })
        assertEquals(listOf(activeQ), rDao.observeFavorites().first().map { it.questionId })
        assertEquals(listOf(activeQ), rDao.observeKills().first().map { it.questionId })

        // 统计总览（累计/今日/热力图/每日明细）保留已归档题库的历史记录
        assertEquals(2, rDao.observeAttemptCountSince(0L).first())
        assertEquals(2, rDao.observeTotalAttempts().first())
        assertEquals(1, rDao.observeTotalCorrect().first())
        assertEquals(2, rDao.observeTimestampsSince(0L).first().size)
        assertEquals(2, rDao.observeAttemptsInRange(0L, now + 1000L).first().size)
        // 各题库列表仍隐藏已归档题库
        assertEquals(listOf(activeBankId), rDao.observeBankStats().first().map { it.bankId })

        // .shua 备份全量查询与全局搜索不受影响
        assertEquals(2, rDao.allAttempts().size)
        assertEquals(3, rDao.allWrong().size)
        assertEquals(2, rDao.allFavorites().size)
        assertEquals(2, rDao.allKills().size)
        assertEquals(2, qDao.searchAll("题目关键字").size)
    }

    @Test
    fun `archiving a bank group hides its child banks from wrongbook and stats`() = runBlocking {
        val bankDao = db.bankDao()
        val qDao = db.questionDao()
        val rDao = db.recordDao()

        val activeBankId = bankDao.insert(QuestionBank(name = "独立题库", archived = false))
        val archivedGroupId = bankDao.insert(QuestionBank(name = "已归档组", isGroup = true, archived = true))
        val childBankId = bankDao.insert(QuestionBank(name = "组内子库", archived = false, groupId = archivedGroupId))

        val activeQ = qDao.insertAll(
            listOf(Question(bankId = activeBankId, orderInBank = 0, type = QuestionType.SINGLE, stem = "组外题目"))
        ).first()
        val childQ = qDao.insertAll(
            listOf(Question(bankId = childBankId, orderInBank = 0, type = QuestionType.SINGLE, stem = "组内子库题目"))
        ).first()

        val now = 1_700_000_000_000L
        rDao.insertAttempt(AttemptRecord(questionId = activeQ, bankId = activeBankId, mode = StudyMode.SEQUENTIAL, userAnswer = "A", correct = true, correctKnown = true, answeredAt = now))
        rDao.insertAttempt(AttemptRecord(questionId = childQ, bankId = childBankId, mode = StudyMode.SEQUENTIAL, userAnswer = "B", correct = false, correctKnown = true, answeredAt = now))

        rDao.upsertWrong(WrongRecord(questionId = activeQ, bankId = activeBankId, wrongCount = 1, mastered = false, flagged = true, lastWrongAt = now))
        rDao.upsertWrong(WrongRecord(questionId = childQ, bankId = childBankId, wrongCount = 1, mastered = false, flagged = true, lastWrongAt = now))
        rDao.addFavorite(FavoriteRecord(questionId = childQ, bankId = childBankId, createdAt = now))
        rDao.addKill(KillRecord(questionId = childQ, bankId = childBankId, killedAt = now))

        assertEquals(listOf(activeQ), rDao.observeWrongBook().first().map { it.questionId })
        assertEquals(listOf(activeQ), rDao.observeFlaggedWrong().first().map { it.questionId })
        assertEquals(emptyList<Long>(), rDao.observeFavorites().first().map { it.questionId })
        assertEquals(emptyList<Long>(), rDao.observeKills().first().map { it.questionId })
        assertEquals(2, rDao.observeAttemptCountSince(0L).first())
        assertEquals(2, rDao.observeTotalAttempts().first())
        assertEquals(listOf(activeBankId), rDao.observeBankStats().first().map { it.bankId })

        // 全量备份与全局搜索仍保留
        assertEquals(2, rDao.allAttempts().size)
        assertEquals(2, rDao.allWrong().size)
        assertEquals(2, qDao.searchAll("题目").size)
    }
}
