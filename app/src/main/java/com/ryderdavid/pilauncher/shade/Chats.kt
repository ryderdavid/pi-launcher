package com.ryderdavid.pilauncher.shade

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.util.Log
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** One conversation, as a tile sees it. */
data class Chat(val id: String, val pkg: String, val app: String, val name: String, val group: Boolean, /** Oldest first. */ val messages: List<Message>, /** The notification that shows of it now. */ val note: String?, val canReply: Boolean)

/**
 * Recent chats, out of the notifications of the apps they come from. They are kept on this phone for thirty days, and only while a tile the
 * owner keeps shows them. Without that there is only what the notifications say now, and nothing is written down.
 */
class ChatKeeper(context: Context, private val scope: CoroutineScope, private val shade: Shade, /** Whether a kept tile shows chats. Null until that is known. */ wanted: StateFlow<Boolean?>, io: CoroutineDispatcher, private val time: () -> Long = System::currentTimeMillis) {
    private val line = io.limitedParallelism(1)
    private val store by lazy { MessageStore(context) }
    private val names = context.packageManager
    private val news = MutableStateFlow(0)
    /** Goes up when something was kept or sent. */
    val changes: StateFlow<Int> = news
    @Volatile private var keeping = wanted.value == true
    private var pruned = 0L

    init {
        shade.onPosted = { note -> if (keeping) work { keep(note) } }
        scope.launch {
            var before: Boolean? = null
            wanted.collect { on ->
                if (on == null) return@collect
                keeping = on
                if (on) work { shade.notes.value.forEach(::keep) } else if (before == true || context.getDatabasePath(FILE).exists()) work { store.deleteAll(); news.update { it + 1 } }
                before = on
            }
        }
    }
    private fun work(what: () -> Unit) { scope.launch(line) { try { what() } catch (e: Exception) { Log.w("PiLauncher", "a chat couldn't be kept", e) } } }

    private fun messagesOf(note: Note): List<Message> = note.raw?.let(Messages::from).orEmpty().filter { it.time >= time() - KEPT && !(!it.outgoing && Codes.isCode(it.text)) }
    private fun keep(note: Note) {
        if (!keeping) return
        store.add(messagesOf(note))
        if (time() - pruned > 3_600_000) { pruned = time(); store.deleteBefore(time() - KEPT) }
        news.update { it + 1 }
    }

    /** Newest first. Not for the main thread. */
    fun list(notes: List<Note> = shade.notes.value): List<Chat> {
        val showing = notes.filter { it.raw != null }.associateBy { Messages.threadOf(it.raw!!) }
        val kept = if (keeping) runCatching { store.threads(MOST).associateWith { store.thread(it, SHOWN) } }.getOrDefault(emptyMap()) else emptyMap()
        val all = LinkedHashMap<String, List<Message>>(kept)
        // What a notification says now may not be written down, or not yet.
        for ((thread, note) in showing) all[thread] = (messagesOf(note).filter { m -> all[thread].orEmpty().none { it.id == m.id || it.text == m.text && it.outgoing == m.outgoing && kotlin.math.abs(it.time - m.time) < 120_000 } } + all[thread].orEmpty())
        return all.filterValues { it.isNotEmpty() }.map { (thread, messages) ->
            val sorted = messages.sortedBy { it.time }.takeLast(SHOWN); val last = sorted.last(); val note = showing[thread]
            Chat(thread, last.pkg, note?.app ?: appName(last.pkg), last.chat, last.group, sorted, note?.key, note?.canReply == true)
        }.sortedByDescending { it.messages.last().time }.take(MOST)
    }
    private fun appName(pkg: String) = runCatching { names.getApplicationLabel(names.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg)
    /** The one a tile means, by its id or by the key of a notification. */
    fun find(id: String): Chat? = list().firstOrNull { it.id == id || it.note == id }

    /** The app shows an answer in its notification itself, or not at all. So it is written down here. */
    fun sent(chat: Chat, words: String) = work { if (keeping) { val now = time(); store.add(listOf(Message(Messages.hash(chat.id, now.toString(), "me", words), chat.id, chat.pkg, chat.name, "", words, now, outgoing = true, group = chat.group))); news.update { it + 1 } } }

    companion object { const val FILE = "chats.db"; private const val KEPT = 30L * 86_400_000; private const val MOST = 25; private const val SHOWN = 12 }
}

/** From Message Keeper too, without its search and its log. */
class MessageStore(context: Context, name: String? = ChatKeeper.FILE) : SQLiteOpenHelper(context, name, null, 1) {
    // Deleted messages are overwritten, not only unlinked.
    override fun onConfigure(db: SQLiteDatabase) { db.rawQuery("PRAGMA secure_delete = ON", null).use { it.moveToFirst() } }
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE messages (id TEXT PRIMARY KEY, thread TEXT NOT NULL, pkg TEXT NOT NULL, chat TEXT NOT NULL, sender TEXT NOT NULL, body TEXT NOT NULL, time INTEGER NOT NULL, outgoing INTEGER NOT NULL, grp INTEGER NOT NULL) WITHOUT ROWID")
        db.execSQL("CREATE INDEX messages_time ON messages (time)")
        db.execSQL("CREATE INDEX messages_thread ON messages (thread, time)")
    }
    override fun onUpgrade(db: SQLiteDatabase, from: Int, to: Int) = Unit

    /** Adds what isn't kept yet. Apps send old lines again with each new one. */
    fun add(messages: List<Message>) {
        if (messages.isEmpty()) return
        val db = writableDatabase
        // Lines that stand in one notification together are different messages, however alike.
        val together = messages.mapTo(HashSet()) { it.id }
        db.beginTransaction()
        try {
            for (m in messages) if (!nearCopy(db, m, together)) db.insertWithOnConflict("messages", null, ContentValues().apply {
                put("id", m.id); put("thread", m.thread); put("pkg", m.pkg); put("chat", m.chat); put("sender", m.sender); put("body", m.text); put("time", m.time); put("outgoing", if (m.outgoing) 1 else 0); put("grp", if (m.group) 1 else 0)
            }, SQLiteDatabase.CONFLICT_IGNORE)
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }
    /** The same message under a slightly different time: an app that rounds it, or an answer sent here that the app then shows itself. */
    private fun nearCopy(db: SQLiteDatabase, m: Message, together: Set<String>): Boolean {
        val within = if (m.outgoing) 120_000L else 1_000L
        return db.rawQuery("SELECT id FROM messages WHERE thread = ? AND time BETWEEN ? AND ? AND outgoing = ? AND body = ? AND (outgoing = 1 OR sender = ?)", arrayOf(m.thread, (m.time - within).toString(), (m.time + within).toString(), if (m.outgoing) "1" else "0", m.text, m.sender))
            .use { c -> generateSequence { if (c.moveToNext()) c.getString(0) else null }.any { it !in together } }
    }
    /** Newest first. */
    fun threads(limit: Int): List<String> = readableDatabase.rawQuery("SELECT thread, MAX(time) AS t FROM messages GROUP BY thread ORDER BY t DESC LIMIT ?", arrayOf(limit.toString())).use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }
    fun thread(id: String, limit: Int): List<Message> = readableDatabase.rawQuery("SELECT * FROM messages WHERE thread = ? ORDER BY time DESC LIMIT ?", arrayOf(id, limit.toString())).use { c -> buildList { while (c.moveToNext()) add(c.message()) } }
    fun count(): Int = readableDatabase.rawQuery("SELECT COUNT(*) FROM messages", null).use { if (it.moveToFirst()) it.getInt(0) else 0 }
    fun deleteBefore(time: Long) { writableDatabase.delete("messages", "time < ?", arrayOf(time.toString())) }
    fun deleteAll() { writableDatabase.delete("messages", null, null) }

    private fun Cursor.message(): Message {
        fun text(name: String) = getString(getColumnIndexOrThrow(name))
        fun flag(name: String) = getInt(getColumnIndexOrThrow(name)) != 0
        return Message(text("id"), text("thread"), text("pkg"), text("chat"), text("sender"), text("body"), getLong(getColumnIndexOrThrow("time")), flag("outgoing"), flag("grp"))
    }
}
