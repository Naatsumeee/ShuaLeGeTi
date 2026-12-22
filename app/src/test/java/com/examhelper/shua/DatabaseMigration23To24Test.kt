package com.examhelper.shua

import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import com.examhelper.shua.data.db.APP_DATABASE_VERSION
import com.examhelper.shua.data.db.AppDatabase
import com.examhelper.shua.data.db.LlmProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
class DatabaseMigration23To24Test {

    private val dbName = "migration_23_24_test.db"

    @After
    fun cleanup() {
        RuntimeEnvironment.getApplication().deleteDatabase(dbName)
    }

    @Test
    fun `migration 23 to 24 adds requestParamsJson on llm_providers`() = runBlocking {
        assertTrue(APP_DATABASE_VERSION >= 24)
        val context = RuntimeEnvironment.getApplication()
        val helper = object : SQLiteOpenHelper(context, dbName, null, 23) {
            override fun onCreate(db: SQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `llm_providers` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`name` TEXT NOT NULL, " +
                        "`baseUrl` TEXT NOT NULL, " +
                        "`apiKey` TEXT NOT NULL, " +
                        "`model` TEXT NOT NULL, " +
                        "`enabled` INTEGER NOT NULL, " +
                        "`isPrimary` INTEGER NOT NULL, " +
                        "`temperature` REAL NOT NULL, " +
                        "`openCodeHeaderEnabled` INTEGER NOT NULL DEFAULT 0, " +
                        "`openCodeUserAgent` TEXT, " +
                        "`createdAt` INTEGER NOT NULL)"
                )
            }

            override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
        }
        helper.writableDatabase.use { raw ->
            raw.execSQL(
                "INSERT INTO llm_providers (id, name, baseUrl, apiKey, model, enabled, isPrimary, temperature, openCodeHeaderEnabled, createdAt) " +
                    "VALUES (1, 'Kimi', 'https://api.moonshot.cn/v1', 'sk-test', 'kimi-k3.1-pro', 1, 1, 0.2, 0, 100)"
            )
        }
        helper.close()

        val sqlDb = FrameworkSQLiteOpenHelperFactory().create(
            androidx.sqlite.db.SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(object : androidx.sqlite.db.SupportSQLiteOpenHelper.Callback(24) {
                    override fun onCreate(db: SupportSQLiteDatabase) = Unit
                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {
                        AppDatabase.MIGRATION_23_24.migrate(db)
                    }
                })
                .build()
        ).writableDatabase

        sqlDb.use { migrated ->
            val cursor = migrated.query("PRAGMA table_info(`llm_providers`)")
            val cols = mutableSetOf<String>()
            cursor.use { while (it.moveToNext()) cols += it.getString(1) }
            assertTrue("requestParamsJson" in cols)
        }

        val inMem = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            inMem.providerDao().insert(
                LlmProvider(
                    name = "Kimi",
                    baseUrl = "https://api.moonshot.cn/v1",
                    apiKey = "sk-test",
                    model = "kimi-k3.1-pro",
                    requestParamsJson = """{"temperature":1}"""
                )
            )
            val saved = inMem.providerDao().observeAll().first().single()
            assertEquals("""{"temperature":1}""", saved.requestParamsJson)
        } finally {
            inMem.close()
        }
    }
}
