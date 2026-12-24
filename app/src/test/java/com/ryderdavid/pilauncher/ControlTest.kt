package com.ryderdavid.pilauncher

import android.content.Intent
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.ryderdavid.pilauncher.pi.Item
import com.ryderdavid.pilauncher.pi.Ran
import com.ryderdavid.pilauncher.pi.wire
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config

/** What Pi does and may do, through the real screens. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = PiApp::class, qualifiers = "w444dp-h957dp-port-450dpi")
class ControlTest {
    @get:Rule val rule = createComposeRule()
    private val app get() = RuntimeEnvironment.getApplication() as PiApp
    private val mac = FakeMac()
    private val control get() = mac.control
    private lateinit var screen: ActivityController<MainActivity>

    @Before fun connect() { app.makeParts = { fakeParts(it, mac) } }
    @After fun close() = mac.close()

    private fun shown(text: String) = rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()
    private fun see(text: String) = until("\"$text\"") { shown(text) }
    private fun tap(text: String) { val at = rule.onAllNodes((hasText(text) or hasContentDescription(text)) and hasClickAction()).onFirst(); runCatching { at.performScrollTo() }; at.performClick(); rule.waitForIdle() }
    private fun switch(name: String) = rule.onAllNodes(hasContentDescription(name) and isToggleable()).onFirst()
    private fun flip(name: String) { switch(name).also { runCatching { it.performScrollTo() } }.performClick(); rule.waitForIdle() }
    private fun write(words: String) { rule.onNode(hasSetTextAction()).performTextInput(words); rule.waitForIdle(); tap("Send") }
    private fun asked(what: String) = mac.asked.filter { it.first == what }.map { it.second.toString() }
    /** From the home screen to "One Pi, three roles". */
    private fun start() {
        screen = Robolectric.buildActivity(MainActivity::class.java, Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)).setup()
        see("Ask or open anything")
        tap("Settings")
        see("One Pi, three roles")
    }
    private fun always() { start(); see("Morning brief"); tap("Always on"); see("Dew heater when it stays clear") }
    private fun job(name: String) { always(); tap(name); see("What Pi may do alone") }

    @Test fun `Pause all`() {
        always()
        tap("Pause all")
        see("Resume")
        until("the Mac heard it") { control.always.paused != null }
        assertTrue("nothing shows as coming up", shown("Everything rests") || rule.onAllNodes(hasContentDescription("Everything rests", substring = true)).fetchSemanticsNodes().isNotEmpty())
        tap("Resume")
        until("it runs again") { control.always.paused == null }
        see("Pause all")
        // One job by itself, taken back from the strip.
        flip("Morning brief")
        until("one job is off") { !control.always.jobs[0].enabled }
        see("Undo"); tap("Undo")
        until("and on again") { control.always.jobs[0].enabled }
        until("the switch follows") { runCatching { switch("Morning brief").assertIsOn() }.isSuccess }
    }

    @Test fun `Change in words`() {
        control.onTell = { id, words ->
            assertEquals("job-brief", id)
            val was = control.always
            control.always = was.copy(jobs = was.jobs.map { if (it.id == id) it.copy(`when` = "Weekdays at 6:30 am") else it })
            Ran("run-1", "change", "done", "Done.", items = listOf(Item("item-1", "job.change", JsonObject(emptyMap()), "direct", status = "done", title = words, lines = listOf("Before: Weekdays at 7:00 am", "Now: Weekdays at 6:30 am"), canUndo = true)))
        }
        job("Morning brief")
        write("half an hour earlier")
        see("half an hour earlier")
        see("Before: Weekdays at 7:00 am"); see("Now: Weekdays at 6:30 am")
        until("the job shows its new time") { rule.onAllNodesWithText("Weekdays at 6:30 am").fetchSemanticsNodes().isNotEmpty() }
        tap("Undo")
        until("it was taken back") { mac.asked.any { it.first == "POST /v1/items/item-1/undo" } }
    }

    @Test fun `words that change nothing say so`() {
        control.onTell = { _, _ -> Ran("run-1", "change", "failed", null, "Pi didn't understand that. Say it another way.") }
        job("Morning brief")
        write("purple")
        see("Pi didn't understand that.")
    }

    @Test fun `what a job may do alone`() {
        job("Morning brief")
        tap("Look only")
        until("the Mac heard it") { control.always.jobs[0].alone == "look" }
        see("It can't even suggest doing something.")
        // Without the Mac nothing pretends to have changed.
        mac.offline = true
        tap("Trust it")
        see("so nothing changed")
        mac.offline = false
        assertEquals("look", control.always.jobs[0].alone)
    }

    @Test fun `removed on the Mac`() {
        job("Morning brief")
        control.always = control.always.copy(jobs = control.always.jobs.drop(1))
        until("the page closes by itself") { passTime(2_000); shown("Always on") && !shown("What Pi may do alone") }
    }

    @Test fun `Role loses a tool`() {
        start()
        tap("Tools"); see("Each role gets only what you tick")
        switch("Desk: Mail").assertIsOn()
        flip("Desk: Mail")
        until("Desk has no mail any more") { !control.services[0].roles[0].on }
        until("the tick is gone") { runCatching { switch("Desk: Mail").assertIsOff() }.isSuccess }
        // Its message comes with the answer. Until then it could take the place of the next one.
        see("Changed Mail")
        // What can never be given says why, and asks for nothing.
        val before = mac.asked.size
        flip("Scout: Mail")
        see("it never gets what is yours")
        assertEquals(before, mac.asked.size)
    }

    @Test fun `Set every tool at once`() {
        start()
        tap("Tools"); see("Each role gets only what you tick")
        tap("House"); see("Unlock or open a door")
        tap("Trust it")
        until("what may be free is free") { control.services[1].parts[1].set == "yes" }
        assertEquals("what always asks still does", "ask", control.services[1].parts[2].set)
        see("Fingerprint"); see("Always with your fingerprint")
        see("Undo"); val first = app.parts.mac.now.value.notice
        tap("Look only")
        until("only looking is left") { control.services[1].parts.map { it.set } == listOf("yes", "off", "off") }
        // The strip has to be the one about this change, not still the one before.
        until("its own strip") { rule.waitForIdle(); app.parts.mac.now.value.notice.let { it != null && it !== first } }
        tap("Undo")
        until("all of it is taken back at once") { control.services[1].parts[1].set == "yes" }
    }

    @Test fun `Connection broken`() {
        start()
        tap("Engine")
        see("Fastmail no longer accepts its key"); see("It last worked"); see("pi-launcher key fastmail")
        tap("Make a new key")
        until("one tap leads to the fix") { shadowOf(app).peekNextStartedActivity()?.dataString == "https://example.com/keys" || shown("example.com") }
    }

    @Test fun `Keys stay hidden`() {
        // Even a Mac that says too much gets no secret onto the screen.
        control.engineSays = wire.encodeToString(control.engine).replace("\"name\":\"OpenRouter\",\"lastUsed\"", "\"name\":\"OpenRouter\",\"value\":\"sk-not-for-eyes\",\"lastUsed\"").also { assertTrue(it.contains("sk-not-for-eyes")) }
        start()
        tap("Engine")
        see("They are never shown."); see("Not used yet")
        assertTrue("its name is there", shown("OpenRouter"))
        assertFalse("and nothing of the key", shown("sk-not") || shown("eyes"))
    }

    @Test fun `a role that is off`() {
        start()
        see("Off. Its jobs are paused")
        switch("Keeper").assertIsOff()
        flip("Keeper")
        until("Keeper works again") { control.roles.last().on }
        flip("Desk")
        until("Desk rests") { !control.roles[1].on }
    }

    @Test fun `a skill is read before it is turned on`() {
        start()
        tap("Skills"); see("New. Read it before turning it on")
        flip("Tidy receipts")
        see("Find every receipt from this month and list them.")
        assertFalse(control.skills[1].on)
        until("it counts as read") { !control.skills[1].unread }
        until("then the switch works") { runCatching { flip("Tidy receipts") }; control.skills[1].on }
    }

    @Test fun `from Now to the job`() {
        mac.put(com.ryderdavid.pilauncher.pi.Entry("job:job-brief", section = "underway", kind = "run", role = "desk", title = "Morning brief at work", at = System.currentTimeMillis(), run = com.ryderdavid.pilauncher.pi.Run("run-3")))
        screen = Robolectric.buildActivity(MainActivity::class.java, Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)).setup()
        see("Morning brief at work")
        tap("Morning brief at work"); tap("When, and what it may do alone")
        see("What Pi may do alone"); see("Weekdays at 7:00 am")
    }

    @Test fun `the phone says where it is`() {
        start()
        until("the Mac knows the time zone") { control.zone == java.time.ZoneId.systemDefault().id }
    }
}
