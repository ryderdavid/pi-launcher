package com.ryderdavid.pilauncher.voice

import android.os.SystemClock
import androidx.compose.runtime.Immutable
import com.ryderdavid.pilauncher.pi.Chats
import com.ryderdavid.pilauncher.pi.Choice
import com.ryderdavid.pilauncher.pi.Contact
import com.ryderdavid.pilauncher.pi.Entry
import com.ryderdavid.pilauncher.pi.Item
import com.ryderdavid.pilauncher.pi.Mac
import com.ryderdavid.pilauncher.pi.Part
import com.ryderdavid.pilauncher.pi.Talk
import com.ryderdavid.pilauncher.ui.Role
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/** What to talk about. As text, so it survives whatever Android does to the screen. */
object About {
    const val DAY = "day"
    const val NEEDS = "needs"
    fun chat(id: String) = "chat:$id"
    fun entry(subject: String) = "entry:$subject"
}

enum class Phase { Speaking, /** A question is open. */ Asking, Listening, Thinking, /** Nothing is listened to until a tap. */ Resting }
enum class Hears { Yes, /** Android doesn't allow it. */ NotAllowed, No }

@Immutable
data class TalkNow(
    val about: String, val role: Role = Role.Pi, val phase: Phase = Phase.Speaking, /** Large, and what is being said. */ val say: String = "", /** The rest of a decision, smaller. */ val detail: String? = null,
    val step: String? = null, /** A decision that can be answered now. */ val asks: Boolean = false, val finger: Boolean = false, val heard: String = "", val hears: Hears = Hears.Yes, /** Why it doesn't hear or speak. */ val trouble: String? = null,
)

/** Which small things are ticked, and which one is open. Shared with the brief's own screen, so both are always at the same place. */
interface Ticks { fun at(card: String): String?; fun on(card: String, item: String): Boolean; fun byHand(card: String, item: Item): Boolean; fun set(card: String, item: String, yes: Boolean?) }
private object NoTicks : Ticks { override fun at(card: String): String? = null; override fun on(card: String, item: String) = false; override fun byHand(card: String, item: Item) = false; override fun set(card: String, item: String, yes: Boolean?) = Unit }

/**
 * A conversation without hands. Pi speaks, listens and goes on by itself. A spoken yes counts only for something that was read out to its
 * end just before, and what needs a fingerprint still asks for the finger.
 */
class Talking(private val scope: CoroutineScope, private val mac: Mac, private val chats: Chats, private val ear: Ear, private val mouth: Mouth, private val allowed: () -> Boolean) {
    private val state = MutableStateFlow<TalkNow?>(null)
    val now: StateFlow<TalkNow?> = state
    private val loud = MutableStateFlow(0f)
    /** How loud the owner is, from 0 to 1. */
    val level: StateFlow<Float> = loud
    private val talk = MutableStateFlow<String?>(null)
    /** The conversation this belongs to, once there is one. */
    val chat: StateFlow<String?> = talk
    private var job: Job? = null
    private var ticks: Ticks = NoTicks

    // ---- What reaches it ----

    private sealed interface In {
        data class Voice(val text: String, /** Pi was still sounding. */ val over: Boolean = false) : In
        data object Yes : In; data object No : In; data object Again : In; data object Wake : In
        /** Something was heard, but it isn't whole yet. */ data object Sound : In
        /** The conversation moved on. */ data object News : In
    }
    private var inbox = Channel<In>(Channel.UNLIMITED)
    /** Whole sentences nobody has looked at yet. Pi doesn't start to talk over them. */
    private var unheard = 0
    private fun put(what: In) { if (what is In.Voice) unheard++; inbox.trySend(what) }
    private suspend fun take(): In = inbox.receive().also { if (it is In.Voice) unheard-- }
    /** What was said or tapped before a question was read is no answer to it. */
    private fun forgetInputs() { while (inbox.tryReceive().isSuccess) Unit; unheard = 0 }
    private var asksSince = 0L
    // A second tap that was meant for the last question must not answer this one.
    fun yes() { if (SystemClock.uptimeMillis() - asksSince < SETTLE) return; put(In.Yes); mouth.hush() }
    fun no() { if (SystemClock.uptimeMillis() - asksSince < SETTLE) return; put(In.No); mouth.hush() }
    fun again() { put(In.Again); mouth.hush() }
    /** The one tap that makes it listen: over what Pi says, or after a rest. */
    fun wake() { put(In.Wake); mouth.hush() }
    /** The owner allowed the microphone, or didn't. */
    fun heardFrom() { state.update { it?.copy(hears = if (allowed()) Hears.Yes else Hears.NotAllowed) }; if (allowed()) wake() }

    // ---- From start to end ----

    fun start(about: String, ticks: Ticks = NoTicks) {
        end()
        this.ticks = ticks
        inbox = Channel(Channel.UNLIMITED); unheard = 0; mixed = false; begun = false; listening = false; paused = false
        talk.value = about.takeIf { it.startsWith("chat:") }?.removePrefix("chat:")
        state.value = TalkNow(about)
        job = scope.launch {
            val news = launch { chats.open.collect { put(In.News) } }
            listen()
            when {
                about == About.DAY -> day()
                about == About.NEEDS -> needs()
                about.startsWith("chat:") -> { chats.show(talk.value); chats.follow(); follow(talk.value!!) }
                about.startsWith("entry:") -> mac.now.value.entries[about.removePrefix("entry:")]?.let { decide(it) }
            }
            free()
            news.cancel()
        }
    }
    /** Stops at once. What was said stays in the conversation. */
    fun end() { if (state.value == null) return; job?.cancel(); job = null; ear.stop(); mouth.hush(); saying = ""; loud.value = 0f; state.value = null }
    /** The screen is no longer in front. */
    fun pause() { if (state.value == null || state.value?.phase == Phase.Resting) return; paused = true; mouth.hush(); ear.stop(); loud.value = 0f; put(In.Sound) }
    private var paused = false

    // ---- Hearing ----

    private var listening = false
    /** Pi's words of just now, which the microphone hears too. */
    private var saying = ""
    private var speaking = false
        set(value) { if (field && !value) spokeAt = SystemClock.uptimeMillis(); field = value }
    private var spokeAt = 0L
    /** The microphone is a moment behind. */
    private val nearOwnWords get() = speaking || SystemClock.uptimeMillis() - spokeAt < 900
    private var mixed = false
    private var begun = false
    private var lone = ""
    /** Whether this sentence of the owner's, from its first word on, fell into Pi's own. */
    private fun heardMore() { mixed = begun && mixed || nearOwnWords; begun = true }
    private var cut = false

    private fun listen() {
        paused = false
        if (!allowed()) { listening = false; return state.update { it?.copy(hears = Hears.NotAllowed) } }
        listening = true
        state.update { it?.copy(hears = Hears.Yes, trouble = null) }
        ear.start(true, ::hear)
    }
    private fun deaf() { listening = false; ear.stop(); loud.value = 0f }
    private fun hear(heard: Heard) {
        when (heard) {
            is Heard.Level -> loud.value = heard.now
            is Heard.Sofar -> {
                heardMore()
                val own = if (mixed) ownWords(heard.text, saying) else heard.text
                val again = own == lone; lone = own
                if (own.isEmpty() || speaking && !cutsIn(own, again)) return
                if (speaking) { cut = true; mouth.hush() }
                state.update { it?.copy(heard = own) }
                put(In.Sound)
            }
            is Heard.Said -> {
                heardMore()
                val own = if (mixed) ownWords(heard.text, saying) else heard.text
                val counts = own.isNotEmpty() && (!speaking || cutsIn(own, true))
                val over = mixed
                begun = false; lone = ""
                if (!counts) return
                if (speaking) { cut = true; mouth.hush() }
                state.update { it?.copy(heard = own) }
                put(In.Voice(own, over))
            }
            is Heard.Over -> { listening = false; loud.value = 0f; state.update { it?.copy(hears = Hears.No, trouble = heard.why) }; put(In.Sound) }
        }
    }

    // ---- Speaking ----

    /** Says it, sentence by sentence. False when it wasn't all heard: the owner cut in, or the phone can't speak. */
    private suspend fun tell(text: String, show: Boolean = true): Boolean {
        val pieces = sentencesOf(text).first
        if (paused || unheard > 0) return false
        cut = false
        for (piece in pieces) {
            if (show) state.update { it?.copy(say = piece, detail = null) }
            state.update { it?.copy(phase = Phase.Speaking) }
            saying = "${saying.takeLast(80)} $piece"
            speaking = true
            val whole = suspendCancellableCoroutine { c -> mouth.say(piece) { if (c.isActive) c.resume(it) }; c.invokeOnCancellation { mouth.hush() } }
            speaking = false
            if (whole) continue
            if (!cut && !paused && inbox.isEmpty) mute(if (show) text else null)
            return false
        }
        silent = false
        state.update { if (it?.trouble == SILENT) it.copy(trouble = null) else it }
        return true
    }
    /** The words are still there to read. */
    private fun mute(text: String?) { silent = true; state.update { it?.copy(trouble = SILENT, say = if (text != null) spoken(text).replace("\n", " ") else it.say) } }
    private var silent = false
    private val canSpeak get() = !silent

    /** Waits for the owner. After a quiet minute nothing is listened to until a tap. */
    private suspend fun next(phase: Phase): In {
        state.update { it?.copy(phase = phase) }
        while (true) {
            if (!listening && !paused && state.value?.hears == Hears.No) return rest() ?: continue
            if (paused) return rest() ?: continue
            when (val got = withTimeoutOrNull(QUIET) { take() }) {
                null -> return rest() ?: continue
                In.Sound -> continue
                // Pi went on by itself, such as after a yes.
                In.News -> if (phase == Phase.Listening && talk.value.let { id -> id != null && chats.open.value?.takeIf { it.id == id }?.let(::after) != null }) return got else continue
                else -> return got
            }
        }
    }
    /** Null when it goes on as before. */
    private suspend fun rest(): In? {
        deaf()
        val was = state.value?.phase ?: Phase.Listening
        state.update { it?.copy(phase = Phase.Resting, heard = "") }
        while (true) {
            val got = take()
            if (got is In.Voice || got == In.Sound || got == In.News) continue
            listen()
            state.update { it?.copy(phase = was) }
            return if (got == In.Wake) null else got
        }
    }

    // ---- What it talks through ----

    /** The brief, from where the owner is in it. */
    private suspend fun day() {
        state.update { it?.copy(role = Role.Desk) }
        val brief = mac.brief.value ?: withTimeoutOrNull(5_000) { mac.brief.first { it != null } } ?: return Unit.also { tell("There is no brief yet.") }
        val card = brief.card
        val entry = card?.let { mac.now.value.entries["card:${it.id}"] ?: Entry("card:${it.id}", section = "needs", kind = "card", role = it.role, card = it, brief = true) }
        val from = card?.let { ticks.at(it.id) }
        if (from == null) {
            if (mac.now.value.contact == Contact.Away) statement("Your Mac can't be reached, so this may be old.")
            statement((listOf(brief.line) + brief.missing.map { "${it.source}: ${it.why}" }).joinToString("\n"))
        }
        val items = card?.items.orEmpty().filter { it.status == "pending" }
        if (entry != null && items.isNotEmpty() && entry.card?.status == "pending" && entry.subject !in mac.now.value.replies) {
            val said = answered.getOrPut(entry.card.digest) { mutableMapOf() }
            // From the one that is open, and then the ones before it.
            val start = items.indexOfFirst { it.id == from }.coerceAtLeast(0)
            val order = items.drop(start) + items.take(start)
            for (item in order.filter { said[it.id] != true && !(said[it.id] == false && !ticks.on(card!!.id, it.id)) }) {
                state.update { it?.copy(step = "${items.indexOf(item) + 1} of ${items.size}") }
                ticks.set(card!!.id, item.id, null)
                if (ticks.byHand(card.id, item)) { statement("You changed \"${item.title}\" by hand, so that one is for the screen."); continue }
                val answer = ask(listOf(item))
                said[item.id] = answer == true
                ticks.set(card.id, item.id, answer == true)
            }
            state.update { it?.copy(step = null, asks = false, finger = false) }
            val yes = said.filterValues { it }.keys
            if (yes.isEmpty()) tell("Then nothing changes. They stay on your screen.")
            else { tell(if (yes.size == 1) "Doing that one." else "Doing those ${yes.size}."); act(entry, yes.toList()) }
        }
        tell("That's your day. Is there anything else?")
    }
    /** What was answered out loud, by the exact text of the card. Picking the phone up in between forgets nothing. */
    private val answered = HashMap<String, MutableMap<String, Boolean>>()

    private suspend fun needs() {
        val waiting = mac.now.value.needs.filter { !it.brief && it.card?.status == "pending" && it.subject !in mac.now.value.replies }
        if (waiting.isEmpty()) { tell("Nothing needs you. What can I do?"); return }
        tell(if (waiting.size == 1) "One thing needs you." else "${waiting.size} things need you.")
        waiting.forEachIndexed { i, entry -> if (waiting.size > 1) state.update { it?.copy(step = "${i + 1} of ${waiting.size}") }; decide(entry) }
        state.update { it?.copy(step = null) }
        tell("Is there anything else?")
    }

    /** Something that is only said. The owner may cut in with a question of their own, and then it goes on. */
    private suspend fun statement(text: String) {
        if (tell(text) || !canSpeak) return
        when (val got = next(Phase.Listening)) {
            In.Again -> statement(text)
            is In.Voice -> when (meant(got.text)) { Meant.Again -> statement(text); Meant.Unclear -> converse(got.text); Meant.Stop -> { rest(); Unit }; else -> Unit }
            else -> Unit
        }
    }

    /** One card, from reading it to doing it. */
    private suspend fun decide(entry: Entry) {
        val card = entry.card ?: return
        state.update { it?.copy(role = Role.of(entry.role)) }
        if (card.items.any { it.status == "unknown" }) { tell("Something may or may not have happened: ${entry.title}. Please look at that one on the screen."); return }
        val items = card.items.filter { it.status == "pending" }
        if (card.status != "pending" || items.isEmpty()) { tell("That was decided already."); return }
        var note: String? = null
        when (ask(items) { note = it }) {
            true -> act(entry, items.map { it.id })
            false -> { mac.decline(entry, note); tell(if (note == null) "Okay, I'll leave it." else "Okay. I'll pass that on.") }
            null -> tell("I'll leave that. It still waits for you on Now.")
        }
        state.update { it?.copy(asks = false, finger = false, detail = null) }
    }

    /** Reads the real action out and waits for a clear answer. Null when there was none. */
    private suspend fun ask(items: List<Item>, note: (String?) -> Unit = {}): Boolean? {
        val finger = items.any { it.level == "fingerprint" }
        val aloud = items.joinToString("\n", transform = ::readAloud)
        val title = if (items.size == 1) items[0].title else "${items.size} things to check"
        val detail = if (items.size == 1) (items[0].lines + items[0].warn).joinToString("\n") else items.joinToString("\n") { "• ${it.title}" }
        val question = (if (items.size == 1) "Shall I?" else "Shall I do all ${items.size}?") + if (finger) " It needs your finger." else ""
        var read = false
        var aloudNow = true
        /** The question was put since the action was last read. */
        var asked = false
        var unclear = 0
        var before: String? = null
        forgetInputs()
        asksSince = SystemClock.uptimeMillis()
        while (true) {
            state.update { it?.copy(say = title, detail = detail.ifBlank { null }, asks = true, finger = finger, heard = "") }
            before?.let { tell(it, show = false) }
            if (!read && aloudNow) { aloudNow = false; asked = false; read = tell(aloud, show = false) }
            if (read && !asked) { asked = true; tell(question, show = false) }
            before = null
            when (val got = next(Phase.Asking)) {
                In.Yes -> return true
                In.No -> return false
                In.Again -> { read = false; aloudNow = true }
                is In.Voice -> when (meant(got.text, items.map { it.verb })) {
                    // The loudspeaker can sound like a yes, so one that began before Pi was done is asked for again.
                    Meant.Yes -> if (read && !got.over) return true else if (read) before = "Say that once more?" else if (canSpeak) { before = "Let me read all of it first."; aloudNow = true } else state.update { it?.copy(trouble = "Turn the sound up to answer aloud, or tap Yes.") }
                    Meant.No -> { note(afterNo(got.text)); return false }
                    Meant.Next -> return null
                    Meant.Again -> { read = false; aloudNow = true }
                    Meant.Stop -> rest()?.let { put(it) }
                    Meant.Unclear -> { if (unclear++ > 0) return null; before = if (read) "I didn't quite get that. $question" else { aloudNow = true; "I didn't get that." } }
                }
                else -> Unit
            }
        }
    }

    /** Hands the answer to the Mac, and says what came of it. */
    private suspend fun act(entry: Entry, items: List<String>) {
        val finger = entry.card!!.items.any { it.id in items && it.level == "fingerprint" }
        if (finger) state.update { it?.copy(say = "Put your finger on the sensor", detail = null, asks = false, phase = Phase.Thinking) }
        if (!mac.approve(entry, Choice(items))) { tell(mac.now.value.hints[entry.subject] ?: "Without your finger nothing happens. It still waits for you."); return }
        state.update { it?.copy(asks = false, finger = false, detail = null, phase = Phase.Thinking) }
        val end = withTimeoutOrNull(12_000) {
            mac.now.map { now ->
                val reply = now.replies[entry.subject]
                if (reply != null) return@map if (reply.late) "Your Mac can't be reached. Your answer goes out when it is back." else null
                now.hints[entry.subject]?.let { return@map it }
                val done = now.entries[entry.subject]?.card?.items?.filter { it.id in items } ?: return@map "Done."
                val failed = done.filter { it.status in setOf("failed", "unknown") }
                when {
                    failed.isNotEmpty() -> failed.joinToString("\n") { "${it.title}: ${it.reason ?: "it isn't clear whether that worked"}." }
                    done.all { it.status == "done" } -> if (done.size == 1) "Done." else "All ${done.size} are done."
                    done.any { it.canStopUntil != null } -> "Okay. You can still stop it for a moment, on the screen."
                    else -> null
                }
            }.first { it != null }
        }
        tell(end ?: "It's under way.")
    }

    /** The owner leads. */
    private suspend fun free() {
        while (true) when (val got = next(Phase.Listening)) {
            is In.Voice -> when (meant(got.text)) { Meant.Stop, Meant.No -> { tell("Okay."); rest()?.let { put(it) } }; Meant.Again -> repeat(); Meant.Next, Meant.Yes -> tell("What can I do?"); Meant.Unclear -> converse(got.text) }
            In.Again -> repeat()
            In.News -> talk.value?.let { follow(it) }
            else -> Unit
        }
    }
    private suspend fun repeat() { val id = talk.value; if (id == null) state.value?.say?.let { tell(it) } else { told -= id; follow(id) } }

    private suspend fun converse(text: String) {
        val id = chats.say(text, talk.value, role = Role.Desk.id.takeIf { talk.value == null && state.value?.about == About.DAY })
        talk.value = id
        chats.follow()
        follow(id)
    }

    /** How far each conversation was said: the part, and the letter in it. */
    private val told = HashMap<String, Pair<String, Int>>()

    /** Says the last answer, from where it was left, while it is still being written if need be. */
    private suspend fun follow(id: String) {
        var asked = false
        withTimeoutOrNull(5_000) { chats.open.first { it?.id == id && it.parts.isNotEmpty() } }
        while (true) {
            val open = chats.open.value?.takeIf { it.id == id } ?: return
            state.update { it?.copy(role = Role.of(open.role)) }
            val more = after(open)
            if (more != null) {
                val (part, from) = more
                when (part) {
                    is Part.Words -> {
                        val (pieces, end) = sentencesOf(part.text.drop(from), part.open)
                        told[id] = part.key to from + end
                        if (pieces.isNotEmpty() && !tell(pieces.joinToString("\n")) && canSpeak) return
                        if (part.open) wait(open)?.let { return } else told[id] = part.key to Int.MAX_VALUE
                    }
                    is Part.Entry -> {
                        told[id] = part.key to Int.MAX_VALUE
                        if (part.key.startsWith("card:")) (mac.now.value.entries[part.key] ?: run { mac.look(); mac.now.value.entries[part.key] })?.takeIf { it.section == "needs" }?.let { asked = true; decide(it) }
                    }
                    is Part.Trouble -> { told[id] = part.key to Int.MAX_VALUE; if (!tell(part.text) && canSpeak) return }
                    is Part.Blocks -> {
                        told[id] = part.key to Int.MAX_VALUE
                        val turn = turnOf(open)
                        if (!open.busy && turn.none { it is Part.Words }) tell("The answer is one to look at. Open your phone and it's there.")
                    }
                    else -> told[id] = part.key to Int.MAX_VALUE
                }
                continue
            }
            val mine = open.parts.lastOrNull() as? Part.Mine
            if (mine?.problem != null) { tell(mine.problem); return }
            if (!open.busy) { if (asked) tell("Is there anything else?"); return }
            if (wait(open) != null) return
        }
    }
    private fun turnOf(talk: Talk) = talk.parts.drop(talk.parts.indexOfLast { it is Part.Mine } + 1)
    private fun after(talk: Talk): Pair<Part, Int>? {
        val turn = turnOf(talk)
        val (key, letter) = told[talk.id] ?: (null to 0)
        val at = turn.indexOfFirst { it.key == key }
        if (at < 0) return turn.firstOrNull()?.let { it to 0 }
        val part = turn[at]
        if (part is Part.Words && letter != Int.MAX_VALUE && (letter < part.text.length || !part.open)) return part to letter
        return turn.getOrNull(at + 1)?.let { it to 0 }
    }
    /** Until there is more of the answer. Not null when the owner said something instead, which is left for whoever asks next. */
    private suspend fun wait(before: Talk): In? {
        state.update { it?.copy(phase = Phase.Thinking) }
        while (chats.open.value === before) when (val got = take()) {
            In.News -> continue
            In.Sound -> if (paused) { rest() ?: continue; return In.Sound }
            is In.Voice -> { if (meant(got.text) == Meant.Stop) chats.stop() else put(got); return got }
            In.Wake -> continue
            else -> { put(got); return got }
        }
        return null
    }

    companion object {
        const val QUIET = 60_000L
        private const val SETTLE = 500L
        const val SILENT = "Pi can't be heard: the sound is off, or this phone has no voice."
    }
}
