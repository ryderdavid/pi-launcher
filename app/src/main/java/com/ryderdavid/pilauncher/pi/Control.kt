package com.ryderdavid.pilauncher.pi

import androidx.compose.runtime.Immutable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job as Work
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.put
import java.util.UUID

/** When a job starts. Only what belongs to its [kind] counts: once, every, daily, request, sun or mail. */
@Immutable @Serializable
data class Plan(
    val kind: String = "request", val at: Long = 0, val minutes: Int = 60, val time: String = "07:00", val days: List<Int> = ALL, val event: String = "sunset", val offset: Int = 0,
    val from: String? = null, val about: List<String> = emptyList(),
) {
    /** The Mac takes only what belongs to the kind. */
    fun json(): JsonObject = buildJsonObject {
        put("kind", kind)
        when (kind) {
            "once" -> put("at", at)
            "every" -> put("minutes", minutes)
            "daily" -> { put("time", time); put("days", JsonArray(days.map(::JsonPrimitive))) }
            "sun" -> { put("event", event); put("offset", offset); put("days", JsonArray(days.map(::JsonPrimitive))) }
            "mail" -> { from?.let { put("from", it) }; put("about", JsonArray(about.map(::JsonPrimitive))) }
        }
    }
    companion object { val ALL = listOf(1, 2, 3, 4, 5, 6, 7) }
}

/** One time a job ran. */
@Immutable @Serializable
data class Ran(val id: String, val kind: String = "", val status: String = "", val result: String? = null, val reason: String? = null, val queuedAt: Long = 0, val endedAt: Long? = null, val card: String? = null, val items: List<Item> = emptyList()) {
    val going get() = status == "queued" || status == "running"
}

/** Something Pi does by itself. */
@Immutable @Serializable
data class Standing(
    val id: String, val title: String = "", val role: String = "pi", val prompt: String = "", val schedule: Plan = Plan(), val `when`: String = "", val enabled: Boolean = true, val nextDue: Long? = null,
    /** What it may do when nobody asked: look, ask or trust. */ val alone: String = "ask", val quiet: Boolean = false, /** Keeps a widget fresh. */ val widget: Boolean = false, val running: Boolean = false,
    /** Everything is paused, or its role is off. */ val resting: Boolean = false, val times: List<Long> = emptyList(), val runs: List<Ran> = emptyList(),
)
@Immutable @Serializable
data class Always(val at: Long = 0, val to: Long = 0, val timeZone: String = "UTC", val paused: Long? = null, val quiet: Quiet = Quiet(), val jobs: List<Standing> = emptyList())

@Immutable @Serializable
data class RoleOf(val name: String, val title: String = "", val about: String = "", val on: Boolean = true, val jobs: Int = 0)

/** A thing Pi can use, such as mail or the house. */
@Immutable @Serializable
data class Service(
    val id: String, val title: String = "", val connected: Boolean = true, val problem: String? = null, val says: String = "", val preset: String? = null, val roles: List<Holder> = emptyList(), val parts: List<ToolPart> = emptyList(), /** For an MCP server or API the owner added. */ val connection: Linked? = null,
)
@Immutable @Serializable
data class Holder(val role: String, val title: String = "", val on: Boolean = false, val locked: String? = null)
@Immutable @Serializable
data class ToolPart(val name: String, val title: String = "", val detail: String = "", val group: String = "look", val set: String = "off", val can: List<String> = emptyList(), val fixed: String? = null, val fingerprint: Boolean = false, /** Its server doesn't say whether it changes anything. */ val silent: Boolean = false)

@Immutable @Serializable
data class Skill(val id: String, val title: String = "", val about: String = "", val role: String? = null, val from: String = "pi", val on: Boolean = true, val unread: Boolean = false, val `when`: String = "", val job: String? = null, val used: Int = 0, val uses: List<String> = emptyList(), val text: String? = null)

@Immutable @Serializable
data class Fix(val label: String, val url: String? = null, val then: String = "", /** The connection whose page helps. */ val open: String? = null)
@Immutable @Serializable
data class Connection(val id: String, val title: String = "", /** ok, expired, away or unknown. */ val state: String = "unknown", val problem: String? = null, val okAt: Long? = null, val fix: Fix? = null)
@Immutable @Serializable
data class Thinker(val name: String, val where: String = "", val free: Boolean = false, val on: Boolean = true)
@Immutable @Serializable
data class Thinks(val work: String, val title: String = "", val detail: String = "", val models: List<Thinker> = emptyList())
/** Only ever the name of a key and when it was last used. */
@Immutable @Serializable
data class KeyOf(val name: String, val lastUsed: Long? = null)
@Immutable @Serializable
data class Spent(val day: String, val cost: Double = 0.0)
@Immutable @Serializable
data class EngineNow(
    val version: String = "", val handsOff: Boolean = false, val startedAt: Long = 0, val running: Int = 0, val ok: Boolean = true, val connections: List<Connection> = emptyList(), val backup: Boolean = true,
    val spentToday: Double = 0.0, val dailyCap: Double = 0.0, val week: List<Spent> = emptyList(), val work: List<Thinks> = emptyList(), val keys: List<KeyOf> = emptyList(),
    /** How long the Mac took to answer, in milliseconds. */ val ms: Long? = null,
)

/** Something new that Pi drafted, and where it stands: drafting, draft, failed or kept. */
@Immutable @Serializable
data class Ability(
    val id: String, val request: String = "", val status: String = "drafting", val why: String? = null, val title: String? = null, val role: String? = null, val about: String? = null, val steps: String? = null, val `when`: String? = null,
    val show: String = "now", val can: List<Touches> = emptyList(), /** What no longer works, in plain words. */ val missing: List<String> = emptyList(), val needs: List<Needs> = emptyList(), val trial: Trial? = null,
    val tried: Boolean = false, val canKeep: Boolean = false, val job: String? = null, val skill: String? = null,
) {
    val busy get() = status == "drafting" || trial?.going == true
}
@Immutable @Serializable
data class Touches(val name: String, val title: String = "", val `for`: String = "", val on: Boolean = true, val changes: Boolean = false, val outside: Boolean = false)
@Immutable @Serializable
data class Needs(val service: String, val title: String = "", val role: String = "", val possible: Boolean = true)
@Immutable @Serializable
data class Trial(val run: String, val status: String = "", val said: String? = null, val why: String? = null, val would: List<Would> = emptyList(), val events: List<JsonObject> = emptyList()) {
    val going get() = status == "queued" || status == "running"
}
/** What it would have done. [level] says whether it would have asked first. */
@Immutable @Serializable
data class Would(val action: String = "", val level: String = "ask", val title: String = "", val lines: List<String> = emptyList(), val warn: List<String> = emptyList())

/** What a change was before and is now, as the Mac says it. */
@Immutable @Serializable
data class Changed(val id: String, val title: String = "", val before: String? = null, val after: String? = null)

/** What Pi does and may do. The Mac keeps all of it, so this only shows it and sends each tap. Every change can be taken back. */
class Control(private val scope: CoroutineScope, private val mac: Mac, private val time: () -> Long = System::currentTimeMillis) {
    val always = MutableStateFlow<Always?>(null)
    val job = MutableStateFlow<Standing?>(null)
    val roles = MutableStateFlow<List<RoleOf>?>(null)
    val services = MutableStateFlow<List<Service>?>(null)
    val service = MutableStateFlow<Service?>(null)
    val skills = MutableStateFlow<List<Skill>?>(null)
    val engine = MutableStateFlow<EngineNow?>(null)
    val abilities = MutableStateFlow<List<Ability>?>(null)
    val ability = MutableStateFlow<Ability?>(null)
    /** What was said about a job on its page, and what came of it. */
    val told = MutableStateFlow<Told?>(null)
    private val moved = MutableStateFlow(0)
    /** Goes up with every change, so the page that is open reads again. */
    val news: StateFlow<Int> = moved

    init {
        mac.onForget { listOf<MutableStateFlow<*>>(always, job, roles, services, service, skills, engine, abilities, ability, told).forEach { @Suppress("UNCHECKED_CAST") (it as MutableStateFlow<Any?>).value = null }; zone = null }
    }

    // ---- Reading ----

    private suspend inline fun <reified T> get(path: String): T? = (mac.reach("GET", path) as? Answer.Ok)?.let { runCatching { it.read<T>() }.getOrNull() }
    suspend fun lookAlways() { get<Always>("/v1/always")?.let { always.value = it } }
    /** False when it is gone. */
    suspend fun lookJob(id: String): Boolean {
        if (job.value?.id != id) { job.value = always.value?.jobs?.firstOrNull { it.id == id }; told.value = null }
        val answer = mac.reach("GET", "/v1/jobs/$id")
        if (answer is Answer.Ok) answer.readOrNull<Standing>()?.let { job.value = it }
        return !(answer is Answer.Refused && answer.status == 404)
    }
    suspend fun lookRoles() { get<List<RoleOf>>("/v1/roles")?.let { roles.value = it } }
    suspend fun lookServices() { get<List<Service>>("/v1/access")?.let { services.value = it } }
    suspend fun lookService(id: String) {
        if (service.value?.id != id) service.value = services.value?.firstOrNull { it.id == id }
        get<Service>("/v1/access/${android.net.Uri.encode(id)}")?.let { service.value = it }
    }
    suspend fun lookSkills() { get<List<Skill>>("/v1/skills")?.let { new -> skills.value = new.map { s -> s.copy(text = skills.value?.firstOrNull { it.id == s.id && !s.unread }?.text) } } }
    /** [check] has the Mac ask every connection now. That is free. */
    suspend fun lookEngine(check: Boolean = false) {
        val from = time()
        val answer = mac.reach("GET", "/v1/engine") as? Answer.Ok ?: return
        val took = time() - from
        engine.value = answer.readOrNull<EngineNow>()?.copy(ms = took) ?: return
        if (check) (mac.reach("POST", "/v1/engine/check") as? Answer.Ok)?.readOrNull<EngineNow>()?.let { engine.value = it.copy(ms = took) }
    }
    suspend fun lookAbilities() { get<List<Ability>>("/v1/abilities")?.let { abilities.value = it } }
    /** Reads it again and again while Pi works on it. */
    suspend fun followAbility(id: String) {
        if (ability.value?.id != id) ability.value = abilities.value?.firstOrNull { it.id == id }
        while (true) {
            val now = get<Ability>("/v1/abilities/$id")
            if (now != null) ability.value = now
            if (now != null && !now.busy) return
            delay(if (now == null) 5_000 else 1_200)
        }
    }

    // ---- Changing ----

    /** Sends one tap. What came back is given to [then], and the owner can take it back from the strip. */
    private fun send(method: String, path: String, body: JsonObject? = null, say: Boolean = true, then: (JsonElement) -> Unit = {}): Work = scope.launch {
        when (val answer = mac.reach(method, path, body, UUID.randomUUID().toString())) {
            is Answer.Ok -> {
                val got = runCatching { wire.parseToJsonElement(answer.text) }.getOrNull()
                if (got != null) then((got as? JsonObject)?.get("result")?.takeIf { it is JsonObject } ?: got)
                val change = (got as? JsonObject)?.get("change")?.let { runCatching { wire.decodeFromJsonElement<Changed>(it) }.getOrNull() }
                if (change != null && say) mac.notice(Notice(change.title, "Undo") { takeBack(change.id) })
            }
            is Answer.Refused -> mac.notice(Notice(answer.why.message.ifEmpty { "Your Mac didn't accept that. Nothing was changed." }))
            else -> mac.notice(Notice("Your Mac can't be reached, so nothing changed. Try again in a moment."))
        }
        // Read again in any case, so a switch that jumped ahead goes back when the Mac said no.
        moved.update { it + 1 }
    }
    fun takeBack(change: String) { send("POST", "/v1/changes/$change/undo", say = false) { mac.notice(Notice("Undone")) } }

    fun pause(on: Boolean) { always.update { it?.copy(paused = if (on) time() else null) }; send("PUT", "/v1/always/paused", flag("paused", on)) }
    fun turn(job: String, on: Boolean) {
        always.update { was -> was?.copy(jobs = was.jobs.map { if (it.id == job) it.copy(enabled = on, times = if (on) it.times else emptyList()) else it }) }
        this.job.update { if (it?.id == job) it.copy(enabled = on) else it }
        send("PATCH", "/v1/jobs/$job", flag("enabled", on))
    }
    fun alone(job: String, may: String) { this.job.update { if (it?.id == job) it.copy(alone = may) else it }; send("PATCH", "/v1/jobs/$job", buildJsonObject { put("alone", may) }) }
    fun quiet(job: String, on: Boolean) { this.job.update { if (it?.id == job) it.copy(quiet = on) else it }; send("PATCH", "/v1/jobs/$job", flag("quiet", on)) }
    fun plan(job: String, plan: Plan) { send("PATCH", "/v1/jobs/$job", buildJsonObject { put("schedule", plan.json()) }) }
    fun dropJob(job: String) { send("DELETE", "/v1/jobs/$job") }
    /** Runs the job that is called this, for a tap in a tile. */
    fun runNamed(name: String) { scope.launch {
        val all = get<List<JsonObject>>("/v1/jobs") ?: return@launch mac.notice(Notice("Your Mac can't be reached right now."))
        val job = all.firstOrNull { job -> listOf("id", "title").any { (job[it] as? JsonPrimitive)?.content.equals(name, true) } } ?: return@launch mac.notice(Notice("Pi has no job called $name."))
        runNow((job["id"] as JsonPrimitive).content)
    } }
    fun runNow(job: String) { send("POST", "/v1/jobs/$job/run") { mac.notice(Notice("Pi is on it")) } }

    /** Changes a job in the owner's own words. */
    fun tell(job: String, words: String) {
        told.value = Told(job, words)
        scope.launch {
            val how = { change: (Told) -> Told -> told.update { if (it?.job == job && it.words == words) change(it) else it } }
            when (val answer = mac.reach("POST", "/v1/jobs/$job/tell", buildJsonObject { put("text", words) }, UUID.randomUUID().toString())?.fits<Ran>()) {
                is Answer.Ok -> {
                    var run = answer.read<Ran>()
                    while (run.going) { delay(700); run = get<Ran>("/v1/runs/${run.id}") ?: run }
                    how { it.copy(run = run) }
                    moved.update { it + 1 }
                }
                is Answer.Refused -> how { it.copy(trouble = answer.why.message) }
                else -> how { it.copy(trouble = "Your Mac can't be reached, so nothing changed.") }
            }
        }
    }
    /** Puts back what [tell] changed. */
    fun untell(item: String) { told.value = null; send("POST", "/v1/items/$item/undo", say = false) { mac.notice(Notice("Undone")) } }

    fun turnRole(role: String, on: Boolean) { roles.update { all -> all?.map { if (it.name == role) it.copy(on = on) else it } }; send("PATCH", "/v1/roles/$role", flag("on", on)) }
    fun give(service: String, role: String, on: Boolean) {
        services.update { all -> all?.map { s -> if (s.id == service) s.copy(roles = s.roles.map { if (it.role == role) it.copy(on = on) else it }) else s } }
        send("PUT", "/v1/access/${android.net.Uri.encode(service)}/roles/$role", flag("on", on))
    }
    fun preset(service: String, preset: String) = send("PUT", "/v1/access/${android.net.Uri.encode(service)}", buildJsonObject { put("preset", preset) }, then = ::shown)
    fun part(service: String, part: String, set: String) {
        this.service.update { s -> if (s?.id == service) s.copy(preset = null, parts = s.parts.map { if (it.name == part) it.copy(set = set) else it }) else s }
        send("PUT", "/v1/access/${android.net.Uri.encode(service)}/parts/${android.net.Uri.encode(part)}", buildJsonObject { put("set", set) }, then = ::shown)
    }
    // ---- MCP servers and APIs ----

    private suspend inline fun <reified T> ask(method: String, path: String, body: JsonObject): Got<T> = when (val answer = mac.reach(method, path, body, UUID.randomUUID().toString())) {
        is Answer.Ok -> answer.readOrNull<T>()?.let { Got.Here(it) } ?: Got.Not("Your Mac answered something this app doesn't know. Update both.")
        is Answer.Refused -> Got.Not(if (answer.status == 404) "Your Mac doesn't know connections yet. Update it first." else answer.why.message.ifEmpty { "Your Mac didn't accept that." }, answer.why.code)
        else -> Got.Not("Your Mac can't be reached. Try again in a moment.")
    }
    private fun aim(url: String, key: String, place: KeyPlace?, more: Map<String, String> = emptyMap()) = buildJsonObject { put("url", url.trim()); if (key.isNotBlank()) put("key", key.trim()); if (place != null) put("place", place.json()); more.forEach { (k, v) -> put(k, v) } }
    /** Asks an address what it is. Nothing is kept. */
    suspend fun lookAt(url: String, key: String = "", place: KeyPlace? = null): Got<SeenThere> = ask("POST", "/v1/connections/look", aim(url, key, place))
    suspend fun tryPath(url: String, key: String, place: KeyPlace, path: String): Got<TriedApi> = ask("POST", "/v1/connections/try", aim(url, key, place, mapOf("path" to path.trim())))
    @Serializable private data class Settled(val result: Service, val change: Changed)
    private fun settled(got: Got<Settled>, say: Boolean): Got<Service> = when (got) {
        is Got.Not -> got
        is Got.Here -> { service.value = got.it.result; if (say) mac.notice(Notice(got.it.change.title, "Undo") { takeBack(got.it.change.id) }); moved.update { it + 1 }; Got.Here(got.it.result) }
    }
    suspend fun connect(new: NewLink): Got<Service> = settled(ask("POST", "/v1/connections", new.json()), true)
    /** Another key is tried first, and the old one stays when it is refused. */
    suspend fun relink(name: String, url: String?, key: String, place: KeyPlace?): Got<Service> =
        settled(ask("PATCH", "/v1/connections/${android.net.Uri.encode(name)}", buildJsonObject { if (url != null) put("url", url.trim()); if (key.isNotBlank()) put("key", key.trim()); if (place != null) put("place", place.json()) }), true)
    suspend fun testLink(name: String): Got<Service> = ask<Service>("POST", "/v1/connections/${android.net.Uri.encode(name)}/test", JsonObject(emptyMap())).also { if (it is Got.Here) service.value = it.it }
    fun unlink(name: String) = send("DELETE", "/v1/connections/${android.net.Uri.encode(name)}")
    /** For all its tools that don't say. */
    fun onlyLooks(name: String, on: Boolean) = send("PUT", "/v1/connections/${android.net.Uri.encode(name)}/looks", flag("on", on), then = ::shown)

    private fun shown(got: JsonElement) { val new = runCatching { wire.decodeFromJsonElement<Service>(got) }.getOrNull() ?: return; service.update { if (it?.id == new.id) new else it } }

    /** Reading a skill is what makes it possible to turn it on. */
    suspend fun openSkill(id: String) {
        val open = (mac.reach("POST", "/v1/skills/$id/open") as? Answer.Ok)?.readOrNull<Skill>() ?: return
        skills.update { all -> all?.map { if (it.id == id) open else it } }
    }
    fun turnSkill(id: String, on: Boolean) { skills.update { all -> all?.map { if (it.id == id) it.copy(on = on) else it } }; send("PATCH", "/v1/skills/$id", flag("on", on)) }
    /** Returns the conversation it runs in, or null after saying why not. */
    suspend fun runSkill(id: String): String? = when (val answer = mac.reach("POST", "/v1/skills/$id/run", null, UUID.randomUUID().toString())) {
        is Answer.Ok -> runCatching { ((wire.parseToJsonElement(answer.text) as JsonObject)["chat"] as JsonPrimitive).content }.getOrNull()
        is Answer.Refused -> { mac.notice(Notice(answer.why.message)); null }
        else -> { mac.notice(Notice("Your Mac can't be reached. Try again in a moment.")); null }
    }

    fun backup(on: Boolean) { engine.update { it?.copy(backup = on) }; send("PUT", "/v1/engine/backup", flag("on", on)) }

    /** Starts teaching something new. The id is picked here, so a tap that is sent twice makes one. */
    fun teach(words: String): String {
        val id = "ability-${UUID.randomUUID()}"
        ability.value = Ability(id, words)
        send("PUT", "/v1/abilities/$id", buildJsonObject { put("text", words) }, then = ::grown)
        return id
    }
    fun tellAbility(id: String, words: String) { ability.update { if (it?.id == id) it.copy(status = "drafting") else it }; send("POST", "/v1/abilities/$id/tell", buildJsonObject { put("text", words) }, then = ::grown) }
    fun touch(id: String, name: String, on: Boolean) {
        val now = ability.value?.takeIf { it.id == id } ?: return
        val can = now.can.map { if (it.name == name) it.copy(on = on) else it }
        ability.value = now.copy(can = can)
        send("PATCH", "/v1/abilities/$id", buildJsonObject { put("off", JsonArray(can.filter { !it.on }.map { JsonPrimitive(it.name) })) }, then = ::grown)
    }
    fun tryIt(id: String) = send("POST", "/v1/abilities/$id/try", then = ::grown)
    fun keep(id: String) = send("POST", "/v1/abilities/$id/keep") { grown(it); mac.notice(Notice("Kept")) }
    fun dropAbility(id: String) = send("DELETE", "/v1/abilities/$id")
    private fun grown(got: JsonElement) { val new = runCatching { wire.decodeFromJsonElement<Ability>(got) }.getOrNull() ?: return; ability.update { if (it?.id == new.id) new else it } }

    private var zone: String? = null
    /** Times of day are meant where the phone is, so the Mac hears when that changes. */
    suspend fun sayZone(name: String) { if (zone != name && mac.reach("PUT", "/v1/me/zone", buildJsonObject { put("timeZone", name) }) is Answer.Ok) zone = name }

    private fun flag(name: String, on: Boolean) = buildJsonObject { put(name, on) }
}

/** Words about a job: under way until [run] or [trouble] is there. */
@Immutable
data class Told(val job: String, val words: String, val run: Ran? = null, val trouble: String? = null)
