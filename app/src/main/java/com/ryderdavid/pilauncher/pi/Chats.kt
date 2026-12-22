package com.ryderdavid.pilauncher.pi

import com.agui.core.types.AgUiJson
import com.agui.core.types.Context
import com.agui.core.types.RunAgentInput
import com.agui.core.types.UserMessage
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.produceIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.put
import java.util.UUID

/** What the owner set in a block. [words] is what Pi is told about it, and [sent] is true once its button was tapped. */
@Serializable
data class BlockState(val values: JsonObject = JsonObject(emptyMap()), val words: String? = null, val sent: Boolean = false)

/**
 * The conversations with Pi. The open one is followed live and rejoined by number, so a lost line
 * loses nothing. What the owner says is saved before it is sent, and only leaves once the Mac has it.
 */
class Chats(private val scope: CoroutineScope, private val store: Store, private val mac: Mac, private val io: CoroutineDispatcher = Dispatchers.IO, private val time: () -> Long = System::currentTimeMillis) {
    private val shown = MutableStateFlow<Talk?>(null)
    /** The open conversation, with what is still on its way at the end. */
    val open: StateFlow<Talk?> = shown
    private var talk: Talk? = null
        set(value) { field = value; shown.value = value?.let { merged(it, outgoing) } }
    private var outgoing: List<Outgoing> = store.outgoing()
        set(value) { field = value; shown.value = talk?.let { merged(it, value) } }
    /** The Mac has these. They stay in [outgoing] until they show up in the conversation. */
    private val delivered = HashSet<String>()
    private val lines = MutableStateFlow(store["chats"]?.let { runCatching { wire.decodeFromString<List<ChatLine>>(it) }.getOrNull() }.orEmpty())
    val earlier: StateFlow<List<ChatLine>> = lines
    private val set = MutableStateFlow<Map<String, BlockState>>(emptyMap())
    val blocks: StateFlow<Map<String, BlockState>> = set
    /** Blocks that changed since the owner last spoke, with the name Pi knows them by. */
    private val changed = LinkedHashMap<String, String>()

    private fun merged(talk: Talk, out: List<Outgoing>): Talk {
        val mine = out.filter { it.chat == talk.id && talk.parts.none { p -> p.key == it.run } }
        if (mine.isEmpty()) return talk
        // Words on their way count as running, so the screen shows life at once.
        return talk.copy(role = mine.last().role ?: talk.role, parts = talk.parts + mine.map { Part.Mine(it.run, it.text, it.problem) }, running = talk.running + mine.filter { it.problem == null }.map { it.run })
    }

    // ---- Following ----

    private var following: Job? = null
    private var loading: Job? = null
    private var visible = false

    /** Opens a conversation with what the phone already has, and follows it from there. Null closes it. */
    fun show(chat: String?) {
        if (talk?.id == chat) return
        following?.cancel(); following = null; loading?.cancel()
        changed.clear()
        talk = chat?.let { Talk(it, lines.value.firstOrNull { l -> l.id == chat }?.role ?: "desk") }
        if (chat == null) return
        loading = scope.launch {
            val saved = withContext(io) { store.events(chat).fold(talk ?: Talk(chat)) { t, e -> t.with(e.seq, readEvent(e.body)) } }
            val states = withContext(io) { saved.parts.filterIsInstance<Part.Blocks>().flatMap { p -> p.blocks.indices.map { "${p.key}/$it" } }.mapNotNull { key -> store["block:$key"]?.let { key to wire.decodeFromString<BlockState>(it) } } }
            if (talk?.id != chat) return@launch
            if (saved.last > talk!!.last) talk = saved
            set.update { it + states }
        }
        if (visible) follow()
    }
    fun follow() {
        visible = true
        val chat = talk?.id ?: return
        if (following?.isActive == true) return
        following = scope.launch {
            loading?.join()
            var failed = 0
            while (true) {
                // Not there yet: the owner's first words are still on their way.
                val known = talk!!.last > 0 || outgoing.none { it.chat == chat && it.run !in delivered }
                if (known && listen(chat)) failed = 0 else delay(PAUSES[minOf(failed++, PAUSES.lastIndex)])
                if (mac.paired == null) return@launch
            }
        }
    }
    fun rest() { visible = false; following?.cancel(); following = null }
    fun hurry() { if (visible) { rest(); follow() } }

    /** True when something came before the line ended. */
    private suspend fun listen(chat: String): Boolean {
        val age = store.age
        val line = mac.line("/v1/chats/$chat/events?after=${talk!!.last}") ?: return false
        val incoming = line.produceIn(scope)
        var good = false
        try {
            while (true) {
                val batch = incoming.next() ?: return good
                val events = batch.filterIsInstance<Line.Event>()
                if (Line.Open in batch) good = true
                if (events.isNotEmpty()) {
                    val start = talk?.takeIf { it.id == chat } ?: return good
                    // A number missing in between means text would be lost: ask again from the last one that is here.
                    val whole = events.dropWhile { it.seq <= start.last }.let { new -> new.takeWhileIndexed { i, e -> e.seq == start.last + 1 + i } }
                    val next = withContext(io) { store.save(chat, whole, age); whole.fold(start) { t, e -> t.with(e.seq, readEvent(e.body)) } }
                    if (talk?.id != chat) return good
                    talk = next
                    arrived(next)
                    if (whole.size < events.count { it.seq > start.last }) return true
                }
                if (batch.any { it is Line.Ended }) return good
            }
        } finally { incoming.cancel() }
    }
    /** Everything that is there already, so a long conversation is drawn once and not a hundred times. */
    private suspend fun ReceiveChannel<Line>.next(): List<Line>? {
        val first = receiveCatching().getOrNull() ?: return null
        return buildList { add(first); while (true) add(tryReceive().getOrNull() ?: break) }
    }
    private inline fun <T> List<T>.takeWhileIndexed(test: (Int, T) -> Boolean): List<T> { forEachIndexed { i, v -> if (!test(i, v)) return subList(0, i) }; return this }
    private fun arrived(talk: Talk) {
        val here = outgoing.filter { out -> talk.parts.any { it.key == out.run } }
        if (here.isEmpty()) return
        here.forEach { store.arrived(it.run) }
        outgoing = outgoing - here.toSet()
    }

    // ---- Speaking ----

    /** Says something, in the open conversation or a new one. Returns the conversation. */
    fun say(text: String, chat: String? = null, role: String? = null, keep: Boolean = false, /** The web page beside the conversation. */ page: WebPageText? = null): String {
        val said = text.trim()
        val told = if (chat != null && chat == talk?.id) changed.mapNotNull { (key, name) -> set.value[key]?.words?.let { name to it } }.takeLast(6) else emptyList()
        val out = Outgoing(newId("run"), chat ?: newId("chat"), said, role, keep, told, time(), page)
        store.save(out)
        outgoing = outgoing + out
        changed.clear()
        show(out.chat)
        deliver(out)
        return out.chat
    }
    fun again(run: String) { outgoing.firstOrNull { it.run == run }?.let { deliver(mark(it, null)) } }
    /** Takes words that never arrived back into the owner's hands. */
    fun takeBack(run: String): String? = outgoing.firstOrNull { it.run == run }?.also { store.arrived(run); outgoing = outgoing.filterNot { o -> o.run == run } }?.text

    private val sending = HashSet<String>()
    private fun deliver(out: Outgoing) {
        if (!sending.add(out.run)) return
        scope.launch {
            val input = RunAgentInput(
                threadId = out.chat, runId = out.run, messages = listOf(UserMessage(id = "said_${out.run}", content = out.text)), context = out.set.map { Context(it.first, it.second) },
                forwardedProps = buildJsonObject { out.role?.let { put("role", it) }; if (out.keep) put("keep", true); out.page?.let { put("page", wire.encodeToJsonElement(it)) } },
            )
            val answer = mac.reach("POST", "/v1/chats/run", AgUiJson.encodeToJsonElement(RunAgentInput.serializer(), input) as JsonObject)
            sending -= out.run
            when (answer) {
                is Answer.Ok -> { delivered += out.run; if (talk?.id == out.chat) hurry() }
                is Answer.Refused -> mark(out, answer.why.message.ifEmpty { "Your Mac didn't accept that." })
                Answer.Unreachable -> mark(out, "Not sent. Your Mac can't be reached.")
                null -> mark(out, "Not sent. This phone isn't connected to your Mac.")
            }
        }
    }
    private fun mark(out: Outgoing, problem: String?): Outgoing {
        val next = out.copy(problem = problem)
        // It may have arrived by another way in the meantime.
        if (outgoing.none { it.run == out.run }) return next
        store.save(next)
        outgoing = outgoing.map { if (it.run == out.run) next else it }
        return next
    }

    fun stop() { val chat = talk?.id ?: return; act("/v1/chats/$chat/stop") }
    fun giveTo(role: String) { val chat = talk?.id ?: return; act("/v1/chats/$chat/role", buildJsonObject { put("role", role) }) }
    fun carryOn(run: String) = act("/v1/runs/$run/continue")
    /** The bar opened: the Mac can get ready. Nothing depends on it. */
    fun warm() { scope.launch { mac.reach("POST", "/v1/talk/warm", JsonObject(emptyMap())) } }
    private fun act(path: String, body: JsonObject = JsonObject(emptyMap())) {
        scope.launch {
            when (val answer = mac.reach("POST", path, body, UUID.randomUUID().toString())) {
                is Answer.Refused -> mac.notice(Notice(answer.why.message))
                Answer.Unreachable -> mac.notice(Notice("Your Mac can't be reached, so nothing changed. Try again in a moment."))
                else -> Unit
            }
        }
    }

    /** Remembers what the owner set in a block. [name] is what Pi knows it by. */
    fun put(key: String, name: String, state: BlockState) {
        set.update { it + (key to state) }
        changed.remove(key); changed[key] = name
        scope.launch(io) { store["block:$key"] = wire.encodeToString(state) }
    }

    /** Asks for the list of conversations. What was there before stays until it comes. */
    fun refresh() {
        scope.launch {
            val answer = mac.reach("GET", "/v1/chats") as? Answer.Ok ?: return@launch
            val list = withContext(io) { answer.readOrNull<List<ChatLine>>() } ?: return@launch
            lines.value = list
            withContext(io) { store["chats"] = wire.encodeToString(list); store.keepOnly((list.take(KEPT).map { it.id } + listOfNotNull(talk?.id)).distinct()) }
        }
    }

    // ---- What answers rest on ----

    /** The text of a source as far as it is known: while it is fetched, once it is here, or why it can't be. */
    sealed interface Text { data object Coming : Text; data class Here(val text: String) : Text; data class Gone(val why: String) : Text; data object Away : Text }
    private val read = MutableStateFlow<Map<Pair<String, Int>, Text>>(emptyMap())
    /** What was opened, by conversation and number. */
    val texts: StateFlow<Map<Pair<String, Int>, Text>> = read
    /** Fetches a source's text, unless it is here already. */
    fun open(chat: String, n: Int) {
        val key = chat to n
        val before = read.value[key]
        if (before is Text.Here || before is Text.Gone || before == Text.Coming) return
        read.update { it + (key to Text.Coming) }
        scope.launch {
            val text = when (val answer = mac.reach("GET", "/v1/chats/$chat/sources/$n")) {
                is Answer.Ok -> Text.Here(withContext(io) { answer.readOrNull<Source>()?.text.orEmpty() })
                is Answer.Refused -> if (answer.status in setOf(404, 410)) Text.Gone(answer.why.message.ifEmpty { "This is no longer kept on your Mac, so it can't be checked." }) else Text.Away
                else -> Text.Away
            }
            // Asked for before the phone was disconnected: nothing of it stays.
            read.update { if (key in it) it + (key to text) else it }
        }
    }
    /** Has the last answer worked out again without these sources. An empty list counts them all again. */
    fun leaveOut(sources: List<Int>) { val chat = talk?.id ?: return; act("/v1/chats/$chat/without", buildJsonObject { put("sources", JsonArray(sources.sorted().map(::JsonPrimitive))) }) }

    private fun forget() { read.value = emptyMap(); following?.cancel(); following = null; talk = null; outgoing = emptyList(); delivered.clear(); lines.value = emptyList(); set.value = emptyMap(); changed.clear() }

    // Last, once everything above exists.
    init {
        mac.onForget(::forget)
        scope.launch {
            mac.now.map { it.contact }.distinctUntilChanged().collect { contact ->
                // Words from just now go out by themselves. Older ones wait for the owner, who may no longer mean them.
                if (contact == Contact.Good) outgoing.filter { it.run !in delivered }.forEach { if (time() - it.at < FRESH) deliver(mark(it, null)) else if (it.problem == null) mark(it, "Not sent.") }
            }
        }
    }

    companion object {
        private val PAUSES = longArrayOf(300, 1_000, 2_000, 5_000, 10_000)
        private const val FRESH = 30 * 60_000L
        private const val KEPT = 30
        fun newId(kind: String) = "${kind}_${UUID.randomUUID().toString().replace("-", "")}"
    }
}
