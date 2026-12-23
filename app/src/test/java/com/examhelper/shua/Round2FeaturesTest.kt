package com.examhelper.shua

import androidx.room.Room
import com.examhelper.shua.data.db.AppDatabase
import com.examhelper.shua.data.db.Question
import com.examhelper.shua.data.db.QuestionBank
import com.examhelper.shua.data.db.QuestionType
import com.examhelper.shua.data.model.JsonCodec
import com.examhelper.shua.data.model.OptionShuffler
import com.examhelper.shua.data.model.QuestionNote
import com.examhelper.shua.data.model.QuestionOption
import com.examhelper.shua.data.model.StudyFilter
import com.examhelper.shua.data.repo.BankRepository
import com.examhelper.shua.ui.bank.groupNotedQuestions
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
class Round2FeaturesTest {

    private lateinit var db: AppDatabase
    private lateinit var bankRepo: BankRepository

    @Before
    fun setup() {
        db = Room.inMemoryDatabaseBuilder(
            RuntimeEnvironment.getApplication(),
            AppDatabase::class.java
        ).allowMainThreadQueries().build()
        bankRepo = BankRepository(db)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `option shuffler permutes single and multiple deterministically with lossless mapping`() {
        val opts = listOf(
            QuestionOption("A", "选项一"),
            QuestionOption("B", "选项二"),
            QuestionOption("C", "选项三"),
            QuestionOption("D", "选项四")
        )
        val q = Question(
            id = 42L,
            bankId = 1L,
            orderInBank = 0,
            type = QuestionType.MULTIPLE,
            stem = "多选测试",
            optionsJson = JsonCodec.encodeOptions(opts),
            answer = "BD"
        )
        val off = OptionShuffler.build(q, enabled = false, sessionSeed = 123L)
        assertFalse(off.isShuffled)
        assertEquals(opts, off.displayOptions)
        assertEquals("BD" to null, off.formatAnswerForDisplay("BD"))

        val s1 = OptionShuffler.build(q, enabled = true, sessionSeed = 123L)
        val s2 = OptionShuffler.build(q, enabled = true, sessionSeed = 123L)
        assertTrue(s1.isShuffled)
        assertEquals(s1.displayOptions, s2.displayOptions)
        assertEquals(listOf("A", "B", "C", "D"), s1.displayOptions.map { it.key })

        // Verify bijection between display keys and original option texts
        s1.displayOptions.forEach { dOpt ->
            val origKey = s1.toOriginalKey(dOpt.key)
            val origText = opts.first { it.key == origKey }.text
            assertEquals(origText, dOpt.text)
            assertEquals(dOpt.key, s1.toDisplayKey(origKey))
        }

        val (dispAns, origAns) = s1.formatAnswerForDisplay("BD")
        assertEquals("BD", origAns)
        val mappedBack = dispAns.map { s1.toOriginalKey(it.toString()) }.sorted().joinToString("")
        assertEquals("BD", mappedBack)
    }

    @Test
    fun `option shuffler never shuffles judge or shared options questions`() {
        val judgeQ = Question(
            id = 1L,
            bankId = 1L,
            orderInBank = 0,
            type = QuestionType.JUDGE,
            stem = "判断题",
            answer = "A"
        )
        assertFalse(OptionShuffler.build(judgeQ, enabled = true, sessionSeed = 99L).isShuffled)

        val sharedOpts = listOf(QuestionOption("A", "甲"), QuestionOption("B", "乙"), QuestionOption("C", "丙"))
        val b1Q = Question(
            id = 2L,
            bankId = 1L,
            orderInBank = 1,
            type = QuestionType.SINGLE,
            subtype = "B1",
            stem = "配伍题",
            sharedOptionsJson = JsonCodec.encodeOptions(sharedOpts),
            answer = "B"
        )
        assertFalse(OptionShuffler.build(b1Q, enabled = true, sessionSeed = 99L).isShuffled)
    }

    @Test
    fun `study filter orderedExam round trips and affects isDefault`() {
        val f = StudyFilter(orderedExam = true)
        assertFalse(f.isDefault)
        val decoded = StudyFilter.fromFingerprint(f.fingerprint())
        assertEquals(true, decoded?.orderedExam)
    }

    @Test
    fun `group child removal and deletion update count and dissolve empty group`() = runBlocking {
        val c1 = db.bankDao().insert(QuestionBank(name = "子1", questionCount = 2))
        val c2 = db.bankDao().insert(QuestionBank(name = "子2", questionCount = 1))
        db.questionDao().insertAll(
            listOf(
                Question(bankId = c1, orderInBank = 0, type = QuestionType.SINGLE, stem = "q1"),
                Question(bankId = c1, orderInBank = 1, type = QuestionType.SINGLE, stem = "q2"),
                Question(bankId = c2, orderInBank = 0, type = QuestionType.SINGLE, stem = "q3")
            )
        )
        val groupId = bankRepo.createGroup("测试组", null, null, listOf(c1, c2))
        assertEquals(3, db.bankDao().getById(groupId)?.questionCount)

        // 移出 c1 -> 组仍存在，仅剩 c2 (1 题)
        val dissolved1 = bankRepo.removeBankFromGroup(groupId, c1)
        assertFalse(dissolved1)
        assertNull(db.bankDao().getById(c1)?.groupId)
        assertNotNull(db.bankDao().getById(groupId))
        assertEquals(1, db.bankDao().getById(groupId)?.questionCount)

        // 删除最后一个子库 c2 -> 自动解散空组
        val dissolved2 = bankRepo.deleteChildInGroup(groupId, c2)
        assertTrue(dissolved2)
        assertNull(db.bankDao().getById(c2))
        assertNull(db.bankDao().getById(groupId))
    }

    @Test
    fun `groupNotedQuestions preserves chapter and question order and skips note-less items`() {
        val q1 = Question(
            id = 1, bankId = 10, orderInBank = 0, chapter = "第一章", type = QuestionType.SINGLE,
            stem = "无笔记", notesJson = null
        )
        val q2 = Question(
            id = 2, bankId = 10, orderInBank = 1, chapter = "第一章", type = QuestionType.SINGLE,
            stem = "有笔记A", notesJson = JsonCodec.encodeNotes(listOf(QuestionNote(content = "n1")))
        )
        val q3 = Question(
            id = 3, bankId = 10, orderInBank = 2, chapter = null, type = QuestionType.SINGLE,
            stem = "未分章笔记", notesJson = JsonCodec.encodeNotes(listOf(QuestionNote(content = "n2"), QuestionNote(content = "n3")))
        )
        val groups = groupNotedQuestions(listOf(q1, q2, q3))
        assertEquals(listOf("第一章", "未分章"), groups.map { it.chapter })
        assertEquals(2, groups[0].items.single().numberInBank)
        assertEquals(1, groups[0].items.single().notes.size)
        assertEquals(3, groups[1].items.single().numberInBank)
        assertEquals(2, groups[1].items.single().notes.size)
    }
}
