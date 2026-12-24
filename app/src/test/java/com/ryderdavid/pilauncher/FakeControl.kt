package com.ryderdavid.pilauncher

import com.ryderdavid.pilauncher.pi.Ability
import com.ryderdavid.pilauncher.pi.Always
import com.ryderdavid.pilauncher.pi.Connection
import com.ryderdavid.pilauncher.pi.EngineNow
import com.ryderdavid.pilauncher.pi.Fix
import com.ryderdavid.pilauncher.pi.Holder
import com.ryderdavid.pilauncher.pi.KeyOf
import com.ryderdavid.pilauncher.pi.Needs
import com.ryderdavid.pilauncher.pi.Plan
import com.ryderdavid.pilauncher.pi.Quiet
import com.ryderdavid.pilauncher.pi.Ran
import com.ryderdavid.pilauncher.pi.RoleOf
import com.ryderdavid.pilauncher.pi.Service
import com.ryderdavid.pilauncher.pi.Skill
import com.ryderdavid.pilauncher.pi.Spent
import com.ryderdavid.pilauncher.pi.Standing
import com.ryderdavid.pilauncher.pi.Thinker
import com.ryderdavid.pilauncher.pi.Thinks
import com.ryderdavid.pilauncher.pi.ToolPart
import com.ryderdavid.pilauncher.pi.Touches
import com.ryderdavid.pilauncher.pi.Trial
import com.ryderdavid.pilauncher.pi.Would
import com.ryderdavid.pilauncher.pi.wire
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonPrimitive

/** What the Mac says about control, and the rules it keeps, small. Each change can be undone, as with the real one. */
class FakeControl {
    var always = sampleAlways(System.currentTimeMillis())
    var roles = sampleRoles
    var services = sampleServices
    var engine = sampleEngine(System.currentTimeMillis())
    /** What Engine gets instead, word for word. */
    var engineSays: String? = null
    var skills = sampleSkills
    var abilities = listOf<Ability>()
    var past = mapOf<String, List<Ran>>()
    /** What Pi makes of words about a job. */
    var onTell: (String, String) -> Ran = { _, _ -> Ran("run-1", "change", "done", "Nothing to change.") }
    /** What a drafted ability looks like, given its request. */
    var onTeach: (Ability) -> Ability = { it }
    var zone: String? = null
    val backs = LinkedHashMap<String, () -> Unit>()

    private fun text(body: JsonObject, key: String) = body.getValue(key).jsonPrimitive.content
    private fun on(body: JsonObject, key: String = "on") = body.getValue(key).jsonPrimitive.boolean
    private inline fun <reified T> changed(result: T?, title: String, noinline back: () -> Unit): Pair<Int, String> {
        val id = "chg_${backs.size + 1}"
        backs[id] = back
        return 200 to """{"result":${if (result == null) "null" else wire.encodeToString(result)},"change":{"id":"$id","at":1,"title":"$title","before":null,"after":null,"undone":false}}"""
    }
    private fun job(id: String) = always.jobs.firstOrNull { it.id == id }
    private fun setJob(id: String, how: (Standing) -> Standing) { always = always.copy(jobs = always.jobs.map { if (it.id == id) how(it) else it }) }
    private fun service(id: String, how: (Service) -> Service) { services = services.map { if (it.id == id) how(it) else it } }
    private fun ability(id: String, how: (Ability) -> Ability) { abilities = abilities.map { if (it.id == id) how(it) else it } }
    private fun no(status: Int, code: String, why: String) = status to """{"code":"$code","message":"$why"}"""

    /** Status and body, or null when this isn't about control. */
    fun answer(method: String, path: String, body: JsonObject): Pair<Int, String>? {
        val p = path.removePrefix("/v1/").split("/").map { java.net.URLDecoder.decode(it, "UTF-8") }
        val id = p.getOrNull(1).orEmpty()
        return when (p[0]) {
            "me" -> { zone = text(body, "timeZone"); 204 to "" }
            "changes" -> { backs.remove(id)?.invoke() ?: return no(404, "no_change", "There is no such change."); 200 to "{}" }
            "always" -> if (method == "GET") 200 to wire.encodeToString(always) else { val was = always; always = always.copy(paused = if (on(body, "paused")) 1L else null); changed<String>(null, if (on(body, "paused")) "Everything is paused" else "Everything runs again") { always = was } }
            "jobs" -> jobs(method, id, p.getOrNull(2), body)
            "roles" -> if (method == "GET") 200 to wire.encodeToString(roles) else { val was = roles; roles = roles.map { if (it.name == id) it.copy(on = on(body)) else it }; changed(roles.first { it.name == id }, "$id is ${if (on(body)) "on" else "off"}") { roles = was } }
            "access" -> access(method, id, p, body)
            "connections" -> if (p.getOrNull(2) == "read") null else links(method, id, p.getOrNull(2), body)
            "skills" -> skills(method, id, p.getOrNull(2), body)
            "engine" -> if (p.getOrNull(1) == "backup") { val was = engine; engine = engine.copy(backup = on(body)); changed<String>(null, "Another model steps in") { engine = was } } else 200 to (engineSays ?: wire.encodeToString(engine))
            "abilities" -> abilities(method, id, p.getOrNull(2), body)
            else -> null
        }
    }
    private fun jobs(method: String, id: String, what: String?, body: JsonObject): Pair<Int, String>? {
        val job = job(id) ?: return no(404, "no_job", "There is no such job.")
        val was = always
        return when {
            what == "tell" -> 202 to wire.encodeToString(onTell(id, text(body, "text")))
            what == "run" -> 202 to """{"id":"run-9","status":"queued"}"""
            method == "GET" -> 200 to wire.encodeToString(job.copy(runs = past[id].orEmpty()))
            method == "DELETE" -> { always = was.copy(jobs = was.jobs - job); changed<String>(null, "Removed ${job.title}") { always = was } }
            else -> {
                setJob(id) { j -> j.copy(enabled = body["enabled"]?.jsonPrimitive?.boolean ?: j.enabled, alone = body["alone"]?.jsonPrimitive?.content ?: j.alone, quiet = body["quiet"]?.jsonPrimitive?.boolean ?: j.quiet, schedule = body["schedule"]?.let { wire.decodeFromString<Plan>(it.toString()) } ?: j.schedule) }
                changed(job(id), "Changed ${job.title}") { always = was }
            }
        }
    }
    private fun access(method: String, id: String, p: List<String>, body: JsonObject): Pair<Int, String> {
        if (id.isEmpty()) return 200 to wire.encodeToString(services.map { it.copy(parts = emptyList()) })
        val was = services
        val now = { services.first { it.id == id } }
        if (method == "GET") return 200 to wire.encodeToString(now())
        when (p.getOrNull(2)) {
            "roles" -> service(id) { s -> s.copy(roles = s.roles.map { if (it.role == p[3]) it.copy(on = on(body)) else it }) }
            "parts" -> service(id) { s -> s.copy(preset = null, parts = s.parts.map { if (it.name == p[3]) it.copy(set = text(body, "set")) else it }) }
            else -> service(id) { s ->
                val preset = text(body, "preset")
                s.copy(preset = preset, parts = s.parts.map { part -> if (part.can.isEmpty()) part.copy(set = if (preset == "look") "off" else "ask") else part.copy(set = when { part.group == "look" -> "yes"; preset == "look" -> "off"; preset == "trust" && "yes" in part.can -> "yes"; else -> "ask" }) })
            }
        }
        return changed(now(), "Changed ${now().title}") { services = was }
    }
    /** What the Mac finds at each address, and which key each takes. */
    var there = mapOf("https://sky.test/mcp" to sampleServer, "https://parks.test/v1" to sampleApi)
    var rightKey: String? = null
    private fun links(method: String, id: String, what: String?, body: JsonObject): Pair<Int, String> {
        fun str(key: String) = body[key]?.jsonPrimitive?.content
        val key = str("key"); val place = body["place"]?.let { wire.decodeFromString<com.ryderdavid.pilauncher.pi.KeyPlace>(it.toString()) }
        val right = rightKey == null || key == rightKey && (place?.where ?: "bearer") == "header"
        val was = services
        return when {
            id == "look" -> 200 to wire.encodeToString(there[str("url")]?.let { if (right) it else it.copy(kind = if (key == null) "locked" else "refused", tools = emptyList(), problem = "Parks doesn't accept this key".takeIf { key != null }) } ?: com.ryderdavid.pilauncher.pi.SeenThere("away", name = "Shed", problem = "Nothing answers there."))
            id == "try" -> 200 to wire.encodeToString(com.ryderdavid.pilauncher.pi.TriedApi(true, status = 200, says = "6 in “data”. The first: “Closed on Friday”", text = "{}"))
            id.isEmpty() -> {
                val name = str("name")!!; val mcp = str("kind") == "mcp"; val looks = (body["looks"] as? JsonObject)?.keys.orEmpty()
                val seen = there[str("url")]
                val parts = if (!mcp) listOf(ToolPart("read", "Read from it", "What it knows", "look", "off", listOf("yes", "off")), ToolPart("change", "Change something with it", "", "hard", "off", listOf("ask", "off")))
                    else seen?.tools.orEmpty().map { t -> val reads = t.reads == true || t.tool in looks; ToolPart(t.tool, t.title, t.about, if (reads) "look" else "hard", "off", if (t.reads == null) listOf("yes", "ask", "off") else if (reads) listOf("yes", "off") else listOf("ask", "off"), silent = t.reads == null) }
                val made = Service((if (mcp) "server:" else "api:") + name, name, true, null, "Nothing is on yet", "off", held(false, false, false), parts, com.ryderdavid.pilauncher.pi.Linked("x", name, str("kind")!!, str("url")!!, java.net.URI(str("url")!!).host ?: "", str("about").orEmpty(), key != null, place ?: com.ryderdavid.pilauncher.pi.KeyPlace(), okAt = System.currentTimeMillis()))
                services = services + made
                changed(made, "Connected $name") { services = was }
            }
            else -> {
                val now = services.first { it.connection?.name == id }
                when {
                    method == "DELETE" -> { services = services - now; changed<String>(null, "Removed $id") { services = was } }
                    what == "test" -> 200 to wire.encodeToString(now)
                    what == "looks" -> { service(now.id) { s -> s.copy(parts = s.parts.map { if (it.silent) it.copy(group = "look") else it }) }; changed(services.first { it.id == now.id }, "$id only looks things up") { services = was } }
                    key != null && !right -> no(409, "refused", "$id doesn't accept this key. Nothing was changed.")
                    else -> { service(now.id) { s -> s.copy(connection = s.connection!!.copy(problem = null, hasKey = true)) }; changed(services.first { it.id == now.id }, "Changed $id") { services = was } }
                }
            }
        }
    }
    private fun skills(method: String, id: String, what: String?, body: JsonObject): Pair<Int, String> {
        val was = skills
        fun set(how: (Skill) -> Skill): Skill { skills = skills.map { if (it.id == id) how(it) else it }; return skills.first { it.id == id } }
        return when {
            id.isEmpty() -> 200 to wire.encodeToString(skills.map { it.copy(text = null) })
            what == "open" -> 200 to wire.encodeToString(set { it.copy(unread = false) })
            what == "run" -> 202 to """{"id":"run-5","status":"queued","chat":"chat-5"}"""
            skills.first { it.id == id }.unread -> no(409, "unread", "Read it first.")
            else -> changed(set { it.copy(on = on(body)) }, "Changed a skill") { skills = was }
        }
    }
    private fun abilities(method: String, id: String, what: String?, body: JsonObject): Pair<Int, String> {
        if (id.isEmpty()) return 200 to wire.encodeToString(abilities)
        if (method == "PUT" && abilities.none { it.id == id }) abilities = abilities + onTeach(Ability(id, text(body, "text")))
        val one = abilities.firstOrNull { it.id == id } ?: return no(404, "no_ability", "It is gone.")
        when {
            method == "GET" || method == "PUT" -> Unit
            what == "try" -> ability(id) { a -> a.copy(tried = true, canKeep = a.needs.isEmpty(), trial = Trial("run-7", "done", "The window in the study is open.", would = listOf(Would("list.add", "ask", "Add to a list", listOf("Close the study window"))))) }
            what == "keep" -> { if (!one.tried) return no(409, "not_tried", "Try it once first."); ability(id) { it.copy(status = "kept", job = "job-new") } }
            what == "tell" -> ability(id) { onTeach(it.copy(request = it.request + " " + text(body, "text"))) }
            method == "PATCH" -> { val off = (body.getValue("off") as JsonArray).map { (it as JsonPrimitive).content }; ability(id) { a -> a.copy(tried = false, canKeep = false, trial = null, can = a.can.map { it.copy(on = it.name !in off) }, missing = a.can.filter { it.name in off }.map { "Without \"${it.title}\" it can't do this: ${it.`for`}." }) } }
            method == "DELETE" -> { val was = abilities; abilities = abilities - one; return changed<String>(null, "Removed ${one.title}") { abilities = was } }
        }
        return 200 to wire.encodeToString(abilities.first { it.id == id })
    }
}

private const val HOUR = 3_600_000L
fun sampleAlways(now: Long) = Always(
    now, now + 24 * HOUR, java.time.ZoneId.systemDefault().id, null, Quiet(true, "22:00", "07:00"), listOf(
        Standing("job-brief", "Morning brief", "desk", "Look at my mail and calendar and tell me what matters today.", Plan("daily", time = "07:00", days = listOf(1, 2, 3, 4, 5)), "Weekdays at 7:00 am", true, now + 5 * HOUR, "ask", false, times = listOf(now + 5 * HOUR)),
        Standing("job-dew", "Dew heater when it stays clear", "keeper", "Turn on the dew heater if the sky stays clear.", Plan("sun", event = "sunset", offset = 60), "Every day 1 hour after sunset", true, now + 11 * HOUR, "trust", true, times = listOf(now + 11 * HOUR)),
        Standing("job-price", "Price of the filter wheel", "scout", "Watch the price of the filter wheel.", Plan("every", minutes = 360), "Every 6 hours", false, null, "look"),
    ),
)
val sampleRoles = listOf(
    RoleOf("pi", "Pi", "Passes things on to the right role."),
    RoleOf("desk", "Desk", "Mail, planning and the day. Asks before it sends anything.", true, 1),
    RoleOf("scout", "Scout", "Watches prices, news and your reading. Can look, can't act.", true, 1),
    RoleOf("keeper", "Keeper", "House and parcels. Asks before it unlocks anything.", false, 1),
)
internal fun held(desk: Boolean, scout: Boolean, keeper: Boolean, own: Boolean = true) = listOf(Holder("desk", "Desk", desk), Holder("scout", "Scout", scout, if (own) "Scout reads pages that anyone may have written, so it never gets what is yours." else null), Holder("keeper", "Keeper", keeper))
/** Its first two tools don't say what they do, as with some real ones. */
val sampleServer = com.ryderdavid.pilauncher.pi.SeenThere("mcp", "Sky Public API", "Sky", place = com.ryderdavid.pilauncher.pi.KeyPlace("header", "APIKey"), tools = listOf(
    com.ryderdavid.pilauncher.pi.FoundTool("forecast", "Forecast", "Clouds, seeing, temperature, wind and smoke", null, "s1"), com.ryderdavid.pilauncher.pi.FoundTool("moon", "Moon", "Light, phase, distance and where it stands", null, "s2"), com.ryderdavid.pilauncher.pi.FoundTool("alert_add", "Add an alert", "Mails you when it clears", false, "s3"),
))
val sampleApi = com.ryderdavid.pilauncher.pi.SeenThere("api", name = "Parks")
val sampleLinked = Service("server:Notes", "Notes", true, null, "3 of 5 tools, asks first", "ask", held(true, false, false), listOf(
    ToolPart("search", "Search", "Pages, databases and people", "look", "yes", listOf("yes", "off")), ToolPart("read", "Read a page", "Its text and what is in its tables", "look", "yes", listOf("yes", "off")),
    ToolPart("create", "Create pages", "With a title and text", "hard", "ask", listOf("ask", "off"), "Pi can't undo it, so it always asks"), ToolPart("move", "Move pages", "To another place", "hard", "off", listOf("ask", "off"), "Pi can't undo it, so it always asks"),
    ToolPart("sync", "Sync", "Brings everything up to date", "hard", "off", listOf("yes", "ask", "off"), null, silent = true),
), com.ryderdavid.pilauncher.pi.Linked("server:Notes", "Notes", "mcp", "https://mcp.notes.test/mcp", "mcp.notes.test", hasKey = true, okAt = 1))

val sampleServices = listOf(
    Service("mail", "Mail", true, null, "Asks to send mail and archive", "ask", held(true, false, false), listOf(
        ToolPart("search_mail", "Search mail", "Sender, subject and date", "look", "yes", listOf("yes", "off")),
        ToolPart("read_mail", "Read mail", "The words of one message", "look", "yes", listOf("yes", "off")),
        ToolPart("mail.archive", "Archive", "It stays in your mailbox", "change", "ask", listOf("yes", "ask", "off")),
        ToolPart("mail.send", "Send mail", "In your name", "hard", "ask", listOf("ask", "off"), "It can't be taken back, so it always asks"),
    )),
    Service("house", "House", true, null, "Asks to use the house", "ask", held(false, false, true), listOf(
        ToolPart("look_at_house", "Look at the house", "Lights, doors and temperatures", "look", "yes", listOf("yes", "off")),
        ToolPart("house.do", "Lights, heat and scenes", "", "change", "ask", listOf("yes", "ask", "off")),
        ToolPart("house.do#0", "Unlock or open a door", "Always with your fingerprint", "hard", "ask", emptyList(), "Always with your fingerprint", true),
    )),
    Service("web", "The web", true, null, "Look only", null, listOf(Holder("desk", "Desk", false, "Only Scout reads the web."), Holder("scout", "Scout", true), Holder("keeper", "Keeper", false, "Only Scout reads the web.")), listOf(ToolPart("search_web", "Search the web", "", "look", "yes", listOf("yes", "off")))),
    Service("calendar", "Calendar", true, "Fastmail no longer accepts its key", "Fastmail no longer accepts its key", "trust", held(true, false, false)),
    Service("server:notes", "notes", false, null, "Not connected on your Mac", null, held(false, false, false)),
)
fun sampleEngine(now: Long) = EngineNow(
    "0.8.0", false, now - 30 * HOUR, 1, false,
    listOf(Connection("model", "Models", "ok", null, now - 60_000), Connection("house", "Home Assistant", "ok", null, now - 60_000), Connection("fastmail", "Fastmail", "expired", "Fastmail no longer accepts its key", now - 26 * HOUR, Fix("Make a new key", "https://example.com/keys", "Then run \"pi-launcher key fastmail\" on your Mac and paste it."))),
    true, .42, 25.0, listOf(Spent("2027-01-14", .3)), listOf(
        Thinks("quick", "Quick answers", "In the bar, and where an answer should go", listOf(Thinker("Gemini Helium", "OpenRouter"))),
        Thinks("desk", "Mail and planning", "Desk's work and the brief", listOf(Thinker("Claude Sonnet 5.6", "Anthropic"), Thinker("Claude Sonnet 5.6", "OpenRouter"))),
        Thinks("house", "The house", "Keeper's work", listOf(Thinker("Claude Haiku 5.5", "OpenRouter"), Thinker("Qwen", "this Mac", free = true))),
    ), listOf(KeyOf("OpenRouter", now - 60_000), KeyOf("Fastmail", now - 26 * HOUR), KeyOf("Google", null)), 18,
)
val sampleSkills = listOf(
    Skill("skill-sky", "Is tonight worth it?", "Looks at the weather, the moon and your calendar and says whether to set up.", "scout", "pi", true, false, "Every day at 5:00 pm", "job-price", 4, listOf("The web"), "1. Look up tonight's clouds.\n2. Say yes or no in one sentence."),
    Skill("skill-found", "Tidy receipts", "Sorts receipts.", "desk", "file", false, true, "When you ask", null, 0, listOf("Mail"), "Find every receipt from this month and list them."),
)
val sampleDraft = Ability(
    "ability-1", "Tell me at sunset if a window is still open", "draft", null, "Windows at sunset", "keeper", "Looks at every window at sunset and tells you which are open.", "1. Look at the house.\n2. Name the open windows.", "Every day at sunset", "now",
    listOf(Touches("look_at_house", "Look at the house", "To see which windows are open"), Touches("list.add", "Add to a list", "To remind you", true, true)),
)
val sampleTried = sampleDraft.copy(tried = true, canKeep = true, trial = Trial("run-7", "done", "The window in the study is open.", would = listOf(Would("list.add", "ask", "Add to a list", listOf("Close the study window")))))
val sampleNeeds = sampleDraft.copy(needs = listOf(Needs("mail", "Mail", "keeper"), Needs("web", "The web", "keeper", false)))
