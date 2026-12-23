package com.ryderdavid.pilauncher

import android.content.Intent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import com.ryderdavid.pilauncher.FakeMac.Companion.item
import com.ryderdavid.pilauncher.FakeMac.Companion.needs
import kotlinx.serialization.json.jsonArray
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
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = PiApp::class, qualifiers = "w444dp-h701dp-450dpi")
class NowFeedTest {
    @get:Rule val rule = createComposeRule()
    private val app get() = RuntimeEnvironment.getApplication() as PiApp
    private val mac = FakeMac()
    private val finger = FakeFingerprint()

    @Before fun connect() { app.makeParts = { fakeParts(it, mac, fingerprint = finger) } }
    @After fun close() = mac.close()

    private fun start() = Robolectric.buildActivity(MainActivity::class.java, Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)).setup()
    private fun see(text: String) = until("\"$text\"") { rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }
    private fun gone(text: String) = until("\"$text\" to go") { rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isEmpty() }
    private fun chosen(at: Int = 0) = mac.decisions()[at]["approve"]!!.jsonArray.map { it.jsonPrimitive.content }

    @Test fun `Approve`() {
        mac.put(needs("a", item("i1", "Thursday 9 pm works.")))
        start()
        see("Send this reply to Priya?")
        val held = java.util.concurrent.CountDownLatch(1)
        mac.onDecide = { held.await(5, java.util.concurrent.TimeUnit.SECONDS); null }
        rule.onNodeWithText("Send").performClick()
        // The Mac hasn't answered yet, and the card is already under way.
        rule.waitForIdle()
        rule.onNodeWithText("Send").assertDoesNotExist()
        rule.onNodeWithText("Send this reply to Priya?").assertIsDisplayed()
        assertEquals("card:a", app.parts.mac.now.value.underway.single().subject)
        held.countDown()
        see("Done")
        assertEquals(listOf("i1"), chosen())
        assertEquals(1, mac.decisions().size)
    }

    @Test fun `Edit and approve`() {
        mac.put(needs("a", item("i1", "Thursday works.")))
        start()
        see("Edit")
        rule.onNodeWithText("Edit").performClick()
        rule.onNode(hasSetTextAction() and hasText("Thursday works.")).performTextReplacement("Friday works.")
        rule.onNodeWithText("Send").performClick()
        see("Done")
        assertEquals("Friday works.", mac.card("card:a").items[0].lines[0])
        assertEquals("done", mac.card("card:a").items[0].status)
        assertEquals("one decision, about the corrected card", listOf("digest-a+"), mac.decisions().map { it["digest"]!!.jsonPrimitive.content })
    }

    @Test fun `Refused by the service`() {
        mac.put(needs("a", item("i1", "Thursday works.")))
        start()
        see("Thursday works.")
        val changed = needs("a", item("i1", "Friday works.")).let { it.copy(card = it.card!!.copy(digest = "digest-new")) }
        mac.onDecide = { mac.onDecide = null; mac.refusal(409, "card_changed", "This card has changed.", changed.card) }
        rule.onNodeWithText("Send").performClick()
        see("Friday works.")
        see("This changed after you saw it. Before, it said: \"Thursday works.\"")
        mac.put(changed)
        rule.onNodeWithText("Send").performClick()
        see("Done")
        assertEquals(listOf("digest-a", "digest-new"), mac.decisions().map { it["digest"]!!.jsonPrimitive.content })
    }

    @Test fun `Answer while offline`() {
        mac.put(needs("a", item("i1", "Thursday works.")))
        mac.put(needs("b", item("i2", "Lunch at one.", title = "Send this to Sam?")))
        val home = start()
        see("Thursday works.")
        mac.offline = true
        rule.onNodeWithText("Send").performClick()
        see("Not sent yet")
        // The answer outlives the app.
        home.pause().stop().destroy()
        app.parts.scope.coroutineContext[kotlinx.coroutines.Job]!!.cancel()
        val again = fakeParts(app, mac)
        until("the saved answer to be tried") { again.mac.now.value.replies["card:a"]?.late == true }
        mac.offline = false
        again.mac.follow()
        until("it to be sent") { mac.decisions().size == 1 && again.mac.now.value.replies.isEmpty() }
        assertEquals("done", mac.card("card:a").items[0].status)

        // And when the card changed meanwhile, the owner is asked again.
        mac.offline = true
        again.scope.launchNow { again.mac.approve(again.mac.now.value.needs.single(), com.ryderdavid.pilauncher.pi.Choice(listOf("i2"))) }
        until("the second to wait") { again.mac.now.value.replies["card:b"]?.late == true }
        mac.put(needs("b", item("i2", "Lunch at two.", title = "Send this to Sam?")).let { it.copy(card = it.card!!.copy(digest = "digest-new")) })
        mac.offline = false
        again.mac.hurry()
        until("the question to come back") { again.mac.now.value.let { it.replies.isEmpty() && it.hints["card:b"]?.contains("changed") == true } }
        assertEquals(listOf("card:b"), again.mac.now.value.needs.map { it.subject })
        assertEquals("pending", mac.card("card:b").items[0].status)
    }

    @Test fun `Always do this`() {
        mac.put(needs("a", item("i1", "milk", "list.add", "Add to shopping", "Add")))
        start()
        see("Add to shopping")
        rule.onNodeWithText("Edit").performClick()
        rule.onNodeWithText("Always do this without asking").performScrollTo().performClick()
        rule.onNodeWithText("Add").performClick()
        see("Pi will do this without asking from now on")
        assertEquals(listOf("list.add"), mac.decisions()[0]["always"]!!.jsonArray.map { it.jsonPrimitive.content })
        // The next one is done by itself, and listed with undo.
        mac.put(com.ryderdavid.pilauncher.pi.Entry("item:i9", section = "done", kind = "item", role = "desk", title = "Add to shopping", detail = "Done without asking", at = System.currentTimeMillis(), item = item("i9", "bread", "list.add").copy(status = "done", canUndo = true)))
        see("Done without asking")
        rule.onAllNodesWithText("Undo").fetchSemanticsNodes().let { assertTrue(it.size >= 2) }
    }

    @Test fun `not now can be taken back, and is sent when it isn't`() {
        mac.put(needs("a", item("i1", "Thursday works.")))
        start()
        see("Thursday works.")
        rule.onNodeWithContentDescription("Not now").performClick()
        gone("Thursday works.")
        rule.onNodeWithText("Undo").performClick()
        see("Thursday works.")
        passTime(6_000)
        assertEquals(0, mac.decisions().size)
        rule.onNodeWithContentDescription("Not now").performClick()
        until("the no to be sent") { mac.decisions().size == 1 }
        assertEquals(emptyList<String>(), chosen())
    }

    @Test fun `a yes is only offered next to all that it does`() {
        // One long letter, and two short ones whose people have to be seen.
        mac.put(needs("a", item("i1", (1..30).joinToString("\n") { "Line $it of a long letter." })))
        start()
        see("Read it all")
        rule.onNodeWithText("Send").assertDoesNotExist()
        rule.onNodeWithText("Read it all").performClick()
        see("Line 30 of a long letter.")
        rule.onNodeWithText("Send").performClick()
        until("the decision") { mac.decisions().size == 1 }

        mac.put(needs("b", item("i2", "To: Sam").copy(lines = listOf("To: Sam", "Copy to: everyone@studio.example", "See you at one.")), item("i3", "Hello", title = "Send this to Kim?")))
        see("Do both")
        rule.onNodeWithText("Copy to: everyone@studio.example", substring = true).assertExists()
        rule.onNodeWithText("See you at one.", substring = true).assertExists()
    }

    @Test fun `a double tap answers one card, not the next one too`() {
        mac.put(needs("a", item("i1", "Thursday works.")))
        mac.put(needs("b", item("i2", "Lunch at one.", title = "Send this to Sam?")))
        start()
        see("One more needs you")
        rule.onNodeWithText("Send").performClick()
        see("Lunch at one.")
        rule.onNodeWithText("Send").performClick()
        rule.waitForIdle()
        assertEquals(listOf("card:b"), app.parts.mac.now.value.needs.map { it.subject })
        passTime(700)
        rule.onNodeWithText("Send").performClick()
        until("both") { mac.decisions().size == 2 }
    }

    @Test fun `the owner's own words are never lost`() {
        val words = "Friday, after the school run, if that suits you."
        mac.put(needs("a", item("i1", "Thursday works.")))
        start()
        see("Edit")
        rule.onNodeWithText("Edit").performClick()
        rule.onNode(hasSetTextAction() and hasText("Thursday works.")).performTextReplacement(words)
        mac.onDecide = { mac.onDecide = null; mac.refusal(400, "invalid", "That address isn't right.") }
        rule.onNodeWithText("Send").performClick()
        see("That address isn't right.")
        // They are still there after a restart, too.
        val again = fakeParts(app, mac)
        assertEquals(words, again.mac.now.value.kept["card:a"]?.edits?.get("i1")?.values?.single())
        // One tap goes on with them. The plain yes would have sent the old ones.
        rule.onNodeWithText("Go on").performClick()
        rule.onNode(hasSetTextAction() and hasText(words)).assertExists()
        rule.onNodeWithText("Send").performClick()
        see("Done")
        assertEquals(words, mac.card("card:a").items[0].lines[0])
        assertTrue(app.parts.mac.now.value.kept.isEmpty())
    }

    @Test fun `words taken back are kept too`() {
        mac.put(needs("a", item("i1", "Thursday works.")))
        start()
        see("Edit")
        mac.offline = true
        rule.onNodeWithText("Edit").performClick()
        rule.onNode(hasSetTextAction() and hasText("Thursday works.")).performTextReplacement("Friday works.")
        rule.onNodeWithText("Send").performClick()
        see("Not sent yet")
        rule.onNodeWithText("Take back").performClick()
        rule.onNodeWithText("Go on").performClick()
        rule.onNode(hasSetTextAction() and hasText("Friday works.")).assertExists()
    }

    @Test fun `a corrected answer that waited doesn't agree to another card`() {
        mac.put(needs("a", item("i1", "Thursday works."), item("i2", "Lunch at one.", title = "Send this to Sam?")))
        start()
        see("Do both")
        mac.offline = true
        rule.onNodeWithText("Edit").performClick()
        rule.onNode(hasSetTextAction() and hasText("Thursday works.")).performTextReplacement("Friday works.")
        rule.onNodeWithText("Do both").performClick()
        see("Not sent yet")
        // Meanwhile the other half became something else.
        mac.put(needs("a", item("i1", "Thursday works."), item("i2", "I quit.", title = "Send this to Sam?")).let { it.copy(card = it.card!!.copy(digest = "digest-new")) })
        mac.offline = false
        app.parts.mac.hurry()
        see("This changed after you saw it. Before, it said: \"Lunch at one.\"")
        assertEquals(0, mac.decisions().size)
        assertEquals(listOf("pending", "pending"), mac.card("card:a").items.map { it.status })
        assertEquals("Friday works.", app.parts.mac.now.value.kept["card:a"]?.edits?.get("i1")?.values?.single())
    }

    @Test fun `an answer nobody understands stops nothing`() {
        mac.put(needs("a", item("i1", "Thursday works.")))
        start()
        see("Thursday works.")
        val odd = { mockwebserver3.MockResponse.Builder().code(200).body("[\"from another time\"]").build() }
        mac.odd = odd
        kotlinx.coroutines.runBlocking {
            assertEquals(false, app.parts.mac.look())
            app.parts.mac.lookAtDay(); app.parts.mac.lookAtDays(); assertEquals(null, app.parts.mac.settings()); assertEquals(null, app.parts.mac.levels())
            app.parts.control.lookEngine(true); app.parts.control.lookJob("j"); app.parts.control.openSkill("s"); assertEquals(null, app.parts.control.runSkill("s"))
            assertTrue(app.parts.mac.pair(mac.link()) is com.ryderdavid.pilauncher.pi.Pairing.Failed)
        }
        app.parts.control.tell("j", "sooner"); app.parts.control.preset("mail", "all"); app.parts.control.tryIt("a"); app.parts.chats.refresh()
        rule.onNodeWithText("Send").performClick()
        passTime(2_000)
        rule.onNodeWithText("Ask or open anything").assertIsDisplayed()
        mac.odd = null
        app.parts.mac.hurry()
        until("the Mac again") { app.parts.mac.now.value.contact == com.ryderdavid.pilauncher.pi.Contact.Good }
    }

    @Test fun `one of several can be left out`() {
        mac.put(needs("a", item("i1", "Reply one"), item("i2", "Reply two", title = "Send this to Sam?")))
        start()
        see("Do both")
        rule.onNodeWithText("Edit").performClick()
        rule.onNodeWithText("Send this to Sam?").performScrollTo().performClick()
        rule.onNodeWithText("Send").performClick()
        until("the decision") { mac.decisions().size == 1 }
        assertEquals(listOf("i1"), chosen())
    }

    @Test fun `something unsure is asked about`() {
        val unsure = item("i1", "Hello").copy(status = "unknown", unknownOf = "do")
        mac.put(needs("a", unsure).let { it.copy(card = it.card!!.copy(status = "decided", items = listOf(unsure))) })
        start()
        see("It didn't")
        rule.onNodeWithText("It didn't").performClick()
        until("the answer") { mac.asked.any { it.first == "POST /v1/items/i1/settle" && it.second["answer"]!!.jsonPrimitive.content == "didnt" } }
    }
}
