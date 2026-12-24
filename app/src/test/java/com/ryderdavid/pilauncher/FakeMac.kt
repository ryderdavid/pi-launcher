package com.ryderdavid.pilauncher

import android.content.Context
import android.os.Looper
import com.ryderdavid.pilauncher.pi.Client
import com.ryderdavid.pilauncher.pi.Entry
import com.ryderdavid.pilauncher.pi.Card
import com.ryderdavid.pilauncher.pi.Field
import com.ryderdavid.pilauncher.pi.Fingerprint
import com.ryderdavid.pilauncher.pi.FromPi
import com.ryderdavid.pilauncher.pi.Item
import com.ryderdavid.pilauncher.pi.Link
import com.ryderdavid.pilauncher.pi.Links
import com.ryderdavid.pilauncher.pi.NoFingerprint
import com.ryderdavid.pilauncher.pi.ProofKey
import com.ryderdavid.pilauncher.pi.Settings
import com.ryderdavid.pilauncher.pi.wire
import kotlinx.coroutines.async
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockResponseBody
import mockwebserver3.MockWebServer
import mockwebserver3.SocketEffect
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import okio.BufferedSink
import org.robolectric.Shadows.shadowOf
import java.io.IOException
import java.time.Duration
import java.util.Collections

/** Stands in for the service: a feed with versions, and cards that can be decided, corrected and refused. */
class FakeMac {
    private val server = MockWebServer()
    @Volatile var offline = false
    /** Answers everything with this, as a Mac from another time might. */
    @Volatile var odd: (() -> MockResponse)? = null
    /** Only the line with news is down, so the app can't notice by itself that the Mac is back. */
    @Volatile var noNews = false
    @Volatile var revoked = false
    @Volatile var feed = "feed-1"
    private var version = 0L
    private val entries = LinkedHashMap<String, Entry>()
    /** Every request that changed something, as "METHOD path body". */
    // A new list for each request, so a test can read one while the next comes in.
    private val heard = java.util.concurrent.CopyOnWriteArrayList<Pair<String, JsonObject>>()
    val asked: MutableList<Pair<String, JsonObject>> get() = heard
    /** Runs in place of the usual answer to a decision. */
    @Volatile var onDecide: ((JsonObject) -> MockResponse?)? = null
    @Volatile var code = "a-good-code-that-is-long"
    @Volatile var settings = Settings()

    val client = Client(OkHttpClient.Builder().addInterceptor { if (offline || (noNews && it.request().url.encodedPath == "/v1/feed")) throw IOException("offline") else it.proceed(it.request()) }.build())
    val url: String get() = "http://127.0.0.1:${server.port}/"
    fun link(secret: String = code) = "pilauncher://pair?u=${java.net.URLEncoder.encode(url, "UTF-8")}&c=$secret"

    init {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = odd?.invoke() ?: answer(request)
        }
        server.start(java.net.InetAddress.getByName("127.0.0.1"), 0)
    }
    /** What the brief says, as the service would write it. */
    @Volatile var brief: com.ryderdavid.pilauncher.pi.Brief? = null
    @Volatile var chatList = "[]"
    @Volatile var days = com.ryderdavid.pilauncher.pi.Days()
    /** The reading list as the service would give it, and the words of its articles. */
    @Volatile var shelf = com.ryderdavid.pilauncher.pi.Shelf(connected = true)
    val articles = java.util.concurrent.ConcurrentHashMap<String, com.ryderdavid.pilauncher.pi.Article>()
    /** What a change in the vault is refused with, if anything. */
    @Volatile var vaultSays: Pair<String, String>? = null
    /** Does what it is asked and then loses the answer, as a line that drops does. */
    @Volatile var loseAnswers = 0
    /** What the phone is told about reaching the house, and the plans for the evening. */
    @Volatile var access: com.ryderdavid.pilauncher.pi.Access? = null
    @Volatile var evening = com.ryderdavid.pilauncher.pi.Evening()
    /** Drafts of tiles that wait for this phone, what it said about them, and whether Pi is at work. */
    val drafts = java.util.concurrent.CopyOnWriteArrayList<com.ryderdavid.pilauncher.tiles.Draft>()
    val checked = java.util.concurrent.ConcurrentHashMap<String, com.ryderdavid.pilauncher.tiles.Checked>()
    @Volatile var making = false
    /** What each script says when it is asked, as the service would write it. */
    val scripts = java.util.concurrent.ConcurrentHashMap<String, () -> String>()
    /** The texts of sources by number. One that isn't here is gone. */
    val sources = java.util.concurrent.ConcurrentHashMap<Int, String>()
    @Volatile private var closed = false
    fun close() { closed = true; drop(); synchronized(this) { hold = 1; (this as Object).notifyAll() }; server.close() }

    @Synchronized fun put(entry: Entry) { entries[entry.subject] = entry.copy(version = ++version); (this as Object).notifyAll() }
    /** News that a held request doesn't hear about. */
    @Synchronized fun quietly(entry: Entry) { entries[entry.subject] = entry.copy(version = ++version) }
    @Synchronized fun remove(subject: String) = put(Entry(subject, gone = true))
    @Synchronized fun card(subject: String) = entries.getValue(subject).card!!
    fun decisions() = asked.filter { it.first.endsWith("/decide") }.map { it.second }

    private fun json(value: String, status: Int = 200) = MockResponse.Builder().code(status).addHeader("content-type", "application/json").body(value).build()
    fun refusal(status: Int, code: String, message: String, card: Card? = null) = json("""{"code":"$code","message":"$message"${if (card == null) "" else ""","card":${wire.encodeToString(card)}"""}}""", status)

    // ---- Conversations ----

    /** The events of each conversation, as the service would number them. */
    private val chats = HashMap<String, MutableList<String>>()
    @Volatile private var cut = 0
    /** How many times a conversation's line was opened, and from which number. */
    val joined: MutableList<Long> = Collections.synchronizedList(mutableListOf())
    /** What happens when the owner says something: conversation, run, words, and the whole request. */
    @Volatile var onSay: (String, String, String, JsonObject) -> MockResponse? = { _, _, _, _ -> null }

    /** How long a request for news is held when there is none. */
    var hold = 150L
    private val posts = HashMap<String, (String) -> Unit>()
    /** Does something when a post to a path that ends like this comes in. It is given the id in the path. */
    fun onPost(end: String, then: (String) -> Unit) { posts[end] = then }
    /** Adds one event to a conversation, in AG-UI's own shape. */
    fun event(chat: String, body: String) = synchronized(chats) { chats.getOrPut(chat) { mutableListOf() }.add(body); (chats as Object).notifyAll() }
    fun event(chat: String, type: String, vararg fields: Pair<String, Any>) = event(chat, buildJsonObject {
        put("type", type); put("timestamp", System.currentTimeMillis())
        fields.forEach { (k, v) -> when (v) { is JsonElement -> put(k, v); is Boolean -> put(k, v); else -> put(k, v.toString()) } }
    }.toString())
    fun started(chat: String, run: String, role: String = "desk", said: String? = null, kind: String = "owner") = event(chat, "RUN_STARTED", "threadId" to chat, "runId" to run, "metadata" to wire.parseToJsonElement("""{"role":"$role","work":"quick","kind":"$kind"}"""),
        *(if (said == null) emptyArray() else arrayOf("input" to buildJsonObject { put("threadId", chat); put("runId", run); put("messages", wire.parseToJsonElement("""[{"id":"m","role":"user","content":${JsonPrimitive(said)}}]""")); put("tools", JsonArray(emptyList())); put("context", JsonArray(emptyList())) })))
    fun words(chat: String, id: String, text: String, end: Boolean = true) {
        event(chat, "TEXT_MESSAGE_START", "messageId" to id, "role" to "assistant")
        event(chat, "TEXT_MESSAGE_CONTENT", "messageId" to id, "delta" to text)
        if (end) event(chat, "TEXT_MESSAGE_END", "messageId" to id)
    }
    fun blocks(chat: String, id: String, vararg blocks: String) = event(chat, "ACTIVITY_SNAPSHOT", "messageId" to id, "activityType" to "a2ui-surface", "replace" to true, "content" to wire.parseToJsonElement(
        """{"a2ui_operations":[{"version":"1.0","createSurface":{"surfaceId":"$id","catalogId":"pi.launcher/v1"}},{"version":"1.0","updateComponents":{"surfaceId":"$id","components":[{"id":"root","component":"Column","children":[${blocks.indices.joinToString { "\"b$it\"" }}]},${blocks.mapIndexed { i, b -> """{"id":"b$i",${b.trim().drop(1)}""" }.joinToString()}]}}]}""",
    ))
    fun card(chat: String, id: String) = event(chat, "ACTIVITY_SNAPSHOT", "messageId" to id, "activityType" to "pi.card", "replace" to true, "content" to buildJsonObject { put("card", id) })
    fun source(chat: String, n: Int, title: String, url: String? = null) = event(chat, "ACTIVITY_SNAPSHOT", "messageId" to "src_$n", "activityType" to "pi.source", "replace" to true, "content" to buildJsonObject { put("n", n); put("title", title); put("detail", "sky.example"); url?.let { put("url", it) }; put("at", System.currentTimeMillis()) })
    /** Reasons, each as claim, source, quote and whether it was found. */
    fun why(chat: String, id: String, sure: String, vararg claims: com.ryderdavid.pilauncher.pi.Claim) = event(chat, "ACTIVITY_SNAPSHOT", "messageId" to id, "activityType" to "pi.why", "replace" to true, "content" to wire.parseToJsonElement(wire.encodeToString(com.ryderdavid.pilauncher.pi.Reasons(sure, claims.toList()))))
    fun without(chat: String, id: String, vararg sources: Pair<Int, String>) = event(chat, "ACTIVITY_SNAPSHOT", "messageId" to id, "activityType" to "pi.without", "replace" to true, "content" to buildJsonObject { put("sources", JsonArray(sources.map { (n, t) -> buildJsonObject { put("n", n); put("title", t) } })) })
    fun finished(chat: String, run: String, outcome: String = "success") = event(chat, "RUN_FINISHED", "threadId" to chat, "runId" to run, "outcome" to buildJsonObject { put("type", outcome) })
    /** Cuts every open line, as a lost network does. */
    fun drop() = synchronized(chats) { cut++; (chats as Object).notifyAll() }

    private fun line(chat: String, after: Long): MockResponse {
        joined += after
        val mine = cut
        return MockResponse.Builder().addHeader("content-type", "text/event-stream").onResponseEnd(SocketEffect.ShutdownConnection).body(object : MockResponseBody {
            override val contentLength = -1L
            override fun writeTo(sink: BufferedSink) {
                var at = after.toInt()
                sink.writeUtf8(": hello\n\n").flush()
                while (true) {
                    val news = synchronized(chats) {
                        while (cut == mine && !closed && chats[chat]!!.size <= at) (chats as Object).wait(200)
                        if (cut != mine || closed) return
                        chats[chat]!!.drop(at)
                    }
                    news.forEach { sink.writeUtf8("id: ${++at}\ndata: $it\n\n") }
                    sink.flush()
                }
            }
        }).build()
    }

    private fun answer(request: RecordedRequest): MockResponse {
        val path = request.url.encodedPath
        if (path.startsWith("/v1/chats/") && path.endsWith("/events") && !revoked) {
            val chat = path.split("/")[3]
            if (synchronized(chats) { chat !in chats }) return refusal(404, "no_chat", "There is no such conversation.")
            return line(chat, request.url.queryParameter("after")!!.toLong())
        }
        return plain(request)
    }
    @Synchronized private fun plain(request: RecordedRequest): MockResponse {
        val path = request.url.encodedPath
        if (path == "/pair") {
            val body = body(request)
            asked += "POST /pair" to body
            return if (body["code"]!!.jsonPrimitive.content == code) json("""{"phone":"phone-1","token":"token-1","feed":"$feed"}""").also { revoked = false } else refusal(410, "old_code", "This code was used before or is older than five minutes. Make a new one on your Mac and scan it.")
        }
        if (revoked || request.headers["Authorization"] != "Bearer token-1") return refusal(401, "unauthorized", "This phone is no longer connected. Connect it again to carry on.")
        // The phone says this by itself. The rest is what the owner did.
        if (path == "/v1/me/zone") return control.answer(request.method, path, body(request))!!.let { MockResponse.Builder().code(it.first).build() }
        if (request.method != "GET") asked += "${request.method} $path" to body(request)
        control.answer(request.method, path, if (request.method == "GET") JsonObject(emptyMap()) else asked.last().second)?.let { (status, text) -> return if (text.isEmpty()) MockResponse.Builder().code(status).build() else json(text, status) }
        return when {
            path == "/v1/feed" -> {
                val since = request.url.queryParameter("since")!!.toLong()
                val reset = since > 0 && request.url.queryParameter("feed") != feed
                if (since >= version && !reset && request.url.queryParameter("wait") != "0") (this as Object).wait(hold)
                val news = entries.values.filter { it.version > (if (reset) 0 else since) }
                json("""{"feed":"$feed","version":$version,"reset":$reset,"entries":${wire.encodeToString(news)}}""")
            }
            path == "/v1/chats/run" -> {
                val body = asked.last().second
                val (chat, run) = body["threadId"]!!.jsonPrimitive.content to body["runId"]!!.jsonPrimitive.content
                val said = body["messages"]!!.jsonArray.last().jsonObject["content"]!!.jsonPrimitive.content
                onSay(chat, run, said, body) ?: json("""{"chat":"$chat","run":"$run","role":"desk"}""", 202)
            }
            path == "/v1/brief" -> brief?.let { json(wire.encodeToString(it)) } ?: refusal(500, "broken", "Not now.")
            path == "/v1/brief/look" -> json("""{"run":"r1"}""", 202)
            path == "/v1/chats" -> json(chatList)
            path.startsWith("/v1/tiles/") && "/checks" !in path -> tile(request.method, path.split("/"))
            path == "/v1/tiles/checks" -> json("""{"drafts":${wire.encodeToString(drafts.toList())},"more":$making}""")
            path.startsWith("/v1/tiles/checks/") -> {
                val id = path.substringAfterLast('/')
                if (drafts.none { it.id == id }) refusal(409, "older_draft", "There is a newer draft by now.")
                else { checked[id] = wire.decodeFromString(asked.last().second.toString()); drafts.removeIf { it.id == id }; MockResponse.Builder().code(204).build() }
            }
            path.startsWith("/v1/connections/") && path.endsWith("/read") -> { val name = java.net.URLDecoder.decode(path.split("/")[3], "UTF-8"); reads[name]?.invoke(asked.last().second)?.let { (status, text) -> json(text, status) } ?: refusal(404, "no_connection", "$name isn't connected.") }
            path.startsWith("/v1/scripts/") -> scripts[path.substringAfterLast('/')]?.let { json(it()) } ?: refusal(404, "no_script", "There is no such script.")
            path == "/v1/house/access" -> access?.let { json(wire.encodeToString(it)) } ?: refusal(404, "no_house", "No house is connected on your Mac.")
            path == "/v1/house/evening" -> json(wire.encodeToString(evening))
            path == "/v1/widgets" -> json(wire.encodeToString(widgets.toList()))
            path.startsWith("/v1/widgets/") -> widget(request.method, path.split("/"))
            path == "/v1/days" -> json(wire.encodeToString(days))
            "/sources/" in path -> path.substringAfterLast('/').toInt().let { n -> sources[n]?.let { json(wire.encodeToString(com.ryderdavid.pilauncher.pi.Source(n, "", text = it))) } ?: refusal(410, "source_gone", "This is no longer kept on your Mac, so it can't be checked.") }
            path == "/v1/reading" -> json(wire.encodeToString(shelf.copy(at = System.currentTimeMillis())))
            path.startsWith("/v1/reading/") -> reading(request, path.split("/"))
            path == "/v1/settings" -> { if (request.method == "PATCH") settings = wire.decodeFromString(asked.last().second.toString()); json(wire.encodeToString(settings)) }
            path == "/v1/levels" -> json("""[{"action":"list.add","label":"Add to a list","level":"direct","usual":"direct","min":"direct"},{"action":"mail.send","label":"Send mail","level":"ask","usual":"ask","min":"ask"}]""")
            path.endsWith("/decide") -> decide(entries.values.first { it.card?.id == path.split("/")[3] })
            path.endsWith("/edit") -> edit(entries.values.first { it.card?.id == path.split("/")[3] })
            posts.keys.any { path.endsWith(it) } -> { posts.entries.first { path.endsWith(it.key) }.value(path.split("/")[3]); json("{}", 202) }
            path.startsWith("/v1/levels/") -> json("{}")
            else -> json("{}")
        }
    }
    /** What each connection answers a tile. */
    val reads = java.util.concurrent.ConcurrentHashMap<String, (JsonObject) -> Pair<Int, String>>()
    /** Tiles being made, and those that are kept with their versions. A test moves them on. */
    val makings = java.util.concurrent.ConcurrentHashMap<String, com.ryderdavid.pilauncher.tiles.Making>()
    val tiles = java.util.concurrent.ConcurrentHashMap<String, com.ryderdavid.pilauncher.tiles.KnownTile>()
    private fun tile(method: String, path: List<String>): MockResponse {
        fun gone() = refusal(404, "no_tile", "Your Mac doesn't know this tile.")
        fun settled(tile: com.ryderdavid.pilauncher.tiles.KnownTile) = tile.let { tiles[it.id] = it; json("""{"tile":${wire.encodeToString(it)},"change":{"id":"chg-${it.version}","title":"Changed"}}""") }
        if (path[3] != "makings") {
            val it = tiles[path[3]] ?: return if (method == "DELETE") json("{}") else gone()
            return when { method == "DELETE" -> { tiles.remove(it.id); json("{}") }; path.size > 4 -> settled(it.copy(version = path[5].toInt(), text = it.text.replace("v${it.version}", "v${path[5]}"))); else -> json(wire.encodeToString(it)) }
        }
        val id = path.getOrNull(4) ?: return json(wire.encodeToString(makings.values.filter { it.open }))
        val body = if (method == "GET") JsonObject(emptyMap()) else asked.last().second
        if (method == "PUT") makings.getOrPut(id) { com.ryderdavid.pilauncher.tiles.Making(id, body["words"]!!.jsonPrimitive.content, body["size"]!!.jsonPrimitive.content, (body["tile"] as? JsonObject)?.get("id")?.jsonPrimitive?.content) }
        val it = makings[id] ?: return gone()
        when (path.getOrNull(5)) {
            "tell" -> makings[id] = it.copy(status = "working", step = "writing", words = (body["text"] as? JsonPrimitive)?.takeIf { t -> t.isString }?.content ?: it.words)
            "script" -> makings[id] = it.copy(status = "working", scripts = emptyList())
            "keep" -> {
                val draft = it.draft ?: return refusal(409, "no_draft", "There is no draft that works yet.")
                makings[id] = it.copy(status = "kept")
                val was = it.tile?.let { t -> tiles[t] }
                val n = (was?.versions?.maxOf { v -> v.n } ?: 0) + 1
                return settled(com.ryderdavid.pilauncher.tiles.KnownTile(it.tile ?: "tile-1", draft.name, draft.size, draft.text, n, listOf(com.ryderdavid.pilauncher.tiles.Version(n, draft.name, it.words, draft.line, System.currentTimeMillis())) + was?.versions.orEmpty()))
            }
        }
        if (method == "DELETE") { makings[id] = it.copy(status = "dropped"); return json("{}") }
        return json(wire.encodeToString(makings.getValue(id)))
    }
    /** What Pi may do, and the rules around it. */
    val control = FakeControl()
    private fun body(request: RecordedRequest) = (request.body?.utf8()?.ifEmpty { null }?.let { wire.parseToJsonElement(it) } as? JsonObject) ?: JsonObject(emptyMap())

    /** Answers kept as widgets, by the rules of the service: the same id twice is one. */
    val widgets = java.util.concurrent.CopyOnWriteArrayList<com.ryderdavid.pilauncher.widgets.KeptAnswer>()
    var onWidget: (JsonObject) -> com.ryderdavid.pilauncher.widgets.KeptAnswer? = { null }
    private fun widget(method: String, path: List<String>): MockResponse {
        val id = path[3]
        return when {
            method == "DELETE" -> { widgets.removeIf { it.id == id }; MockResponse.Builder().code(204).build() }
            method == "PUT" -> (widgets.firstOrNull { it.id == id } ?: onWidget(asked.last().second)?.copy(id = id)?.also { widgets += it })?.let { json(wire.encodeToString(it)) } ?: refusal(409, "nothing_said", "There is no answer to keep yet.")
            else -> widgets.indexOfFirst { it.id == id }.let { at -> widgets[at] = widgets[at].copy(busy = true); json(wire.encodeToString(widgets[at]), 202) }
        }
    }

    private fun reading(request: RecordedRequest, path: List<String>): MockResponse {
        val id = path[3]
        if (request.method == "GET") return when {
            path.size > 4 -> MockResponse.Builder().addHeader("content-type", "image/png").body(okio.Buffer().write(PNG)).build()
            else -> articles[id]?.let { json(wire.encodeToString(it)) } ?: refusal(409, "not_yet", "Your Mac is still fetching this one.")
        }
        vaultSays?.let { (code, why) -> return refusal(409, code, why) }
        val body = asked.last().second
        val marks = shelf.marks[id].orEmpty()
        when {
            path[4] == "read" -> shelf = shelf.copy(items = shelf.items.map { if (it.id == id) it.copy(done = body["read"].toString() == "true") else it })
            request.method == "DELETE" -> shelf = shelf.copy(marks = shelf.marks + (id to marks.filter { it.id != path[5] }))
            marks.none { it.id == path[5] } -> shelf = shelf.copy(marks = shelf.marks + (id to marks + com.ryderdavid.pilauncher.pi.Mark(path[5], body["kind"]!!.jsonPrimitive.content, body["text"]!!.jsonPrimitive.content, body["block"]!!.jsonPrimitive.content.toIntOrNull(), 1)))
        }
        if (loseAnswers > 0) { loseAnswers--; return MockResponse.Builder().onResponseStart(SocketEffect.ShutdownConnection).build() }
        return json("{}")
    }

    private fun decide(entry: Entry): MockResponse {
        val body = asked.last().second
        onDecide?.invoke(body)?.let { return it }
        val card = entry.card!!
        if (body["digest"]!!.jsonPrimitive.content != card.digest) return refusal(409, "card_changed", "This card has changed.", card)
        if (card.status != "pending") return json(wire.encodeToString(card))
        val yes = body["approve"]!!.jsonArray.map { it.jsonPrimitive.content }
        val next = card.copy(status = if (yes.isEmpty()) "declined" else "decided", items = card.items.map { if (it.id in yes) it.copy(status = "done", canUndo = it.action == "list.add") else it.copy(status = "skipped") })
        put(entry.copy(card = next, section = "done", detail = "Done", at = System.currentTimeMillis()))
        return json(wire.encodeToString(next))
    }
    private fun edit(entry: Entry): MockResponse {
        val (digest, id) = asked.last().second.let { it["digest"]!!.jsonPrimitive.content to it["item"]!!.jsonPrimitive.content }
        val card = entry.card!!
        if (digest != card.digest) return refusal(409, "card_changed", "This card has changed.", card)
        val args = asked.last().second["args"]!!.jsonObject
        val text = args["text"]!!.jsonPrimitive.content
        val next = card.copy(digest = card.digest + "+", items = card.items.map { if (it.id == id) it.copy(args = args, lines = listOf(text), edited = true, fields = it.fields.map { f -> f.copy(value = text) }) else it })
        put(entry.copy(card = next))
        return json(wire.encodeToString(next))
    }

    companion object {
        /** A real picture of one pixel. */
        val PNG: ByteArray = java.util.Base64.getDecoder().decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg==")
        fun item(id: String, text: String, action: String = "mail.send", title: String = "Send this reply to Priya?", verb: String = "Send", level: String = "ask") =
            Item(id, action, JsonObject(mapOf("text" to JsonPrimitive(text))), level, title = title, lines = listOf(text), verb = verb, fields = listOf(Field("text", "Text", true, text)), canAlways = action == "list.add")
        fun needs(name: String, vararg items: Item, why: String? = null, alert: String = "sent", at: Long = System.currentTimeMillis(), role: String = "desk") = Entry(
            "card:$name", section = "needs", kind = "card", role = role, title = items.singleOrNull()?.title ?: "${items.size} things to check", detail = why, at = at, alert = alert,
            card = Card(name, role, status = "pending", digest = "digest-$name", items = items.toList(), needsFingerprint = items.any { it.level == "fingerprint" }, fromPi = FromPi(why)),
        )
    }
}

class FakeLinks(var link: Link? = null) : Links {
    override fun load() = link
    override fun save(link: Link) { this.link = link }
    override fun forget() { link = null }
    override val install = "install-of-the-test-phone"
}

class FakeSecret(var text: String? = null) : com.ryderdavid.pilauncher.pi.Secret {
    override fun load() = text
    override fun save(text: String) { this.text = text }
    override fun forget() { text = null }
}

/** Signs with whatever [answer] says: a signature, null for "cancelled". */
class FakeFingerprint(var answer: String? = "signed", var hasKey: Boolean = true) : Fingerprint {
    val signed = mutableListOf<String>()
    override fun newKey() = if (hasKey) ProofKey("proof-1", "public-1") else null
    override fun forgetAllBut(name: String?) = Unit
    override suspend fun sign(key: String?, text: String, title: String): String? {
        if (!hasKey) throw NoFingerprint()
        signed += text
        return answer
    }
}

/**
 * The simulator's own library prepares itself when the first picture is read. If that first time is in the background, just as
 * a test ends, it can't find its classes any more and stops the whole test process ("Class not found: java/nio/ShortBuffer").
 * So it reads one here, before a test begins. A real phone does this when it starts.
 */
private val ready by lazy {
    val file = java.io.File.createTempFile("pixel", ".png").apply { writeBytes(PIXEL); deleteOnExit() }
    checkNotNull(android.graphics.BitmapFactory.decodeFile(file.path)); file.delete()
}
private val PIXEL = java.util.Base64.getDecoder().decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg==")

/** Parts for a phone that is connected to [mac], unless [links] says otherwise. */
fun fakeParts(context: Context, mac: FakeMac, apps: FakeApps = FakeApps(), links: FakeLinks = FakeLinks(Link(mac.url, "token-1", "phone-1", "proof-1")), fingerprint: FakeFingerprint = FakeFingerprint(), houseKey: FakeSecret = FakeSecret(), ear: FakeEar = FakeEar(), mouth: FakeMouth = FakeMouth(), telescope: com.ryderdavid.pilauncher.stand.Telescope = com.ryderdavid.pilauncher.stand.NoTelescope, whereabouts: com.ryderdavid.pilauncher.tiles.Whereabouts = FakeWhere(allowed = false), web: OkHttpClient = FakeWeb().client, stage: com.ryderdavid.pilauncher.tiles.Stage? = null, player: com.ryderdavid.pilauncher.shade.Player? = FakePlayer()) =
    ready.let { Parts(context, apps, mac.client, links, fingerprint, houseKey = houseKey, ear = ear, mouth = mouth, telescope = telescope, whereabouts = whereabouts, web = web, stage = stage, player = player) }

/** Lets the main thread and the network do their work until something is true. */
fun until(what: String, ms: Long = 40_000, check: () -> Boolean) {
    val end = System.currentTimeMillis() + ms
    while (!check()) {
        check(System.currentTimeMillis() < end) { "Waited too long for $what" }
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20))
        Thread.sleep(5)
    }
}
/** Does [work] the way the app does: the main thread goes on meanwhile. Blocking it can wait forever for something that needs it. */
fun <T> finish(what: String, work: suspend () -> T): T {
    val job = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Main).async { runCatching { work() } }
    until(what) { job.isCompleted }
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class) return job.getCompleted().getOrThrow()
}
fun passTime(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

/** Ears that hear what the test says. */
class FakeEar(override var way: com.ryderdavid.pilauncher.voice.Ear.Way = com.ryderdavid.pilauncher.voice.Ear.Way.OnPhone) : com.ryderdavid.pilauncher.voice.Ear {
    private var hear: ((com.ryderdavid.pilauncher.voice.Heard) -> Unit)? = null
    var stays = false
    var starts = 0
    val on get() = hear != null
    override fun start(stay: Boolean, hear: (com.ryderdavid.pilauncher.voice.Heard) -> Unit) { starts++; stays = stay; this.hear = hear }
    override fun stop() { hear = null }
    /** Part of a sentence. */
    fun sofar(text: String) { hear?.invoke(com.ryderdavid.pilauncher.voice.Heard.Sofar(text)) }
    fun say(text: String) { val to = hear ?: error("nobody listens"); to(com.ryderdavid.pilauncher.voice.Heard.Sofar(text)); hear?.invoke(com.ryderdavid.pilauncher.voice.Heard.Said(text)); if (!stays) over() }
    fun over(why: String? = null) { hear.also { hear = null }?.invoke(com.ryderdavid.pilauncher.voice.Heard.Over(why)) }
}
/** Says things in no time, unless [slow]. Then the test decides when a sentence ends. */
class FakeMouth(var slow: Boolean = false, var works: Boolean = true) : com.ryderdavid.pilauncher.voice.Mouth {
    /** What was said to the end, and what was begun. */
    val said = mutableListOf<String>()
    val begun = mutableListOf<String>()
    private var now: Pair<String, (Boolean) -> Unit>? = null
    val speaking get() = now?.first
    override fun say(text: String, done: (Boolean) -> Unit) { hush(); begun += text; if (!works) return done(false); now = text to done; if (!slow) finish() }
    fun finish() { val (text, done) = now ?: return; now = null; said += text; done(true) }
    override fun hush() { val was = now ?: return; now = null; was.second(false) }
}
