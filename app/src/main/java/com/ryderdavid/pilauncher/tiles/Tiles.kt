package com.ryderdavid.pilauncher.tiles

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.location.LocationRequest
import android.os.CancellationSignal
import android.util.Log
import androidx.compose.runtime.Immutable
import com.ryderdavid.pilauncher.apps.Apps
import com.ryderdavid.pilauncher.apps.Search
import com.ryderdavid.pilauncher.pi.House
import com.ryderdavid.pilauncher.pi.Kind
import com.ryderdavid.pilauncher.pi.wire
import dev.omalauncher.widgets.lang.Json
import dev.omalauncher.widgets.lang.Obj
import dev.omalauncher.widgets.lang.Value
import dev.omalauncher.widgets.lang.num
import dev.omalauncher.widgets.lang.text
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume

/** A tile the owner keeps. The phone has the whole of it, so it works without the Mac. */
@Immutable @Serializable
data class KeptTile(val id: String, val name: String, val text: String)

/** The owner's tiles, each in a file of its own, and the ones at work now. */
class Tiles(private val context: Context, private val folder: File, val feeds: Feeds) {
    private val kept = MutableStateFlow(folder.listFiles { f -> f.name.endsWith(END) }.orEmpty().mapNotNull { runCatching { wire.decodeFromString<KeptTile>(it.readText()) }.getOrNull() }.associateBy { it.id })
    val all: StateFlow<Map<String, KeptTile>> = kept
    private val live = HashMap<String, LiveTile>()
    private val held = ConcurrentHashMap(folder.listFiles { f -> f.name.endsWith(HELD) }.orEmpty().mapNotNull { f -> runCatching { f.name.removeSuffix(HELD) to (Json.parse(f.readText()) as Obj).fields }.getOrNull() }.toMap())

    /** What the owner put into a tile, by the names of its states. It is on this phone only. */
    fun held(id: String): Map<String, Value> = held[id].orEmpty()
    /** A full disk doesn't stop the tile: what it holds is then there until the app stops. */
    private fun hold(id: String, values: Map<String, Value>): Unit = synchronized(held) {
        held[id] = values
        val good = values.filterValues { Json.write(it) != null }
        runCatching { folder.mkdirs(); val part = File(folder, "$id.part-held"); part.writeText(Json.write(Obj(good))!!); part.renameTo(File(folder, id + HELD)) }.onFailure { Log.w("PiLauncher", "what a tile holds couldn't be written", it) }
    }

    /** [values] is what the owner put into it while it was a draft. */
    fun keep(name: String, text: String, id: String = "t-${UUID.randomUUID()}", values: Map<String, Value>? = null): KeptTile = KeptTile(id, name, text).also { tile ->
        if (values != null) { live.remove(id); hold(id, values) }
        folder.mkdirs()
        val part = File(folder, "$id.part"); part.writeText(wire.encodeToString(tile)); part.renameTo(File(folder, id + END))
        kept.update { it + (id to tile) }
    }
    fun forget(id: String) { File(folder, id + END).delete(); live.remove(id); synchronized(held) { held.remove(id); File(folder, id + HELD).delete() }; kept.update { it - id } }

    /** The same one for as long as its text is the same, so what the owner tapped open stays open. */
    fun live(tile: KeptTile): LiveTile = live[tile.id]?.takeIf { it.text == tile.text } ?: LiveTile(tile.text, feeds::follow, saved = held(tile.id), keep = { now -> if (tile.id in kept.value) hold(tile.id, now) }).also { live[tile.id] = it }

    /** Those that come with the app. */
    fun ready(): List<KeptTile> = runCatching { context.assets.list("tiles").orEmpty().filter { it.endsWith(".tile") }.map { file -> KeptTile(file, file.removeSuffix(".tile").replaceFirstChar(Char::uppercase), context.assets.open("tiles/$file").reader().use { it.readText() }) } }.getOrDefault(emptyList())

    private companion object { const val END = ".json"; const val HELD = ".held" }
}

/** Does at once what a tap in a tile asks. Where the rest of the app asks for a fingerprint it does here too, because it is the same code. */
class Doer(
    private val scope: CoroutineScope, private val apps: Apps, private val house: House, private val refresh: () -> Unit,
    private val link: (String) -> Unit, private val call: (String) -> Unit, private val job: (String) -> Unit, private val ask: (String) -> Unit, private val around: Around, private val say: (String, String?, (() -> Unit)?) -> Unit,
) {
    /** False when something that was typed couldn't be sent. */
    suspend fun perform(acts: List<Act>): Boolean {
        var sent = true
        for (act in acts) if (act.name == "reply") sent = reply(act) && sent else one(act)
        return sent
    }
    private fun say(words: String) = say(words, null, null)

    /** Goes out at once, in the chat's own app. The strip says what went to whom, because it can't be taken back. */
    private suspend fun reply(act: Act): Boolean {
        val id = idOf(act.args.getOrNull(0)); val words = act.args.getOrNull(1)?.takeIf { it != dev.omalauncher.widgets.lang.Null }?.text().orEmpty().trim()
        if (words.isEmpty()) return false
        val hands = around.shade.connected.value
        val chat = withContext(Dispatchers.Default) { around.chats.find(id) }
        val note = around.shade.notes.value.firstOrNull { it.key == (chat?.note ?: id) }
        val name = chat?.name ?: note?.title ?: note?.app
        if (hands != null && note != null && note.canReply && withContext(Dispatchers.Default) { hands.reply(note.key, words) }) {
            chat?.let { around.chats.sent(it, words) }
            say("Sent to $name: \"${if (words.length > 80) words.take(80) + "…" else words}\"")
            return true
        }
        val pkg = chat?.pkg ?: note?.pkg
        val app = apps.all.value.firstOrNull { it.packageName == pkg }
        say(if (!around.shade.allowed.value) "Pi may not see your notifications, so it can't answer from here." else "Nothing was sent: ${name ?: "this chat"} can only be answered while its notification shows.", app?.let { "Open ${it.name}" }, app?.let { a -> { apps.open(a); Unit } })
        return false
    }
    private fun idOf(v: Value?): String = ((v as? dev.omalauncher.widgets.lang.Obj)?.fields?.let { it["id"] ?: it["key"] } ?: v)?.takeIf { it != dev.omalauncher.widgets.lang.Null }?.toString().orEmpty()

    private suspend fun one(act: Act) {
        fun word(i: Int): String = act.args.getOrNull(i)?.takeIf { it != dev.omalauncher.widgets.lang.Null }?.text().orEmpty()
        when (act.name) {
            "open" -> {
                val all = apps.all.value
                val app = all.firstOrNull { it.packageName == word(0) } ?: all.firstOrNull { it.name.equals(word(0), true) } ?: Search.find(all, word(0), { it.name }, { 0.0 }).firstOrNull()
                if (app == null || !apps.open(app)) say("There is no app called ${word(0)} on this phone.")
            }
            "link" -> link(word(0)); "call" -> call(word(0)); "job" -> job(word(0)); "ask" -> ask(word(0)); "refresh" -> refresh()
            "media" -> if (!around.player.act(word(0), act.args.getOrNull(1)?.num())) say(if (around.shade.allowed.value) "Nothing is playing." else "Pi may not see what plays yet.")
            "notification" -> {
                val hands = around.shade.connected.value
                if (word(0) == "clear") {
                    // An app that isn't known must never turn into all of them.
                    val app = if (act.args.size > 1) word(1).ifEmpty { return say("Nothing was cleared: this tile doesn't know which app.") } else null
                    if (hands == null || !withContext(Dispatchers.Default) { hands.clear(app) }) say("There is nothing to clear.")
                    return
                }
                val key = idOf(act.args.getOrNull(1))
                val done = hands != null && withContext(Dispatchers.Default) { when (word(0)) { "open" -> hands.open(key); "dismiss" -> hands.dismiss(key); "press" -> hands.press(key, act.args.getOrNull(2)?.num()?.toInt() ?: 0); else -> false } }
                if (!done) say("This notification is gone.")
            }
            "house" -> change(word(0), word(1).ifEmpty { "toggle" }, act.args.getOrNull(2))
        }
    }

    private fun change(id: String, word: String, amount: Value?) {
        val thing = house.now.value.shown(id) ?: return say(if (house.now.value.things.isEmpty()) "Your house isn't connected." else "$id isn't in your house.")
        val lock = thing.kind == Kind.Lock; val shut = if (lock) thing.on else !thing.on
        val way = if (word == "toggle") when (thing.kind) { Kind.Lock, Kind.Door, Kind.Blind -> if (shut) "open" else "close"; Kind.Scene, Kind.Script -> "run"; else -> if (thing.on) "off" else "on" } else word
        when (thing.kind) {
            Kind.Light, Kind.Switch, Kind.Fan -> when {
                way == "on" || way == "off" -> return house.flip(thing, way == "on")
                way == "dim" && thing.kind == Kind.Light -> amount?.num()?.takeIf { it.isFinite() }?.let { return house.dim(thing, it.toInt()) }
            }
            Kind.Lock, Kind.Door -> if (way == "open") { scope.launch { house.open(thing) }; return } else if (way == "close") return house.shut(thing)
            Kind.Blind -> if (way == "open" || way == "close") return house.blind(thing, way == "open")
            Kind.Scene, Kind.Script -> if (way == "run" || way == "on") return house.run(thing)
            Kind.Heat -> if (way == "heat") amount?.num()?.takeIf { it.isFinite() }?.let { return house.heat(thing, it) }
            Kind.Sensor -> {}
        }
        say("${thing.name} can't do that.")
    }
}

/** Where the phone is, roughly. It is asked only while a tile that shows the sky is on screen. */
class PhoneWhereabouts(private val context: Context) : Whereabouts {
    private val manager = context.getSystemService(LocationManager::class.java)
    override val allowed get() = context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    override suspend fun now(): Pair<Double, Double>? = withContext(Dispatchers.IO) {
        if (!allowed || manager == null) return@withContext null
        fun near(it: Location) = it.latitude to it.longitude
        runCatching {
            val known = manager.getProviders(true)
            val last = known.mapNotNull { manager.getLastKnownLocation(it) }.maxByOrNull { it.time }
            if (last != null && System.currentTimeMillis() - last.time < FRESH) return@runCatching near(last)
            val from = listOf(LocationManager.FUSED_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER).firstOrNull { it in known } ?: return@runCatching last?.let(::near)
            val fresh = withTimeoutOrNull(12_000) {
                suspendCancellableCoroutine<Location?> { waiting ->
                    val stop = CancellationSignal(); waiting.invokeOnCancellation { stop.cancel() }
                    manager.getCurrentLocation(from, LocationRequest.Builder(0).setQuality(LocationRequest.QUALITY_LOW_POWER).build(), stop, context.mainExecutor) { waiting.resume(it) }
                }
            }
            (fresh ?: last)?.let(::near)
        }.getOrNull()
    }
    private companion object { const val FRESH = 30 * 60_000L }
}
