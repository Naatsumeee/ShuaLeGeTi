package com.examhelper.shua

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import com.examhelper.shua.data.db.APP_DATABASE_VERSION
import com.examhelper.shua.data.db.AppDatabase
import com.examhelper.shua.data.db.ImportJob
import com.examhelper.shua.data.db.Question
import com.examhelper.shua.data.db.QuestionBank
import com.examhelper.shua.data.db.QuestionType
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
class DatabaseMigration22To23Test {

    private val dbName = "migration_22_23_test.db"

    @After
    fun cleanup() {
        RuntimeEnvironment.getApplication().deleteDatabase(dbName)
    }

    @Test
    fun `migration 22 to 23 adds imagesJson on questions and extractImages on import_jobs`() = runBlocking {
        assertEquals(23, APP_DATABASE_VERSION)
        val context = RuntimeEnvironment.getApplication()
        val helper = object : SQLiteOpenHelper(context, dbName, null, 22) {
            override fun onCreate(db: SQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `banks` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `sourceFileName` TEXT, `questionCount` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, `pinned` INTEGER NOT NULL, `archived` INTEGER NOT NULL, `groupId` INTEGER, `isGroup` INTEGER NOT NULL, `accentColor` INTEGER, `note` TEXT, `sortOrder` INTEGER NOT NULL, `mergedFromJson` TEXT, `mergeSnapshotJson` TEXT, `aiCategory` TEXT, `aiKbId` INTEGER, `showOnHome` INTEGER NOT NULL DEFAULT 0)"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `questions` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `bankId` INTEGER NOT NULL, `orderInBank` INTEGER NOT NULL, `chapter` TEXT, `type` TEXT NOT NULL, `subtype` TEXT, `stem` TEXT NOT NULL, `sharedStem` TEXT, `sharedOptionsJson` TEXT, `sourcePage` INTEGER, `optionsJson` TEXT, `answer` TEXT, `originalAnswer` TEXT, `aiAnswer` TEXT, `answerVerified` INTEGER NOT NULL, `deepSolved` INTEGER NOT NULL, `minimalSolved` INTEGER NOT NULL, `analysis` TEXT, `aiGenerated` INTEGER NOT NULL, `confidence` INTEGER, `agreement` TEXT, `dissentJson` TEXT, `createdAt` INTEGER NOT NULL, `askChatJson` TEXT, `notesJson` TEXT, `knowledgeNodeIdsJson` TEXT, `knowledgeTagsJson` TEXT)"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `import_jobs` (`id` TEXT NOT NULL PRIMARY KEY, `bankName` TEXT NOT NULL, `sourceName` TEXT NOT NULL, `targetBankId` INTEGER, `stage` TEXT NOT NULL, `totalUnits` INTEGER NOT NULL, `doneUnits` INTEGER NOT NULL, `message` TEXT, `rawTextPath` TEXT, `parsedPath` TEXT, `parsedCount` INTEGER NOT NULL, `cacheHitTokens` INTEGER NOT NULL, `cacheMissTokens` INTEGER NOT NULL, `outputTokens` INTEGER NOT NULL, `balanceBefore` REAL, `balanceAfter` REAL, `balanceCurrency` TEXT, `streamTail` TEXT, `errorMessage` TEXT, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, `parseReportJson` TEXT)"
                )
            }

            override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
        }
        helper.writableDatabase.use { raw ->
            raw.execSQL("INSERT INTO banks (id, name, questionCount, createdAt, updatedAt, pinned, archived, isGroup, sortOrder, showOnHome) VALUES (1, '旧题库', 1, 1, 1, 0, 0, 0, 0, 0)")
            raw.execSQL("INSERT INTO questions (id, bankId, orderInBank, type, stem, answerVerified, deepSolved, minimalSolved, aiGenerated, createdAt) VALUES (10, 1, 0, 'SINGLE', '旧题干', 0, 0, 0, 0, 1)")
            raw.execSQL("INSERT INTO import_jobs (id, bankName, sourceName, stage, totalUnits, doneUnits, parsedCount, cacheHitTokens, cacheMissTokens, outputTokens, createdAt, updatedAt) VALUES ('j1', '旧导入', 'a.pdf', 'DONE', 1, 1, 1, 0, 0, 0, 1, 1)")
        }
        helper.close()

        val sqlDb = FrameworkSQLiteOpenHelperFactory().create(
            androidx.sqlite.db.SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(object : androidx.sqlite.db.SupportSQLiteOpenHelper.Callback(23) {
                    override fun onCreate(db: SupportSQLiteDatabase) = Unit
                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {
                        AppDatabase.MIGRATION_22_23.migrate(db)
                    }
                })
                .build()
        ).writableDatabase

        sqlDb.use { migrated ->
            val qCursor = migrated.query("PRAGMA table_info(`questions`)")
            val qCols = mutableSetOf<String>()
            qCursor.use { while (it.moveToNext()) qCols += it.getString(1) }
            assertTrue("imagesJson" in qCols)

            val jCursor = migrated.query("PRAGMA table_info(`import_jobs`)")
            val jCols = mutableSetOf<String>()
            jCursor.use { while (it.moveToNext()) jCols += it.getString(1) }
            assertTrue("extractImages" in jCols)
        }

        val inMem = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val bid = inMem.bankDao().insert(QuestionBank(name = "带图题库", questionCount = 1))
            inMem.questionDao().insertAll(
                listOf(
                    Question(
                        bankId = bid,
                        orderInBank = 0,
                        type = QuestionType.SINGLE,
                        stem = "如图所示，该结构为",
                        imagesJson = """["qimg_1.jpg"]"""
                    )
                )
            )
            inMem.importJobDao().upsert(
                ImportJob(id = "job1", bankName = "带图", sourceName = "a.pdf", extractImages = true)
            )
            assertEquals("""["qimg_1.jpg"]""", inMem.questionDao().getByBank(bid).single().imagesJson)
            assertTrue(inMem.importJobDao().getById("job1")!!.extractImages)
        } finally {
            inMem.close()
        }
    }
}
