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
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import org.robolectric.Shadows.shadowOf
import java.io.IOException
import java.time.Duration
import java.util.Collections

/** Stands in for the service: a feed with versions, and cards that can be decided, corrected and refused. */
class FakeMac {
    private val server = MockWebServer()
    @Volatile var offline = false
    @Volatile var revoked = false
    @Volatile var feed = "feed-1"
    private var version = 0L
    private val entries = LinkedHashMap<String, Entry>()
    /** Every request that changed something, as "METHOD path body". */
    val asked: MutableList<Pair<String, JsonObject>> = Collections.synchronizedList(mutableListOf())
    /** Runs in place of the usual answer to a decision. */
    @Volatile var onDecide: ((JsonObject) -> MockResponse?)? = null
    @Volatile var code = "a-good-code-that-is-long"
    @Volatile var settings = Settings()

    val client = Client(OkHttpClient.Builder().addInterceptor { if (offline) throw IOException("offline") else it.proceed(it.request()) }.build())
    val url: String get() = "http://127.0.0.1:${server.port}/"
    fun link(secret: String = code) = "pilauncher://pair?u=${java.net.URLEncoder.encode(url, "UTF-8")}&c=$secret"

    init {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = answer(request)
        }
        server.start(java.net.InetAddress.getByName("127.0.0.1"), 0)
    }
    fun close() = server.close()

    @Synchronized fun put(entry: Entry) { entries[entry.subject] = entry.copy(version = ++version); (this as Object).notifyAll() }
    @Synchronized fun remove(subject: String) = put(Entry(subject, gone = true))
    @Synchronized fun card(subject: String) = entries.getValue(subject).card!!
    fun decisions() = asked.filter { it.first.endsWith("/decide") }.map { it.second }

    private fun json(value: String, status: Int = 200) = MockResponse.Builder().code(status).addHeader("content-type", "application/json").body(value).build()
    fun refusal(status: Int, code: String, message: String, card: Card? = null) = json("""{"code":"$code","message":"$message"${if (card == null) "" else ""","card":${wire.encodeToString(card)}"""}}""", status)

    @Synchronized private fun answer(request: RecordedRequest): MockResponse {
        val path = request.url.encodedPath
        if (path == "/pair") {
            val body = body(request)
            asked += "POST /pair" to body
            return if (body["code"]!!.jsonPrimitive.content == code) json("""{"phone":"phone-1","token":"token-1","feed":"$feed"}""").also { revoked = false } else refusal(410, "old_code", "This code was used before or is older than five minutes. Make a new one on your Mac and scan it.")
        }
        if (revoked || request.headers["Authorization"] != "Bearer token-1") return refusal(401, "unauthorized", "This phone is no longer connected. Connect it again to carry on.")
        if (request.method != "GET") asked += "${request.method} $path" to body(request)
        return when {
            path == "/v1/feed" -> {
                val since = request.url.queryParameter("since")!!.toLong()
                val reset = since > 0 && request.url.queryParameter("feed") != feed
                if (since >= version && !reset && request.url.queryParameter("wait") != "0") (this as Object).wait(150)
                val news = entries.values.filter { it.version > (if (reset) 0 else since) }
                json("""{"feed":"$feed","version":$version,"reset":$reset,"entries":${wire.encodeToString(news)}}""")
            }
            path == "/v1/settings" -> { if (request.method == "PATCH") settings = wire.decodeFromString(asked.last().second.toString()); json(wire.encodeToString(settings)) }
            path == "/v1/levels" -> json("""[{"action":"list.add","label":"Add to a list","level":"direct","usual":"direct","min":"direct"},{"action":"mail.send","label":"Send mail","level":"ask","usual":"ask","min":"ask"}]""")
            path.endsWith("/decide") -> decide(entries.values.first { it.card?.id == path.split("/")[3] })
            path.endsWith("/edit") -> edit(entries.values.first { it.card?.id == path.split("/")[3] })
            path.startsWith("/v1/levels/") -> json("{}")
            else -> json("{}")
        }
    }
    private fun body(request: RecordedRequest) = (request.body?.utf8()?.ifEmpty { null }?.let { wire.parseToJsonElement(it) } as? JsonObject) ?: JsonObject(emptyMap())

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
        fun item(id: String, text: String, action: String = "mail.send", title: String = "Send this reply to Priya?", verb: String = "Send", level: String = "ask") =
            Item(id, action, JsonObject(mapOf("text" to JsonPrimitive(text))), level, title = title, lines = listOf(text), verb = verb, fields = listOf(Field("text", "Text", true, text)), canAlways = action == "list.add")
        fun needs(name: String, vararg items: Item, why: String? = null, alert: String = "sent", at: Long = System.currentTimeMillis()) = Entry(
            "card:$name", section = "needs", kind = "card", role = "desk", title = items.singleOrNull()?.title ?: "${items.size} things to check", detail = why, at = at, alert = alert,
            card = Card(name, "desk", "pending", "digest-$name", items.toList(), items.any { it.level == "fingerprint" }, FromPi(why)),
        )
    }
}

class FakeLinks(var link: Link? = null) : Links {
    override fun load() = link
    override fun save(link: Link) { this.link = link }
    override fun forget() { link = null }
    override val install = "install-of-the-test-phone"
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

/** Parts for a phone that is connected to [mac], unless [links] says otherwise. */
fun fakeParts(context: Context, mac: FakeMac, apps: FakeApps = FakeApps(), links: FakeLinks = FakeLinks(Link(mac.url, "token-1", "phone-1", "proof-1")), fingerprint: FakeFingerprint = FakeFingerprint()) =
    Parts(context, apps, mac.client, links, fingerprint)

/** Lets the main thread and the network do their work until something is true. */
fun until(what: String, ms: Long = 10_000, check: () -> Boolean) {
    val end = System.currentTimeMillis() + ms
    while (!check()) {
        check(System.currentTimeMillis() < end) { "Waited too long for $what" }
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20))
        Thread.sleep(5)
    }
}
fun passTime(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))
