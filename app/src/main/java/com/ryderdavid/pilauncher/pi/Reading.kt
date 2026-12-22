package com.ryderdavid.pilauncher.pi

import androidx.compose.runtime.Immutable
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File
import java.util.UUID

/** A page the owner saved, as the note on the Mac has it. [state] is waiting, ready or none, which means it has no text to show here. */
@Immutable @Serializable
data class Saved(
    val id: String, val title: String = "", val url: String = "", val site: String? = null, val author: String? = null, val added: String? = null, val done: Boolean = false,
    val state: String = "waiting", val minutes: Int? = null, val why: String? = null, val picture: Boolean = false, /** The owner's own note about it. */ val note: OwnNote? = null,
)
@Immutable @Serializable
data class OwnNote(val name: String, val summary: String = "")
/** Something the owner kept from an article, or wrote beside it. [waits] until the Mac has it. */
@Immutable @Serializable
data class Mark(val id: String, val kind: String = "keep", val text: String = "", val block: Int? = null, val at: Long = 0, val waits: Boolean = false)
@Immutable @Serializable
data class Kept(val text: String, val title: String = "", val at: Long = 0)
@Immutable @Serializable
data class Shelf(val at: Long = 0, val connected: Boolean = false, val problem: String? = null, val items: List<Saved> = emptyList(), val marks: Map<String, List<Mark>> = emptyMap(), val kept: List<Kept> = emptyList(), /** Why something is still waiting on the phone. */ val stuck: String? = null)

/** One piece of an article: h, p, q, li, code or img. */
@Immutable @Serializable
data class Piece(val k: String, val t: String = "", /** The picture's number. */ val n: Int? = null)
@Immutable @Serializable
data class Article(val id: String, val url: String = "", val minutes: Int = 1, val blocks: List<Piece> = emptyList()) {
    /** Words before each block, and all of them at the end. */
    @kotlinx.serialization.Transient val before: IntArray = IntArray(blocks.size + 1).also { sums -> blocks.forEachIndexed { i, b -> sums[i + 1] = sums[i] + if (b.k == "img" || b.k == "code") 0 else b.t.split(' ').size } }
}
/** Where the owner stopped: a block, how far into it, and how much of the words that is. */
@Immutable @Serializable
data class Stop(val block: Int = 0, val part: Float = 0f, val share: Float = 0f, val at: Long = 0)

/** Something for the vault that the Mac doesn't have yet. */
@Serializable
private data class Errand(val item: String, val read: Boolean? = null, val mark: Mark? = null, val drop: String? = null)

/** What became of opening an article. */
sealed interface Opened {
    data object Coming : Opened
    data class Here(val article: Article) : Opened
    /** It isn't on the phone, and the Mac can't be reached. */
    data object Away : Opened
    data class None(val why: String) : Opened
}

/**
 * The reading list and its articles, kept on the phone so they open anywhere. Ticks and marks are
 * saved here first and carried to the Mac when it can be reached, each under its own name, so
 * nothing is written twice.
 */
class Reading(
    private val scope: CoroutineScope, private val store: Store, private val mac: Mac, private val folder: File, private val io: CoroutineDispatcher = Dispatchers.IO,
    private val time: () -> Long = System::currentTimeMillis, /** False while data costs money: then pictures wait until an article is opened. */ private val free: () -> Boolean = { true },
) {
    private var known: Shelf? = store[LIST]?.let { runCatching { wire.decodeFromString<Shelf>(it) }.getOrNull() }
    private var errands: List<Errand> = store[OUT]?.let { runCatching { wire.decodeFromString<List<Errand>>(it) }.getOrNull() }.orEmpty()
    private var stuck: String? = null
    private val shown = MutableStateFlow(shelf())
    /** The list with everything the owner just did in it. Null until the Mac first answered. */
    val shelf: StateFlow<Shelf?> = shown
    private val stops = MutableStateFlow(store[STOPS]?.let { runCatching { wire.decodeFromString<Map<String, Stop>>(it) }.getOrNull() }.orEmpty())
    val places: StateFlow<Map<String, Stop>> = stops
    private val drawn = MutableStateFlow(0)
    /** Goes up when a picture has arrived. */
    val pictures: StateFlow<Int> = drawn

    private fun shelf(): Shelf? {
        val list = known ?: return null
        var items = list.items
        val marks = HashMap(list.marks)
        for (e in errands) when {
            e.read != null -> items = items.map { if (it.id == e.item) it.copy(done = e.read) else it }
            e.mark != null -> marks[e.item] = marks[e.item].orEmpty().filter { it.id != e.mark.id } + e.mark.copy(waits = true)
            e.drop != null -> marks[e.item] = marks[e.item].orEmpty().filter { it.id != e.drop }
        }
        return list.copy(items = items, marks = marks, stuck = stuck)
    }
    private fun show() { shown.value = shelf() }

    // ---- From the Mac ----

    private var looked = 0L
    private var changes = 0
    /** Asks for the list and brings what is unread onto the phone. Not more often than [every]. */
    suspend fun look(every: Long = 0) {
        if (time() - looked < every) return
        send()
        val (age, changed) = store.age to changes
        val answer = mac.reach("GET", "/v1/reading") as? Answer.Ok ?: return
        val list = withContext(io) { runCatching { answer.read<Shelf>() }.getOrNull() } ?: return
        if (age != store.age) return
        // Something reached the Mac while it was answering: this answer may not have it yet.
        if (changed != changes) return look()
        looked = time()
        // A vault that is away for a moment doesn't empty the list.
        known = if (!list.connected && known?.items?.isNotEmpty() == true) known!!.copy(problem = list.problem) else list
        withContext(io) { store[LIST] = wire.encodeToString(known!!) }
        show()
        bring()
    }

    private var bringing: Job? = null
    private fun bring() {
        if (bringing?.isActive == true) return
        bringing = scope.launch {
            val list = known ?: return@launch
            val wanted = shelf()!!.items.filter { !it.done }.map { it.id }.toSet()
            withContext(io) { folder.listFiles()?.filter { it.name.substringBefore('-').substringBefore('.') !in wanted }?.forEach { it.delete() } }
            for (item in list.items) if (item.id in wanted && item.state == "ready") {
                val here = saved(item.id) ?: fetch(item.id) ?: if (mac.now.value.contact == Contact.Good) continue else return@launch
                if (free()) draw(here)
            }
        }
    }
    private fun file(id: String) = File(folder, "$id.json")
    private suspend fun saved(id: String): Article? = withContext(io) { runCatching { wire.decodeFromString<Article>(file(id).readText()) }.getOrNull() }
    private suspend fun fetch(id: String): Article? {
        val age = store.age
        val answer = mac.reach("GET", "/v1/reading/$id") as? Answer.Ok ?: return null
        return withContext(io) {
            runCatching { answer.read<Article>() }.getOrNull()?.also {
                if (age != store.age) return@withContext null
                folder.mkdirs()
                val part = File(folder, "$id.part").apply { writeText(answer.text) }
                part.renameTo(file(id))
            }
        }
    }
    private suspend fun draw(article: Article) {
        val age = store.age
        for (n in article.blocks.mapNotNull { it.n }) {
            val to = picture(article.id, n)
            if (withContext(io) { to.exists() }) continue
            if (!mac.fetch("/v1/reading/${article.id}/pictures/$n", to)) { if (mac.now.value.contact != Contact.Good) return else continue }
            if (age != store.age) { to.delete(); return }
            drawn.update { it + 1 }
        }
    }
    fun picture(id: String, n: Int) = File(folder, "$id-$n")

    /** Opens an article from the phone, or from the Mac when it isn't here yet. */
    suspend fun open(id: String): Opened {
        saved(id)?.let { here -> scope.launch { draw(here) }; return Opened.Here(here) }
        val item = shelf()?.items?.firstOrNull { it.id == id }
        if (item?.state == "none") return Opened.None(item.why ?: "This page has no text that can be shown here.")
        val article = fetch(id)
        if (article != null) { scope.launch { draw(article) }; return Opened.Here(article) }
        return if (mac.now.value.contact == Contact.Good) Opened.None("Your Mac is still fetching this one. Try again in a minute, or read the page itself.") else Opened.Away
    }

    // ---- From the owner ----

    fun setRead(item: Saved, read: Boolean) {
        put(errands.filterNot { it.item == item.id && it.read != null } + Errand(item.id, read = read))
        mac.notice(if (read) Notice("Read: ${item.title}", "Undo") { setRead(item, false) } else Notice("Back on your list"))
    }
    /** Keeps a passage, or a note when there is no block. */
    fun keep(item: String, text: String, block: Int? = null, note: Boolean = false): Mark {
        val mark = Mark(UUID.randomUUID().toString().replace("-", "").take(16), if (note) "note" else "keep", text.trim(), block, time())
        put(errands + Errand(item, mark = mark))
        return mark
    }
    fun drop(item: String, mark: String) = put(errands.filterNot { it.mark?.id == mark } + Errand(item, drop = mark))
    fun stopAt(id: String, stop: Stop) {
        if (stops.value[id]?.let { it.block == stop.block && it.part == stop.part } == true) return
        stops.update { it + (id to stop.copy(at = time())) }
        scope.launch(io) { store[STOPS] = wire.encodeToString(stops.value.entries.sortedByDescending { it.value.at }.take(200).associate { it.key to it.value }) }
    }

    private fun put(next: List<Errand>) {
        errands = next
        store[OUT] = wire.encodeToString(next)
        show()
        send()
    }
    private var sending: Job? = null
    private fun send() {
        if (sending?.isActive == true || errands.isEmpty()) return
        sending = scope.launch {
            var tries = 0
            while (true) {
                val e = errands.firstOrNull() ?: break
                val at = "/v1/reading/${e.item}"
                val answer = when {
                    e.read != null -> mac.reach("PUT", "$at/read", buildJsonObject { put("read", e.read) })
                    e.mark != null -> mac.reach("PUT", "$at/marks/${e.mark.id}", buildJsonObject { put("kind", e.mark.kind); put("text", e.mark.text); put("block", JsonPrimitive(e.mark.block)) })
                    else -> mac.reach("DELETE", "$at/marks/${e.drop}")
                }
                when {
                    answer is Answer.Ok -> { tries = 0; stuck = null; settled(e) }
                    // The note can't be written just now. It stays here and goes later.
                    answer is Answer.Refused && answer.why.code in LATER -> {
                        stuck = answer.why.message
                        show()
                        if (answer.why.code == "hands_off" || ++tries > 4) return@launch
                        delay(2_000L * tries)
                    }
                    answer is Answer.Refused && answer.status != 401 -> { leave(e); mac.notice(Notice(answer.why.message)); launch { look() } }
                    // Not reachable, or no longer connected. It goes when the Mac is back.
                    else -> return@launch
                }
            }
        }
    }
    private fun leave(e: Errand) {
        errands = errands.filterNot { it === e }
        store[OUT] = wire.encodeToString(errands)
        show()
    }
    /** The Mac has it, so it is part of the list from now on. */
    private suspend fun settled(e: Errand) {
        changes++
        known = known?.let { list ->
            when {
                e.read != null -> list.copy(items = list.items.map { if (it.id == e.item) it.copy(done = e.read) else it })
                e.mark != null -> list.copy(marks = list.marks + (e.item to list.marks[e.item].orEmpty().filter { it.id != e.mark.id } + e.mark))
                else -> list.copy(marks = list.marks + (e.item to list.marks[e.item].orEmpty().filter { it.id != e.drop }))
            }
        }
        leave(e)
        withContext(io) { known?.let { store[LIST] = wire.encodeToString(it) } }
    }

    private fun forget() {
        sending?.cancel(); bringing?.cancel()
        known = null; errands = emptyList(); stuck = null; looked = 0; stops.value = emptyMap()
        show()
        scope.launch(io) { folder.deleteRecursively() }
    }

    init {
        mac.onForget(::forget)
        scope.launch { mac.now.map { it.contact }.distinctUntilChanged().collect { if (it == Contact.Good) send() } }
    }

    private companion object {
        const val LIST = "reading"
        const val OUT = "reading-out"
        const val STOPS = "reading-stops"
        val LATER = setOf("hands_off", "vault_busy", "vault_away")
    }
}
