package com.ryderdavid.pilauncher

import android.content.ComponentName
import android.content.IntentFilter
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ResolveInfo
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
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
import com.ryderdavid.pilauncher.pi.Brief
import com.ryderdavid.pilauncher.pi.DayEvent
import com.ryderdavid.pilauncher.pi.Every
import com.ryderdavid.pilauncher.pi.Gap
import com.ryderdavid.pilauncher.pi.Looked
import com.ryderdavid.pilauncher.pi.Missing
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
import java.time.LocalDate
import java.time.ZoneId

/** The brief, times to choose and warnings, through the real screens. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = PiApp::class, qualifiers = "w444dp-h900dp-450dpi")
class BriefTest {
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
    private fun answers(more: (chat: String) -> Unit) { mac.onSay = { chat, run, text, _ -> mac.started(chat, run, "keeper", text); more(chat); mac.finished(chat, run); null } }

    private val zone = ZoneId.systemDefault()
    private val today = LocalDate.now(zone)
    private fun at(hour: Int) = today.atTime(hour, 0).atZone(zone).toInstant().toEpochMilli()
    private fun day(line: String, events: List<DayEvent> = emptyList(), more: Brief.() -> Brief = { this }) = Brief("$today", System.currentTimeMillis(), line, at(8), at(18), events, listOf(Gap(at(14), at(18))), 0, every = Every("j")).more()
    private val things = arrayOf(item("i1", "Thursday works.", title = "Reply to Priya"), item("i2", "The quote?", title = "Reply to the vendor").copy(warn = listOf("sales@vendor.test isn't in this conversation")), item("i3", "Winter sale", "mail.archive", "Archive 1 mail"), item("i4", "Vet", "event.add", "Add Vet"))

    @Test fun `Clear several`() {
        val entry = needs("brief", *things).copy(brief = true, title = "4 small things to clear")
        mac.put(entry)
        mac.brief = day("Free after 2 pm.") { copy(looked = Looked("r", "waiting", at), card = entry.card) }
        start()
        // Main says what there is, and the decision is made where all of it can be seen.
        see("4 small things to clear")
        rule.onNodeWithText("See them").performClick()
        see("Free after 2 pm."); see("Do these 3")
        assertEquals("a warning waits for a tick of its own", 1, rule.onAllNodesWithText("sales@vendor.test isn't in this conversation").fetchSemanticsNodes().size)
        // One is corrected, one is left out, and one tap does the rest.
        rule.onNodeWithText("Reply to Priya").performScrollTo().performClick()
        rule.onNode(hasSetTextAction()).performScrollTo().performTextReplacement("Thursday is great.")
        rule.onNodeWithContentDescription("Add Vet").performScrollTo().performClick()
        rule.onNodeWithText("Do these 2").performClick()
        until("one decision") { mac.decisions().size == 1 }
        assertEquals(listOf("i1", "i3"), mac.decisions()[0]["approve"]!!.jsonArray.map { it.jsonPrimitive.content })
        assertEquals("Thursday is great.", mac.asked.single { it.first.endsWith("/edit") }.second["args"]!!.jsonObject["text"]!!.jsonPrimitive.content)
        // Each shows what became of it.
        until("the outcomes") { rule.onAllNodesWithText("Done").fetchSemanticsNodes().size == 2 && rule.onAllNodesWithText("Skipped").fetchSemanticsNodes().size == 2 }
        gone("Do these")
    }

    @Test fun `Quiet day`() {
        mac.brief = day("Nothing is planned today.") { copy(free = listOf(Gap(at(8), at(18))), looked = Looked("r", "done", at, "Nothing needs you this morning.")) }
        start()
        type("my day"); see("Open your day")
        rule.onNode(hasSetTextAction()).performImeAction()
        see("Nothing is planned today."); see("Nothing needs you this morning.")
        assertEquals("nothing to tick, and nothing to dismiss", 0, rule.onAllNodesWithText("Not now").fetchSemanticsNodes().size)
        rule.onNodeWithText("Look again").performScrollTo().performClick()
        until("another look") { mac.asked.any { it.first == "POST /v1/brief/look" } }
    }

    @Test fun `Source missing`() {
        mac.brief = day("Your calendar couldn't be read.") { copy(free = emptyList(), missing = listOf(Missing("Calendar", "Fastmail isn't working right now.")), looked = Looked("r", "done", at, "Nothing to clear.")) }
        start()
        rule.onNode(SemanticsMatcher("the date") { n -> n.config.getOrNull(SemanticsActions.OnClick)?.label == "Open your day" }).performClick()
        see("Calendar: Fastmail isn't working right now."); see("Nothing to clear.")
        gone("Nothing from")
        // Later the Mac is off. What was last known is there at once, and says how old it is.
        rule.onNodeWithContentDescription("Back").performClick(); see("Ask or open anything")
        mac.offline = true
        rule.onNode(SemanticsMatcher("the date") { n -> n.config.getOrNull(SemanticsActions.OnClick)?.label == "Open your day" }).performClick()
        see("Your calendar couldn't be read."); see("Your Mac can't be reached. This is from")
    }

    @Test fun `free time can be kept`() {
        mac.brief = day("Free after 2 pm.") { copy(from = at(0), to = at(0) + 86_400_000, free = listOf(Gap(at(0), at(0) + 86_400_000))) }
        answers { chat -> mac.words(chat, "m", "Kept.") }
        start()
        type("morning brief"); rule.onNode(hasSetTextAction()).performImeAction()
        see("Keep it free")
        rule.onNodeWithText("Keep it free").performScrollTo().performClick()
        see("Kept.")
        assertTrue(said(sent.single()), said(sent.single()).startsWith("Put \"Kept free\" in my calendar today from "))
    }

    @Test fun `Pick a time`() {
        val messages = ComponentName("com.example.messages", "Write")
        shadowOf(app.packageManager).run { addActivityIfNotPresent(messages); addIntentFilterForActivity(messages, IntentFilter(Intent.ACTION_SENDTO).apply { addDataScheme("smsto"); addCategory(Intent.CATEGORY_DEFAULT) }) }
        answers { chat -> mac.blocks(chat, "s", """{"component":"Slots","title":"New time","slots":["2026-01-21T15:30","2026-01-23T08:30","2026-01-23T14:30"],"minutes":45,"message":"Could we move to {choice}?","to":"the clinic","phone":"+1 555 0100","days":[{"day":"2026-01-21","busy":[{"title":"Planning","start":"2026-01-21T13:00","end":"2026-01-21T15:00"}],"clashes":{}},{"day":"2026-01-23","busy":[{"title":"Demo","start":"2026-01-23T14:00","end":"2026-01-23T15:00"}],"clashes":{"2026-01-23T14:30":"Demo"}}]}""") }
        start()
        ask("The dentist clashes. Sort it out.")
        see("Pick a time first")
        rule.onNodeWithContentDescription("Planning, 1 pm to 3 pm").assertExists()
        rule.onNodeWithContentDescription("Friday, January 23 at 2:30 pm, at the same time as Demo").performScrollTo().performClick()
        see("At the same time as Demo"); see("Could we move to Friday, January 23 at 2:30 pm?")
        rule.onNodeWithContentDescription("Friday, January 23 at 8:30 am").performScrollTo().performClick()
        see("Could we move to Friday, January 23 at 8:30 am?"); gone("At the same time as Demo")
        rule.onNode(hasSetTextAction() and hasText("Could we move", substring = true)).performTextReplacement("Friday at 8:30, please?")
        rule.onNodeWithText("Open as a text message").performScrollTo().performClick()
        // Only the phone's own messages open. The owner sends it there.
        val opened = shadowOf(app).nextStartedActivity
        assertEquals(listOf(Intent.ACTION_SENDTO, "smsto:+1 555 0100", "Friday at 8:30, please?"), listOf(opened.action, android.net.Uri.decode(opened.dataString), opened.getStringExtra("sms_body")))
        assertEquals("Pi was only asked once", 1, sent.size)
    }
}
