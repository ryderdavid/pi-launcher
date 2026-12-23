package com.ryderdavid.pilauncher.pi

import androidx.compose.runtime.Immutable
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.roundToInt

/** How this phone reaches the house by itself. It comes from the Mac and is kept encrypted. */
@Serializable
data class Access(val url: String, val key: String, /** The Mac is set to look only, and so is this phone. */ val lookOnly: Boolean = false, /** Plain switches that are really lights. */ val lights: List<String> = emptyList(), /** The owner's floor plan, when they gave one. */ val plan: List<Spot> = emptyList())
/** Where a room is on the floor plan, in squares of any size. */
@Immutable @Serializable
data class Spot(val room: String, val x: Float, val y: Float, val w: Float, val h: Float)

enum class Kind { Light, Switch, Fan, Lock, Door, Blind, Heat, Scene, Script, Sensor }

@Immutable @Serializable
data class HouseRoom(val id: String, val name: String, val floor: String? = null, val level: Int = 99)

/** One thing in the house, as Home Assistant last said it was. */
@Immutable @Serializable
data class Thing(
    val id: String, val name: String, val kind: Kind, val room: String? = null, val state: String = "", /** Percent. */ val bright: Int? = null, val dims: Boolean = false,
    /** Heating: how warm it is, how warm it should be, and the limits of the device. */ val warm: Double? = null, val goal: Double? = null, val least: Double = 45.0, val most: Double = 95.0, val step: Double = 1.0, val doing: String? = null,
    val sort: String? = null, val unit: String? = null, val position: Int? = null, /** What it stands for: a scene's or group's own things. */ val parts: List<String> = emptyList(),
) {
    val answers get() = state != "unavailable" && (state != "unknown" || kind == Kind.Scene || kind == Kind.Script)
    val on get() = when (kind) { Kind.Lock -> state == "locked"; Kind.Door, Kind.Blind -> state != "closed"; Kind.Heat -> state != "off"; else -> state == "on" }
    val group get() = kind == Kind.Light && parts.isNotEmpty()
}

enum class Reach { /** No house is connected on the Mac. */ None, Coming, Live, /** Can't be reached now. */ Away, /** Home Assistant no longer takes the key. */ Refused }

/** What the owner just asked of a thing. It shows at once, until the thing itself says how it is. */
@Immutable
data class Want(val state: String? = null, val bright: Int? = null, val goal: Double? = null, val position: Int? = null, val n: Int = 0)

@Immutable
data class HouseNow(val reach: Reach = Reach.None, val seen: Long? = null, val rooms: List<HouseRoom> = emptyList(), val things: Map<String, Thing> = emptyMap(), val wants: Map<String, Want> = emptyMap(), val lookOnly: Boolean = false, val sky: Sky? = null, val plan: List<Spot> = emptyList()) {
    val live get() = reach == Reach.Live
    /** Known not to be from now. */
    val old get() = reach == Reach.Away || reach == Reach.Refused
    /** As it should look now. Locks and doors never look done before they are. */
    fun shown(id: String): Thing? = things[id]?.let { t ->
        val want = wants[id]
        if (want == null || t.kind == Kind.Lock || t.kind == Kind.Door) t
        else t.copy(state = want.state ?: t.state, bright = want.bright ?: if (want.state == "off") null else t.bright, goal = want.goal ?: t.goal, position = want.position ?: t.position)
    }
    fun moving(id: String): Boolean = id in wants || things[id]?.state in MOVING
    /** Lights that stand for themselves, by room. A group would only count them twice. */
    fun lights(room: String): List<Thing> = things.values.filter { it.room == room && it.kind == Kind.Light && !it.group && it.answers }.mapNotNull { shown(it.id) }
    fun of(kind: Kind): List<Thing> = things.values.filter { it.kind == kind && it.answers }.mapNotNull { shown(it.id) }.sortedBy { it.name }
}
internal val MOVING = setOf("locking", "unlocking", "opening", "closing")

/** The weather as Home Assistant has it. */
@Immutable @Serializable
data class Sky(val state: String, val warm: Double? = null, val dew: Double? = null, val damp: Double? = null, val cloud: Double? = null, val wind: Double? = null, val windUnit: String? = null) {
    val name get() = when (state) {
        "clear-night", "sunny" -> "Clear"; "partlycloudy" -> "Some cloud"; "cloudy" -> "Cloudy"; "fog" -> "Fog"; "rainy", "pouring" -> "Rain"; "snowy", "snowy-rainy" -> "Snow"; "hail" -> "Hail"
        "lightning", "lightning-rainy" -> "Thunderstorm"; "windy", "windy-variant" -> "Windy"; else -> "Unusual weather"
    }
    val short get() = name + (warm?.let { ", ${it.roundToInt()}°" } ?: "")
    val long get() = listOfNotNull(short, cloud?.let { "${it.roundToInt()}% cloud" }, dew?.let { "dew point ${it.roundToInt()}°" } ?: damp?.let { "${it.roundToInt()}% humidity" }, wind?.let { "wind ${it.roundToInt()}" + (windUnit?.let { u -> " $u" } ?: "") }).joinToString(", ")
}

/** What something was at one moment. */
@Immutable data class Past(val at: Long, val value: Double)

@Immutable @Serializable
data class Change(val id: String, val state: String? = null, val brightness: Int? = null, val temperature: Double? = null)
@Immutable @Serializable
data class Planned(val at: Long, val title: String, val from: String = "house", val maybe: Boolean = false, val changes: List<Change> = emptyList())
/** What the house will do by itself until morning, as the Mac read it. */
@Immutable @Serializable
data class Evening(val from: Long = 0, val to: Long = 0, val planned: List<Planned> = emptyList())

@Serializable
private data class Snapshot(val at: Long, val rooms: List<HouseRoom>, val things: List<Thing>)

/**
 * Whether the key may be sent to this address. Over https any name will do, because the other end has to prove who it is. Without it, only
 * this phone itself or a Tailscale address counts, and only while the VPN is up: Tailscale encrypts what goes there, and nobody on the same
 * Wi-Fi can pretend to be it.
 */
class SafeWay(private val vpn: () -> Boolean) {
    fun allows(url: String): Boolean = url.toHttpUrlOrNull()?.let { it.isHttps || sealed(it.host) } ?: false
    fun dns(https: Boolean) = if (https) Dns.SYSTEM else object : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            if (hostname in HERE) return Dns.SYSTEM.lookup(hostname)
            if (!vpn()) throw UnknownHostException("Tailscale is off")
            return Dns.SYSTEM.lookup(hostname).filter(::ours).ifEmpty { throw UnknownHostException("Not a Tailscale address") }
        }
    }
    companion object {
        private val HERE = setOf("127.0.0.1", "localhost")
        /** What is sent there never travels in the open. */
        fun sealed(host: String) = host in HERE || host.endsWith(".ts.net")
        /** Tailscale's own ranges: 100.64.0.0/10 and fd7a:115c:a1e0::/48. */
        fun ours(address: InetAddress): Boolean = address.address.map { it.toInt() and 0xff }.let { b -> if (b.size == 4) b[0] == 100 && b[1] in 64..127 else b.take(6) == listOf(0xfd, 0x7a, 0x11, 0x5c, 0xa1, 0xe0) }
    }
}

/**
 * The house, straight from Home Assistant, so lights and locks work with the Mac off. The owner's taps go through here and nowhere else.
 * What Pi does goes through the Mac.
 */
class House(
    private val scope: CoroutineScope, private val store: Store, private val mac: Mac, private val secret: Secret, private val fingerprint: Fingerprint, http: OkHttpClient = OkHttpClient(), private val way: SafeWay = SafeWay { false },
    private val io: CoroutineDispatcher = Dispatchers.IO, private val time: () -> Long = System::currentTimeMillis,
) {
    private val http = http.newBuilder().connectTimeout(6, TimeUnit.SECONDS).pingInterval(15, TimeUnit.SECONDS).followRedirects(false).followSslRedirects(false).build()
    private var access: Access? = secret.load()?.let { runCatching { wire.decodeFromString<Access>(it) }.getOrNull() }
    private val state = MutableStateFlow(store[KEPT]?.let { runCatching { wire.decodeFromString<Snapshot>(it) }.getOrNull() }.let { kept ->
        HouseNow(if (access == null) Reach.None else Reach.Coming, kept?.at, kept?.rooms.orEmpty(), kept?.things.orEmpty().associateBy { it.id }, lookOnly = access?.lookOnly == true, plan = access?.plan.orEmpty())
    })
    val now: StateFlow<HouseNow> = state
    private val night = MutableStateFlow(store[EVENING]?.let { runCatching { wire.decodeFromString<Evening>(it) }.getOrNull() })
    val evening: StateFlow<Evening?> = night

    init { mac.onForget { forget() } }

    private fun forget() {
        access = null
        secret.forget()
        following?.cancel(); following = null
        // Whoever is looking keeps looking: the next Mac may know a house too.
        state.value = HouseNow(); night.value = null
    }

    // ---- Following ----

    private var wanted = false
    private var asking: Job? = null
    private var following: Job? = null

    /** While the home screen is in front. */
    fun follow() {
        wanted = true
        if (asking?.isActive != true) asking = scope.launch { mac.now.map { mac.paired.takeIf { _ -> it.contact == Contact.Good } }.distinctUntilChanged { was, now -> was === now }.collect { if (it != null) askMac() } }
        connect()
    }
    fun rest() { wanted = false; asking?.cancel(); asking = null; following?.cancel(); following = null; keep(); state.update { if (it.reach == Reach.Live) it.copy(reach = Reach.Coming, wants = emptyMap()) else it } }
    /** The network changed: don't wait for the next try. */
    fun hurry() { if (wanted && state.value.reach != Reach.Live) { following?.cancel(); following = null; connect() } }

    /** Where the house is, and whether it may be touched. The Mac may have changed its mind since. */
    private suspend fun askMac() {
        val link = mac.paired ?: return
        when (val answer = mac.reach("GET", "/v1/house/access")) {
            is Answer.Ok -> {
                val got = runCatching { answer.read<Access>() }.getOrNull()?.takeIf { way.allows(it.url) } ?: return
                if (mac.paired !== link) return
                val moved = got.url != access?.url || got.key != access?.key
                if (got != access) withContext(io) { secret.save(wire.encodeToString(got)) }
                access = got
                state.update { it.copy(lookOnly = got.lookOnly, plan = got.plan, reach = if (it.reach == Reach.None) Reach.Coming else it.reach) }
                if (moved) { following?.cancel(); following = null }
                if (wanted) connect()
            }
            is Answer.Refused -> if (answer.why.code == "no_house" && access != null) { store[KEPT] = ""; forget() }
            Answer.Unreachable, null -> {}
        }
        lookAhead()
    }
    suspend fun lookAhead() {
        if (access == null) return
        val answer = mac.reach("GET", "/v1/house/evening") as? Answer.Ok ?: return
        val got = runCatching { answer.read<Evening>() }.getOrNull() ?: return
        if (mac.paired == null) return
        store[EVENING] = answer.text
        night.value = got
    }

    private fun connect() {
        val to = access ?: return
        if (following?.isActive == true) return
        following = scope.launch {
            var failed = 0
            while (true) {
                if (state.value.reach != Reach.Live && failed == 0) state.update { it.copy(reach = Reach.Coming) }
                val end = withContext(io) { Session(to).run() }
                keep()
                state.update { it.copy(reach = if (end == End.Refused) Reach.Refused else Reach.Away, wants = emptyMap()) }
                if (end == End.Refused) return@launch
                failed = if (end == End.Dropped) 1 else failed + 1
                delay(PAUSES[minOf(failed, PAUSES.lastIndex)])
            }
        }
    }
    private fun keep() {
        val it = state.value
        if (it.seen != null && access != null && it.things.isNotEmpty()) store[KEPT] = wire.encodeToString(Snapshot(it.seen, it.rooms, it.things.values.toList()))
    }

    private enum class End { /** Never got through. */ Away, /** It worked, and then the line broke. */ Dropped, Refused }
    @Volatile private var session: Session? = null

    /** One line to Home Assistant, from hello to the end. */
    private inner class Session(private val to: Access) {
        private val inbox = Channel<JsonObject>(Channel.UNLIMITED)
        private lateinit var socket: WebSocket
        private var next = 100
        private val answers = java.util.concurrent.ConcurrentHashMap<Int, CompletableDeferred<String?>>()
        private val told = java.util.concurrent.ConcurrentHashMap<Int, CompletableDeferred<JsonElement?>>()
        private val raw = HashMap<String, Pair<String, JsonObject>>()
        private var rooms = emptyList<HouseRoom>()
        private var roomOf = emptyMap<String, String>()
        private var left = emptySet<String>()
        private var live = false

        suspend fun run(): End {
            val url = to.url.toHttpUrlOrNull()?.newBuilder()?.addPathSegments("api/websocket")?.build() ?: return End.Away
            if (!way.allows(to.url)) return End.Away
            val request = Request.Builder().url(url).build()
            socket = http.newBuilder().dns(way.dns(url.isHttps)).build().newWebSocket(request, object : WebSocketListener() {
                override fun onMessage(webSocket: WebSocket, text: String) { runCatching { wire.parseToJsonElement(text) }.getOrNull()?.let { said -> if (said is JsonArray) said.forEach { inbox.trySend(it as JsonObject) } else inbox.trySend(said as JsonObject) } }
                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) { inbox.close() }
                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) { webSocket.cancel(); inbox.close() }
                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) { inbox.close() }
            })
            try {
                // A host that takes the call and then says nothing is no use either.
                val first = withTimeoutOrNull(HELLO) { hello() } ?: return End.Away
                if (!first) return End.Refused
                for (said in inbox) hear(said)
                return if (live) End.Dropped else End.Away
            } finally {
                if (session === this) session = null
                socket.cancel()
                answers.values.forEach { it.complete(DROPPED) }
                told.values.forEach { it.complete(null) }
            }
        }
        private suspend fun hello(): Boolean? {
            for (said in inbox) when (said.text("type")) {
                "auth_required" -> socket.send(buildJsonObject { put("type", "auth"); put("access_token", to.key) }.toString())
                "auth_invalid" -> return false
                "auth_ok" -> {
                    listOf("config/area_registry/list", "config/floor_registry/list", "config/device_registry/list", "config/entity_registry/list_for_display").forEachIndexed { i, type -> socket.send(buildJsonObject { put("id", i + 1); put("type", type) }.toString()) }
                    socket.send(buildJsonObject { put("id", 5); put("type", "subscribe_entities") }.toString())
                    return true
                }
            }
            return null
        }

        private val lists = HashMap<Int, JsonElement?>()
        private fun hear(said: JsonObject) {
            val id = said["id"]?.let { (it as? JsonPrimitive)?.intOrNull }
            when (said.text("type")) {
                "result" -> if (id != null && id < 5) { lists[id] = said["result"]; if (lists.size == 4) { place(); show(raw.keys) } } else told.remove(id)?.complete(said["result"]) ?: answers.remove(id)?.complete(if ((said["success"] as? JsonPrimitive)?.booleanOrNull == true) null else REFUSED)
                "event" -> {
                    val event = said["event"] as? JsonObject ?: return
                    val changed = HashSet<String>()
                    (event["a"] as? JsonObject)?.forEach { (thing, it) -> val now = it as JsonObject; raw[thing] = (now.text("s") ?: "") to (now["a"] as? JsonObject ?: EMPTY); changed += thing }
                    (event["c"] as? JsonObject)?.forEach { (thing, it) ->
                        val was = raw[thing] ?: return@forEach
                        val more = (it as JsonObject)["+"] as? JsonObject
                        val less = ((it["-"] as? JsonObject)?.get("a") as? JsonArray).orEmpty().mapNotNull { a -> (a as? JsonPrimitive)?.contentOrNull }.toSet()
                        raw[thing] = (more?.text("s") ?: was.first) to JsonObject(was.second.filterKeys { a -> a !in less } + (more?.get("a") as? JsonObject).orEmpty())
                        changed += thing
                    }
                    (event["r"] as? JsonArray)?.forEach { it -> (it as? JsonPrimitive)?.contentOrNull?.let { thing -> raw.remove(thing); changed += thing } }
                    if (lists.size == 4) show(changed)
                }
            }
        }
        private fun place() {
            val floors = list(2).associateBy { it.text("floor_id") }
            rooms = list(1).mapNotNull { a -> floors[a.text("floor_id")].let { f -> HouseRoom(a.text("area_id") ?: return@mapNotNull null, a.text("name") ?: "", f?.text("name"), f?.int("level") ?: 99) } }.sortedBy { it.level }
            val devices = list(3).mapNotNull { d -> d.text("area_id")?.let { (d.text("id") ?: "") to it } }.toMap()
            val things = ((lists[4] as? JsonObject)?.get("entities") as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
            roomOf = things.mapNotNull { e -> (e.text("ai") ?: devices[e.text("di")])?.let { (e.text("ei") ?: "") to it } }.toMap()
            left = things.filter { "ec" in it || (it["hb"] as? JsonPrimitive)?.booleanOrNull == true }.mapNotNull { it.text("ei") }.toSet()
        }
        private fun list(n: Int) = (lists[n] as? JsonArray).orEmpty().filterIsInstance<JsonObject>()

        private fun show(changed: Collection<String>) {
            if (!live && raw.isEmpty()) return
            if (!live || changed.any { it.startsWith("weather.") }) raw.keys.filter { it.startsWith("weather.") && raw.getValue(it).first !in setOf("unavailable", "unknown") }.minOrNull().let { id ->
                val sky = id?.let { raw.getValue(it) }?.let { (s, a) -> Sky(s, a.number("temperature"), a.number("dew_point"), a.number("humidity"), a.number("cloud_coverage"), a.number("wind_speed"), a.text("wind_speed_unit")) }
                state.update { it.copy(sky = sky) }
            }
            val fresh = changed.associateWith { id -> raw[id]?.let { (s, a) -> if (id in left) null else thingOf(id, s, a, roomOf[id], to.lights) } }
            // Most of what a house says is about things nobody looks at here.
            if (live && fresh.keys.none { it in state.value.things } && fresh.values.all { it == null }) return
            val first = !live
            live = true
            session = this
            state.update { was ->
                val things = if (first) HashMap() else HashMap(was.things)
                fresh.forEach { (id, t) -> if (t == null) things.remove(id) else things[id] = t }
                // It is as the owner wanted, so their wish has done its work.
                was.copy(reach = Reach.Live, seen = time(), rooms = rooms, things = things, wants = if (first) emptyMap() else was.wants.filter { (id, want) -> things[id]?.let { !came(it, want) } ?: false })
            }
        }

        /** Asks for something to read. Null when nothing came. */
        suspend fun read(type: String, fill: JsonObjectBuilder.() -> Unit): JsonElement? {
            val answer = CompletableDeferred<JsonElement?>()
            val id = synchronized(answers) { next++ }
            told[id] = answer
            if (!socket.send(buildJsonObject { put("id", id); put("type", type); fill() }.toString())) { told.remove(id); return null }
            return withTimeoutOrNull(ANSWER) { answer.await() }.also { told.remove(id) }
        }

        /** Null when Home Assistant took it. Otherwise why not. */
        suspend fun call(domain: String, service: String, ids: List<String>, data: JsonObject): String? {
            val answer = CompletableDeferred<String?>()
            val id = synchronized(answers) { next++ }
            answers[id] = answer
            val sent = socket.send(buildJsonObject {
                put("id", id); put("type", "call_service"); put("domain", domain); put("service", service); put("service_data", data)
                putJsonObject("target") { put("entity_id", JsonArray(ids.map(::JsonPrimitive))) }
            }.toString())
            if (!sent) { answers.remove(id); return DROPPED }
            return withTimeoutOrNull(ANSWER) { answer.await() ?: "" }?.ifEmpty { null } ?: if (answer.isCompleted) answer.await() else SILENT
        }
    }

    // ---- Looking back ----

    /** How something was over the last day, evenly spaced and oldest first. Null when it can't be read now. */
    suspend fun lastDay(id: String): List<Past>? {
        val line = session ?: return null
        val heat = state.value.things[id]?.kind == Kind.Heat
        val to = time(); val from = to - DAY
        val got = withContext(io) {
            line.read("history/history_during_period") {
                put("start_time", java.time.Instant.ofEpochMilli(from).toString()); put("end_time", java.time.Instant.ofEpochMilli(to).toString())
                put("entity_ids", JsonArray(listOf(JsonPrimitive(id)))); put("minimal_response", !heat); put("no_attributes", !heat); put("significant_changes_only", false)
            }
        } as? JsonObject ?: return null
        val rows = (got[id] as? JsonArray).orEmpty().filterIsInstance<JsonObject>().mapNotNull { row ->
            val value = if (heat) (row["a"] as? JsonObject)?.number("current_temperature") else row.text("s")?.toDoubleOrNull()
            // Home Assistant leaves out when it was changed if that is when it was updated.
            (row.number("lu") ?: row.number("lc"))?.let { at -> value?.let { Past((at * 1000).toLong(), it) } }
        }.sortedBy { it.at }
        if (rows.isEmpty()) return emptyList()
        var next = 0
        var value: Double? = null
        return (0..STEPS).mapNotNull { step ->
            val at = from + DAY * step / STEPS
            while (next < rows.size && rows[next].at <= at) value = rows[next++].value
            value?.let { Past(at, it) }
        }
    }

    // ---- The owner's taps ----

    private var count = 0

    /**
     * Shows it at once, sends it, and takes it back with a reason when the thing doesn't follow. This is the only place on the phone from
     * which anything in the house is changed.
     */
    private fun send(ids: List<String>, name: String, domain: String, service: String, data: JsonObject = EMPTY, want: Want? = null, wait: Long = PATIENCE, after: () -> Unit = {}) {
        val now = state.value
        if (now.lookOnly) return mac.notice(Notice(LOOK_ONLY))
        val line = session
        if (!now.live || line == null) return mac.notice(Notice("Your house can't be reached right now."))
        if (ids.isEmpty()) return
        val n = ++count
        if (want != null) state.update { it.copy(wants = it.wants + ids.map { id -> id to want.copy(n = n) }) }
        scope.launch {
            val until = time() + wait
            val said = withContext(io) { line.call(domain, service, ids, data) }
            fun waiting() = state.value.wants.filter { (id, w) -> id in ids && w.n == n }.keys
            fun back(why: String) { state.update { it.copy(wants = it.wants.filterNot { (id, w) -> id in ids && w.n == n }) }; mac.notice(Notice(why)) }
            when (said) {
                null -> {
                    if (want == null) return@launch after()
                    withTimeoutOrNull((until - time()).coerceAtLeast(200)) { state.first { now -> now.wants.none { (id, w) -> id in ids && w.n == n } } }
                    if (!state.value.live) return@launch back("The line to your house dropped, so check whether $name did it.")
                    val late = waiting()
                    if (late.isEmpty()) return@launch after()
                    // On, but not quite as bright as asked, is not worth a word.
                    if (late.all { id -> want.state != null && state.value.things[id]?.state == want.state }) return@launch state.update { it.copy(wants = it.wants - late) }
                    back(if (late.size == 1 || ids.size == 1) "${state.value.things[late.first()]?.name ?: name} didn't answer." else "${late.size} of ${ids.size} things in $name didn't answer.")
                }
                REFUSED -> back("$name didn't accept that.")
                SILENT -> back("$name didn't answer.")
                else -> back("The line to your house dropped, so check whether $name did it.")
            }
        }
    }
    private fun domain(id: String) = id.substringBefore('.')

    /** A plain switch that is a light doesn't listen to what is said to lights. */
    private fun together(lights: List<Thing>) = if (lights.all { domain(it.id) == "light" }) "light" else "homeassistant"

    fun flip(thing: Thing, on: Boolean = !thing.on) {
        val undo = { state.value.things[thing.id]?.let { flip(it, !on) }; Unit }
        // Something that has to stay on may be behind a plain switch, so there is a way back on screen.
        val after = if (thing.kind == Kind.Switch && !on) ({ mac.notice(Notice("${thing.name} is off", "Turn on") { undo() }) }) else ({})
        send(listOf(thing.id), thing.name, domain(thing.id), if (on) "turn_on" else "turn_off", want = Want(if (on) "on" else "off"), after = after)
    }
    fun dim(light: Thing, percent: Int) = if (percent <= 0) flip(light, false) else send(listOf(light.id), light.name, "light", "turn_on", buildJsonObject { put("brightness_pct", percent.coerceIn(1, 100)) }, Want("on", percent.coerceIn(1, 100)))

    /** All lights of a room. On again brings back the ones that were on. */
    fun flip(room: HouseRoom) {
        val lights = state.value.lights(room.id)
        val on = lights.filter { it.on }
        if (on.isNotEmpty()) {
            store["$WERE${room.id}"] = on.joinToString(",") { it.id }
            send(on.map { it.id }, room.name, together(on), "turn_off", want = Want("off"))
        } else {
            val were = store["$WERE${room.id}"]?.split(',').orEmpty().toSet()
            lights.filter { it.id in were }.ifEmpty { lights }.let { send(it.map { t -> t.id }, room.name, together(it), "turn_on", want = Want("on")) }
        }
    }
    /** Turns off every light that is on, and says which those were. */
    fun allDark(): List<String> {
        val on = state.value.things.values.filter { it.kind == Kind.Light && !it.group && it.answers }.mapNotNull { state.value.shown(it.id) }.filter { it.on }
        if (on.isEmpty()) return emptyList()
        send(on.map { it.id }, "Your house", together(on), "turn_off", want = Want("off"))
        return if (state.value.lookOnly || !state.value.live) emptyList() else on.map { it.id }
    }
    fun lightAgain(ids: List<String>) = state.value.things.values.filter { it.id in ids && it.answers }.let { if (it.isNotEmpty()) send(it.map { t -> t.id }, "Your house", together(it), "turn_on", want = Want("on")) }
    fun run(scene: Thing) = send(listOf(scene.id), scene.name, domain(scene.id), "turn_on", after = { mac.notice(Notice(scene.name)) })
    private var warming: Job? = null
    /** Several taps in a row are one change. */
    fun heat(thing: Thing, to: Double) {
        if (state.value.lookOnly) return mac.notice(Notice(LOOK_ONLY))
        if (!state.value.live) return
        val goal = to.coerceIn(thing.least, thing.most)
        state.update { it.copy(wants = it.wants + (thing.id to Want(goal = goal, n = ++count))) }
        warming?.cancel()
        warming = scope.launch { delay(700); send(listOf(thing.id), thing.name, "climate", "set_temperature", buildJsonObject { put("temperature", goal) }, Want(goal = goal)) }
    }
    /** Locking and closing need no question. */
    fun shut(thing: Thing) = if (thing.kind == Kind.Lock) send(listOf(thing.id), thing.name, "lock", "lock", want = Want("locked"), wait = SLOW) else send(listOf(thing.id), thing.name, "cover", "close_cover", want = Want("closed"), wait = SLOWER)
    /** Unlocking a lock and opening a door need the owner's fingerprint, every time. */
    suspend fun open(thing: Thing) {
        if (state.value.lookOnly) return mac.notice(Notice(LOOK_ONLY))
        if (!state.value.live) return mac.notice(Notice("Your house can't be reached right now."))
        val lock = thing.kind == Kind.Lock
        try {
            fingerprint.sign(mac.paired?.proof, "pi-launcher:house\n${thing.id}\n${time()}", if (lock) "Unlock ${thing.name}" else "Open ${thing.name}") ?: return
        } catch (_: NoFingerprint) {
            return mac.notice(Notice("This needs a fingerprint this phone set up while connecting. Add your fingerprint in Android's settings, then connect to your Mac again.", lasts = 12_000))
        }
        // Android's own window may have been in front, and the line rests then.
        withTimeoutOrNull(PATIENCE) { state.first { it.live } }
        if (lock) send(listOf(thing.id), thing.name, "lock", "unlock", want = Want("unlocked"), wait = SLOW) else send(listOf(thing.id), thing.name, "cover", "open_cover", want = Want("open"), wait = SLOWER)
    }
    /** A blind is only cloth, so it moves both ways without a question. */
    fun blind(thing: Thing, open: Boolean) = send(listOf(thing.id), thing.name, "cover", if (open) "open_cover" else "close_cover", want = Want(if (open) "open" else "closed"), wait = SLOWER)

    companion object {
        private const val KEPT = "house"
        private const val EVENING = "evening"
        private const val WERE = "were:"
        private const val DROPPED = "dropped"
        private const val REFUSED = "refused"
        private const val SILENT = "silent"
        private const val HELLO = 10_000L
        private const val ANSWER = 8_000L
        const val PATIENCE = 3_000L
        private const val SLOW = 15_000L
        private const val SLOWER = 40_000L
        private const val DAY = 86_400_000L
        private const val STEPS = 48
        private val PAUSES = longArrayOf(500, 1_000, 3_000, 10_000, 30_000)
        private val EMPTY = JsonObject(emptyMap())
        const val LOOK_ONLY = "Pi is set to look only, so nothing in the house changes. Run \"pi-launcher hands-off off\" on your Mac to use it."

        private fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull
        private fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull
        private fun JsonObject.number(key: String): Double? = (this[key] as? JsonPrimitive)?.doubleOrNull

        private fun came(thing: Thing, want: Want): Boolean = (want.state == null || thing.state == want.state) && (want.bright == null || abs((thing.bright ?: -99) - want.bright) <= 2) && (want.goal == null || thing.goal == want.goal) && (want.position == null || abs((thing.position ?: -99) - want.position) <= 5)

        private val DOORS = setOf("garage", "gate", "door")
        private val TELLING = setOf("temperature", "humidity", "power", "door", "window", "garage_door", "opening", "motion", "presence", "occupancy", "moisture", "smoke", "gas", "carbon_monoxide")
        /** The Mac sorts things the same way, in sources/house.ts. */
        internal fun kindOf(id: String, attributes: JsonObject, lights: List<String>): Kind? = when (id.substringBefore('.')) {
            "light" -> Kind.Light
            "switch", "input_boolean" -> if (id in lights) Kind.Light else Kind.Switch
            "fan" -> Kind.Fan
            "lock" -> Kind.Lock
            // One that doesn't say what it is may be a door.
            "cover" -> attributes.text("device_class").let { if (it == null || it in DOORS) Kind.Door else Kind.Blind }
            "climate" -> Kind.Heat
            "scene" -> Kind.Scene
            "script" -> Kind.Script
            "sensor", "binary_sensor" -> if (attributes.text("device_class") in TELLING) Kind.Sensor else null
            else -> null
        }
        internal fun thingOf(id: String, state: String, a: JsonObject, room: String?, lights: List<String>): Thing? {
            val kind = kindOf(id, a, lights) ?: return null
            return Thing(
                id, a.text("friendly_name") ?: id.substringAfter('.').replace('_', ' ').replaceFirstChar(Char::uppercase), kind, room, state, bright = a.number("brightness")?.let { (it / 2.55).roundToInt() },
                dims = kind == Kind.Light && (a["supported_color_modes"] as? JsonArray).orEmpty().any { (it as? JsonPrimitive)?.contentOrNull !in setOf("onoff", null) },
                warm = a.number("current_temperature"), goal = a.number("temperature").takeIf { kind == Kind.Heat }, least = a.number("min_temp") ?: 45.0, most = a.number("max_temp") ?: 95.0, step = a.number("target_temp_step") ?: 1.0, doing = a.text("hvac_action"),
                sort = a.text("device_class"), unit = a.text("unit_of_measurement"), position = a.int("current_position"), parts = (a["entity_id"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull },
            )
        }
    }
}
