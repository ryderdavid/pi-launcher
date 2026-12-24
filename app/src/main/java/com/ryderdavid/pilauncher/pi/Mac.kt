package com.ryderdavid.pilauncher.pi

import android.net.Uri
import androidx.compose.runtime.Immutable
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.put

enum class Contact { NotPaired, Good, /** Can't be reached now. */ Away, /** The Mac no longer accepts this phone. */ Revoked }

/** One line at the bottom of Now after something was done, with a way back when there is one. */
@Immutable
data class Notice(val text: String, val action: String? = null, val at: Long = 0, val lasts: Long = 8_000, val run: (() -> Unit)? = null)

@Immutable
data class Now(
    val contact: Contact = Contact.NotPaired, val seen: Long? = null, val entries: Map<String, Entry> = emptyMap(), val replies: Map<String, Reply> = emptyMap(),
    /** What the owner should know about a card, such as why it came back. */
    val hints: Map<String, String> = emptyMap(), val notice: Notice? = null,
    /** What the owner had written on a card when the answer didn't hold. */
    val kept: Map<String, Draft> = emptyMap(),
) {
    /** A card leaves this list the moment it is answered, and comes back only if the answer didn't hold. */
    val needs: List<Entry> get() = entries.values.filter { it.section == "needs" && (replies[it.subject]?.late ?: true) }.sortedBy { it.at }
    val underway: List<Entry> get() = entries.values.filter { it.section == "underway" || (it.section == "needs" && replies[it.subject].let { r -> r != null && !r.late && r.approve.isNotEmpty() }) }.sortedByDescending { it.at }
    val done: List<Entry> get() = entries.values.filter { it.section == "done" }.sortedByDescending { it.at }
}

sealed interface Pairing {
    data object Done : Pairing
    data class Failed(val why: String) : Pairing
}

/** What the owner chose on a card. */
data class Choice(val approve: List<String>, val note: String? = null, val always: List<String> = emptyList(), val edits: Map<String, Map<String, String>> = emptyMap())

/**
 * The Mac at the other end: what it last said, and the owner's answers on their way to it.
 * Everything shown comes from [now], which is filled from the phone's own storage first.
 */
class Mac(
    private val scope: CoroutineScope, private val store: Store, private val links: Links, private val client: Client, private val fingerprint: Fingerprint,
    private val phoneName: String, private val io: CoroutineDispatcher = Dispatchers.IO, private val time: () -> Long = System::currentTimeMillis,
) {
    private var link: Link? = links.load().also { if (it == null) store["revoked"].let { was -> store.clear(); if (was != null) store["revoked"] = was } }
    private val state = MutableStateFlow(
        Now(if (link != null) Contact.Good else if (store["revoked"] != null) Contact.Revoked else Contact.NotPaired, store["seen"]?.toLongOrNull(), store.entries().associateBy { it.subject }, store.replies().associateBy { it.subject },
            kept = store["kept"]?.let { runCatching { wire.decodeFromString<Map<String, Draft>>(it) }.getOrNull() }.orEmpty()),
    )
    val now: StateFlow<Now> = state
    private val day = MutableStateFlow(store["brief"]?.let { runCatching { wire.decodeFromString<Brief>(it) }.getOrNull() })
    /** The brief as it last was, so it opens at once. */
    val brief: StateFlow<Brief?> = day
    private val three = MutableStateFlow(store["days"]?.let { runCatching { wire.decodeFromString<Days>(it) }.getOrNull() })
    /** The next days as they last were. */
    val days: StateFlow<Days?> = three
    val paired: Link? get() = link
    /** The phone's address for pushes. Sent whenever it or the pairing changes. */
    var pushAddress: String? = null
        set(value) { field = value; if (value != null) scope.launch { sendPushAddress() } }
    /** Told after every change, so notifications can follow. */
    var onChange: (Now) -> Unit = {}
    /** Told when there is a draft of a tile to try. */
    var onDraft: () -> Unit = {}
    private val forgetting = mutableListOf<() -> Unit>()
    /** Told when everything the Mac said has to go. */
    fun onForget(then: () -> Unit) { forgetting += then }

    private fun forgotten() { day.value = null; three.value = null; forgetting.forEach { it() } }

    private fun change(how: (Now) -> Now) { state.update(how); onChange(state.value) }

    // ---- Connecting ----

    /** [text] is what the code on the Mac says: pilauncher://pair?u=…&c=… */
    suspend fun pair(text: String): Pairing {
        val scanned = runCatching { Uri.parse(text) }.getOrNull()?.takeIf { it.isHierarchical && it.scheme == "pilauncher" && it.host == "pair" }
        val url = scanned?.getQueryParameter("u")
        val code = scanned?.getQueryParameter("c")
        if (url == null || code == null) return Pairing.Failed("That isn't a code from your Mac. Run \"pi-launcher pair\" there and scan what it shows.")
        if (!url.startsWith("https://") && !Regex("http://(127\\.0\\.0\\.1|localhost)(:\\d+)?/?").matches(url)) return Pairing.Failed("That address isn't safe to connect to.")
        val key = withContext(io) { fingerprint.newKey() }
        val body = buildJsonObject { put("code", code); put("name", phoneName); put("install", links.install); if (key != null) put("proofKey", key.public) }
        return when (val answer = client.call(Link(url, "", ""), "POST", "/pair", body).fits<Paired>()) {
            is Answer.Ok -> {
                val got = answer.read<Paired>()
                val next = Link(url, got.token, got.phone, key?.name)
                withContext(io) { links.save(next); fingerprint.forgetAllBut(key?.name); if (store["feed"] != got.feed) { store.clear(); true } else false }.let { if (it) forgotten() }
                link = next
                change { Now(Contact.Good, time(), store.entries().associateBy { it.subject }) }
                look()
                // The line that is open still leads to the Mac before this one.
                hurry()
                scope.launch { sendPushAddress() }
                Pairing.Done
            }
            is Answer.Refused -> Pairing.Failed(answer.why.message.ifEmpty { "Your Mac didn't accept the code. Make a new one and scan it." })
            Answer.Unreachable -> Pairing.Failed("Your Mac can't be reached at ${Uri.parse(url).host}. Check that Tailscale is on, then scan again.")
        }
    }

    /** Leaves the Mac. What was on Now goes with it. */
    fun disconnect() {
        val old = link
        link = null
        sending.values.forEach { it.cancel() }; sending.clear()
        links.forget(); store.clear(); forgotten()
        change { Now() }
        if (old != null) scope.launch { client.call(old, "DELETE", "/v1/phones/${old.phone}") }
    }

    private suspend fun sendPushAddress() {
        val to = link ?: return
        pushAddress?.let { client.call(to, "PUT", "/v1/me/push", buildJsonObject { put("token", it) }) }
    }

    // ---- Following ----

    private var following: Job? = null
    private var wanted = false
    private val applying = Mutex()

    /** While Now is on screen: holds a line open and applies each change as it comes. */
    fun follow() {
        wanted = true
        if (following?.isActive == true) return
        following = scope.launch {
            var failed = 0
            while (true) {
                if (look(if (failed == 0 && state.value.contact == Contact.Good) HOLD else 0)) failed = 0
                else {
                    if (link == null) return@launch
                    delay(PAUSES[minOf(failed++, PAUSES.lastIndex)])
                }
            }
        }
    }
    fun rest() { wanted = false; following?.cancel(); following = null }
    /** The network changed: don't wait for the next try. */
    fun hurry() { if (wanted) { rest(); follow() } }

    /** Asks for what is new, holding the line for up to [hold] seconds. False when the Mac couldn't be asked. */
    suspend fun look(hold: Int = 0): Boolean {
        val to = link ?: return false
        val age = store.age
        val since = store["version"]?.toLongOrNull() ?: 0
        val path = "/v1/feed?since=$since&feed=${Uri.encode(store["feed"] ?: "")}&wait=$hold"
        when (val answer = client.call(to, "GET", path).let { withContext(io) { it.fits<FeedPage>() } }) {
            is Answer.Ok -> {
                if (to !== link) return false
                applying.withLock {
                    val page = withContext(io) { answer.read<FeedPage>() }
                    if (page.draft) onDraft()
                    // Two requests can cross. A page that ends before what is already here holds nothing new.
                    if (!page.reset && page.version < (store["version"]?.toLongOrNull() ?: 0)) return true
                    withContext(io) { store.apply(page, time(), age) }
                    if (to !== link) return false
                    change { was ->
                        val entries = if (page.reset) LinkedHashMap() else LinkedHashMap(was.entries)
                        for (entry in page.entries) if (entry.gone) entries.remove(entry.subject) else entries[entry.subject] = entry
                        was.copy(contact = Contact.Good, seen = time(), entries = entries, hints = was.hints.filterKeys { it in entries }, kept = was.kept.filterKeys { it in entries })
                    }
                    saveKept()
                }
                state.value.replies.values.filter { it.late }.forEach { send(it) }
                return true
            }
            is Answer.Refused -> { if (answer.status == 401) revoked(to) else away(); return false }
            Answer.Unreachable -> { away(); return false }
        }
    }
    private fun away() = change { if (it.contact == Contact.Good) it.copy(contact = Contact.Away) else it }
    private fun revoked(old: Link) {
        if (link !== old) return
        link = null
        links.forget()
        // A phone the Mac no longer trusts keeps nothing it was told.
        sending.values.forEach { it.cancel() }; sending.clear()
        store.clear(); forgotten()
        store["revoked"] = "yes"
        change { Now(Contact.Revoked) }
    }

    // ---- Answering ----

    /** The card reacts at once, or after a fingerprint when one is needed. False when it was not approved after all. */
    suspend fun approve(entry: Entry, choice: Choice): Boolean {
        var card = entry.card ?: return false
        var edits = choice.edits
        var proof: Proof? = null
        if (card.items.any { it.id in choice.approve && it.level == "fingerprint" }) {
            // The signature covers the final text, so corrections go first.
            if (edits.isNotEmpty()) {
                card = correct(entry.subject, card, edits, card.items) ?: return false.also { keep(entry.subject, choice.note, edits) }
                edits = emptyMap()
            }
            val title = card.items.filter { it.id in choice.approve }.let { if (it.size == 1) it[0].title else "Approve ${it.size} things" }
            val signed = try { fingerprint.sign(link?.proof, proofText(card.digest, choice.approve), title) } catch (_: NoFingerprint) {
                hint(entry.subject, "This needs a fingerprint this phone set up while connecting. Add your fingerprint in Android's settings, then connect to your Mac again.")
                return false
            } ?: return false
            proof = Proof(link?.phone ?: return false, signed)
        }
        put(Reply(entry.subject, card.id, card.digest, choice.approve, choice.note?.ifBlank { null }, choice.always, edits, if (edits.isEmpty()) emptyList() else card.items, proof))
        return true
    }

    /** Waits a few seconds before telling the Mac, so a slip can be taken back. */
    fun decline(entry: Entry, note: String? = null) {
        val card = entry.card ?: return
        put(Reply(entry.subject, card.id, card.digest, emptyList(), note?.ifBlank { null }, from = time() + SECOND_THOUGHTS))
        notice(Notice("Left undone", "Undo", lasts = SECOND_THOUGHTS) { takeBack(entry.subject) })
    }

    /** Only before it was sent. */
    fun takeBack(subject: String) {
        val reply = state.value.replies[subject]
        if (reply == null || (!reply.late && time() >= reply.from)) return notice(Notice("It was already sent"))
        sending.remove(subject)?.cancel()
        store.drop(subject)
        keep(subject, reply.note, reply.edits)
        change { it.copy(replies = it.replies - subject, notice = null) }
    }

    private val sending = HashMap<String, Job>()

    private fun put(reply: Reply) {
        store.save(reply)
        change { it.copy(replies = it.replies + (reply.subject to reply), hints = it.hints - reply.subject, kept = it.kept - reply.subject, notice = null) }
        saveKept()
        send(reply)
    }

    private fun send(reply: Reply) {
        if (sending[reply.subject]?.isActive == true) return
        sending[reply.subject] = scope.launch {
            delay(reply.from - time())
            deliver(reply)
        }
    }

    private suspend fun deliver(reply: Reply) {
        val to = link ?: return
        val seen = state.value.entries[reply.subject]?.version
        var digest = reply.digest
        if (reply.edits.isNotEmpty()) {
            val card = state.value.entries[reply.subject]?.card ?: return finish(reply)
            // While the answer waited, the card may have become another one. The owner agreed to what they saw.
            if (card.digest != reply.digest && !reply.fits(card)) return finish(reply, hint = changed(reply.saw, card))
            digest = (correct(reply.subject, card, reply.edits, reply.saw) ?: return if (state.value.contact == Contact.Away) later(reply) else finish(reply, hint = state.value.hints[reply.subject])).digest
        }
        val body = buildJsonObject {
            put("digest", digest)
            put("approve", JsonArray(reply.approve.map(::JsonPrimitive)))
            reply.note?.let { put("note", it) }
            if (reply.always.isNotEmpty()) put("always", JsonArray(reply.always.map(::JsonPrimitive)))
            reply.proof?.let { put("proof", wire.encodeToJsonElement(it)) }
        }
        when (val answer = client.call(to, "POST", "/v1/approvals/${reply.card}/decide", body)) {
            is Answer.Ok -> {
                val card = answer.readOrNull<Card>()
                finish(reply, card, seen = seen, held = true)
                if (card != null) outcome(card, reply)
            }
            is Answer.Refused -> refused(to, reply, answer)
            Answer.Unreachable -> { away(); later(reply) }
        }
    }
    private fun later(reply: Reply) {
        val kept = reply.copy(late = true, from = 0)
        store.save(kept)
        sending.remove(reply.subject)
        change { it.copy(replies = it.replies + (reply.subject to kept)) }
    }
    /**
     * The answer is settled, one way or the other. A [card] shows where things stand until the feed
     * says more, unless the feed already has: then [seen] is no longer the entry's version.
     */
    private fun finish(reply: Reply, card: Card? = null, hint: String? = null, seen: Long? = null, held: Boolean = false) {
        store.drop(reply.subject)
        if (!held) keep(reply.subject, reply.note, reply.edits)
        sending.remove(reply.subject)
        change { was ->
            val entry = was.entries[reply.subject]
            val entries = if (card == null || entry == null || (seen != null && seen != entry.version)) was.entries
                else was.entries + (reply.subject to entry.copy(card = card, section = sectionOf(card)).also(store::save))
            was.copy(entries = entries, replies = was.replies - reply.subject, hints = if (hint == null) was.hints else was.hints + (reply.subject to hint))
        }
    }
    /** The owner's own words are never lost because the Mac said no. */
    private fun keep(subject: String, note: String?, edits: Map<String, Map<String, String>>) {
        if (note.isNullOrBlank() && edits.isEmpty()) return
        change { it.copy(kept = it.kept + (subject to Draft(note, edits))) }
        saveKept()
    }
    private fun saveKept() { val now = state.value.kept; if (now.isNotEmpty() || store["kept"] != null) store["kept"] = wire.encodeToString(now) }

    private fun sectionOf(card: Card) = when {
        card.status == "pending" || card.items.any { it.status == "unknown" } -> "needs"
        card.items.any { it.status in setOf("approved", "executing", "undoing") } -> "underway"
        else -> "done"
    }

    private fun refused(to: Link, reply: Reply, answer: Answer.Refused) {
        if (answer.status == 401) return revoked(to)
        val before = state.value.entries[reply.subject]?.card
        val card = answer.why.card
        finish(reply, card, if (answer.why.code == "card_changed" && card != null) changed(before?.items.orEmpty(), card) else answer.why.message.ifEmpty { "Your Mac didn't accept that. Nothing was done." })
    }
    /** Says what is different, so the owner doesn't have to look for it. */
    private fun changed(before: List<Item>, after: Card): String {
        val was = before.associateBy { it.id }
        val old = after.items.firstNotNullOfOrNull { item -> was[item.id]?.takeIf { it.lines != item.lines || it.title != item.title }?.let { (it.lines - item.lines.toSet()).firstOrNull() ?: it.title } }
        return if (old != null) "This changed after you saw it. Before, it said: \"$old\"" else "This changed after you saw it. Please look again."
    }

    /** Sends corrected text. Returns the card with its new digest, or null after saying why not. */
    private suspend fun correct(subject: String, card: Card, edits: Map<String, Map<String, String>>, saw: List<Item>): Card? {
        val to = link ?: return null
        var current = card
        for ((id, fields) in edits) {
            val item = current.items.firstOrNull { it.id == id } ?: continue
            val args = JsonObject(item.args + fields.mapValues { JsonPrimitive(it.value) })
            if (args == item.args) continue
            when (val answer = client.call(to, "POST", "/v1/approvals/${card.id}/edit", buildJsonObject { put("digest", current.digest); put("item", id); put("args", args) }).fits<Card>()) {
                is Answer.Ok -> current = answer.read()
                is Answer.Refused -> {
                    if (answer.status == 401) { revoked(to); return null }
                    val latest = answer.why.card
                    // The correction had already arrived, and only its answer was lost.
                    if (latest != null && latest.status == "pending" && latest.items.firstOrNull { it.id == id }?.args == args && fits(saw, edits, latest)) current = latest
                    else {
                        change { was -> was.copy(entries = was.entries[subject]?.let { e -> if (latest == null) null else was.entries + (subject to e.copy(card = latest, section = sectionOf(latest))) } ?: was.entries) }
                        hint(subject, if (latest != null && answer.why.code == "card_changed") changed(card.items, latest) else answer.why.message)
                        return null
                    }
                }
                Answer.Unreachable -> { away(); return null }
            }
            change { was -> was.entries[subject]?.let { was.copy(entries = was.entries + (subject to it.copy(card = current))) } ?: was }
        }
        return current
    }

    private fun outcome(card: Card, reply: Reply) {
        if (reply.always.isNotEmpty()) return notice(Notice("Pi will do this without asking from now on", "Undo") { reply.always.forEach { setLevel(it, "ask") } })
        val undoable = card.items.filter { it.canUndo }
        val stoppable = card.items.firstOrNull { it.canStopUntil != null }
        when {
            stoppable != null -> notice(Notice("${stoppable.title}: on its way", "Stop") { stop(stoppable.id) })
            undoable.isNotEmpty() -> notice(Notice(if (undoable.size == 1) "Done: ${undoable[0].title}" else "${undoable.size} things done", "Undo") { undoable.forEach { undo(it.id) } })
        }
    }

    // ---- The rest of what can be tapped ----

    fun undo(item: String) = act("POST", "/v1/items/$item/undo", "Undone")
    fun stop(item: String) = act("POST", "/v1/items/$item/stop", "Stopped")
    fun carryOn(run: String) = act("POST", "/v1/runs/$run/continue")
    fun stopRun(run: String) = act("POST", "/v1/runs/$run/stop", "Stopped")
    fun setLevel(action: String, level: String) = act("PUT", "/v1/levels/${Uri.encode(action)}", if (level == "ask") "Pi will ask again" else null, buildJsonObject { put("level", level) })

    /** The owner looked and knows what became of it. */
    suspend fun settle(item: Item, answer: String) {
        val proof = if (answer == "again" && item.againDigest != null) {
            val signed = try { fingerprint.sign(link?.proof, proofText(item.againDigest, listOf(item.id)), item.title) } catch (_: NoFingerprint) { null } ?: return
            Proof(link?.phone ?: return, signed)
        } else null
        act("POST", "/v1/items/${item.id}/settle", null, buildJsonObject { put("answer", answer); if (proof != null) put("proof", wire.encodeToJsonElement(proof)) })
    }

    private fun act(method: String, path: String, said: String? = null, body: JsonObject? = null): Job = scope.launch {
        val to = link ?: return@launch
        when (val answer = client.call(to, method, path, body, java.util.UUID.randomUUID().toString())) {
            is Answer.Ok -> { if (said != null) notice(Notice(said)); look() }
            is Answer.Refused -> if (answer.status == 401) revoked(to) else notice(Notice(answer.why.message))
            Answer.Unreachable -> { away(); notice(Notice("Your Mac can't be reached, so nothing changed. Try again in a moment.")) }
        }
    }

    /** One request for the rest of the app. Null when no Mac is connected. */
    suspend fun reach(method: String, path: String, body: JsonObject? = null, key: String? = null): Answer? {
        val to = link ?: return null
        val answer = client.call(to, method, path, body, key)
        if (answer is Answer.Refused && answer.status == 401) revoked(to) else if (answer is Answer.Unreachable) away()
        return answer
    }
    /** A file from the Mac, written to [to]. False when it didn't come. */
    suspend fun fetch(path: String, to: java.io.File): Boolean = link?.let { client.fetch(it, path, to) } ?: false
    /** A line that stays open. */
    fun line(path: String): Flow<Line>? = link?.let { to -> client.events(to, path).onEach { if (it is Line.Ended && it.status == 401) revoked(to) } }

    suspend fun lookAtDay() {
        val to = link ?: return
        val answer = client.call(to, "GET", "/v1/brief").fits<Brief>()
        if (to !== link) return
        when (answer) {
            is Answer.Ok -> { day.value = answer.read<Brief>(); withContext(io) { store["brief"] = answer.text } }
            is Answer.Refused -> if (answer.status == 401) revoked(to)
            Answer.Unreachable -> away()
        }
    }
    suspend fun lookAtDays() {
        val to = link ?: return
        val answer = client.call(to, "GET", "/v1/days").fits<Days>()
        if (to !== link) return
        when (answer) {
            is Answer.Ok -> {
                val new = answer.read<Days>()
                // When the calendar can't be read, what was known before says more than nothing.
                three.update { if (new.problem != null && it != null) it.copy(problem = new.problem) else new }
                withContext(io) { three.value?.let { store["days"] = wire.encodeToString(it) } }
            }
            is Answer.Refused -> if (answer.status == 401) revoked(to)
            Answer.Unreachable -> away()
        }
    }
    /** Has Desk look through the mail now. */
    fun lookThroughMail() { act("POST", "/v1/brief/look").invokeOnCompletion { scope.launch { lookAtDay() } } }

    suspend fun settings(): Settings? = ask("GET", "/v1/settings")
    suspend fun change(settings: Settings): Settings? = ask("PATCH", "/v1/settings", wire.encodeToJsonElement(settings) as JsonObject)
    suspend fun levels(): List<Level>? = ask("GET", "/v1/levels")
    private suspend inline fun <reified T> ask(method: String, path: String, body: JsonObject? = null): T? {
        val to = link ?: return null
        return when (val answer = client.call(to, method, path, body).fits<T>()) {
            is Answer.Ok -> answer.read<T>()
            is Answer.Refused -> { if (answer.status == 401) revoked(to) else notice(Notice(answer.why.message)); null }
            Answer.Unreachable -> { away(); null }
        }
    }

    fun notice(notice: Notice?) = change { it.copy(notice = notice?.copy(at = time())) }
    private fun hint(subject: String, text: String) = change { it.copy(hints = it.hints + (subject to text)) }

    // Last, once everything above exists: answers from before a restart are still on their way.
    init { state.value.replies.values.forEach { send(it) } }

    companion object {
        /** Whether [card] is what the owner saw, apart from their own corrections, of which some may have arrived already. */
        private fun fits(saw: List<Item>, edits: Map<String, Map<String, String>>, card: Card) = saw.size == card.items.size && card.items.all { item ->
            val was = saw.firstOrNull { it.id == item.id }
            was != null && was.action == item.action && (item.args == was.args && item.title == was.title && item.lines == was.lines && item.warn == was.warn || edits[item.id]?.let { mine -> item.args == JsonObject(was.args + mine.mapValues { JsonPrimitive(it.value) }) } == true)
        }
        private fun Reply.fits(card: Card) = fits(saw, edits, card)
        const val SECOND_THOUGHTS = 5_000L
        private const val HOLD = 50
        private val PAUSES = longArrayOf(1_000, 2_000, 5_000, 10_000, 30_000)
    }
}
