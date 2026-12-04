package com.examhelper.shua

import androidx.room.Room
import com.examhelper.shua.data.db.AiPracticeQuestion
import com.examhelper.shua.data.db.AiPracticeSession
import com.examhelper.shua.data.db.AppDatabase
import com.examhelper.shua.data.db.KnowledgeBase
import com.examhelper.shua.data.db.KnowledgeNode
import com.examhelper.shua.data.db.QuestionType
import com.examhelper.shua.data.knowledge.AiPracticeJsonParser
import com.examhelper.shua.data.model.JsonCodec
import com.examhelper.shua.data.repo.AiPracticeRepository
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
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
class AiPracticeReportTest {

    private lateinit var db: AppDatabase
    private lateinit var repo: AiPracticeRepository

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(
            RuntimeEnvironment.getApplication(),
            AppDatabase::class.java
        ).allowMainThreadQueries().build()
        repo = AiPracticeRepository(db)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `practice json parser normalizes judge, duplicate options, and filters allowed nodeIds`() {
        val raw = """
            {
              "questions": [
                {
                  "type": "JUDGE",
                  "stem": "静息电位主要由钾离子外流形成。",
                  "answer": "对",
                  "analysis": "K+ 外流形成平衡电位。",
                  "knowledgeNodeIds": [10, 999],
                  "knowledgeTags": ["静息电位"]
                },
                {
                  "type": "SINGLE",
                  "stem": "动作电位去极化主要依赖？",
                  "options": [
                    {"key": "A", "text": "Na+内流"},
                    {"key": "B", "text": "K+外流"},
                    {"key": "B", "text": "Cl-内流"}
                  ],
                  "answer": "A",
                  "analysis": "Na+ 通道开放。",
                  "knowledgeNodeIds": [11]
                }
              ]
            }
        """.trimIndent()

        val drafts = AiPracticeJsonParser.parseQuestions(raw, allowedNodeIds = setOf(10L, 11L), fallbackTag = "生理学")
        assertEquals(2, drafts.size)
        assertEquals("A", drafts[0].answer)
        assertEquals(2, drafts[0].options.size)
        assertEquals(listOf(10L), drafts[0].knowledgeNodeIds)
        assertEquals(listOf("生理学"), drafts[1].knowledgeTags)
        assertEquals("A", drafts[1].answer)
    }

    @Test
    fun `finish session commits mastery idempotently, ranks weak nodes, and exports wrong questions to bank`(): Unit = runBlocking {
        val kbId = db.knowledgeDao().insertBase(KnowledgeBase(name = "生理学知识库"))
        val n1 = db.knowledgeDao().insertNode(KnowledgeNode(kbId = kbId, title = "静息电位"))
        val n2 = db.knowledgeDao().insertNode(KnowledgeNode(kbId = kbId, title = "动作电位"))

        val sid = "sess-1"
        db.aiPracticeDao().upsertSession(
            AiPracticeSession(
                id = sid,
                kbId = kbId,
                kbName = "生理学知识库",
                title = "电生理测验",
                status = "IN_PROGRESS",
                totalCount = 3
            )
        )
        val qIds = db.aiPracticeDao().insertQuestions(
            listOf(
                AiPracticeQuestion(
                    sessionId = sid,
                    orderIndex = 0,
                    type = QuestionType.SINGLE,
                    stem = "Q1",
                    optionsJson = JsonCodec.encodeOptions(emptyList()),
                    answer = "A",
                    knowledgeNodeIdsJson = JsonCodec.encodeIdList(listOf(n1)),
                    knowledgeTagsJson = JsonCodec.encodeStringList(listOf("静息电位")),
                    userAnswer = "A",
                    correct = true,
                    durationMs = 2000L
                ),
                AiPracticeQuestion(
                    sessionId = sid,
                    orderIndex = 1,
                    type = QuestionType.SINGLE,
                    stem = "Q2",
                    optionsJson = JsonCodec.encodeOptions(emptyList()),
                    answer = "B",
                    knowledgeNodeIdsJson = JsonCodec.encodeIdList(listOf(n2)),
                    knowledgeTagsJson = JsonCodec.encodeStringList(listOf("动作电位")),
                    userAnswer = "A",
                    correct = false,
                    durationMs = 4000L
                ),
                AiPracticeQuestion(
                    sessionId = sid,
                    orderIndex = 2,
                    type = QuestionType.SINGLE,
                    stem = "Q3",
                    optionsJson = JsonCodec.encodeOptions(emptyList()),
                    answer = "C",
                    knowledgeNodeIdsJson = JsonCodec.encodeIdList(listOf(n2)),
                    knowledgeTagsJson = JsonCodec.encodeStringList(listOf("动作电位")),
                    userAnswer = "D",
                    correct = false,
                    durationMs = 6000L
                )
            )
        )
        assertEquals(3, qIds.size)

        val rep1 = repo.finishSessionAndCommitMastery(sid)
        assertNotNull(rep1)
        assertEquals(33, rep1.accuracyPercent)
        assertEquals(listOf(n2), rep1.weakNodeIds)
        assertEquals("动作电位", rep1.knowledgeStats.first().title)
        assertTrue(rep1.knowledgeStats.first().isWeak)
        assertFalse(rep1.knowledgeStats.last().isWeak)

        // 幂等验证：再次调用不能重复累加节点掌握度
        repo.finishSessionAndCommitMastery(sid)
        val node1 = db.knowledgeDao().getNode(n1)!!
        val node2 = db.knowledgeDao().getNode(n2)!!
        assertEquals(1, node1.masteryCorrect)
        assertEquals(1, node1.masteryTotal)
        assertEquals(0, node2.masteryCorrect)
        assertEquals(2, node2.masteryTotal)

        // 转存仅错题到正式题库
        val exportedBankId = repo.exportToOfficialBank(sid, wrongOnly = true, targetBankId = null, newBankName = "电生理错题")
        val exportedBank = db.bankDao().getById(exportedBankId)!!
        assertEquals(2, exportedBank.questionCount)
        assertEquals(2, db.questionDao().getByBank(exportedBankId).size)
    }
}
