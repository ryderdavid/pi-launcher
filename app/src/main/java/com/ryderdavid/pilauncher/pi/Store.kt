package com.ryderdavid.pilauncher.pi

import android.content.ContentValues
import android.content.Context
import android.database.DatabaseErrorHandler
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import android.database.sqlite.SQLiteOpenHelper
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import java.io.File

/** An answer the owner gave. It is saved before it is sent, so it outlives a lost connection or a restart. */
@Serializable
data class Reply(
    val subject: String, val card: String, val digest: String, val approve: List<String>, val note: String? = null, val always: List<String> = emptyList(),
    /** Corrected fields: item id, field, text. */
    val edits: Map<String, Map<String, String>> = emptyMap(), val proof: Proof? = null,
    /** Not sent before this moment, so it can still be taken back. */
    val from: Long = 0, /** It could not be delivered yet. */ val late: Boolean = false,
)

/**
 * What the phone last knew. Everything in it can be fetched again, so a damaged file is put aside
 * and a new one started. It must never keep the home screen from opening.
 */
class Store(private val context: Context, private val name: String = "now.db") {
    private var db: SQLiteDatabase = open()

    private inner class Helper : SQLiteOpenHelper(context, name, null, 1, DatabaseErrorHandler { throw SQLiteException("damaged") }) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE entries (subject TEXT PRIMARY KEY, body TEXT NOT NULL)")
            db.execSQL("CREATE TABLE replies (subject TEXT PRIMARY KEY, body TEXT NOT NULL)")
            db.execSQL("CREATE TABLE saved (key TEXT PRIMARY KEY, value TEXT NOT NULL)")
        }
        override fun onUpgrade(db: SQLiteDatabase, from: Int, to: Int) = Unit
    }

    private fun open(): SQLiteDatabase = try {
        Helper().writableDatabase.also { it.rawQuery("SELECT count(*) FROM entries", null).use { c -> c.moveToFirst() } }
    } catch (_: Exception) { startAgain() }

    /** Keeps one damaged copy for looking into, and starts with an empty one. */
    private fun startAgain(): SQLiteDatabase {
        val file = context.getDatabasePath(name)
        file.renameTo(File(file.path + ".damaged"))
        SQLiteDatabase.deleteDatabase(file)
        return Helper().writableDatabase
    }
    private fun <T> safely(otherwise: T, work: (SQLiteDatabase) -> T): T = try { work(db) } catch (_: SQLiteException) {
        runCatching { db.close() }
        db = startAgain()
        otherwise
    }

    @Synchronized fun entries(): List<Entry> = safely(emptyList()) { db -> rows(db, "entries").mapNotNull { runCatching { wire.decodeFromString<Entry>(it) }.getOrNull() } }
    @Synchronized fun replies(): List<Reply> = safely(emptyList()) { db -> rows(db, "replies").mapNotNull { runCatching { wire.decodeFromString<Reply>(it) }.getOrNull() } }
    private fun rows(db: SQLiteDatabase, table: String): List<String> = db.rawQuery("SELECT body FROM $table", null).use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }

    /** The entries and the number they lead up to are saved together, or not at all. */
    @Synchronized fun apply(page: FeedPage, at: Long) = safely(Unit) { db ->
        db.beginTransaction()
        try {
            if (page.reset) db.delete("entries", null, null)
            for (entry in page.entries) {
                if (entry.gone) db.delete("entries", "subject=?", arrayOf(entry.subject))
                else put(db, "entries", "subject" to entry.subject, "body" to wire.encodeToString(entry))
            }
            put(db, "saved", "key" to "version", "value" to page.version.toString())
            put(db, "saved", "key" to "feed", "value" to page.feed)
            put(db, "saved", "key" to "seen", "value" to at.toString())
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }
    @Synchronized fun save(entry: Entry) = safely(Unit) { put(it, "entries", "subject" to entry.subject, "body" to wire.encodeToString(entry)) }
    @Synchronized fun save(reply: Reply) = safely(Unit) { put(it, "replies", "subject" to reply.subject, "body" to wire.encodeToString(reply)) }
    @Synchronized fun drop(subject: String) = safely(Unit) { it.delete("replies", "subject=?", arrayOf(subject)); Unit }

    @Synchronized operator fun get(key: String): String? = safely(null) { it.rawQuery("SELECT value FROM saved WHERE key=?", arrayOf(key)).use { c -> if (c.moveToFirst()) c.getString(0) else null } }
    @Synchronized operator fun set(key: String, value: String) = safely(Unit) { put(it, "saved", "key" to key, "value" to value) }
    @Synchronized fun clear() = safely(Unit) { db -> listOf("entries", "replies", "saved").forEach { db.delete(it, null, null) } }
    @Synchronized fun close() = db.close()

    private fun put(db: SQLiteDatabase, table: String, vararg values: Pair<String, String>) {
        db.insertWithOnConflict(table, null, ContentValues().apply { values.forEach { (k, v) -> put(k, v) } }, SQLiteDatabase.CONFLICT_REPLACE)
    }
}
