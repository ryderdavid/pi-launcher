package com.ryderdavid.pilauncher

import android.content.ComponentName
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ResolveInfo
import android.provider.AlarmClock
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import com.ryderdavid.pilauncher.FakeMac.Companion.item
import com.ryderdavid.pilauncher.FakeMac.Companion.needs
import com.ryderdavid.pilauncher.pi.Entry
import com.ryderdavid.pilauncher.pi.Run
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The bar and a conversation, through the real screens, with a Mac that answers what it is told to. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = PiApp::class, qualifiers = "w444dp-h900dp-450dpi")
class ConversationTest {
    @get:Rule val rule = createComposeRule()
    private val app get() = RuntimeEnvironment.getApplication() as PiApp
    private val mac = FakeMac()
    private val apps = FakeApps()

    @Before fun connect() { app.makeParts = { fakeParts(it, mac, apps) } }
    @After fun close() = mac.close()

    private fun start() { Robolectric.buildActivity(MainActivity::class.java, Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)).setup(); see("Ask or open anything") }
    private fun see(text: String) = until("\"$text\"") { rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }
    private fun gone(text: String) = until("\"$text\" to go") { rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isEmpty() }
    private fun type(text: String) { rule.onNodeWithText("Ask or open anything").performClick(); rule.waitForIdle(); rule.onNode(hasSetTextAction()).performTextInput(text); rule.waitForIdle() }
    private fun ask(text: String) { type(text); rule.onNodeWithContentDescription("Ask Pi").performClick() }
    private val sent get() = mac.asked.filter { it.first == "POST /v1/chats/run" }.map { it.second }
    private fun said(body: JsonObject) = body["messages"]!!.jsonArray.last().jsonObject["content"]!!.jsonPrimitive.content
    private fun prop(body: JsonObject, name: String) = body["forwardedProps"]?.jsonObject?.get(name)?.jsonPrimitive?.content
    /** Answers every question with these words, from this role. */
    private fun answers(role: String = "desk", more: (chat: String) -> Unit = {}, words: (String) -> String = { "Hello." }) { mac.onSay = { chat, run, text, _ -> mac.started(chat, run, role, text); mac.words(chat, "m_$run", words(text)); more(chat); mac.finished(chat, run); null } }

    @Test fun `Open an app`() {
        start()
        type("calender")
        see("Calendar")
        rule.onNode(hasSetTextAction()).performImeAction()
        until("the app") { apps.opened == listOf("Calendar") }
        assertEquals("Pi is not involved", emptyList<JsonObject>(), sent)
    }

    @Test fun `Ask Pi`() {
        start()
        mac.offline = true
        ask("Is tonight worth setting up for?")
        // Shown at once, and kept when it can't be sent.
        see("Is tonight worth setting up for?"); see("Not sent. Your Mac can't be reached.")
        answers("keeper") { "Yes, from **9:40**." }
        // When the Mac is back the words go by themselves. Here the owner is faster.
        mac.noNews = true; mac.offline = false
        rule.onNodeWithText("Try again").performClick()
        see("Yes, from 9:40."); gone("Not sent.")
        assertEquals(listOf("Is tonight worth setting up for?"), sent.map(::said).distinct())
        assertEquals("Pi chooses who answers", null, prop(sent.last(), "role"))
        // The next words belong to the same conversation.
        rule.onNode(hasSetTextAction()).performTextInput("And tomorrow?")
        rule.onNodeWithContentDescription("Send").performClick()
        until("the second question") { sent.any { said(it) == "And tomorrow?" } }
        assertEquals(1, sent.map { it["threadId"] }.distinct().size)
    }

    @Test fun `a conversation that is ahead of Now`() {
        mac.hold = 60_000
        start()
        // The card is known to the conversation first. Until Now has been asked, nothing is claimed about it.
        val claimed = java.util.concurrent.atomic.AtomicBoolean()
        answers(more = { chat -> mac.quietly(needs("a", item("i1", "Every weekday at 7."))); mac.card(chat, "a") })
        ask("Every weekday at 7, tell me about the sky")
        until("the card") {
            if (rule.onAllNodesWithText("no longer waits", substring = true).fetchSemanticsNodes().isNotEmpty()) claimed.set(true)
            rule.onAllNodesWithText("Every weekday at 7.").fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals("never said that it is over", false, claimed.get())
    }

    @Test fun `words that didn't leave can be changed`() {
        start()
        mac.offline = true
        ask("Tell Priya yse")
        see("Not sent.")
        rule.onNodeWithText("Change it").performClick()
        rule.onNode(hasSetTextAction()).performTextReplacement("Tell Priya yes")
        answers(); mac.noNews = true; mac.offline = false
        rule.onNodeWithContentDescription("Send").performClick()
        see("Hello.")
        assertEquals(listOf("Tell Priya yes"), sent.map(::said).distinct())
    }

    @Test fun `Enter asks when it is a question, and a role can be picked`() {
        start(); answers("scout")
        type("maps of the moon, which is best?")
        rule.onNodeWithText("Scout").performClick()
        rule.onNode(hasSetTextAction()).performImeAction()
        see("Hello.")
        assertEquals("scout", prop(sent.single(), "role"))
        assertEquals(emptyList<String>(), apps.opened)
    }

    @Test fun `Enter on a real keyboard`() {
        start(); answers()
        type("Is it late?")
        rule.onNode(hasSetTextAction()).performKeyInput { pressKey(Key.Enter) }
        see("Hello.")
        rule.onNode(hasSetTextAction()).performTextInput("One")
        rule.onNode(hasSetTextAction()).performKeyInput { keyDown(Key.ShiftLeft); pressKey(Key.Enter); keyUp(Key.ShiftLeft) }
        rule.onNode(hasSetTextAction()).performTextInput("two")
        rule.onNode(hasSetTextAction()).performKeyInput { pressKey(Key.Enter) }
        until("both questions") { sent.size == 2 }
        assertEquals(listOf("Is it late?", "One\ntwo"), sent.map(::said))
    }

    @Test fun `Keep doing it`() {
        start()
        answers(more = { chat ->
            mac.put(Entry("item:it_1", section = "done", kind = "item", role = "desk", title = "Weekday mornings at 7", detail = "Done without asking", at = System.currentTimeMillis(), item = item("it_1", "Tell me about the weather", "job.create", "Keep doing it").copy(status = "done", canUndo = true)))
            mac.event(chat, "ACTIVITY_SNAPSHOT", "messageId" to "it_1", "activityType" to "pi.item", "replace" to true, "content" to com.ryderdavid.pilauncher.pi.wire.parseToJsonElement("""{"item":"it_1"}"""))
        }) { "I'll tell you every weekday at 7." }
        type("weather")
        rule.onNodeWithText("Keep doing it").performClick()
        rule.waitForIdle()
        rule.onNode(hasSetTextAction()).performImeAction()
        see("Weekday mornings at 7")
        assertEquals("a name like an app's is still for Pi", emptyList<String>(), apps.opened)
        assertEquals("true", prop(sent.single(), "keep"))
        rule.onNodeWithText("Undo").performClick()
        until("the undo") { mac.asked.any { it.first == "POST /v1/items/it_1/undo" } }
    }

    @Test fun `a timer needs only the phone`() {
        start()
        type("timer 10 minutes for the pasta")
        rule.onNodeWithText("Start a timer for 10 minutes").assertIsDisplayed()
        rule.onNode(hasSetTextAction()).performImeAction()
        rule.waitForIdle()
        val asked = shadowOf(app).nextStartedActivity
        assertEquals(AlarmClock.ACTION_SET_TIMER, asked.action)
        assertEquals(600, asked.getIntExtra(AlarmClock.EXTRA_LENGTH, 0))
        assertEquals("the pasta", asked.getStringExtra(AlarmClock.EXTRA_MESSAGE))
        assertEquals(emptyList<JsonObject>(), sent)
    }

    @Test fun `Stop`() {
        start()
        mac.onSay = { chat, run, text, _ -> mac.started(chat, run, said = text); mac.words(chat, "m", "Once upon a time", end = false); null }
        ask("Tell me a long story")
        see("Once upon a time")
        mac.onPost("/stop") { chat -> mac.event(chat, "TEXT_MESSAGE_END", "messageId" to "m"); mac.finished(chat, sent.single()["runId"]!!.jsonPrimitive.content, "cancelled") }
        val before = System.currentTimeMillis()
        rule.onNodeWithContentDescription("Stop").performClick()
        see("You stopped this.")
        assertTrue("within a second", System.currentTimeMillis() - before < 1_000)
        rule.onNodeWithText("Once upon a time").assertIsDisplayed()
        assertTrue(rule.onAllNodesWithContentDescription("Stop").fetchSemanticsNodes().isEmpty())
    }

    @Test fun `Model unavailable`() {
        start()
        mac.onSay = { chat, run, text, _ -> mac.started(chat, run, said = text); mac.event(chat, "RUN_ERROR", "message" to "The model couldn't be reached.", "code" to "failed", "metadata" to com.ryderdavid.pilauncher.pi.wire.parseToJsonElement("""{"runId":"$run"}""")); null }
        ask("Are you there?")
        see("The model couldn't be reached.")
        rule.onNodeWithText("Are you there?").assertIsDisplayed()
        mac.onPost("/continue") { val chat = sent.single()["threadId"]!!.jsonPrimitive.content; mac.started(chat, "run_2", kind = "continue"); mac.words(chat, "m", "I am."); mac.finished(chat, "run_2") }
        rule.onNodeWithText("Try again").performClick()
        see("I am."); gone("couldn't be reached")
        assertEquals("the words weren't needed twice", 1, sent.size)
    }

    @Test fun `Broken block`() {
        start()
        answers(more = { chat ->
            mac.blocks(chat, "s1", """{"component":"Hologram","title":"The way there","steps":[{"text":"Left at the mill"}]}""", """{"component":"Dial","title":"Oven","value":900,"min":0,"max":250}""", """{"component":"Ticks","title":"Bring","items":[{"text":"Warm gloves"}]}""")
        }) { "Here is the way." }
        ask("How do I get there?")
        see("Here is the way."); see("Left at the mill"); see("The way there"); see("Oven")
        rule.onNodeWithText("Warm gloves").assertIsDisplayed()
    }

    @Test fun `a long answer grows below the question`() {
        start()
        mac.onSay = { chat, run, text, _ -> mac.started(chat, run, said = text); mac.words(chat, "m1", "Short."); mac.finished(chat, run); null }
        ask("First?"); see("Short.")
        mac.onSay = { chat, run, text, _ -> mac.started(chat, run, said = text); mac.words(chat, "m2", List(60) { "Line $it of the story." }.joinToString("\n\n")); mac.finished(chat, run); null }
        rule.onNode(hasSetTextAction()).performTextInput("Second?"); rule.onNodeWithContentDescription("Send").performClick()
        see("Line 59")
        rule.onNodeWithText("Second?").assertIsDisplayed(); rule.onNodeWithText("Line 0 of the story.").assertIsDisplayed()
        repeat(12) { if (rule.onAllNodesWithContentDescription("Further down").fetchSemanticsNodes().isNotEmpty()) { rule.onNodeWithContentDescription("Further down").performClick(); rule.waitForIdle() } }
        rule.onNodeWithText("Ask Scout").performScrollTo().assertIsDisplayed()
        assertTrue("nothing further down", rule.onAllNodesWithContentDescription("Further down").fetchSemanticsNodes().isEmpty())
    }

    @Test fun `Weigh options`() {
        start()
        answers(more = { chat -> if (sent.size == 1) mac.blocks(chat, "s1", EXAMPLES[2].let { com.ryderdavid.pilauncher.pi.wire.encodeToString(JsonObject(it.props + ("component" to kotlinx.serialization.json.JsonPrimitive(it.name)))) }) }) { "By what you weigh." }
        ask("Which filter wheel should I buy?")
        see("You own six filters")
        rule.onNode(hasContentDescription("How much more slots matters")).performScrollTo().performSemanticsAction(SemanticsActions.SetProgress) { it(0f) }
        // At once, without asking anyone.
        see("Lightest and cheapest"); gone("You own six filters")
        assertEquals(1, sent.size)
        rule.onNode(hasSetTextAction()).performTextInput("So?")
        rule.onNodeWithContentDescription("Send").performClick()
        until("the second question") { sent.size == 2 }
        val told = sent[1]["context"]!!.jsonArray.single().jsonObject
        assertEquals("Filter wheels", told["description"]!!.jsonPrimitive.content)
        assertEquals("What matters, out of 100: Low price 30, Light 20, More slots 0. That puts 8 slot mini first.", told["value"]!!.jsonPrimitive.content)
    }

    @Test fun `Button that acts`() {
        start()
        answers(more = { chat ->
            if (sent.size == 1) mac.blocks(chat, "s1", """{"component":"Draft","to":"Priya","text":"Thursday works.","button":{"label":"Send it","say":"Send this: {choice}"}}""")
            else { mac.put(needs("a", item("i1", "Friday works."))); mac.card(chat, "a") }
        }) { if (it.startsWith("Send")) "Ready when you are." else "A draft." }
        ask("Write to Priya")
        see("Send it")
        rule.onAllNodesWithText("Thursday works.")[0].performTextReplacement("Friday works.")
        rule.onNodeWithText("Send it").performScrollTo().performClick()
        see("Send this reply to Priya?")
        assertEquals("the button only spoke", "Send this: Friday works.", said(sent[1]))
        assertEquals("nothing is done before a yes", 0, mac.decisions().size)
        rule.onNodeWithText("Send").performScrollTo().performClick()
        until("the yes") { mac.decisions().size == 1 }
        see("Asked: Send it")
    }

    @Test fun `Changed`() {
        start(); answers("desk")
        ask("Which telescope is best for galaxies?")
        see("Ask Scout")
        mac.onPost("/role") { chat -> mac.event(chat, "ACTIVITY_SNAPSHOT", "messageId" to "p", "activityType" to "pi.handover", "replace" to true, "content" to com.ryderdavid.pilauncher.pi.wire.parseToJsonElement("""{"from":"desk","to":"scout"}""")); mac.started(chat, "run_2", "scout"); mac.words(chat, "m2", "A big one."); mac.finished(chat, "run_2") }
        rule.onNodeWithText("Ask Scout").performClick()
        see("A big one."); see("Desk passed this to Scout")
        assertEquals("scout", mac.asked.single { it.first.endsWith("/role") }.second["role"]!!.jsonPrimitive.content)
        rule.onNodeWithText("Ask Desk").assertExists()
    }

    @Test fun `Mail to calendar`() {
        start()
        answers(more = { chat -> mac.put(needs("a", item("i1", "Thursday 9:00, City clinic", title = "Add the dentist?", verb = "Add it"), role = "keeper").let { it.copy(card = it.card!!.copy(askedBy = "desk")) }); mac.card(chat, "a") }) { "It is about the dentist." }
        ask("Read that email and add the appointment")
        see("Keeper needs you, asked by Desk")
        rule.onNodeWithText("Add it").assertExists()
    }

    @Test fun `Continue in Pi Studio`() {
        start(); answers()
        ask("Which telescope is best?")
        see("Hello.")
        val studio = ComponentName("pi.mac", "pi.mac.MainActivity")
        @Suppress("DEPRECATION")
        shadowOf(app.packageManager).addResolveInfoForIntent(Intent(Intent.ACTION_SEND).setType("text/plain").setPackage("pi.mac"), ResolveInfo().apply { activityInfo = ActivityInfo().apply { packageName = studio.packageName; name = studio.className } })
        rule.onNodeWithContentDescription("More").performClick()
        see("Continue in Pi Studio")
        rule.onNodeWithText("Continue in Pi Studio").performClick()
        rule.waitForIdle()
        until("the share") { shadowOf(app).peekNextStartedActivity() != null }
        val share = shadowOf(app).nextStartedActivity
        assertEquals("pi.mac", share.`package`)
        assertEquals("Continue this conversation from my phone.\n\nMe: Which telescope is best?\n\nDesk: Hello.", share.getStringExtra(Intent.EXTRA_TEXT))
    }

    @Test fun `an answer on Now opens its conversation`() {
        val chat = "chat_before"
        mac.started(chat, "run_1", "scout", "Compare them"); mac.words(chat, "m", "The second one, by far."); mac.finished(chat, "run_1")
        mac.put(Entry("talk:$chat", section = "done", kind = "run", role = "scout", title = "Compare them", detail = "Short answer", at = System.currentTimeMillis(), run = Run("run_1", "done", chat = chat)))
        start()
        see("Compare them")
        rule.onNodeWithText("Compare them").performClick()
        see("The second one, by far.")
    }

    @Test fun `the bar without a Mac`() {
        app.makeParts = { fakeParts(it, mac, apps, links = FakeLinks(null)) }
        Robolectric.buildActivity(MainActivity::class.java, Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)).setup()
        see("Ask or open anything"); type("zzz")
        see("Nothing by that name")
        assertTrue(rule.onAllNodesWithContentDescription("Ask Pi").fetchSemanticsNodes().isEmpty())
    }

    @Test fun `a phone that is disconnected keeps nothing of a conversation`() {
        start(); answers { "A secret." }
        ask("Tell me")
        see("A secret.")
        mac.revoked = true; mac.drop()
        see("This phone was disconnected")
        assertEquals(null, app.parts.chats.open.value)
        assertTrue(com.ryderdavid.pilauncher.pi.Store(app).run { events(sent.single()["threadId"]!!.jsonPrimitive.content).isEmpty() && outgoing().isEmpty() })
    }
}
