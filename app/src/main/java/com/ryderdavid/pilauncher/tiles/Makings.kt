package com.ryderdavid.pilauncher.tiles

import androidx.compose.runtime.Immutable
import com.ryderdavid.pilauncher.pi.Answer
import com.ryderdavid.pilauncher.pi.Mac
import com.ryderdavid.pilauncher.pi.Notice
import com.ryderdavid.pilauncher.pi.fits
import com.ryderdavid.pilauncher.pi.wire
import com.ryderdavid.pilauncher.widgets.Size
import com.ryderdavid.pilauncher.widgets.TilePlace
import com.ryderdavid.pilauncher.widgets.Widget
import com.ryderdavid.pilauncher.widgets.Widgets
import dev.omalauncher.widgets.lang.SourceKind
import dev.omalauncher.widgets.lang.Value
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** A draft that works, as the owner can look at it. */
@Immutable @Serializable data class MadeDraft(val id: String, val name: String, val size: String, val text: String, val line: String = "", val scripts: Map<String, ScriptSaid> = emptyMap())
/** A script that waits until the owner has seen it. */
@Immutable @Serializable data class ShownScript(val name: String, val every: Int = 60, val text: String = "")
/** A tile being made or changed. [status] is unsent, working, waiting, script, ready, stuck, kept or dropped. */
@Immutable @Serializable
data class Making(
    val id: String, val words: String, val size: String = "wide", /** The one it changes. */ val tile: String? = null, val status: String = "working", val step: String = "writing", val tries: Int = 0, /** Pi's last words. */ val said: String? = null, val line: String? = null,
    val draft: MadeDraft? = null, /** The latest try failed, so [draft] is an earlier one. */ val older: Boolean = false, val scripts: List<ShownScript> = emptyList(), /** These would get text from the owner's chats or notifications. */ val servers: List<String> = emptyList(), val at: Long = 0,
) {
    val busy get() = status == "working" || status == "waiting"
    val open get() = status != "kept" && status != "dropped"
}
@Immutable @Serializable data class Version(val n: Int, val name: String, val words: String = "", val line: String? = null, val at: Long = 0)
/** A tile as the Mac knows it, newest version first. */
@Immutable @Serializable data class KnownTile(val id: String, val name: String, val size: String = "wide", val text: String, val version: Int = 1, val versions: List<Version> = emptyList())
@Serializable private data class ChangeOf(val id: String, val title: String = "")
@Serializable private data class Settled(val tile: KnownTile, val change: ChangeOf? = null)

fun sizeOf(word: String): Size = Size.entries.firstOrNull { it.name.equals(word, true) } ?: Size.Wide

/** Making and changing tiles by asking. The work goes on at the Mac, so the owner can leave and come back to it. */
class Makings(private val scope: CoroutineScope, private val mac: Mac, private val tiles: Tiles, private val widgets: Widgets, private val checks: Checks) {
    private val state = MutableStateFlow(emptyMap<String, Making>())
    /** Newest first. */
    val all: StateFlow<Map<String, Making>> = state
    private val known = MutableStateFlow(emptyMap<String, KnownTile>())
    /** Tiles with their versions, once somebody asked for them. */
    val versions: StateFlow<Map<String, KnownTile>> = known
    init { mac.onForget { state.value = emptyMap(); known.value = emptyMap() } }

    private fun hold(it: Making) = state.update { all -> all + (it.id to it) }
    private fun hold(answer: Answer?): Boolean = (answer as? Answer.Ok)?.readOrNull<Making>()?.also(::hold) != null
    private fun refused(answer: Answer?) = mac.notice(Notice((answer as? Answer.Refused)?.why?.message?.ifEmpty { null } ?: "Your Mac can't be reached, so nothing changed. Try again in a moment."))
    private suspend fun send(method: String, path: String, body: JsonObject? = null): Answer? = mac.reach(method, path, body, UUID.randomUUID().toString())

    /** The id is picked here, so a tap that is sent twice makes one. [change] is the tile to change. */
    fun start(words: String, size: Size, change: KeptTile? = null): String {
        val id = "making-${UUID.randomUUID()}"
        hold(Making(id, words, size.name.lowercase(), change?.id))
        sendStart(id)
        return id
    }
    private fun sendStart(id: String) = scope.launch {
        val making = state.value[id] ?: return@launch
        hold(making.copy(status = "working"))
        val tile = making.tile?.let { tiles.all.value[it] }
        val body = buildJsonObject { put("words", making.words); put("size", making.size); tile?.let { putJsonObject("tile") { put("id", it.id); put("name", it.name); put("text", it.text) } } }
        val answer = mac.reach("PUT", "/v1/tiles/makings/$id", body)?.fits<Making>()
        if (hold(answer)) checks.expect()
        // The words are the owner's, so they stay for another try.
        else hold(making.copy(status = "unsent", said = (answer as? Answer.Refused)?.why?.message))
    }
    fun sendAgain(id: String) { sendStart(id) }

    /** What is being made, for the page with widgets. */
    suspend fun look() {
        val got = (mac.reach("GET", "/v1/tiles/makings") as? Answer.Ok)?.readOrNull<List<Making>>() ?: return
        state.update { was -> was.filterValues { it.status == "unsent" } + got.associateBy { it.id } }
    }
    /** Reads it again and again while something goes on. False when there is no such work any more. */
    suspend fun follow(id: String): Boolean {
        while (true) {
            if (state.value[id]?.status == "unsent") return true
            val answer = mac.reach("GET", "/v1/tiles/makings/$id")
            if (answer is Answer.Refused && answer.status == 404) return false
            val got = (answer as? Answer.Ok)?.readOrNull<Making>()
            // It was kept or dropped meanwhile, perhaps on another phone.
            if (got?.open == false) { state.update { it - id }; return false }
            val heard = got?.also(::hold) != null
            if (heard && state.value[id]?.busy != true) return true
            delay(if (heard) 1_000 else 4_000)
        }
    }
    /** Null words let Pi carry on by itself. */
    fun tell(id: String, words: String?) = scope.launch {
        val was = state.value[id] ?: return@launch
        hold(was.copy(status = "working", step = "writing", tries = 0, words = words ?: was.words, said = null))
        val answer = send("POST", "/v1/tiles/makings/$id/tell", buildJsonObject { if (words == null) put("text", JsonNull) else put("text", words) })
        if (hold(answer)) checks.expect() else { hold(was); refused(answer) }
    }
    /** The owner looked at the script that waits. */
    fun script(id: String, yes: Boolean) = scope.launch {
        val answer = send("POST", "/v1/tiles/makings/$id/script", buildJsonObject { put("yes", yes) })
        if (hold(answer)) checks.expect() else refused(answer)
    }
    fun drop(id: String) {
        val was = state.value[id] ?: return
        state.update { it - id }; typed.remove(id)
        if (was.status != "unsent") scope.launch { send("DELETE", "/v1/tiles/makings/$id").let { if (it !is Answer.Ok) { hold(was); refused(it) } } }
    }

    /** Puts the draft on the page, or in the place of the tile it changes. */
    fun keep(id: String, done: () -> Unit): Job = scope.launch {
        val making = state.value[id] ?: return@launch
        val answer = send("POST", "/v1/tiles/makings/$id/keep")
        val got = (answer as? Answer.Ok)?.readOrNull<Settled>() ?: return@launch refused(answer)
        state.update { it - id }
        take(got.tile, if (making.tile == null) null else "Changed ${got.tile.name}", got.change, typed.remove(id))
        done()
    }
    /** The phone's own copy follows the Mac's. */
    private fun take(tile: KnownTile, title: String? = null, change: ChangeOf? = null, values: Map<String, Value>? = null) {
        tiles.keep(tile.name, tile.text, tile.id, values)
        known.update { it + (tile.id to tile) }
        val place = TilePlace(tile.id, tile.name)
        if (widgets.all.value.none { it.tile?.id == tile.id }) widgets.add(place, sizeOf(tile.size)) else widgets.renew(place, sizeOf(tile.size))
        if (title != null && change != null) mac.notice(Notice(title, "Undo") { undo(tile.id, change.id) })
    }
    private fun undo(tile: String, change: String) { scope.launch {
        val answer = send("POST", "/v1/changes/$change/undo")
        if (answer !is Answer.Ok) return@launch refused(answer)
        (mac.reach("GET", "/v1/tiles/$tile") as? Answer.Ok)?.readOrNull<KnownTile>()?.let { take(it) }
        mac.notice(Notice("Undone"))
    } }

    suspend fun lookAt(tile: String) { (mac.reach("GET", "/v1/tiles/$tile") as? Answer.Ok)?.readOrNull<KnownTile>()?.let { got -> known.update { it + (tile to got) } } }
    fun back(tile: String, n: Int) = scope.launch {
        val answer = send("POST", "/v1/tiles/$tile/versions/$n")
        val got = (answer as? Answer.Ok)?.readOrNull<Settled>() ?: return@launch refused(answer)
        take(got.tile, "${got.tile.name} is as it was", got.change)
    }

    private var shown: Pair<String, LiveTile>? = null
    /** What the owner put into the drafts of each work. It becomes the tile's when they keep it. */
    private val typed = ConcurrentHashMap<String, Map<String, Value>>()
    /** A draft at work, with what its scripts printed when the Mac tried them: they aren't kept yet. */
    fun live(making: Making, draft: MadeDraft): LiveTile = shown?.takeIf { it.first == draft.id }?.second ?: LiveTile(draft.text, { source, asks, headers ->
        val said = if (source.kind == SourceKind.SCRIPT) draft.scripts[asks] else null
        if (said != null) flowOf(tiles.feeds.said(said, source.json)) else tiles.feeds.follow(source, asks, headers)
    }, saved = typed[making.id] ?: making.tile?.let(tiles::held).orEmpty(), keep = { typed[making.id] = it }).also { shown = draft.id to it }
}
