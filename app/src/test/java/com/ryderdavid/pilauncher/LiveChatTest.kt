package com.ryderdavid.pilauncher

import com.agui.core.types.AgUiV1
import com.agui.core.types.BaseEvent
import com.ryderdavid.pilauncher.pi.Block
import com.ryderdavid.pilauncher.pi.Check
import com.ryderdavid.pilauncher.pi.Part
import com.ryderdavid.pilauncher.pi.Talk
import com.ryderdavid.pilauncher.pi.readEvent
import com.ryderdavid.pilauncher.pi.wire
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/** A conversation that the real service sent, recorded by service/test/sample.ts. */
val SAMPLE: List<JsonObject> = wire.parseToJsonElement(File("../catalog/conversation.json").readText()).jsonArray.map { JsonObject(it.jsonObject - "seq") }

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LiveChatTest {
    private val mac = FakeMac()
    private lateinit var parts: Parts
    private val chats get() = parts.chats
    private val talk get() = chats.open.value!!

    @Before fun connect() { parts = fakeParts(RuntimeEnvironment.getApplication(), mac) }
    @After fun close() { chats.rest(); parts.mac.rest(); mac.close() }
    private fun words(talk: Talk) = talk.parts.filterIsInstance<Part.Words>().map { it.text }

    @Test fun `agui-client-compat`() {
        // AG-UI's own strict reader takes every event the service sends, and none of them is a custom one.
        val read: List<BaseEvent> = SAMPLE.map { AgUiV1.decodeEvent(it) }
        assertEquals(SAMPLE.map { it["type"]!!.jsonPrimitive.content }, read.map { it.eventType.name })
        assertTrue(read.none { it.eventType.name in setOf("CUSTOM", "RAW") })
        // What the app sends is what AG-UI calls an input.
        mac.onSay = { chat, _, _, body -> AgUiV1.decodeRunAgentInput(body); mac.event(chat, SAMPLE[0].toString()); null }
        chats.say("Is tonight worth setting up for?"); chats.follow()
        until("the answer") { chats.open.value?.role == "scout" }
        val body = mac.asked.single { it.first == "POST /v1/chats/run" }.second
        assertTrue("no tools and no approvals leave the phone this way", body["tools"].let { it == null || it.jsonArray.isEmpty() } && "resume" !in body)
    }

    @Test fun `the whole sample becomes parts`() {
        val talk = SAMPLE.foldIndexed(Talk("chat_sample0001")) { i, t, e -> t.with(i + 1L, readEvent(e.toString())) }
        assertEquals(
            listOf("Mine", "Looked", "Why", "Blocks", "Words", "Mine", "Words", "Entry", "Words", "Mine", "Passed", "Blocks", "Words", "Mine", "Words", "Stopped", "Without", "Why", "Words", "Mine", "Trouble"),
            talk.parts.map { it::class.simpleName },
        )
        assertEquals(listOf("Read sky.example", "Read moon.example"), (talk.parts[1] as Part.Looked).tools.map { it.label })
        assertTrue((talk.parts[1] as Part.Looked).tools.all { it.state == Check.State.Done })
        val why = (talk.parts[2] as Part.Why).why
        assertEquals("fairly", why.sure); assertEquals(listOf(true, false), why.claims.map { it.checked })
        assertEquals(listOf(1 to "Sky tonight", 2 to "Moon tonight"), talk.sources.map { it.n to it.title })
        assertEquals("the second one was left out later", listOf(2), talk.without)
        assertEquals("Timeline", (talk.parts[3] as Part.Blocks).blocks.single().name)
        assertEquals(false, talk.busy)
        assertEquals("scout", talk.role)
    }

    @Test fun `Dropped mid-reply`() {
        val chat = "chat_sample0001"
        mac.event(chat, SAMPLE[0].toString())
        chats.show(chat); chats.follow()
        var sent = 1
        for (event in SAMPLE.drop(1)) {
            mac.event(chat, event.toString())
            // The line breaks at five places, one of them twice in a row.
            if (++sent in setOf(6, 13, 15, 16, 30)) { until("event ${sent - 1}") { talk.last >= sent - 1 }; mac.drop() }
        }
        until("the rest") { talk.last == SAMPLE.size.toLong() }
        assertTrue("it rejoined from where it was: ${mac.joined}", mac.joined.size >= 5 && mac.joined.drop(1).all { it > 0 })
        assertEquals(SAMPLE.foldIndexed(Talk(chat)) { i, t, e -> t.with(i + 1L, readEvent(e.toString())) }.parts, talk.parts)
        assertTrue(words(talk)[0].startsWith("Yes. It clears at **9:40** and the Rosette Nebula stays high until about 2."))
    }

    @Test fun `App closed mid-reply`() {
        val chat = "chat_a_long_one"
        mac.started(chat, "run_1", said = "Is tonight good?")
        mac.words(chat, "m1", "It clears ", end = false)
        chats.show(chat); chats.follow()
        until("the beginning") { words(talk).any { it.startsWith("It clears") } }
        // The app goes away, and the answer is finished without it.
        chats.rest(); parts.mac.rest(); mac.drop()
        mac.event(chat, "TEXT_MESSAGE_CONTENT", "messageId" to "m1", "delta" to "at nine.")
        mac.event(chat, "TEXT_MESSAGE_END", "messageId" to "m1")
        mac.finished(chat, "run_1")
        mac.offline = true
        parts = fakeParts(RuntimeEnvironment.getApplication(), mac)
        chats.show(chat); chats.follow()
        until("what the phone had") { chats.open.value?.parts?.size == 2 }
        assertEquals("shown at once, before the Mac is reached", listOf("It clears "), words(talk))
        mac.offline = false
        chats.hurry()
        until("the finished answer") { !talk.busy }
        assertEquals(listOf("It clears at nine."), words(talk))
        assertEquals("only what was missing was fetched", 3L, mac.joined.last())
    }

    @Test fun `words that didn't arrive are kept, and go out once the Mac is back`() {
        mac.offline = true
        mac.onSay = { chat, run, said, _ -> mac.started(chat, run, said = said); mac.words(chat, "m", "Hello."); mac.finished(chat, run); null }
        val chat = chats.say("Are you there?")
        until("the trouble") { (chats.open.value?.parts?.lastOrNull() as? Part.Mine)?.problem != null }
        assertEquals("Not sent. Your Mac can't be reached.", (talk.parts.single() as Part.Mine).problem)
        // The app restarts, and nothing is lost.
        chats.rest()
        parts = fakeParts(RuntimeEnvironment.getApplication(), mac)
        mac.offline = false
        parts.mac.follow()
        chats.show(chat); chats.follow()
        until("the answer") { chats.open.value?.let { words(it) } == listOf("Hello.") }
        assertEquals(1, talk.parts.count { it is Part.Mine })
        assertEquals("one message, however often it was sent", 1, mac.asked.filter { it.first == "POST /v1/chats/run" }.map { it.second["runId"] }.distinct().size)
    }

    @Test fun `an answer that arrives after the phone was disconnected is not kept`() {
        // Holds back everything meant for storage, so the disconnect comes in between.
        val waiting = java.util.concurrent.LinkedBlockingQueue<Runnable>()
        var hold = false
        val slow = object : kotlinx.coroutines.CoroutineDispatcher() {
            override fun dispatch(context: kotlin.coroutines.CoroutineContext, block: Runnable) { if (hold) waiting += block else kotlinx.coroutines.Dispatchers.IO.dispatch(context, block) }
        }
        val app = RuntimeEnvironment.getApplication()
        parts = Parts(app, FakeApps(), mac.client, FakeLinks(com.ryderdavid.pilauncher.pi.Link(mac.url, "token-1", "phone-1")), FakeFingerprint(), slow)
        mac.put(FakeMac.needs("a", FakeMac.item("i1", "A secret."))); mac.started("chat_1", "run_1", said = "Tell me"); mac.words("chat_1", "m", "A secret.")
        chats.show("chat_1"); until("the empty conversation") { chats.open.value != null }; shadowsIdle()
        hold = true
        parts.mac.follow(); chats.follow()
        until("two answers on their way to storage") { waiting.size >= 2 }
        parts.mac.disconnect()
        hold = false
        while (true) (waiting.poll() ?: break).run()
        repeat(20) { passTime(20); Thread.sleep(5) }
        val store = com.ryderdavid.pilauncher.pi.Store(app)
        assertEquals(emptyList<Any>(), store.entries()); assertEquals(emptyList<Any>(), store.events("chat_1"))
        assertEquals(emptyMap<String, Any>(), parts.mac.now.value.entries); assertEquals(null, chats.open.value)
    }
    private fun shadowsIdle() = repeat(10) { passTime(20); Thread.sleep(5) }

    @Test fun `nothing the Mac repeats is shown twice`() {
        val twice = (SAMPLE + SAMPLE).foldIndexed(Talk("c")) { i, t, e -> t.with(i + 1L, readEvent(e.toString())) }
        assertEquals(twice.parts.map { it.key }.distinct(), twice.parts.map { it.key })
    }

    @Test fun `a surface from another catalog or without a root still gives its words`() {
        val odd = wire.parseToJsonElement("""{"a2ui_operations":[{"createSurface":{"catalogId":"other/v9"}},{"updateComponents":{"components":[{"id":"x","component":"Map","title":"The way home"}]}}]}""").jsonObject
        val talk = Talk("c").with(1, readEvent("""{"type":"ACTIVITY_SNAPSHOT","messageId":"s","activityType":"a2ui-surface","content":$odd,"replace":true}"""))
        assertEquals(listOf(Block("", JsonObject(mapOf("title" to wire.parseToJsonElement("\"The way home\""))))), (talk.parts.single() as Part.Blocks).blocks)
        assertEquals("newer kinds of event are left out", talk.parts, talk.with(2, readEvent("""{"type":"SOMETHING_NEW","x":1}""")).parts)
    }
}
