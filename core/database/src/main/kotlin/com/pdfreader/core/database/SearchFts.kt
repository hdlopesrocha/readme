package com.pdfreader.core.database

import android.util.Log
import androidx.room.RoomDatabase
import androidx.room.Transactor
import androidx.room.execSQL
import androidx.room.migration.Migration
import androidx.room.useWriterConnection
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteStatement
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.execSQL
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * SQLite FTS5 integration.
 *
 * The application uses the bundled SQLite driver (androidx.sqlite:sqlite-bundled), which is
 * compiled with FTS5, because the platform SQLite shipped by stock Android does not include
 * the FTS5 module. The virtual table indexes `search_entries.searchableText` as an
 * external-content table and is kept in sync by triggers.
 *
 * The table and triggers are created lazily on the first index write or search, outside of
 * Room's generated schema (Room never drops or validates it). If a SQLite build without
 * FTS5 is ever used (for example a platform/driver swap), setup fails safely, partial
 * objects are removed and [ensureReady] returns false so that the repository falls back to
 * LIKE queries over the same normalised column.
 */
@Singleton
class FtsIndex(
    private val db: PdfReaderDatabase,
    private val forceDisable: Boolean,
) {
    /** Production constructor: FTS5 is attempted and used when available. */
    @Inject
    constructor(db: PdfReaderDatabase) : this(db, forceDisable = false)

    private val ensureMutex = Mutex()

    @Volatile
    private var available: Boolean? = null

    /**
     * Ensures the FTS5 virtual table and its triggers exist. Returns true when FTS5 can be
     * used. The result is cached; if FTS5 is unavailable the method returns false and
     * callers use the LIKE fallback.
     */
    suspend fun ensureReady(): Boolean {
        if (forceDisable) return false
        available?.let { return it }
        return ensureMutex.withLock {
            available?.let { return@withLock it }
            val result = try {
                db.useWriterConnection { transactor ->
                    val existed = tableExists(transactor)
                    transactor.execSQL(
                        "CREATE VIRTUAL TABLE IF NOT EXISTS $TABLE USING fts5(" +
                            "searchableText, content='search_entries', content_rowid='id', " +
                            "tokenize='unicode61 remove_diacritics 2')",
                    )
                    transactor.execSQL(
                        "CREATE TRIGGER IF NOT EXISTS $TRIGGER_AI AFTER INSERT ON search_entries BEGIN " +
                            "INSERT INTO $TABLE(rowid, searchableText) VALUES (new.id, new.searchableText); END",
                    )
                    transactor.execSQL(
                        "CREATE TRIGGER IF NOT EXISTS $TRIGGER_AD AFTER DELETE ON search_entries BEGIN " +
                            "INSERT INTO $TABLE($TABLE, rowid, searchableText) VALUES('delete', old.id, old.searchableText); END",
                    )
                    transactor.execSQL(
                        "CREATE TRIGGER IF NOT EXISTS $TRIGGER_AU AFTER UPDATE ON search_entries BEGIN " +
                            "INSERT INTO $TABLE($TABLE, rowid, searchableText) VALUES('delete', old.id, old.searchableText); " +
                            "INSERT INTO $TABLE(rowid, searchableText) VALUES (new.id, new.searchableText); END",
                    )
                    if (!existed) {
                        runCatching { transactor.execSQL("INSERT INTO $TABLE($TABLE) VALUES('rebuild')") }
                    }
                    true
                }
            } catch (e: Throwable) {
                Log.w(TAG, "SQLite FTS5 is not available; using the LIKE fallback: ${e.message}")
                runCatching {
                    db.useWriterConnection { transactor ->
                        transactor.execSQL("DROP TRIGGER IF EXISTS $TRIGGER_AI")
                        transactor.execSQL("DROP TRIGGER IF EXISTS $TRIGGER_AD")
                        transactor.execSQL("DROP TRIGGER IF EXISTS $TRIGGER_AU")
                        transactor.execSQL("DROP TABLE IF EXISTS $TABLE")
                    }
                }
                false
            }
            available = result
            result
        }
    }

    /** True when the FTS5 virtual table currently exists in sqlite_master. */
    suspend fun isTablePresent(): Boolean = db.useWriterConnection { tableExists(it) }

    /** Executes a raw query on the write connection (serialised, supports reads and writes). */
    suspend fun <R> query(sql: String, args: List<Any?> = emptyList(), block: (SQLiteStatement) -> R): R =
        db.useWriterConnection { transactor ->
            transactor.usePrepared(sql) { statement ->
                args.forEachIndexed { index, value -> bind(statement, index + 1, value) }
                block(statement)
            }
        }

    /** Executes one or more SQL statements (used for diagnostics and tests). */
    suspend fun exec(sql: String) {
        db.useWriterConnection { it.execSQL(sql) }
    }

    private suspend fun tableExists(transactor: Transactor): Boolean =
        transactor.usePrepared("SELECT name FROM sqlite_master WHERE type='table' AND name='$TABLE'") { statement ->
            statement.step()
        }

    private fun bind(statement: SQLiteStatement, index: Int, value: Any?) {
        when (value) {
            null -> statement.bindNull(index)
            is Long -> statement.bindLong(index, value)
            is Int -> statement.bindLong(index, value.toLong())
            is Double -> statement.bindDouble(index, value)
            is Float -> statement.bindDouble(index, value.toDouble())
            is String -> statement.bindText(index, value)
            else -> statement.bindText(index, value.toString())
        }
    }

    companion object {
        const val TABLE = "search_fts"
        const val TRIGGER_AI = "search_entries_ai"
        const val TRIGGER_AD = "search_entries_ad"
        const val TRIGGER_AU = "search_entries_au"
        private const val TAG = "FtsIndex"
    }
}

/** Explicit, tested Room migrations. Destructive fallback is never used. */
object DatabaseMigrations {
    private val MIGRATION_1_2_STATEMENTS = listOf(
        "ALTER TABLE `documents` ADD COLUMN `lastIndexedAt` INTEGER",
        "ALTER TABLE `pages` ADD COLUMN `ocrConfidence` REAL",
        "CREATE TABLE IF NOT EXISTS `search_history` (" +
            "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
            "`query` TEXT NOT NULL, " +
            "`lastUsedAt` INTEGER NOT NULL, " +
            "`useCount` INTEGER NOT NULL)",
        "CREATE UNIQUE INDEX IF NOT EXISTS `index_search_history_query` ON `search_history` (`query`)",
    )

    /**
     * Version 1 -> 2: adds documents.lastIndexedAt, pages.ocrConfidence and search_history.
     * Both callbacks are implemented because Room runs on the bundled SQLite driver
     * (migrate(SQLiteConnection)); the SupportSQLiteDatabase overload keeps the migration usable
     * if the database is ever opened in compatibility mode.
     */
    val MIGRATION_1_2: Migration = object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) {
            for (statement in MIGRATION_1_2_STATEMENTS) db.execSQL(statement)
        }

        override fun migrate(connection: SQLiteConnection) {
            for (statement in MIGRATION_1_2_STATEMENTS) connection.execSQL(statement)
        }
    }

    val ALL: Array<Migration> = arrayOf(MIGRATION_1_2)
}
