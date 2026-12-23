package com.examhelper.shua

import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import com.examhelper.shua.data.db.APP_DATABASE_VERSION
import com.examhelper.shua.data.db.AppDatabase
import com.examhelper.shua.data.db.WrongRecord
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
class DatabaseMigration25To26Test {

    private val dbName = "migration_25_26_test.db"

    @After
    fun cleanup() {
        RuntimeEnvironment.getApplication().deleteDatabase(dbName)
    }

    @Test
    fun `migration 25 to 26 adds correctStreak default 0 on wrong_records`() = runBlocking {
        assertTrue(APP_DATABASE_VERSION >= 26)
        val context = RuntimeEnvironment.getApplication()
        val helper = object : SQLiteOpenHelper(context, dbName, null, 25) {
            override fun onCreate(db: SQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `wrong_records` (" +
                        "`questionId` INTEGER NOT NULL, " +
                        "`bankId` INTEGER NOT NULL, " +
                        "`wrongCount` INTEGER NOT NULL, " +
                        "`lastWrongAt` INTEGER NOT NULL, " +
                        "`mastered` INTEGER NOT NULL, " +
                        "`flagged` INTEGER NOT NULL, " +
                        "`rebrushFailed` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`questionId`))"
                )
            }

            override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
        }
        helper.writableDatabase.use { raw ->
            raw.execSQL(
                "INSERT INTO wrong_records (questionId, bankId, wrongCount, lastWrongAt, mastered, flagged, rebrushFailed) " +
                    "VALUES (10, 1, 2, 1700000000000, 0, 1, 0)"
            )
        }
        helper.close()

        val sqlDb = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(object : SupportSQLiteOpenHelper.Callback(26) {
                    override fun onCreate(db: SupportSQLiteDatabase) = Unit
                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {
                        AppDatabase.MIGRATION_25_26.migrate(db)
                    }
                })
                .build()
        ).writableDatabase

        sqlDb.use { migrated ->
            val cols = mutableSetOf<String>()
            migrated.query("PRAGMA table_info(`wrong_records`)").use { c ->
                while (c.moveToNext()) cols += c.getString(1)
            }
            assertTrue("correctStreak" in cols)
            migrated.query("SELECT correctStreak FROM wrong_records WHERE questionId = 10").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals(0, c.getInt(0))
            }
        }

        val inMem = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            inMem.recordDao().upsertWrong(
                WrongRecord(questionId = 10, bankId = 1, wrongCount = 2, correctStreak = 3)
            )
            assertEquals(3, inMem.recordDao().getWrong(10)?.correctStreak)
        } finally {
            inMem.close()
        }
    }
}
