package com.ryderdavid.pilauncher

import android.content.Intent
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import com.ryderdavid.pilauncher.pi.Change
import com.ryderdavid.pilauncher.pi.Evening
import com.ryderdavid.pilauncher.pi.House
import com.ryderdavid.pilauncher.pi.Planned
import com.ryderdavid.pilauncher.pi.Reach
import com.ryderdavid.pilauncher.pi.SafeWay
import com.ryderdavid.pilauncher.pi.wire
import kotlinx.serialization.encodeToString
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import java.net.InetAddress
import java.net.UnknownHostException

/** The house on the phone, through the real screens and an invented Home Assistant. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = PiApp::class, qualifiers = "w444dp-h957dp-port-450dpi")
class HouseTest {
    @get:Rule val rule = createComposeRule()
    private val app get() = RuntimeEnvironment.getApplication() as PiApp
    private val mac = FakeMac()
    private val home = FakeHouse()
    private val finger = FakeFingerprint()
    private val secret = FakeSecret()
    private lateinit var screen: ActivityController<MainActivity>

    @Before fun connect() { mac.access = home.access(); app.makeParts = { fakeParts(it, mac, fingerprint = finger, houseKey = secret) } }
    @After fun close() { home.stop(); mac.close() }

    private fun shown(text: String) = rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()
    private fun see(text: String) = until("\"$text\"") { shown(text) }
    /** The tile that carries this name. */
    private fun tile(name: String) = rule.onAllNodes(hasText(name) and SemanticsMatcher.keyIsDefined(SemanticsProperties.StateDescription)).onFirst()
    private fun says(name: String) = runCatching { tile(name).fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription) }.getOrNull()
    private fun tap(name: String) { tile(name).performScrollTo().performClick(); rule.waitForIdle() }
    private fun start(wide: Boolean = false) {
        if (wide) RuntimeEnvironment.setQualifiers("w870dp-h813dp-land-450dpi")
        screen = Robolectric.buildActivity(MainActivity::class.java, Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)).setup()
        see("Ask or open anything")
        until("the house") { app.parts.house.now.value.live }
        rule.onAllNodesWithText("House").onFirst().performClick(); rule.waitForIdle()
        see("2 lights on, locked up")
    }

    @Test fun `Mac off`() {
        start()
        mac.offline = true
        until("the Mac to be away") { runCatching { kotlinx.coroutines.runBlocking { app.parts.mac.look() } }; app.parts.mac.now.value.contact == com.ryderdavid.pilauncher.pi.Contact.Away }
        tap("Kitchen")
        until("the light") { home.state("light.kitchen_counter") == "on" }
        tap("Front door")
        until("the lock") { home.state("lock.front_door") == "unlocked" }
        until("the lock on screen") { says("Front door") == "Unlocked" }

        // And after a cold start without the Mac: the phone knows the way by itself.
        screen.pause().stop().destroy()
        val again = House(app.parts.scope, com.ryderdavid.pilauncher.pi.Store(app), app.parts.mac, secret, finger)
        assertEquals("what it last knew is there at once", 2, again.now.value.lights("living").size)
        assertFalse(again.now.value.live)
        again.follow()
        until("the house again") { again.now.value.live }
        again.rest()
    }

    @Test fun `paired again while looking`() {
        start()
        // The same Mac, set up afresh: the phone forgets the old one, and finds the house of the new one without a restart.
        mac.feed = "feed-2"
        until("the code") { kotlinx.coroutines.runBlocking { app.parts.mac.pair(mac.link()) } == com.ryderdavid.pilauncher.pi.Pairing.Done }
        until("the house again") { app.parts.house.now.value.live }
        see("2 lights on, locked up")
        // And after leaving and coming back, which is what someone does when something seems stuck.
        app.parts.mac.disconnect()
        see("What do you look at every day?")
        until("the code") { kotlinx.coroutines.runBlocking { app.parts.mac.pair(mac.link()) } == com.ryderdavid.pilauncher.pi.Pairing.Done }
        until("the house again") { app.parts.house.now.value.live }
    }

    @Test fun `Light tapped`() {
        start()
        assertEquals("Off", says("Kitchen"))
        home.stubborn += "light.kitchen_counter"
        tap("Kitchen")
        assertEquals("at once, before the house answered", "On", says("Kitchen"))
        until("the order") { home.calls.isNotEmpty() }
        assertEquals("light.turn_on" to listOf("light.kitchen_counter"), home.calls.single().let { it.service to it.ids })
        // The house follows, and says how bright.
        home.set("light.kitchen_counter", "on", "brightness" to kotlinx.serialization.json.JsonPrimitive(204))
        until("the real state") { says("Kitchen") == "80%" }
        passTime(House.PATIENCE + 500)
        assertEquals("80%", says("Kitchen")); assertFalse(shown("didn't answer"))

        // A change made elsewhere shows by itself, and a room remembers which lights were on.
        home.set("light.living_corner", "off")
        until("one light fewer") { shown("2 lights on") && says("Living room") == "40%" }
        tap("Living room"); until("all off") { home.state("light.living_ceiling") == "off" && says("Living room") == "Off" }
        tap("Living room"); until("the same one on") { home.state("light.living_ceiling") == "on" }
        assertEquals("the other was off before", "off", home.state("light.living_corner"))
    }

    @Test fun `Device does not answer`() {
        start()
        home.stubborn += "light.kitchen_counter"
        tap("Kitchen")
        assertEquals("On", says("Kitchen"))
        see("Kitchen counter didn't answer.")
        assertEquals("Off", says("Kitchen"))
    }

    @Test fun `Away from home`() {
        start()
        home.stop()
        see("Your house can't be reached. This is how it was")
        assertEquals("the last state stays", "Off", says("Kitchen"))
        assertTrue("nothing to tap that wouldn't work", rule.onAllNodes(hasText("Kitchen") and hasClickAction()).fetchSemanticsNodes().isEmpty())
        assertTrue(rule.onAllNodes(hasText("Front door") and hasClickAction()).fetchSemanticsNodes().isEmpty())
        assertTrue(rule.onAllNodes(hasText("Good night") and hasClickAction()).fetchSemanticsNodes().isEmpty())
        // Home again.
        home.start()
        until("live again", 20_000) { app.parts.house.now.value.live }
        rule.waitForIdle()
        assertFalse(shown("can't be reached"))
        tap("Kitchen"); until("the light") { home.state("light.kitchen_counter") == "on" }
    }

    @Test fun `Unlock`() {
        start()
        finger.answer = null
        tap("Front door"); passTime(500); Thread.sleep(200)
        assertEquals("asked for a fingerprint", 1, finger.signed.size)
        assertTrue("cancelled, so nothing was sent", home.calls.isEmpty())
        assertEquals("Locked", says("Front door"))

        finger.answer = "signed"; home.slow = 600
        tap("Front door")
        until("on its way") { says("Front door") in setOf("One moment…", "Unlocking…") }
        until("unlocked") { says("Front door") == "Unlocked" }
        assertEquals("lock.unlock", home.calls.single().service)
        see("2 lights on, Front door unlocked")

        // The garage is a door too, and a phone without a fingerprint can't open either.
        finger.hasKey = false
        tap("Garage"); see("This needs a fingerprint")
        assertEquals(1, home.calls.size)
    }

    @Test fun `Lock`() {
        home.set("lock.front_door", "unlocked")
        screen = Robolectric.buildActivity(MainActivity::class.java, Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)).setup()
        see("Ask or open anything"); rule.onAllNodesWithText("House").onFirst().performClick()
        see("Front door unlocked")
        tap("Front door")
        until("locked") { says("Front door") == "Locked" }
        assertEquals("lock.lock", home.calls.single().service)
        assertTrue("without a question", finger.signed.isEmpty())
    }

    @Test fun `Slide through the night`() {
        val now = System.currentTimeMillis()
        val hour = 3_600_000L
        mac.evening = Evening(now, now + 10 * hour, listOf(
            Planned(now + 2 * hour, "House dark", changes = listOf(Change("light.living_ceiling", "off"), Change("light.living_corner", "off"))),
            Planned(now + 8 * hour, "Kitchen warms up", changes = listOf(Change("light.kitchen_counter", "on", 60))),
        ))
        start(wide = true)
        val slider = SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress)
        fun slide(to: Float) { rule.onNode(slider).performSemanticsAction(SemanticsActions.SetProgress) { it(to) }; rule.waitForIdle() }
        val box = { name: String -> rule.onAllNodes(hasText(name) and hasClickAction()).fetchSemanticsNodes().mapNotNull { it.config.getOrNull(SemanticsProperties.StateDescription) } }
        see("Tap a room to switch it")
        slide(.5f)
        see("House dark")
        assertTrue(box("Living room").toString(), box("Living room").any { it.startsWith("Planned: Off") })
        slide(.9f)
        see("Kitchen warms up")
        assertTrue(box("Kitchen").toString(), box("Kitchen").any { it.startsWith("Planned: 60%") })
        // A tap in the picture goes back to now. It switches nothing.
        rule.onAllNodes(SemanticsMatcher("planned") { it.config.getOrNull(SemanticsProperties.StateDescription)?.startsWith("Planned") == true }).onFirst().performClick(); rule.waitForIdle()
        see("Tap a room to switch it")
        passTime(1_000); Thread.sleep(200)
        assertTrue("nothing real changed", home.calls.isEmpty())
        assertEquals("on", home.state("light.living_ceiling"))
    }

    @Test fun `look only`() {
        mac.access = home.access(lookOnly = true)
        start()
        see("Look only")
        tap("Kitchen"); see("Pi is set to look only")
        tap("Front door"); passTime(4_000); Thread.sleep(200)
        assertTrue(home.calls.isEmpty()); assertTrue(finger.signed.isEmpty())
        assertEquals("Off", says("Kitchen"))
    }

    @Test fun `what is left out`() {
        start()
        val house = app.parts.house.now.value
        assertNull("a setting of the router isn't a light", house.things["light.router_led"])
        assertEquals("a group would count its lights twice", 2, house.lights("living").size)
        assertFalse("an empty room", shown("Attic"))
    }

    @Test fun `disconnecting forgets the house`() {
        start()
        assertTrue(secret.text!!.contains(FakeHouse.KEY))
        app.parts.mac.disconnect(); passTime(100)
        assertNull(secret.text)
        assertEquals(Reach.None, app.parts.house.now.value.reach)
        assertTrue(app.parts.house.now.value.things.isEmpty())
    }

    @Test fun `the key only goes to a safe address`() {
        var vpn = true
        val way = SafeWay { vpn }
        assertTrue(way.allows("https://house.example")); assertTrue(way.allows("http://house.tail0000.ts.net:8123")); assertTrue(way.allows("http://127.0.0.1:1"))
        assertFalse(way.allows("http://homeassistant.local:8123")); assertFalse(way.allows("http://192.168.1.5:8123")); assertFalse(way.allows("http://evilts.net")); assertFalse(way.allows("nonsense"))
        assertTrue(SafeWay.ours(InetAddress.getByName("100.101.1.1"))); assertTrue(SafeWay.ours(InetAddress.getByName("fd7a:115c:a1e0::1")))
        assertFalse(SafeWay.ours(InetAddress.getByName("100.128.0.1"))); assertFalse(SafeWay.ours(InetAddress.getByName("192.168.1.5"))); assertFalse(SafeWay.ours(InetAddress.getByName("fd7a:115c:a1e1::1")))
        vpn = false
        assertThrows(UnknownHostException::class.java) { way.dns(false).lookup("house.tail0000.ts.net") }
        assertEquals(1, way.dns(false).lookup("127.0.0.1").size)
        // One that isn't safe is never kept.
        mac.access = home.access().copy(url = "http://192.168.1.5:8123")
        app.parts.mac.follow(); app.parts.house.follow(); passTime(1_000); Thread.sleep(200); passTime(100)
        assertNull(secret.text)
        app.parts.house.rest(); app.parts.mac.rest()
    }
}
