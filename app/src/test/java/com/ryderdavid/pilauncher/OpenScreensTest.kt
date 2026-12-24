package com.ryderdavid.pilauncher

import android.content.Intent
import android.webkit.WebView
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.window.layout.FoldingFeature
import androidx.window.testing.layout.FoldingFeature as TestFold
import androidx.window.testing.layout.TestWindowLayoutInfo
import androidx.window.testing.layout.WindowLayoutInfoPublisherRule
import com.ryderdavid.pilauncher.FakeMac.Companion.item
import com.ryderdavid.pilauncher.FakeMac.Companion.needs
import com.ryderdavid.pilauncher.home.Piece
import com.ryderdavid.pilauncher.home.plan
import com.ryderdavid.pilauncher.pi.Claim
import com.ryderdavid.pilauncher.pi.DayEvent
import com.ryderdavid.pilauncher.pi.DayOf
import com.ryderdavid.pilauncher.pi.Days
import com.ryderdavid.pilauncher.pi.Now
import com.ryderdavid.pilauncher.pi.Place
import com.ryderdavid.pilauncher.ui.Fold
import com.ryderdavid.pilauncher.ui.Posture
import com.ryderdavid.pilauncher.ui.Shape
import com.ryderdavid.pilauncher.ui.postureOf
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
import java.time.LocalDate
import java.time.ZoneId

/** Opening, folding and what the two sides do, through the real screens. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = PiApp::class, qualifiers = "w444dp-h657dp-port-450dpi")
class OpenScreensTest {
    private val rule = createComposeRule()
    private val window = WindowLayoutInfoPublisherRule()
    @get:Rule val rules: RuleChain = RuleChain.outerRule(window).around(rule)
    private val app get() = RuntimeEnvironment.getApplication() as PiApp
    private val mac = FakeMac()
    private val apps = FakeApps()
    private lateinit var home: ActivityController<MainActivity>

    @Before fun connect() { app.makeParts = { fakeParts(it, mac, apps) } }
    @After fun close() = mac.close()

    private fun start(open: Boolean = false) {
        if (open) RuntimeEnvironment.setQualifiers(OPEN)
        home = Robolectric.buildActivity(MainActivity::class.java, Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)).setup()
        see("Ask or open anything")
    }
    private fun size(qualifiers: String) { RuntimeEnvironment.setQualifiers(qualifiers); home.configurationChange(); rule.waitForIdle() }
    private fun hinge(half: Boolean, upright: Boolean = true) = window.overrideWindowLayoutInfo(TestWindowLayoutInfo(listOf(TestFold(
        home.get(), size = 0, state = if (half) FoldingFeature.State.HALF_OPENED else FoldingFeature.State.FLAT, orientation = if (upright) FoldingFeature.Orientation.VERTICAL else FoldingFeature.Orientation.HORIZONTAL,
    ))))
    private fun shown(text: String) = rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()
    private fun see(text: String) = until("\"$text\"") { shown(text) }
    private fun gone(text: String) = until("\"$text\" to go") { !shown(text) }
    private fun ask(text: String) { rule.onNodeWithText("Ask or open anything").performClick(); rule.waitForIdle(); rule.onNode(hasSetTextAction()).performTextInput(text); rule.waitForIdle(); rule.onNodeWithContentDescription("Ask Pi").performClick() }
    private val density get() = app.resources.displayMetrics.density
    private fun left(text: String) = rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().first().boundsInRoot.left / density
    private fun prop(body: JsonObject, name: String) = body["forwardedProps"]?.jsonObject?.get(name)

    private val today = LocalDate.now()
    private fun at(day: Int, hour: Double) = today.plusDays(day.toLong()).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli() + (hour * 3_600_000).toLong()
    private fun days(vararg events: DayEvent, read: Long = System.currentTimeMillis()) = Days(read, true, null, (0..2).map { d -> DayOf(today.plusDays(d.toLong()).toString(), at(d, 0.0), at(d + 1, 0.0), events.filter { it.start < at(d + 1, 0.0) && it.end > at(d, 0.0) }) })
    private val dentist = DayEvent("e1", "Dentist", at(1, 10.0), at(1, 11.0), about = "Dentist, 10 am to 11 am.")
    private fun offer(level: String = "ask") = needs("d", item("i1", "8:30 am to 9:30 am", "event.change", "Move the dentist", "Move it", level).copy(fields = emptyList(), place = Place("Dentist moved", at(2, 8.5), at(2, 9.5), moves = "e1")))

    @Test fun `posture follows the crease and the size`() {
        val upright = Fold(435.dp, 0.dp, 435.dp, 613.dp, upright = true, half = false)
        assertEquals(Shape.Cover, postureOf(444.dp, 657.dp, null).shape)
        assertEquals(Posture(Shape.Open, false, 435.dp), postureOf(870.dp, 613.dp, null))
        assertEquals(Shape.Open, postureOf(870.dp, 613.dp, upright).shape)
        assertEquals(Shape.Book, postureOf(870.dp, 613.dp, upright.copy(half = true)).shape)
        val lying = Fold(0.dp, 400.dp, 657.dp, 426.dp, upright = false, half = true)
        assertEquals(Posture(Shape.Standing, true, 400.dp, 26.dp), postureOf(657.dp, 826.dp, lying))
        // In split screen the window lies on one side of the crease and has none of its own.
        assertEquals(Shape.Cover, postureOf(430.dp, 613.dp, Fold(430.dp, 0.dp, 430.dp, 613.dp, true, false)).shape)
        assertTrue(postureOf(870.dp, 613.dp, upright.copy(half = true)).gap >= 28.dp)
    }

    @Test fun `Unfold on a chat`() {
        lateinit var chat: String
        mac.sources[1] = "Thin cloud until nine. It clears at 9:40."
        mac.onSay = { id, run, text, _ ->
            chat = id; mac.started(id, run, "scout", text); mac.source(id, 1, "Sky tonight")
            mac.why(id, "why", "fairly", Claim("The clouds go", 1, "clears at 9:40", true))
            mac.words(id, "m", "Yes, from 9:40", end = false); null
        }
        start()
        ask("Is tonight clear?")
        see("Yes, from 9:40"); see("Fairly sure"); see("Sky tonight")
        assertFalse("there is no room for the source yet", shown("Thin cloud until nine"))
        rule.onNode(hasSetTextAction()).performTextInput("And tomo")
        rule.waitForIdle()

        size(OPEN)
        see("Thin cloud until nine")
        see("Yes, from 9:40")
        assertTrue("the answer and its evidence are next to each other", left("Yes, from 9:40") < 435 && left("Thin cloud until nine") > 435)
        rule.onNode(hasSetTextAction() and hasText("And tomo")).assertExists()
        // The same answer goes on where it was.
        mac.event(chat, "TEXT_MESSAGE_CONTENT", "messageId" to "m", "delta" to " until two.")
        see("Yes, from 9:40 until two.")
        assertEquals("nothing was asked again", 1, mac.asked.count { it.first == "POST /v1/chats/run" })

        size(COVER)
        see("Yes, from 9:40 until two.")
        rule.onNode(hasSetTextAction() and hasText("And tomo")).assertExists()
        // What the answer rests on is one tap away on the closed phone too.
        rule.onNodeWithText("The clouds go").performClick()
        see("Thin cloud until nine")
        rule.onNodeWithContentDescription("Back").performClick()
        see("until two.")
    }

    @Test fun `Wobble`() {
        mac.days = days(dentist)
        start(open = true)
        hinge(half = false)
        see("Yours")
        passTime(300); rule.waitForIdle()
        val flat = left("Yours")
        hinge(half = true); passTime(120); rule.waitForIdle()
        assertEquals("nothing moves while the hinge is still moving", flat, left("Yours"), .1f)
        hinge(half = false); passTime(1_000); rule.waitForIdle()
        assertEquals(flat, left("Yours"), .1f)
        hinge(half = true)
        until("the crease to get its room once it stays") { left("Yours") > flat + 4 }
    }

    private fun texts(node: SemanticsNode, out: MutableList<Pair<String, Rect>> = mutableListOf()): List<Pair<String, Rect>> {
        val name = (node.config.getOrNull(SemanticsProperties.Text)?.joinToString() ?: "") + (node.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString() ?: "")
        if (name.isNotEmpty() || node.config.getOrNull(SemanticsActions.OnClick) != null) out += name to node.boundsInRoot
        node.children.forEach { texts(it, out) }
        return out
    }
    /** Nothing that can be read or tapped reaches into the 28 dp around the crease. */
    private fun clear(upright: Boolean, what: String) {
        val root = rule.onRoot(useUnmergedTree = true).fetchSemanticsNode()
        val middle = (if (upright) root.size.width else root.size.height) / 2f
        val near = 14 * density - 1
        val on = texts(root).filter { (_, r) -> r.width > 0 && r.height > 0 && if (upright) r.left < middle + near && r.right > middle - near else r.top < middle + near && r.bottom > middle - near }
        assertTrue("$what: $on", on.isEmpty())
    }

    @Test fun `Half open`() {
        mac.days = days(dentist)
        mac.put(offer())
        mac.onSay = { id, run, text, _ -> mac.started(id, run, "desk", text); mac.words(id, "m", "Hello, and a long answer that fills the whole width of its side of the phone."); mac.finished(id, run); null }
        start(open = true)
        see("Move the dentist"); see("Yours")
        val flat = left("Yours")
        hinge(half = true)
        until("the crease to get its room") { left("Yours") > flat + 4 }
        clear(upright = true, "Main as a book")
        rule.onNodeWithContentDescription("All apps").performClick(); see("Weather"); clear(true, "apps as a book")
        rule.onNodeWithContentDescription("Close").performClick(); rule.waitForIdle()
        ask("Hello"); see("a long answer"); clear(true, "a conversation as a book")

        size("w657dp-h826dp-port-450dpi")
        hinge(half = true, upright = false)
        // It goes on by voice. Without that, the conversation has a side on each half.
        see("Say again"); clear(upright = false, "talking on a standing phone")
        rule.onNodeWithContentDescription("Stop talking").performClick()
        see("What Pi reads"); until("one side above the other") { left("What Pi reads") < 200 }
        see("a long answer"); clear(upright = false, "a conversation on a standing phone")
        rule.onNodeWithContentDescription("Back").performClick(); see("Yours")
        clear(upright = false, "Main on a standing phone")
    }

    private fun drag(text: String, by: Float, letGo: Boolean = true) = rule.onNodeWithText(text).performTouchInput {
        down(center); repeat(12) { moveBy(Offset(by * density / 12, 3f), 16) }; if (letGo) up()
    }

    @Test fun `Drag to accept`() {
        mac.days = days(dentist)
        mac.put(offer())
        start(open = true)
        until("the day") { rule.onAllNodesWithContentDescription("Dentist, 10", substring = true).fetchSemanticsNodes().isNotEmpty() }
        // The offer comes on a line of its own, so it can be later than the day.
        until("the offer in it") { rule.onAllNodesWithContentDescription("Offered: Dentist moved", substring = true).fetchSemanticsNodes().isNotEmpty() }
        see("Drag an offer here")
        drag("Move the dentist", 420f, letGo = false)
        rule.waitForIdle()
        see("Let go to accept"); rule.onNodeWithContentDescription("Lands here: Dentist moved", substring = true).assertExists()
        assertTrue("nothing is agreed to before it is let go", mac.decisions().isEmpty())
        rule.onNodeWithText("Move the dentist").performTouchInput { up() }
        until("the yes") { mac.decisions().size == 1 }
        until("it on its day") { rule.onAllNodesWithContentDescription("Agreed: Dentist moved", substring = true).fetchSemanticsNodes().isNotEmpty() }
        assertTrue("it isn't in its old place any more", rule.onAllNodesWithContentDescription("Dentist, 10", substring = true).fetchSemanticsNodes().isEmpty())
        val said = mac.decisions().single()
        assertEquals(listOf("i1"), said["approve"]!!.jsonArray.map { it.jsonPrimitive.content })
        assertEquals("what the card showed is what was agreed to", "digest-d", said["digest"]!!.jsonPrimitive.content)
        passTime(2_000)
        assertEquals("once", 1, mac.decisions().size)
    }

    @Test fun `Let go early`() {
        mac.days = days(dentist)
        mac.put(offer())
        start(open = true)
        see("Move the dentist"); see("Yours")
        val before = left("Move the dentist")
        drag("Move the dentist", 120f)
        passTime(1_500); rule.waitForIdle()
        assertEquals("it is back where it was", before, left("Move the dentist"), .1f)
        assertTrue(mac.decisions().isEmpty())
        see("Drag an offer here")
        // Scrolling up and down over a card is still scrolling.
        rule.onNodeWithText("Move the dentist").performTouchInput { down(center); repeat(8) { moveBy(Offset(0f, -10 * density), 16) }; up() }
        passTime(500)
        assertTrue(mac.decisions().isEmpty())
    }

    @Test fun `Tap instead`() {
        mac.days = days(dentist)
        mac.put(offer())
        start(open = true)
        see("Yours")
        // A screen reader finds the same offer on its day, and the way to it.
        until("the offer on its day") { rule.onAllNodesWithContentDescription("Offered: Dentist moved", substring = true).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithContentDescription("Offered: Dentist moved", substring = true).performClick()
        see("See the offer")
        rule.onNodeWithText("Move it").performClick()
        until("the yes") { mac.decisions().size == 1 }
        assertEquals(listOf("i1"), mac.decisions().single()["approve"]!!.jsonArray.map { it.jsonPrimitive.content })
        // An event can be handed over with taps alone as well.
        mac.onSay = { id, run, text, _ -> mac.started(id, run, "desk", text); mac.words(id, "m", "Here is what to bring."); mac.finished(id, run); null }
        mac.days = days(DayEvent("e2", "Vendor call", at(1, 13.0), at(1, 14.0), about = "Vendor call, 1 pm to 2 pm."))
        home.pause().resume()
        until("the call") { rule.onAllNodesWithContentDescription("Vendor call, 1", substring = true).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithContentDescription("Vendor call, 1", substring = true).performClick()
        see("Prepare me"); rule.onNodeWithText("Prepare me").performClick()
        see("Here is what to bring.")
    }

    @Test fun `what was agreed to stays on its day until the calendar was read again`() {
        val done = offer().let { it.copy(at = 2_000, section = "done", card = it.card!!.copy(status = "decided", items = it.card.items.map { i -> i.copy(status = "done") })) }
        val now = Now(entries = mapOf(done.subject to done))
        fun kinds(read: Long) = plan(days(dentist, read = read), now, at(0, 12.0)).flatMap { it.pieces }.map { it.title to it.kind }
        assertEquals("read before it was done", listOf("Dentist moved" to Piece.Kind.Agreed), kinds(1_000))
        assertEquals("the calendar has the last word", listOf("Dentist" to Piece.Kind.Planned), kinds(3_000))
        assertTrue("yesterday's days are not shown as today's", plan(days(dentist), now, at(4, 1.0)).isEmpty())
    }

    @Test fun `Leave a source out`() {
        mac.sources[1] = "It clears at 9:40."; mac.sources[2] = "Filters: L, R, G."
        lateinit var chat: String
        mac.onSay = { id, run, text, _ ->
            chat = id; mac.started(id, run, "desk", text); mac.source(id, 1, "Sky tonight"); mac.source(id, 2, "Gear")
            mac.why(id, "why1", "quite", Claim("It clears", 1, "It clears at 9:40", true), Claim("You own the filters", 2, "L, R, G", true)); mac.words(id, "m1", "Go for it."); mac.finished(id, run); null
        }
        mac.onPost("/without") { id ->
            mac.started(id, "run2", "desk", kind = "retry"); mac.without(id, "out2", 2 to "Gear")
            mac.why(id, "why2", "guess", Claim("It clears", 1, "It clears at 9:40", true)); mac.words(id, "m2", "Maybe. I no longer know what you own."); mac.finished(id, "run2")
        }
        start(open = true)
        ask("Is tonight worth it?")
        see("Quite sure"); see("It clears at 9:40.")
        rule.onNodeWithText("You own the filters").performClick()
        see("Filters: L, R, G.")
        rule.onNodeWithText("Don't count this").performClick()
        see("Maybe. I no longer know"); see("Guessing"); see("Worked out again without Gear"); see("Left out by you")
        val sent = mac.asked.single { it.first == "POST /v1/chats/$chat/without" }.second
        assertEquals("[2]", sent["sources"].toString())
        see("Count it again")
        // The new answer is what the owner sees next, not the old one with something below it.
        rule.onNodeWithText("Maybe. I no longer know", substring = true).assertIsDisplayed()
        rule.onNodeWithText("Go for it.").assertIsNotDisplayed()

        // On the closed phone it goes back to the answer by itself.
        size(COVER)
        mac.onPost("/without") { id -> mac.started(id, "run3", "desk", kind = "retry"); mac.without(id, "out3"); mac.words(id, "m3", "Go for it after all."); mac.finished(id, "run3") }
        rule.onAllNodesWithText("It clears")[1].performClick()
        see("Next source"); rule.onNodeWithText("Next source").performClick()
        see("Count it again"); rule.onNodeWithText("Count it again").performClick()
        see("Go for it after all.")
    }

    @Test fun `Source can't be opened`() {
        mac.onSay = { id, run, text, _ ->
            mac.started(id, run, "scout", text); mac.source(id, 1, "Sky tonight")
            mac.why(id, "why", "fairly", Claim("The clouds go", 1, "clears at 9:40", true)); mac.words(id, "m", "Yes."); mac.finished(id, run); null
        }
        start()
        ask("Is tonight clear?")
        see("The clouds go")
        assertFalse(shown("Not checked"))
        rule.onNodeWithText("The clouds go").performClick()
        see("no longer kept on your Mac")
        rule.onNodeWithContentDescription("Back").performClick()
        see("Not checked")
    }

    private fun webViews(view: android.view.View = home.get().window.decorView): List<WebView> = if (view is WebView) listOf(view) else (view as? android.view.ViewGroup)?.let { g -> (0 until g.childCount).flatMap { webViews(g.getChildAt(it)) } }.orEmpty()
    /** The page says what is on it when it is asked. */
    private fun answerPage(text: String) = until("the page to be asked") {
        val shadow = shadowOf(webViews().single())
        shadow.lastEvaluatedJavascriptCallback?.let { it.onReceiveValue(kotlinx.serialization.json.JsonPrimitive(text).toString()); true } == true
    }

    @Test fun `Ask about this page`() {
        mac.onSay = { id, run, text, _ -> mac.started(id, run, "desk", text); mac.source(id, 1, "Equatorial mount"); mac.words(id, "m_$run", "On Equatorial mount: ask about the counterweight."); mac.finished(id, run); null }
        start(open = true)
        rule.onNodeWithText("Ask or open anything").performClick(); rule.waitForIdle()
        rule.onNode(hasSetTextAction()).performTextInput("used-astro.example/mount"); rule.waitForIdle()
        see("Open used-astro.example/mount")
        rule.onNode(hasSetTextAction()).performImeAction(); rule.waitForIdle()
        see("Ask about this page")
        val web = webViews().single()
        assertEquals("https://used-astro.example/mount", shadowOf(web).lastLoadedUrl)
        assertFalse("a page can't open files", web.settings.allowFileAccess || web.settings.allowContentAccess)
        assertTrue("nothing is sent by itself", mac.asked.none { it.first == "POST /v1/chats/run" })

        rule.onNodeWithText("What should I check?").performClick()
        answerPage("Equatorial mount, used twice. $640. One counterweight.")
        see("ask about the counterweight")
        val page = prop(mac.asked.single { it.first == "POST /v1/chats/run" }.second, "page")!!.jsonObject
        assertEquals("https://used-astro.example/mount", page["url"]!!.jsonPrimitive.content)
        assertTrue("One counterweight" in page["text"]!!.jsonPrimitive.content)
        see("Reading this page with you")
        assertTrue("the page wasn't loaded again", web === webViews().single())

        // Folded, the page fills the phone, and asking goes to the same conversation.
        size(COVER)
        assertTrue("the page wasn't loaded again", web === webViews().single())
        gone("Reading this page with you")
        rule.onNodeWithText("See the answer").performClick(); see("ask about the counterweight")
        rule.onNodeWithContentDescription("Back").performClick(); see("See the answer")
        rule.onNodeWithContentDescription("Close the page").performClick(); rule.waitForIdle()
        until("the page to go") { webViews().isEmpty() }
        // Without a page beside it nothing of one is sent.
        ask("Thanks")
        until("the words") { mac.asked.count { it.first == "POST /v1/chats/run" } == 2 }
        assertEquals(null, prop(mac.asked.last { it.first == "POST /v1/chats/run" }.second, "page"))
    }

    @Test fun `a page can't reach the phone`() {
        start(open = true)
        rule.onNodeWithText("Ask or open anything").performClick(); rule.waitForIdle()
        rule.onNode(hasSetTextAction()).performTextInput("bad.example"); rule.waitForIdle(); rule.onNode(hasSetTextAction()).performImeAction(); rule.waitForIdle()
        until("the page") { webViews().size == 1 }
        val web = webViews().single()
        val client = shadowOf(web).webViewClient
        fun request(url: String, tapped: Boolean) = object : android.webkit.WebResourceRequest {
            override fun getUrl() = android.net.Uri.parse(url); override fun isForMainFrame() = true; override fun isRedirect() = false; override fun hasGesture() = tapped; override fun getMethod() = "GET"; override fun getRequestHeaders() = emptyMap<String, String>()
        }
        while (shadowOf(home.get()).nextStartedActivity != null) Unit
        listOf("intent://x#Intent;component=com.ryderdavid.pilauncher/.MainActivity;end", "pilauncher://pair?u=https://bad.example&c=x", "file:///data/data/x", "content://sms", "javascript:1", "tel:123").forEach { assertTrue(it, client.shouldOverrideUrlLoading(web, request(it, false))) }
        assertEquals("nothing opens by itself", null, shadowOf(home.get()).nextStartedActivity)
        client.shouldOverrideUrlLoading(web, request("tel:123", true))
        assertEquals("tel:123", shadowOf(home.get()).nextStartedActivity?.dataString)
        assertFalse(client.shouldOverrideUrlLoading(web, request("https://good.example", false)))
    }

    private companion object {
        const val OPEN = "w870dp-h613dp-land-450dpi"
        const val COVER = "w444dp-h657dp-port-450dpi"
    }
}
