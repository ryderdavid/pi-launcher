package com.ryderdavid.pilauncher.tiles

import com.ryderdavid.pilauncher.pi.wire
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonObject
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.ryderdavid.pilauncher.pi.Answer
import com.ryderdavid.pilauncher.pi.HouseNow
import com.ryderdavid.pilauncher.pi.Mac
import com.ryderdavid.pilauncher.pi.Reach
import com.ryderdavid.pilauncher.pi.Thing
import com.ryderdavid.pilauncher.shade.Chat
import com.ryderdavid.pilauncher.shade.ChatKeeper
import com.ryderdavid.pilauncher.shade.Message
import com.ryderdavid.pilauncher.shade.Note
import com.ryderdavid.pilauncher.shade.Player
import com.ryderdavid.pilauncher.shade.Playing
import com.ryderdavid.pilauncher.shade.Shade
import dev.omalauncher.widgets.lang.Global
import dev.omalauncher.widgets.lang.Json
import dev.omalauncher.widgets.lang.Lst
import dev.omalauncher.widgets.lang.Null
import dev.omalauncher.widgets.lang.Num
import dev.omalauncher.widgets.lang.Obj
import dev.omalauncher.widgets.lang.SourceKind
import dev.omalauncher.widgets.lang.Str
import dev.omalauncher.widgets.lang.TRUE
import dev.omalauncher.widgets.lang.Value
import dev.omalauncher.widgets.lang.bool
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/** Where the phone is. */
interface Whereabouts {
    val allowed: Boolean
    /** Roughly, as latitude and longitude. Null when the phone can't say now. */
    suspend fun now(): Pair<Double, Double>?
}

/** What a script on the Mac last printed. */
@Serializable data class ScriptSaid(val at: Double? = null, val text: String? = null, /** Why the last try failed. */ val problem: String? = null, /** Seconds. */ val every: Double = 300.0)

/**
 * Everything tiles read. Each answer has the same shape: `allowed`, `there` (something is known), `at` (from when, in seconds), `error` (why the
 * last try failed) and then its own. The last good answer is kept, so a tile has something to show without a network and says how old it is.
 *
 * A flow does its work only while somebody collects it, which is while the tile is on screen.
 */
/** What is on the phone itself. */
class Around(val shade: Shade, val chats: ChatKeeper, val player: Player)

class Feeds(private val folder: File, private val house: StateFlow<HouseNow>, private val mac: Mac, private val whereabouts: Whereabouts, private val around: Around, http: OkHttpClient = OkHttpClient(), private val american: () -> Boolean = { java.util.Locale.getDefault().country in setOf("US", "LR", "MM") }, private val io: CoroutineDispatcher = Dispatchers.IO, private val time: () -> Long = System::currentTimeMillis) {
    private val http = http.newBuilder().connectTimeout(10, TimeUnit.SECONDS).callTimeout(20, TimeUnit.SECONDS).build()
    private val again = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    @Volatile private var since = 0L
    /** Reads everything again, however new it is. */
    fun refresh() { since = time(); again.tryEmit(Unit) }

    fun follow(source: Global.Source, asks: String?, headers: Map<String, String>): Flow<Value> = when (source.kind) {
        SourceKind.CLOCK -> clock(source.every)
        SourceKind.WEB -> if (asks == null) flowOf(shape(at = null)) else flow { reading(asks, headers, source.every) { kept, problem -> emit(shape(at = kept?.at, problem = problem, more = mapOf("data" to (kept?.let { data(it.text, source.json) } ?: Null)))) } }
        SourceKind.SKY -> sky(source.every)
        SourceKind.HOUSE -> combine(house, clock(60.0)) { now, clock -> houseOf(now, asks, (clock as Obj).fields["time"]!!) }
        SourceKind.SCRIPT -> script(asks.orEmpty(), source.json)
        SourceKind.FROM -> if (asks == null) flowOf(shape(at = null)) else from(asks, source.every, source.json)
        SourceKind.MEDIA -> combine(around.shade.allowed, around.player.now) { allowed, now -> playingOf(allowed, now) }
        SourceKind.NOTES -> combine(around.shade.allowed, around.shade.connected, around.shade.notes) { allowed, hands, notes -> notesOf(allowed, hands != null, notes) }
        SourceKind.CHATS -> combine(around.shade.allowed, around.shade.notes, around.chats.changes) { allowed, notes, _ -> chatsOf(allowed, if (allowed) around.chats.list(notes) else emptyList()) }
    }.flowOn(io)

    private fun shape(at: Double?, allowed: Boolean = true, problem: String? = null, more: Map<String, Value> = emptyMap()): Value = Obj(mapOf("allowed" to bool(allowed), "there" to bool(at != null), "at" to (at?.let(::Num) ?: Null), "error" to (problem?.let(::Str) ?: Null)) + more)
    private fun data(text: String, json: Boolean): Value = if (json) Json.parseOrText(text) else Str(text)

    // ---- The clock ----

    /** Ticks on the round: with one a minute, right as the minute changes. */
    private fun clock(every: Double): Flow<Value> = flow {
        val step = (every * 1000).toLong().coerceAtLeast(1000)
        while (true) { val now = time(); emit(Obj(mapOf("time" to Num((now / 1000).toDouble())))); delay(step - now % step) }
    }

    // ---- The web ----

    private class Kept(val at: Double, val text: String)
    private val lines = ConcurrentHashMap<String, Mutex>()
    private val recent = LruCache<String, Kept>(24)

    private fun file(key: String) = File(folder, MessageDigest.getInstance("SHA-256").digest(key.toByteArray()).joinToString("") { "%02x".format(it) })
    private fun kept(key: String): Kept? = recent[key] ?: runCatching { file(key).takeIf { it.exists() }?.readText()?.let { Kept(it.substringBefore('\n').toDouble(), it.substringAfter('\n')) } }.getOrNull()?.also { recent.put(key, it) }
    private fun keep(key: String, kept: Kept) {
        recent.put(key, kept)
        runCatching {
            folder.mkdirs()
            val part = File(folder, "part-${Thread.currentThread().id}"); part.writeText("${kept.at}\n${kept.text}"); part.renameTo(file(key))
            // Addresses change with what is in them, so old ones pile up.
            folder.listFiles().orEmpty().sortedByDescending { it.lastModified() }.drop(FILES).forEach { it.delete() }
        }
    }

    /** What is kept when that is new enough, or else a new answer. With a failure comes what is still there, and why. Tiles that read the same address share one answer. */
    private suspend fun ask(url: String, headers: Map<String, String> = emptyMap(), every: Double): Pair<Kept?, String?> {
        val key = "$url\n$headers"
        var problem: String? = null
        lines.getOrPut(key) { Mutex() }.withLock {
            val last = kept(key)
            if (last == null || time() / 1000.0 - last.at >= every || last.at * 1000 < since) try { keep(key, Kept(time() / 1000.0, fetch(url, headers))) } catch (e: NotThere) { problem = e.message; if (e.code == 404) keep(key, Kept(time() / 1000.0, "")) } catch (e: IOException) { problem = e.message ?: "It couldn't be reached" }
        }
        currentCoroutineContext().ensureActive()
        return kept(key)?.takeIf { it.text.isNotEmpty() } to problem
    }
    /** Tells what is kept at once, then reads as often as asked, and goes on after a failure. */
    private suspend fun reading(url: String, headers: Map<String, String>, every: Double, tell: suspend (Kept?, String?) -> Unit) {
        kept("$url\n$headers")?.takeIf { it.text.isNotEmpty() }?.let { tell(it, null) }
        var failed = 0
        while (true) {
            val (now, problem) = ask(url, headers, every)
            tell(now, problem)
            failed = if (problem == null && now != null) 0 else failed + 1
            rest(if (failed > 0) minOf(every, 30.0 * failed, 600.0) else every - (time() / 1000.0 - now!!.at))
        }
    }
    private suspend fun rest(seconds: Double) { withTimeoutOrNull((seconds * 1000).toLong().coerceAtLeast(1000)) { again.first() } }
    private class NotThere(val code: Int) : IOException("It answered $code")
    private fun fetch(url: String, headers: Map<String, String>): String {
        val address = url.toHttpUrlOrNull() ?: throw IOException("This isn't a web address")
        val request = try { Request.Builder().url(address).header("User-Agent", AGENT).apply { headers.forEach { (name, value) -> header(name, value) } }.build() } catch (_: IllegalArgumentException) { throw IOException("A header can't be sent like that") }
        return http.newCall(request).execute().use { said ->
            if (!said.isSuccessful) throw NotThere(said.code)
            if (said.body.source().request(MOST + 1)) throw IOException("It sent more than ${MOST / 1_000_000} MB")
            said.body.string()
        }
    }

    // ---- The sky ----

    /** Every place is asked for its own sky, so it works with the Mac off. */
    private fun sky(every: Double): Flow<Value> = flow {
        var failed = 0
        // What was known before shows at once, and then what is new.
        var first = true
        while (true) {
            val allowed = whereabouts.allowed
            val known = kept(PLACE)?.text?.split(' ')?.map { it.toDouble() }?.let { it[0] to it[1] }
            if (!allowed) { emit(shape(null, false)); rest(5.0); continue }
            val place = if (first && known != null) known else whereabouts.now()?.also { keep(PLACE, Kept(time() / 1000.0, "${it.first} ${it.second}")) } ?: known
            if (place == null) { emit(shape(null, problem = "The phone doesn't know where it is")); rest(30.0); continue }
            val (sky, problem) = skyAt(place, if (first && known != null) ALWAYS else every)
            if (sky != null || !first) emit(shape(sky?.second, problem = problem, more = sky?.first?.let { Sky.withDark(it, place.first) }.orEmpty()))
            if (first && known != null) { first = false; continue }
            first = false
            failed = if (problem == null) 0 else failed + 1
            rest(if (failed > 0) minOf(every, 30.0 * failed, 600.0) else every)
        }
    }
    /** NOAA first where it knows the place, as the owner wants it. Open-Meteo has the rest of the world, and what NOAA leaves out. */
    private suspend fun skyAt(place: Pair<Double, Double>, every: Double): Pair<Pair<Map<String, Value>, Double>?, String?> = coroutineScope {
        val (lat, lon) = place
        val us = american()
        val rest = async { ask(Sky.address(lat, lon, us), every = every) }
        val noaa = if (!Noaa.mayCover(lat, lon)) null else Noaa.links(ask(Noaa.pointAddress(lat, lon), every = maxOf(every, DAY)).first?.text.orEmpty(), us)?.let { links ->
            val hourly = async { ask(links.hourly, every = every) }; val daily = async { ask(links.daily, every = maxOf(every, 1800.0)) }; val grid = async { ask(links.grid, every = maxOf(every, 1800.0)) }
            val alerts = async { ask(Noaa.alertsAddress(lat, lon), every = every) }
            val seen = async { ask(links.stations, every = maxOf(every, DAY)).first?.text?.let(Noaa::stationAddress)?.let { ask(it, every = every) } }
            val others = rest.await().first?.let { Sky.of(Json.parseOrText(it.text), time() / 1000.0, us) }
            val at = hourly.await()
            // A warning that can't be read again may be over.
            at.first?.let { kept -> Noaa.of(kept.text, daily.await().first?.text, grid.await().first?.text, seen.await()?.first?.text, alerts.await().takeIf { it.second == null }?.first?.text, links.zone, others, time() / 1000.0, us)?.let { (it to kept.at) to at.second } }
        }
        if (noaa != null && noaa.second == null) return@coroutineScope noaa
        val (kept, problem) = rest.await()
        val open = kept?.let { Sky.of(Json.parseOrText(it.text), time() / 1000.0, us)?.let { sky -> sky to it.at } }
        // Whichever is newer, when NOAA can't be reached.
        if (noaa != null && (open == null || noaa.first.second >= open.second)) noaa else open to (problem ?: "It can't be read".takeIf { open == null })
    }

    // ---- The house and scripts ----

    private fun houseOf(now: HouseNow, asks: String?, clock: Value): Value {
        val things = now.things.values.filter { asks == null || it.id == asks || it.id.startsWith("$asks.") || it.kind.name.equals(asks, true) }.mapNotNull { now.shown(it.id) }.sortedBy { it.name }
        val rooms = now.rooms.associate { it.id to it.name }
        val all = things.map { thingOf(it, rooms[it.room]) }
        val at = if (now.live) clock else now.seen?.let { Num((it / 1000).toDouble()) } ?: Null
        return Obj(mapOf("allowed" to bool(now.reach != Reach.None), "there" to bool(now.things.isNotEmpty()), "at" to at, "error" to if (now.old) Str("The house can't be reached") else Null, "live" to bool(now.live), "things" to Lst(all), "thing" to (all.firstOrNull() ?: Null)))
    }
    private fun thingOf(t: Thing, room: String?): Value {
        fun n(v: Number?): Value = v?.let { Num(it.toDouble()) } ?: Null
        return Obj(mapOf("id" to Str(t.id), "name" to Str(t.name), "kind" to Str(t.kind.name.lowercase()), "room" to (room?.let(::Str) ?: Null), "answers" to bool(t.answers), "state" to if (t.answers) Json.parseOrText(t.state).let { if (it is Num) it else Str(t.state) } else Null, "on" to if (t.answers) bool(t.on) else Null,
            "bright" to n(t.bright), "warm" to n(t.warm), "goal" to n(t.goal), "position" to n(t.position), "unit" to (t.unit?.let(::Str) ?: Null)))
    }

    /** What a script printed, as a tile reads it. */
    fun said(script: ScriptSaid, json: Boolean): Value = shape(script.at.takeIf { script.text != null }, true, script.problem, mapOf("data" to (script.text?.let { data(it, json) } ?: Null)))
    // ---- What is on the phone ----

    private fun s(v: String?): Value = v?.let(::Str) ?: Null
    private fun n(v: Double?): Value = v?.let(::Num) ?: Null
    private fun seconds(ms: Long): Value = Num(Math.floor(ms / 1000.0))
    private fun nowSeconds() = Math.floor(time() / 1000.0)

    private fun playingOf(allowed: Boolean, p: Playing?): Value = shape(if (allowed && p != null) nowSeconds() else null, allowed, more = mapOf(
        "playing" to bool(p?.playing == true), "title" to s(p?.title), "artist" to s(p?.artist), "album" to s(p?.album), "app" to s(p?.app), "art" to s(p?.art), "position" to n(p?.position), "length" to n(p?.length), "canSeek" to bool(p?.canSeek == true), "speed" to n(p?.speed)))
    /** With the access there is always an answer, also when that is an empty list. */
    private fun notesOf(allowed: Boolean, connected: Boolean, notes: List<Note>): Value = shape(if (allowed && connected) nowSeconds() else null, allowed, more = mapOf("items" to Lst(notes.take(50).map { note ->
        Obj(mapOf("key" to Str(note.key), "app" to Str(note.app), "title" to s(note.title), "text" to s(note.text), "hidden" to bool(note.hidden), "at" to seconds(note.at), "canClear" to bool(note.canClear), "canReply" to bool(note.canReply), "buttons" to Lst(note.buttons.map(::Str))))
    })))
    private fun chatsOf(allowed: Boolean, chats: List<Chat>): Value = shape(if (allowed && chats.isNotEmpty()) chats[0].messages.last().time / 1000.0 else null, allowed, more = mapOf("chats" to Lst(chats.map { chat ->
        fun message(m: Message) = mapOf("from" to s(m.sender.ifEmpty { null }), "text" to Str(m.text), "at" to seconds(m.time), "mine" to bool(m.outgoing))
        Obj(mapOf("id" to Str(chat.id), "name" to Str(chat.name), "app" to Str(chat.app), "group" to bool(chat.group), "showing" to bool(chat.note != null), "canReply" to bool(chat.canReply), "messages" to Lst(chat.messages.map { Obj(message(it)) })) + message(chat.messages.last()))
    })))

    private fun script(name: String, json: Boolean): Flow<Value> = flow {
        val key = "script:$name"
        fun tell(kept: Kept?, problem: String?) = shape(kept?.at, true, problem, mapOf("data" to (kept?.let { data(it.text, json) } ?: Null)))
        emit(tell(kept(key), null))
        while (true) {
            val forced = since
            val said = (mac.reach("GET", "/v1/scripts/$name?look=true" + if (time() - forced < 2_000) "&now=true" else "") as? Answer.Ok)?.readOrNull<ScriptSaid>()
            if (said?.at != null && said.text != null) keep(key, Kept(said.at, said.text))
            emit(tell(kept(key), if (said == null) "The Mac can't be reached" else said.problem))
            // While it runs for the first time there is nothing yet, and it is done soon.
            withTimeoutOrNull(if (said?.at == null && said?.problem == null) 3_000 else (said?.every ?: 60.0).toLong().coerceIn(5, 3600) * 1000) { again.first() }
        }
    }

    /** What an MCP server or an API answered. The Mac asks it, because the key is there. [asks] is what the tile worked out: a name, what to ask, and values. */
    private fun from(asks: String, every: Double, json: Boolean): Flow<Value> = flow {
        val key = "from:$asks"
        val (name, body) = wire.parseToJsonElement(asks).jsonObject.let { it.getValue("name").jsonPrimitive.content to JsonObject(it - "name" + ("every" to JsonPrimitive(every.toInt()))) }
        fun tell(kept: Kept?, problem: String?, allowed: Boolean = true) = shape(kept?.at, allowed, problem, mapOf("data" to (kept?.let { data(it.text, json) } ?: Null)))
        emit(tell(kept(key), null))
        while (true) {
            val answer = mac.reach("POST", "/v1/connections/${android.net.Uri.encode(name)}/read", if (time() - since < 2_000) JsonObject(body + ("now" to JsonPrimitive(true))) else body)
            val said = (answer as? Answer.Ok)?.readOrNull<ScriptSaid>()
            if (said?.at != null && said.text != null) keep(key, Kept(said.at, said.text))
            // Removed or switched off: the launcher says it under the tile, and what was there stays.
            val gone = (answer as? Answer.Refused)?.takeIf { it.status == 404 || it.status == 403 }
            emit(tell(kept(key), if (gone != null) gone.why.message.ifEmpty { "$name isn't connected." } else if (said == null) (answer as? Answer.Refused)?.why?.message?.ifEmpty { null } ?: "The Mac can't be reached" else said.problem, gone == null))
            withTimeoutOrNull((if (said == null || said.problem != null) 60.0 else every).toLong().coerceIn(30, 3600) * 1000) { again.first() }
        }
    }

    // ---- Pictures ----

    private val pictures = object : LruCache<String, ImageBitmap>(24_000_000) { override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4 }
    /** One that a script printed, as "data:image/jpeg;base64,...". */
    private suspend fun printed(address: String): ImageBitmap? = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
        val key = "data:${address.length}:${address.hashCode()}"
        pictures[key] ?: runCatching { android.util.Base64.decode(address.substringAfter(";base64,"), android.util.Base64.DEFAULT).let { BitmapFactory.decodeByteArray(it, 0, it.size) }?.asImageBitmap() }.getOrNull()?.also { pictures.put(key, it) }
    }
    suspend fun picture(url: String): ImageBitmap? = if (url.startsWith("media:")) around.player.art(url) else if (url.startsWith("data:image/")) printed(url) else pictures[url] ?: kotlinx.coroutines.withContext(io) {
        runCatching {
            http.newCall(Request.Builder().url(url).build()).execute().use { said ->
                if (!said.isSuccessful || said.body.source().request(MOST * 4 + 1)) return@runCatching null
                val bytes = said.body.bytes()
                val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }.also { BitmapFactory.decodeByteArray(bytes, 0, bytes.size, it) }
                var smaller = 1; while (maxOf(size.outWidth, size.outHeight) / smaller > 1600) smaller *= 2
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = smaller })?.asImageBitmap()
            }
        }.getOrNull()?.also { pictures.put(url, it) }
    }

    private companion object {
        const val MOST = 4_000_000L
        const val FILES = 200
        const val PLACE = "place"
        const val DAY = 86_400.0
        /** However old it is. */
        const val ALWAYS = 1e12
        /** NOAA wants to know which app is asking. */
        const val AGENT = "PiLauncher/1 (github.com/ryderdavid/pi-launcher)"
    }
}
