package com.examhelper.shua

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import com.examhelper.shua.data.db.APP_DATABASE_VERSION
import com.examhelper.shua.data.db.AiPracticeQuestion
import com.examhelper.shua.data.db.AiPracticeSession
import com.examhelper.shua.data.db.AppDatabase
import com.examhelper.shua.data.db.KnowledgeBase
import com.examhelper.shua.data.db.KnowledgeLink
import com.examhelper.shua.data.db.KnowledgeNode
import com.examhelper.shua.data.db.QuestionType
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
class DatabaseMigration20To21Test {

    private val dbName = "migration_20_21_test.db"

    @After
    fun cleanup() {
        RuntimeEnvironment.getApplication().deleteDatabase(dbName)
    }

    @Test
    fun `in-memory v22 database supports knowledge, ai bank folders, and mastery write-back`(): Unit = runBlocking {
        assertTrue(APP_DATABASE_VERSION >= 23)
        val db = Room.inMemoryDatabaseBuilder(
            RuntimeEnvironment.getApplication(),
            AppDatabase::class.java
        ).allowMainThreadQueries().build()
        try {
            val kbId = db.knowledgeDao().insertBase(
                KnowledgeBase(name = "生理学知识库", styleKey = "EXAM_CRAM")
            )
            val rootId = db.knowledgeDao().insertNode(
                KnowledgeNode(kbId = kbId, parentId = null, orderIndex = 0, title = "第一章 绪论")
            )
            val childId = db.knowledgeDao().insertNode(
                KnowledgeNode(kbId = kbId, parentId = rootId, orderIndex = 0, title = "内环境稳态")
            )
            db.knowledgeDao().insertLink(
                KnowledgeLink(kbId = kbId, fromNodeId = rootId, toNodeId = childId, relationLabel = "包含")
            )
            assertEquals(2, db.knowledgeDao().nodesOf(kbId).size)
            assertEquals(1, db.knowledgeDao().linksOf(kbId).size)

            // 创建独立 AI 出题题库并绑定知识库节点
            val bankId = db.bankDao().insert(
                com.examhelper.shua.data.db.QuestionBank(
                    name = "生理学知识库 · 进阶",
                    questionCount = 1,
                    aiCategory = "生理学知识库",
                    aiKbId = kbId,
                    showOnHome = false
                )
            )
            val qIds = db.questionDao().insertAll(
                listOf(
                    com.examhelper.shua.data.db.Question(
                        bankId = bankId,
                        orderInBank = 0,
                        type = QuestionType.SINGLE,
                        stem = "内环境是指？",
                        answer = "A",
                        aiGenerated = true,
                        knowledgeNodeIdsJson = "[$childId]",
                        knowledgeTagsJson = "[\"内环境稳态\"]"
                    )
                )
            )
            val q = db.questionDao().getById(qIds.first())!!

            // 模拟正常做题提交：应自动回写 KnowledgeNode 掌握度并支持报告聚合
            val studyRepo = com.examhelper.shua.data.repo.StudyRepository(db)
            studyRepo.submitAnswer(
                question = q,
                mode = com.examhelper.shua.data.db.StudyMode.SEQUENTIAL,
                userAnswer = "A",
                correct = true,
                correctKnown = true
            )
            val updatedNode = db.knowledgeDao().getNode(childId)!!
            assertEquals(1, updatedNode.masteryCorrect)
            assertEquals(1, updatedNode.masteryTotal)

            val report = com.examhelper.shua.data.repo.AiPracticeRepository(db).buildReportForBank(bankId)!!
            assertEquals(1, report.answered)
            assertEquals(100, report.accuracyPercent)
            assertEquals("内环境稳态", report.knowledgeStats.first().title)

            // 切换到主页显示并再隐藏
            db.bankDao().setShowOnHome(bankId, true, 200L)
            assertEquals(true, db.bankDao().getById(bankId)?.showOnHome)
            db.bankDao().setShowOnHome(bankId, false, 300L)
            assertEquals(false, db.bankDao().getById(bankId)?.showOnHome)
        } finally {
            db.close()
        }
    }

    @Test
    fun `migration 20 to 21 preserves v20 data and passes Room schema verification`(): Unit = runBlocking {
        val context: Context = RuntimeEnvironment.getApplication()
        context.deleteDatabase(dbName)

        // 创建最小 v20 schema（使用旧表结构）
        val helper = object : SQLiteOpenHelper(context, dbName, null, 20) {
            override fun onCreate(db: SQLiteDatabase) {
                db.execSQL("CREATE TABLE banks (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, name TEXT NOT NULL, sourceFileName TEXT, questionCount INTEGER NOT NULL, createdAt INTEGER NOT NULL, updatedAt INTEGER NOT NULL, pinned INTEGER NOT NULL, archived INTEGER NOT NULL, groupId INTEGER, isGroup INTEGER NOT NULL, accentColor INTEGER, note TEXT, sortOrder INTEGER NOT NULL, mergedFromJson TEXT, mergeSnapshotJson TEXT)")
                db.execSQL("CREATE INDEX index_banks_groupId ON banks(groupId)")
                db.execSQL("CREATE TABLE questions (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, bankId INTEGER NOT NULL, orderInBank INTEGER NOT NULL, chapter TEXT, type TEXT NOT NULL, subtype TEXT, stem TEXT NOT NULL, sharedStem TEXT, sharedOptionsJson TEXT, sourcePage INTEGER, optionsJson TEXT, answer TEXT, originalAnswer TEXT, aiAnswer TEXT, answerVerified INTEGER NOT NULL, deepSolved INTEGER NOT NULL, minimalSolved INTEGER NOT NULL, analysis TEXT, aiGenerated INTEGER NOT NULL, confidence INTEGER, agreement TEXT, dissentJson TEXT, createdAt INTEGER NOT NULL, askChatJson TEXT, notesJson TEXT)")
                db.execSQL("CREATE INDEX index_questions_bankId ON questions(bankId)")
                db.execSQL("CREATE INDEX index_questions_bankId_orderInBank ON questions(bankId, orderInBank)")
                db.execSQL("CREATE TABLE study_progress (bankId INTEGER NOT NULL, mode TEXT NOT NULL, currentIndex INTEGER NOT NULL, randomOrderJson TEXT, randomCursor INTEGER NOT NULL, filterJson TEXT, updatedAt INTEGER NOT NULL, roundId TEXT, lockedQuestionIdsJson TEXT, PRIMARY KEY(bankId, mode))")
                db.execSQL("CREATE TABLE attempt_records (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, bankId INTEGER NOT NULL, questionId INTEGER NOT NULL, mode TEXT NOT NULL, userAnswer TEXT NOT NULL, correct INTEGER NOT NULL, selfRated INTEGER NOT NULL, runId TEXT, durationMs INTEGER, answeredAt INTEGER NOT NULL, correctKnown INTEGER NOT NULL)")
                db.execSQL("CREATE INDEX index_attempt_records_bankId ON attempt_records(bankId)")
                db.execSQL("CREATE INDEX index_attempt_records_questionId ON attempt_records(questionId)")
                db.execSQL("CREATE INDEX index_attempt_records_answeredAt ON attempt_records(answeredAt)")
                db.execSQL("CREATE INDEX index_attempt_records_runId ON attempt_records(runId)")
                db.execSQL("CREATE TABLE wrong_records (questionId INTEGER PRIMARY KEY NOT NULL, bankId INTEGER NOT NULL, wrongCount INTEGER NOT NULL, lastWrongAt INTEGER NOT NULL, mastered INTEGER NOT NULL, flagged INTEGER NOT NULL, rebrushFailed INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE favorites (questionId INTEGER PRIMARY KEY NOT NULL, bankId INTEGER NOT NULL, createdAt INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE kill_records (questionId INTEGER PRIMARY KEY NOT NULL, bankId INTEGER NOT NULL, killedAt INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE llm_providers (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, name TEXT NOT NULL, baseUrl TEXT NOT NULL, apiKey TEXT NOT NULL, model TEXT NOT NULL, enabled INTEGER NOT NULL, isPrimary INTEGER NOT NULL, temperature REAL NOT NULL, openCodeHeaderEnabled INTEGER NOT NULL, openCodeUserAgent TEXT, createdAt INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE import_jobs (id TEXT PRIMARY KEY NOT NULL, bankName TEXT NOT NULL, sourceName TEXT NOT NULL, targetBankId INTEGER, stage TEXT NOT NULL, totalUnits INTEGER NOT NULL, doneUnits INTEGER NOT NULL, message TEXT, rawTextPath TEXT, parsedPath TEXT, parsedCount INTEGER NOT NULL, cacheHitTokens INTEGER NOT NULL, cacheMissTokens INTEGER NOT NULL, outputTokens INTEGER NOT NULL, balanceBefore REAL, balanceAfter REAL, balanceCurrency TEXT, streamTail TEXT, errorMessage TEXT, createdAt INTEGER NOT NULL, updatedAt INTEGER NOT NULL, parseReportJson TEXT)")
                db.execSQL("CREATE TABLE generate_jobs (bankId INTEGER PRIMARY KEY NOT NULL, stage TEXT NOT NULL, forceAll INTEGER NOT NULL, total INTEGER NOT NULL, done INTEGER NOT NULL, ok INTEGER NOT NULL, fail INTEGER NOT NULL, message TEXT, cacheHitTokens INTEGER NOT NULL, cacheMissTokens INTEGER NOT NULL, outputTokens INTEGER NOT NULL, balanceBefore REAL, balanceAfter REAL, balanceCurrency TEXT, errorMessage TEXT, updatedAt INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE balance_snapshots (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, providerId INTEGER NOT NULL, amount REAL NOT NULL, currency TEXT NOT NULL, sampledAt INTEGER NOT NULL)")
                db.execSQL("CREATE INDEX index_balance_snapshots_providerId_sampledAt ON balance_snapshots(providerId, sampledAt)")
                db.execSQL("CREATE TABLE ai_usage_records (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, callId TEXT NOT NULL, taskId TEXT NOT NULL, providerId INTEGER NOT NULL, providerName TEXT NOT NULL, model TEXT NOT NULL, category TEXT NOT NULL, cacheHitTokens INTEGER NOT NULL, cacheMissTokens INTEGER NOT NULL, outputTokens INTEGER NOT NULL, createdAt INTEGER NOT NULL)")
                db.execSQL("CREATE INDEX index_ai_usage_records_providerId_createdAt ON ai_usage_records(providerId, createdAt)")
                db.execSQL("CREATE INDEX index_ai_usage_records_taskId ON ai_usage_records(taskId)")
                db.execSQL("CREATE TABLE study_daily_durations (dayKey TEXT PRIMARY KEY NOT NULL, durationMs INTEGER NOT NULL, updatedAt INTEGER NOT NULL)")
                db.execSQL("INSERT INTO banks (id, name, questionCount, createdAt, updatedAt, pinned, archived, isGroup, sortOrder) VALUES (1, '旧题库', 0, 100, 100, 0, 0, 0, 0)")
            }

            override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
        }
        helper.writableDatabase.close()
        helper.close()

        // 用 AppDatabase 正式迁移打开并验证（v20 → v21 → v22 → v23 → v24 → v25 → v26）
        val migratedDb = Room.databaseBuilder(context, AppDatabase::class.java, dbName)
            .addMigrations(
                AppDatabase.MIGRATION_20_21,
                AppDatabase.MIGRATION_21_22,
                AppDatabase.MIGRATION_22_23,
                AppDatabase.MIGRATION_23_24,
                AppDatabase.MIGRATION_24_25,
                AppDatabase.MIGRATION_25_26
            )
            .allowMainThreadQueries()
            .build()
        try {
            val bank = migratedDb.bankDao().getById(1L)
            assertNotNull(bank)
            assertEquals("旧题库", bank.name)

            val kbId = migratedDb.knowledgeDao().insertBase(KnowledgeBase(name = "迁移后知识库"))
            assertEquals(1, migratedDb.knowledgeDao().allBases().size)
            assertEquals("迁移后知识库", migratedDb.knowledgeDao().getBase(kbId)?.name)
        } finally {
            migratedDb.close()
        }
    }
}
