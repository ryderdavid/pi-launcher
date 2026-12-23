package com.ryderdavid.pilauncher

import com.ryderdavid.pilauncher.pi.Access
import com.ryderdavid.pilauncher.pi.wire
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.concurrent.CopyOnWriteArrayList

/** An invented house that speaks Home Assistant's own language over its websocket. Nothing in it is real. */
class FakeHouse {
    data class Called(val service: String, val ids: List<String>, val data: JsonObject)

    val calls = CopyOnWriteArrayList<Called>()
    /** Things that take an order and then do nothing. */
    val stubborn = CopyOnWriteArrayList<String>()
    @Volatile var key = KEY
    /** What was, by hours ago. */
    val past = java.util.concurrent.ConcurrentHashMap<String, List<Pair<Double, String>>>()
    /** The last day is only told once this is done, as a busy house does. */
    @Volatile var historyWaits: java.util.concurrent.CountDownLatch? = null
    /** How long a lock takes. */
    @Volatile var slow = 0L
    private val things = LinkedHashMap<String, Pair<String, JsonObject>>()
    private val lines = CopyOnWriteArrayList<Pair<WebSocket, Int>>()
    private var server = MockWebServer()
    private var port = 0
    val url get() = "http://127.0.0.1:$port"
    fun access(lookOnly: Boolean = false) = Access(url, key, lookOnly)

    init {
        thing("light.living_ceiling", "on", """{"friendly_name":"Living room ceiling","brightness":102,"supported_color_modes":["brightness"]}""")
        thing("light.living_corner", "on", """{"friendly_name":"Living room corner","brightness":128,"supported_color_modes":["brightness"]}""")
        thing("light.living_all", "on", """{"friendly_name":"Living room lights","entity_id":["light.living_ceiling","light.living_corner"]}""")
        thing("light.kitchen_counter", "off", """{"friendly_name":"Kitchen counter","supported_color_modes":["brightness"]}""")
        thing("switch.kitchen_kettle", "on", """{"friendly_name":"Kettle"}""")
        thing("lock.front_door", "locked", """{"friendly_name":"Front door"}""")
        thing("cover.garage", "closed", """{"friendly_name":"Garage","device_class":"garage"}""")
        thing("climate.downstairs", "heat", """{"friendly_name":"Heating","current_temperature":67,"temperature":68,"hvac_action":"heating","min_temp":45,"max_temp":85}""")
        thing("scene.good_night", "unknown", """{"friendly_name":"Good night"}""")
        thing("sensor.kitchen_temperature", "66.4", """{"friendly_name":"Kitchen temperature","device_class":"temperature","unit_of_measurement":"°F"}""")
        thing("light.router_led", "on", """{"friendly_name":"Router light"}""")
        start()
    }

    /** Puts something more in the house, before anyone looks. */
    fun thing(id: String, state: String, attributes: String) { things[id] = state to wire.parseToJsonElement(attributes).jsonObject }
    fun state(id: String) = synchronized(things) { things.getValue(id).first }
    /** Something changed in the house itself. */
    fun set(id: String, state: String, vararg more: Pair<String, JsonElement>) {
        synchronized(things) { things[id] = state to JsonObject(things.getValue(id).second + more) }
        val said = buildJsonObject { put("s", state); if (more.isNotEmpty()) put("a", JsonObject(more.toMap())) }
        lines.forEach { (line, n) -> line.send("""{"id":$n,"type":"event","event":{"c":{"$id":{"+":$said}}}}""") }
    }
    fun stop() { lines.clear(); server.close() }
    fun start() {
        server = MockWebServer()
        server.dispatcher = object : Dispatcher() { override fun dispatch(request: RecordedRequest) = if (request.url.encodedPath == "/api/websocket") MockResponse.Builder().webSocketUpgrade(Line()).build() else MockResponse.Builder().code(404).build() }
        server.start(java.net.InetAddress.getByName("127.0.0.1"), port)
        port = server.port
    }

    private inner class Line : WebSocketListener() {
        private var trusted = false
        override fun onOpen(webSocket: WebSocket, response: Response) { webSocket.send("""{"type":"auth_required","ha_version":"2026.12.2"}""") }
        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) { webSocket.close(1000, null) }
        override fun onMessage(webSocket: WebSocket, text: String) {
            val said = wire.parseToJsonElement(text).jsonObject
            val type = said["type"]!!.jsonPrimitive.content
            if (type == "auth") {
                trusted = said["access_token"]!!.jsonPrimitive.content == key
                webSocket.send(if (trusted) """{"type":"auth_ok"}""" else """{"type":"auth_invalid","message":"Invalid access token"}""")
                return
            }
            if (!trusted) { webSocket.close(1008, null); return }
            val id = said["id"]!!.jsonPrimitive.intOrNull!!
            fun result(json: String) = webSocket.send("""{"id":$id,"type":"result","success":true,"result":$json}""")
            when (type) {
                "config/area_registry/list" -> result("""[{"area_id":"living","name":"Living room","floor_id":"ground"},{"area_id":"kitchen","name":"Kitchen","floor_id":"ground"},{"area_id":"hall","name":"Hall","floor_id":"ground"},{"area_id":"attic","name":"Attic","floor_id":"up"}]""")
                "config/floor_registry/list" -> result("""[{"floor_id":"ground","name":"Ground floor","level":0},{"floor_id":"up","name":"Upstairs","level":1}]""")
                "config/device_registry/list" -> result("""[{"id":"kitchen_lamp","area_id":"kitchen"}]""")
                "config/entity_registry/list_for_display" -> result("""{"entity_categories":{"0":"config"},"entities":[{"ei":"light.living_ceiling","ai":"living"},{"ei":"light.living_corner","ai":"living"},{"ei":"light.living_all","ai":"living"},{"ei":"light.kitchen_counter","di":"kitchen_lamp"},{"ei":"switch.kitchen_kettle","ai":"kitchen"},{"ei":"lock.front_door","ai":"hall"},{"ei":"cover.garage"},{"ei":"climate.downstairs","ai":"living"},{"ei":"scene.good_night"},{"ei":"sensor.kitchen_temperature","ai":"kitchen"},{"ei":"light.router_led","ai":"hall","ec":0}]}""")
                "subscribe_entities" -> {
                    result("null")
                    lines += webSocket to id
                    val all = synchronized(things) { things.entries.joinToString(",") { (k, v) -> """"$k":{"s":"${v.first}","a":${v.second},"c":"x","lc":1}""" } }
                    webSocket.send("""{"id":$id,"type":"event","event":{"a":{$all}}}""")
                }
                "call_service" -> {
                    val ids = said["target"]!!.jsonObject["entity_id"]!!.jsonArray.map { it.jsonPrimitive.content }
                    val service = "${said["domain"]!!.jsonPrimitive.content}.${said["service"]!!.jsonPrimitive.content}"
                    val data = said["service_data"] as? JsonObject ?: JsonObject(emptyMap())
                    calls += Called(service, ids, data)
                    result("""{"context":{"id":"1"}}""")
                    ids.filter { it !in stubborn }.forEach { act(it, service, data) }
                }
                "history/history_during_period" -> {
                    historyWaits?.await()
                    val now = System.currentTimeMillis() / 1000.0
                    val asked = said["entity_ids"]!!.jsonArray.single().jsonPrimitive.content
                    val rows = past[asked].orEmpty().joinToString(",") { (hoursAgo, state) -> """{"s":"$state","lu":${now - hoursAgo * 3600}}""" }
                    result(if (rows.isEmpty()) "{}" else """{"$asked":[$rows]}""")
                }
                else -> webSocket.send("""{"id":$id,"type":"result","success":false,"error":{"code":"unknown_command","message":"Unknown command."}}""")
            }
        }
    }
    private fun act(id: String, service: String, data: JsonObject) {
        when (service.substringAfter('.')) {
            "turn_on" -> if (!id.startsWith("scene")) set(id, "on", *listOfNotNull(data["brightness_pct"]?.jsonPrimitive?.doubleOrNull?.let { "brightness" to JsonPrimitive((it * 2.55).toInt()) }).toTypedArray())
            "turn_off" -> set(id, "off")
            "lock" -> set(id, "locked")
            "unlock" -> { set(id, "unlocking"); if (slow > 0) Thread.sleep(slow); set(id, "unlocked") }
            "open_cover" -> set(id, "open")
            "close_cover" -> set(id, "closed")
            "set_temperature" -> set(id, state(id), "temperature" to data["temperature"]!!)
        }
    }

    companion object { const val KEY = "house-key-for-tests-only" }
}
