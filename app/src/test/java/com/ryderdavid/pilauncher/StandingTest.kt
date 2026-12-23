package com.ryderdavid.pilauncher

import android.Manifest
import android.content.Intent
import android.graphics.Bitmap
import android.view.WindowManager
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.window.layout.FoldingFeature
import androidx.window.testing.layout.TestWindowLayoutInfo
import androidx.window.testing.layout.WindowLayoutInfoPublisherRule
import com.ryderdavid.pilauncher.FakeMac.Companion.item
import com.ryderdavid.pilauncher.FakeMac.Companion.needs
import com.ryderdavid.pilauncher.pi.Brief
import com.ryderdavid.pilauncher.pi.Looked
import com.ryderdavid.pilauncher.stand.Red
import com.ryderdavid.pilauncher.stand.Session
import com.ryderdavid.pilauncher.stand.Telescope
import com.ryderdavid.pilauncher.voice.Phase
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate
import androidx.window.testing.layout.FoldingFeature as TestFold

/** A phone that stands on its own: talking hands-free, and the red screen at the telescope. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = PiApp::class, qualifiers = "w657dp-h870dp-port-450dpi")
class StandingTest {
    private val rule = createComposeRule()
    private val window = WindowLayoutInfoPublisherRule()
    @get:Rule val rules: RuleChain = RuleChain.outerRule(window).around(rule)
    private val app get() = RuntimeEnvironment.getApplication() as PiApp
    private val mac = FakeMac()
    private val house = FakeHouse()
    private val ear = FakeEar()
    private val mouth = FakeMouth()
    private val scope = FakeTelescope()
    private lateinit var home: ActivityController<MainActivity>

    @Before fun connect() { app.makeParts = { fakeParts(it, mac, ear = ear, mouth = mouth, telescope = scope) }; shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO) }
    @After fun close() { mac.close(); house.stop() }

    private fun start() { home = Robolectric.buildActivity(MainActivity::class.java, Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)).setup(); see("Ask or open anything") }
    private fun hinge(half: Boolean) { window.overrideWindowLayoutInfo(TestWindowLayoutInfo(listOf(TestFold(home.get(), size = 0, state = if (half) FoldingFeature.State.HALF_OPENED else FoldingFeature.State.FLAT, orientation = FoldingFeature.Orientation.HORIZONTAL)))); rule.waitForIdle(); rule.mainClock.advanceTimeBy(400); passTime(400); rule.waitForIdle() }
    private fun shown(text: String) = rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()
    private fun see(text: String) = until("\"$text\"") { shown(text) }
    private fun gone(text: String) = until("\"$text\" to go") { !shown(text) }
    private fun type(text: String) { rule.onNodeWithText("Ask or open anything").performClick(); rule.waitForIdle(); rule.onNode(hasSetTextAction()).performTextInput(text); rule.waitForIdle() }
    private val talk get() = app.parts.talking.now.value
    private fun asking(title: String) = until("\"$title\", but it says ${talk?.say} (${talk?.phase})") { talk?.phase == Phase.Asking && talk?.say == title }.also { passTime(1_000) }

    private val at = System.currentTimeMillis()
    private fun brief(): Brief {
        val entry = needs("brief", item("i1", "Thursday works.", title = "Reply to Priya"), item("i2", "The quote?", title = "Reply to the vendor"), item("i3", "Winter sale", "mail.archive", "Archive the winter sale")).copy(brief = true, title = "3 small things to clear")
        mac.put(entry)
        return Brief("${LocalDate.now()}", at, "Two meetings today.", at - 3_600_000, at + 36_000_000, looked = Looked("r", "waiting", at), card = entry.card).also { mac.brief = it }
    }

    // ---- Standing it up starts talking ----

    @Test fun `Stand it up`() {
        brief(); start()
        type("my day"); rule.onNodeWithText("Open your day").performClick()
        see("Two meetings today."); see("Do these 3")
        // The owner is at the second one when the phone goes on the table.
        rule.onNodeWithText("Reply to the vendor").performScrollTo().performClick()
        assertNull("nothing is said while it is held", talk)
        assertEquals(0, ear.starts)
        hinge(half = true)
        asking("Reply to the vendor")
        assertFalse("not from the beginning: ${mouth.said}", mouth.said.any { "Two meetings" in it || "Priya" in it })
        assertTrue("read out: ${mouth.said}", "The quote?" in mouth.said)
        assertTrue(ear.on && ear.stays)
        // Large words above the crease and large buttons below it.
        val density = app.resources.displayMetrics.density
        val crease = 870 / 2
        val words = rule.onNodeWithText("Reply to the vendor").fetchSemanticsNode().boundsInRoot
        val yes = rule.onNodeWithText("Yes").fetchSemanticsNode().boundsInRoot
        assertTrue("$words is above", words.bottom / density <= crease); assertTrue("$yes is below", yes.top / density >= crease)
        ear.say("yes")
        asking("Archive the winter sale")
        ear.say("no, leave it")
        asking("Reply to Priya")
        ear.say("yes please")
        until("the decision") { mac.decisions().size == 1 }
        assertEquals("what was agreed to out loud, and nothing else", setOf("i1", "i2"), mac.decisions()[0]["approve"]!!.jsonArray.map { it.jsonPrimitive.content }.toSet())
        until("the end") { mouth.said.any { "Is there anything else?" in it } }
    }

    @Test fun `Pick it up`() {
        brief(); start()
        type("my day"); rule.onNodeWithText("Open your day").performClick(); see("Do these 3")
        hinge(half = true)
        asking("Reply to Priya")
        assertTrue("from the start: ${mouth.said}", "Two meetings today." in mouth.said)
        ear.say("no")
        asking("Reply to the vendor")
        hinge(half = false)
        // It is quiet at once, and the page is where the talking was.
        assertFalse(ear.on); assertNull(talk)
        see("Do these 2"); see("The quote?")
        assertTrue(mac.decisions().isEmpty())
        // A question asked aloud is a conversation like any other.
        mac.onSay = { chat, run, text, _ -> mac.started(chat, run, "desk", text); mac.words(chat, "m", "At noon."); mac.finished(chat, run); null }
        hinge(half = true)
        asking("Reply to the vendor")
        listOf("no", "no").forEach { answer -> val now = talk!!.say; passTime(1_000); ear.say(answer); until("the next") { talk?.say != now } }
        until("the owner's turn, not ${talk?.say}") { talk?.phase == Phase.Listening }
        ear.say("when is lunch")
        until("the answer") { "At noon." in mouth.said }
        hinge(half = false)
        see("when is lunch"); see("At noon.")
        assertFalse(ear.on)
    }

    @Test fun `the control pages have no talk button over their switches`() {
        start(); see("Ask or open anything")
        hinge(half = true); see("Talk")
        rule.onNodeWithContentDescription("Settings").performClick()
        see("One Pi, three roles")
        assertTrue(rule.onAllNodesWithText("Talk").fetchSemanticsNodes().isEmpty())
    }

    @Test fun `standing at home only offers it`() {
        mac.put(needs("a", item("i1", "Wednesday works.")))
        start(); see("Send this reply to Priya?")
        hinge(half = true)
        see("Talk"); assertNull(talk); assertEquals(0, ear.starts)
        rule.onNodeWithText("Talk").performClick()
        asking("Send this reply to Priya?")
        // Android takes the screen away: nothing listens behind the owner's back.
        home.pause().stop()
        assertFalse(ear.on)
        home.start().resume(); rule.waitForIdle()
        until("rest") { talk?.phase == Phase.Resting }
        assertFalse(ear.on)
    }

    @Test fun `it stays quiet when that is switched off, and while the owner writes`() {
        mac.onSay = { chat, run, text, _ -> mac.started(chat, run, "desk", text); mac.words(chat, "m_$run", "At nine."); mac.finished(chat, run); null }
        start()
        type("When is it?"); rule.onNodeWithContentDescription("Ask Pi").performClick(); see("At nine.")
        rule.onNode(hasSetTextAction()).performTextInput("And tom")
        hinge(half = true); assertNull("the owner is writing", talk)
        hinge(half = false)
        rule.onNode(hasSetTextAction()).performClick()
        rule.onNodeWithContentDescription("Send").performClick(); rule.waitForIdle()
        app.parts.habits.talkStanding(false)
        hinge(half = true); assertNull("switched off", talk)
        hinge(half = false); app.parts.habits.talkStanding(true); hinge(half = true)
        until("the answer aloud") { "At nine." in mouth.said }
    }

    // ---- Night vision is protected ----

    /** The most green or blue anywhere on the screen. */
    private fun brightest(): Int {
        rule.waitForIdle(); passTime(700); rule.waitForIdle()
        val picture = rule.onNode(isRoot()).captureToImage().asAndroidBitmap().copy(Bitmap.Config.ARGB_8888, false)
        val pixels = IntArray(picture.width * picture.height).also { picture.getPixels(it, 0, picture.width, 0, 0, picture.width, picture.height) }
        assertTrue("something is drawn", pixels.any { it shr 16 and 0xff > 0xc0 })
        pixels.indices.maxBy { maxOf(pixels[it] shr 8 and 0xff, pixels[it] and 0xff) }.let { i -> if (maxOf(pixels[i] shr 8 and 0xff, pixels[i] and 0xff) > Red.TRACE) { println("BRIGHT at ${i % picture.width},${i / picture.width}: ${Integer.toHexString(pixels[i])}"); java.io.File("build/bright.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) } } }
        return pixels.maxOf { maxOf(it shr 8 and 0xff, it and 0xff) }
    }
    private fun toScope() { type("telescope"); rule.onNodeWithText("Red screen for the telescope").performClick(); rule.waitForIdle() }
    private fun withHouse() { 
        house.thing("switch.dew_heater", "off", """{"friendly_name":"Dew heater"}""")
        house.thing("weather.home", "clear-night", """{"friendly_name":"Home","temperature":41.4,"dew_point":33.2,"humidity":72,"cloud_coverage":4,"wind_speed":3,"wind_speed_unit":"mph"}""")
        mac.access = house.access()
    }

    @Test fun `Red only`() {
        withHouse(); start(); until("the house") { app.parts.house.now.value.live }
        toScope()
        see("No telescope is connected")
        val states = linkedMapOf<String, () -> Unit>(
            "without a telescope" to {},
            "the heater on" to { rule.onNodeWithText("Dew heater").performScrollTo().performClick() },
            "the house dark" to { rule.onNodeWithText("House dark").performScrollTo().performClick() },
            "a card" to { mac.put(needs("a", item("i1", "Wednesday works.").copy(warn = listOf("priya@example.com is new to you")))); see("Send this reply to Priya?") },
            "a card for a finger" to { mac.remove("card:a"); mac.put(needs("b", item("i2", "Front door", "house.unlock", "Unlock?", "Unlock", "fingerprint"))); see("needs your finger") },
            "a notice" to { app.parts.mac.notice(com.ryderdavid.pilauncher.pi.Notice("Something was said", "Undo") {}); see("Something was said") },
            "a session" to { scope.session.value = Session("Rosette Nebula", "Hydrogen", 5, 14, 28, true, "Clear for another two hours.", "Oxygen, at midnight"); see("Rosette Nebula") },
            "a pause" to { rule.onNodeWithText("Pause").performScrollTo().performClick(); see("Carry on") },
            "standing" to { hinge(half = true) },
            "the house away" to { house.stop(); until("away") { !app.parts.house.now.value.live } },
        )
        states.forEach { (name, make) -> make(); val most = brightest(); assertTrue("$name has $most of green or blue", most <= Red.TRACE) }
        scope.session.value = null; see("No telescope is connected")
        rule.onNodeWithText("Red light").performScrollTo().performClick(); see("Tap to put it out")
        assertTrue(brightest() <= Red.TRACE)
        // Dark, on, and with Android's own bars away.
        val shape = home.get().window
        assertTrue("${shape.attributes.screenBrightness}", shape.attributes.screenBrightness in 0f..0.4f)
        rule.onNodeWithText("Tap to put it out").performClick(); rule.waitForIdle()
        assertTrue("${shape.attributes.screenBrightness}", shape.attributes.screenBrightness in 0f..0.02f)
        rule.onNodeWithText("Leave").performClick(); see("Ask or open anything")
        assertEquals(WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE, shape.attributes.screenBrightness)
    }

    @Test fun `Alert at night`() {
        start(); toScope(); see("No telescope is connected")
        val shade = shadowOf(app.getSystemService(android.app.NotificationManager::class.java))
        mac.put(needs("a", item("i1", "Wednesday works."), alert = "loud"))
        see("Send this reply to Priya?"); see("Wednesday works.")
        assertTrue("in red", brightest() <= Red.TRACE)
        assertEquals("no sound, no banner", 0, shade.size())
        assertTrue("nothing is said", mouth.begun.isEmpty())
        rule.onNodeWithText("Send").performClick()
        until("the decision") { mac.decisions().size == 1 }
        gone("Send this reply to Priya?")
        assertTrue(brightest() <= Red.TRACE)
    }

    @Test fun `the red screen offers no yes to what it can't show`() {
        start(); toScope(); see("No telescope is connected")
        mac.put(needs("a", item("i1", (1..20).joinToString("\n") { "Line $it." })))
        see("There is more to this than fits here, so it waits until you leave.")
        rule.onNodeWithText("Send").assertDoesNotExist()
        rule.onNodeWithText("Not now").performClick()
        mac.put(needs("b", item("i2", "Hello"), item("i3", "Hello", title = "Send this to Sam?")))
        until("two things") { shown("• Send this to Sam?") && shown("waits until you leave") }
        rule.onNodeWithText("Do both").assertDoesNotExist(); rule.onNodeWithText("Do all 2").assertDoesNotExist()
    }

    @Test fun `the lights come back whichever way the owner leaves`() {
        withHouse(); start(); until("the house") { app.parts.house.now.value.live }
        val on = { app.parts.house.now.value.things.values.filter { it.id.startsWith("light.") && !it.group && it.on }.map { it.id } }
        val lit = on()
        toScope(); rule.onNodeWithText("House dark").performScrollTo().performClick()
        until("dark") { on().isEmpty() }; see("Until you leave")
        // Turning the phone is not leaving.
        home.recreate(); rule.waitForIdle(); passTime(1_000); see("Until you leave")
        assertTrue(on().isEmpty())
        home.newIntent(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME))
        see("Ask or open anything")
        until("light again") { on() == lit }
    }

    @Test fun `No telescope`() {
        withHouse(); start(); until("the house") { app.parts.house.now.value.live }
        toScope()
        see("No telescope is connected, so frames and guiding can't show here yet.")
        see("Clear, 41°"); see("dew point 33°"); see("8° above dew")
        rule.onNodeWithText("Dew heater").performScrollTo().performClick()
        until("the heater") { house.calls.any { it.service.endsWith("turn_on") && it.ids == listOf("switch.dew_heater") } }
        // The house goes dark until the owner leaves. Then the same lights come back.
        val lit = app.parts.house.now.value.things.values.filter { it.id.startsWith("light.") && !it.group && it.on }.map { it.id }
        assertTrue(lit.isNotEmpty())
        rule.onNodeWithText("House dark").performScrollTo().performClick()
        until("dark") { app.parts.house.now.value.things.values.none { it.id.startsWith("light.") && !it.group && it.on } }
        see("Until you leave")
        rule.onNodeWithText("Leave").performClick(); see("Ask or open anything")
        until("light again") { app.parts.house.now.value.things.values.filter { it.id.startsWith("light.") && !it.group && it.on }.map { it.id } == lit }
    }

    class FakeTelescope : Telescope {
        override val session = MutableStateFlow<Session?>(null)
        override fun pause(on: Boolean) { session.update { it?.copy(running = !on) } }
        override fun nextFilter() { session.update { it?.copy(filter = it.nextFilter!!.substringBefore(','), done = 0) } }
    }
}
