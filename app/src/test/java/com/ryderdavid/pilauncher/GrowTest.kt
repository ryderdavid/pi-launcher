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

/** Teaching Pi something new, through the real screens. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = PiApp::class, qualifiers = "w444dp-h957dp-port-450dpi")
class GrowTest {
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
    private fun teach() { start(); tap("Teach it something new"); see("Say what you want in your own words."); write("Tell me at sunset if a window is still open"); see("What it can touch") }

    @Before fun drafts() { control.onTeach = { sampleDraft.copy(id = it.id, request = it.request) } }

    @Test fun `Try it once`() {
        teach()
        see("Try it once before you keep it")
        // Keeping isn't possible yet.
        tap("Keep it")
        assertTrue(asked("POST /v1/abilities/${control.abilities[0].id}/keep").isEmpty())
        tap("Try it once")
        see("What came of the try"); see("The window in the study is open.")
        see("It would have"); see("Close the study window"); see("After your yes")
        see("Nothing was changed. Keep it?")
        assertNull("nothing real was asked for", mac.asked.firstOrNull { it.first.endsWith("/decide") })
    }

    @Test fun `Access removed`() {
        teach(); tap("Try it once"); see("Keep it?")
        rule.onAllNodes(hasText("Add to a list") and isToggleable()).onFirst().performScrollTo().performClick()
        until("the Mac heard it") { !control.abilities[0].can[1].on }
        see("Without \"Add to a list\" it can't do this: To remind you.")
        see("Try it once before you keep it")
        assertFalse("what was tried no longer counts", control.abilities[0].canKeep)
    }

    @Test fun `Keep and drop`() {
        teach(); tap("Try it once"); see("Keep it?")
        tap("Keep it")
        see("Kept and working")
        assertEquals("kept", control.abilities[0].status)
        tap("Remove")
        until("it is gone") { control.abilities.isEmpty() }
        see("One Pi, three roles")
        tap("Undo")
        until("and back") { control.abilities.size == 1 }
        see("What you taught it"); see("Windows at sunset")
    }

    @Test fun `Ability asks for more`() {
        control.onTeach = { sampleNeeds.copy(id = it.id, request = it.request) }
        teach()
        see("It needs Mail, which Keeper doesn't have."); see("can never be given it")
        tap("Try it once"); tap("Keep it")
        assertTrue("nothing goes ahead without the access", mac.asked.none { it.first.endsWith("/try") || it.first.endsWith("/keep") })
        tap("Open Tools")
        see("Search mail")
    }

    @Test fun `changed in words`() {
        teach()
        write("and also the doors")
        until("Pi heard it") { control.abilities[0].request.endsWith("and also the doors") }
        see("and also the doors")
    }
}
