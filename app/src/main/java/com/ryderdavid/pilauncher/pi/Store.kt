package com.ryderdavid.pilauncher.pi

import android.database.sqlite.SQLiteOutOfMemoryException
import android.database.sqlite.SQLiteDatabaseLockedException
import android.database.sqlite.SQLiteReadOnlyDatabaseException
import android.database.sqlite.SQLiteCantOpenDatabaseException
import android.database.sqlite.SQLiteDiskIOException
import android.database.sqlite.SQLiteFullException
import android.database.sqlite.SQLiteDatabaseCorruptException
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
    val edits: Map<String, Map<String, String>> = emptyMap(), /** With corrections: what the owner saw when they made them. */ val saw: List<Item> = emptyList(), val proof: Proof? = null,
    /** Not sent before this moment, so it can still be taken back. */
    val from: Long = 0, /** It could not be delivered yet. */ val late: Boolean = false,
)

/** Words the owner wrote on a card that didn't get through. They wait there for the next look. */
@Serializable
data class Draft(val note: String? = null, val edits: Map<String, Map<String, String>> = emptyMap())

/** Something the owner said, kept until the Mac has it. */
@Serializable
data class Outgoing(
    val run: String, val chat: String, val text: String, val role: String? = null, val keep: Boolean = false, /** What they had set in blocks: name and value. */ val set: List<Pair<String, String>> = emptyList(),
    val at: Long = 0, /** The page it is about. */ val page: WebPageText? = null, /** Why it didn't arrive. Null while it is on its way. */ val problem: String? = null,
)

/**
 * What the phone last knew. Everything in it can be fetched again, so a damaged file is put aside
 * and a new one started. It must never keep the home screen from opening.
 */
class Store(private val context: Context, private val name: String = "now.db") {
    private var db: SQLiteDatabase = open()

    private inner class Helper : SQLiteOpenHelper(context, name, null, 2, DatabaseErrorHandler { throw SQLiteDatabaseCorruptException("damaged") }) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE entries (subject TEXT PRIMARY KEY, body TEXT NOT NULL)")
            db.execSQL("CREATE TABLE replies (subject TEXT PRIMARY KEY, body TEXT NOT NULL)")
            db.execSQL("CREATE TABLE saved (key TEXT PRIMARY KEY, value TEXT NOT NULL)")
            onUpgrade(db, 1, 2)
        }
        override fun onUpgrade(db: SQLiteDatabase, from: Int, to: Int) {
            if (from < 2) {
                db.execSQL("CREATE TABLE events (chat TEXT NOT NULL, seq INTEGER NOT NULL, body TEXT NOT NULL, PRIMARY KEY (chat, seq)) WITHOUT ROWID")
                db.execSQL("CREATE TABLE outgoing (run TEXT PRIMARY KEY, body TEXT NOT NULL)")
            }
        }
    }

    private fun open(): SQLiteDatabase = try {
        Helper().writableDatabase.also { it.rawQuery("SELECT count(*) FROM entries", null).use { c -> c.moveToFirst() } }
    } catch (why: Exception) { if (passing(why)) inMemory() else runCatching { startAgain() }.getOrElse { inMemory() } }

    /** A full disk is not damage. What is saved stays, and the app goes on with what it has in mind. */
    private fun passing(why: Throwable) = why is SQLiteFullException || why is SQLiteDiskIOException || why is SQLiteCantOpenDatabaseException || why is SQLiteReadOnlyDatabaseException || why is SQLiteDatabaseLockedException || why is SQLiteOutOfMemoryException
    /** For this run only. The next start looks at the file again. */
    private fun inMemory(): SQLiteDatabase = SQLiteDatabase.create(null).also { Helper().onCreate(it) }

    /** Keeps one damaged copy for looking into, and starts with an empty one. */
    private fun startAgain(): SQLiteDatabase {
        val file = context.getDatabasePath(name)
        file.renameTo(File(file.path + ".damaged"))
        SQLiteDatabase.deleteDatabase(file)
        return Helper().writableDatabase
    }
    private fun <T> safely(otherwise: T, work: (SQLiteDatabase) -> T): T = try { work(db) } catch (why: SQLiteException) {
        if (!passing(why)) {
            runCatching { db.close() }
            db = runCatching { startAgain() }.getOrElse { inMemory() }
        }
        otherwise
    }

    @Synchronized fun entries(): List<Entry> = safely(emptyList()) { db -> rows(db, "entries").mapNotNull { runCatching { wire.decodeFromString<Entry>(it) }.getOrNull() } }
    @Synchronized fun replies(): List<Reply> = safely(emptyList()) { db -> rows(db, "replies").mapNotNull { runCatching { wire.decodeFromString<Reply>(it) }.getOrNull() } }
    private fun rows(db: SQLiteDatabase, table: String): List<String> = db.rawQuery("SELECT body FROM $table", null).use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }

    /** The entries and the number they lead up to are saved together, or not at all. */
    @Synchronized fun apply(page: FeedPage, at: Long, asked: Int = age) = safely(Unit) { db ->
        if (asked != age) return@safely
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

    // ---- Conversations ----

    @Synchronized fun events(chat: String): List<Line.Event> = safely(emptyList()) { db ->
        db.rawQuery("SELECT seq, body FROM events WHERE chat=? ORDER BY seq", arrayOf(chat)).use { c -> buildList { while (c.moveToNext()) add(Line.Event(c.getLong(0), c.getString(1))) } }
    }
    @Synchronized fun save(chat: String, events: List<Line.Event>, asked: Int = age) = safely(Unit) { db ->
        if (asked != age) return@safely
        db.beginTransaction()
        try {
            for (event in events) db.insertWithOnConflict("events", null, ContentValues().apply { put("chat", chat); put("seq", event.seq); put("body", event.body) }, SQLiteDatabase.CONFLICT_IGNORE)
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }
    /** The Mac keeps every conversation. The phone keeps the ones in [chats]. */
    @Synchronized fun keepOnly(chats: Collection<String>) = safely(Unit) { db -> db.delete("events", "chat NOT IN (${chats.joinToString(",") { "?" }})", chats.toTypedArray()); Unit }
    @Synchronized fun outgoing(): List<Outgoing> = safely(emptyList()) { db -> rows(db, "outgoing").mapNotNull { runCatching { wire.decodeFromString<Outgoing>(it) }.getOrNull() }.sortedBy { it.at } }
    @Synchronized fun save(out: Outgoing) = safely(Unit) { put(it, "outgoing", "run" to out.run, "body" to wire.encodeToString(out)) }
    @Synchronized fun arrived(run: String) = safely(Unit) { it.delete("outgoing", "run=?", arrayOf(run)); Unit }

    @Synchronized operator fun get(key: String): String? = safely(null) { it.rawQuery("SELECT value FROM saved WHERE key=?", arrayOf(key)).use { c -> if (c.moveToFirst()) c.getString(0) else null } }
    @Synchronized operator fun set(key: String, value: String) = safely(Unit) { put(it, "saved", "key" to key, "value" to value) }
    /** Goes up with every wipe. What was asked for before one must not be written after it. */
    @Volatile var age = 0
        private set
    @Synchronized fun clear() = safely(Unit) { db -> age++; listOf("entries", "replies", "saved", "events", "outgoing").forEach { db.delete(it, null, null) } }
    @Synchronized fun close() = db.close()

    private fun put(db: SQLiteDatabase, table: String, vararg values: Pair<String, String>) {
        db.insertWithOnConflict(table, null, ContentValues().apply { values.forEach { (k, v) -> put(k, v) } }, SQLiteDatabase.CONFLICT_REPLACE)
    }
}
