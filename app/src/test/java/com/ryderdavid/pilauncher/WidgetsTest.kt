package com.ryderdavid.pilauncher

import androidx.compose.ui.test.assertCountEquals
import android.app.Activity
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.os.Process
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import com.ryderdavid.pilauncher.pi.Contact
import com.ryderdavid.pilauncher.pi.wire
import com.ryderdavid.pilauncher.widgets.KeptAnswer
import com.ryderdavid.pilauncher.widgets.Size
import com.ryderdavid.pilauncher.widgets.Widget
import com.ryderdavid.pilauncher.widgets.Widgets
import com.ryderdavid.pilauncher.widgets.rowsOf
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonElement
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
import org.robolectric.util.ReflectionHelpers

/** Widgets through the real screens and Android's own widget classes. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = PiApp::class, qualifiers = "w444dp-h957dp-port-450dpi")
class WidgetsTest {
    @get:Rule val rule = createComposeRule()
    private val app get() = RuntimeEnvironment.getApplication() as PiApp
    private val mac = FakeMac()
    private val home = FakeHouse()
    private val secret = FakeSecret()
    private lateinit var screen: ActivityController<MainActivity>
    private val board get() = app.parts.widgets.all.value

    @Before fun connect() { mac.access = home.access(); app.makeParts = { fakeParts(it, mac, houseKey = secret) } }
    @After fun close() { home.stop(); mac.close() }

    private fun shown(text: String) = rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()
    private fun see(text: String) = until("\"$text\"") { shown(text) }
    private fun tap(text: String) { rule.onAllNodes(hasText(text) and hasClickAction()).onFirst().performClick(); rule.waitForIdle() }
    private fun start() {
        screen = Robolectric.buildActivity(MainActivity::class.java, Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)).setup()
        see("Ask or open anything")
        until("the house") { app.parts.house.now.value.live }
        page()
    }
    private fun page() { rule.onAllNodesWithText("House").onFirst().performClick(); rule.waitForIdle(); see("lights on, locked up") }
    /** After one was added the page is at its end, and the button is above. */
    private fun newWidget() { rule.onAllNodes(hasContentDescription("Add a widget")).onFirst().performScrollTo().performClick(); rule.waitForIdle(); see("New widget") }
    /** Finds it in the long list of choices first. */
    private fun choose(text: String) { rule.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(text)); rule.waitForIdle(); tap(text) }
    private fun hold(name: String) { rule.onAllNodes(hasContentDescription("Widget: $name")).onFirst().performScrollTo().performTouchInput { longClick() }; rule.waitForIdle() }
    private fun provider(name: String) = AppWidgetProviderInfo().apply {
        provider = ComponentName("com.example.$name", "com.example.$name.Widget")
        // Android fills this in for every widget it lists.
        ReflectionHelpers.setField(this, "providerInfo", ActivityInfo().also {
            it.packageName = provider.packageName; it.name = provider.className; it.nonLocalizedLabel = name.replaceFirstChar(Char::uppercase)
            it.applicationInfo = ApplicationInfo().apply { packageName = provider.packageName; uid = Process.myUid() }
        })
        widgetCategory = AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN; targetCellWidth = 4; targetCellHeight = 2
    }
    /** The same phone after a restart: everything in memory is gone. */
    private fun restarted(later: Long = 0) = Widgets(app, app.parts.scope, com.ryderdavid.pilauncher.pi.Store(app), app.parts.mac, { null }, time = { System.currentTimeMillis() + later })

    @Test fun `Add a widget`() {
        home.past["sensor.kitchen_temperature"] = listOf(30.0 to "61.0", 12.0 to "64.0", 2.0 to "66.0")
        start()
        newWidget()
        rule.onNode(hasText("Add") and hasClickAction()).assertIsNotEnabled()
        choose("Kitchen temperature")
        rule.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Graph")); tap("Graph")
        tap("Add")
        see("Added. Hold it to change or move it.")
        assertEquals(Size.Large, board.single().size)
        until("the last day") { rule.onAllNodes(hasContentDescription("From 61", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        assertTrue("nothing in the house was touched", home.calls.isEmpty())

        // A light as a small switch works from its place.
        newWidget(); choose("Kitchen counter"); tap("Add")
        rule.onAllNodes(hasContentDescription("Widget: Kitchen counter")).onFirst().performScrollTo()
        rule.onAllNodes(hasText("Kitchen counter") and hasClickAction()).onFirst().performClick()
        until("the light") { home.state("light.kitchen_counter") == "on" }

        // Holding one opens what can be changed, and doesn't count as a tap.
        val calls = home.calls.size
        hold("Kitchen counter"); see("Move up")
        // The Home button leaves the sheet like everything else.
        screen.newIntent(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)); rule.waitForIdle()
        rule.onAllNodesWithText("Move up").assertCountEquals(0)
        page(); hold("Kitchen counter"); see("Move up")
        tap("Wide"); tap("Move up")
        assertEquals(listOf("Kitchen counter" to Size.Wide, "Kitchen temperature" to Size.Large), board.map { it.thing!!.name to it.size })
        assertEquals(calls, home.calls.size)

        assertEquals("they are there after a restart", board, restarted().all.value)

        tap("Remove")
        see("Widget removed"); assertEquals(1, board.size)
        tap("Undo")
        assertEquals(listOf("Kitchen counter", "Kitchen temperature"), board.map { it.thing!!.name })
    }

    @Test fun `nothing moves when a graph or a dial arrives`() {
        home.past["sensor.kitchen_temperature"] = listOf(30.0 to "61.0", 12.0 to "64.0", 2.0 to "66.0")
        val wait = java.util.concurrent.CountDownLatch(1); home.historyWaits = wait
        start()
        newWidget(); choose("Heating"); rule.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Dial")); tap("Dial"); tap("Add")
        newWidget(); choose("Kitchen temperature"); rule.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Graph")); tap("Graph"); tap("Add")
        newWidget(); choose("Kitchen counter"); tap("Add")
        val places = { listOf("Kitchen temperature", "Kitchen counter").map { name -> rule.onAllNodes(hasContentDescription("Widget: $name")).onFirst().fetchSemanticsNode().positionInRoot.y } }
        fun graph() = rule.onAllNodes(hasContentDescription("From 61", substring = true)).fetchSemanticsNodes().isNotEmpty()
        // The graph is still on its way.
        see("Reading the last day")
        hold("Kitchen temperature"); see("Move up")
        screen.newIntent(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)); rule.waitForIdle(); page()
        see("Reading the last day"); passTime(10_000); rule.waitForIdle()
        val before = places(); assertFalse(graph())
        wait.countDown(); until("the graph") { graph() }; rule.waitForIdle()
        assertEquals("the graph came, and what is below stayed where it was", before, places())
        // The house is not connected for a moment: the dial waits in its own place.
        app.parts.house.rest(); rule.waitForIdle(); passTime(100); rule.waitForIdle()
        see("Looking at your house"); assertFalse("it isn't known now", shown("locked up"))
        assertEquals("the dial went, and what is below stayed where it was", before, places())
        assertTrue(rule.onAllNodes(hasContentDescription("Less")).fetchSemanticsNodes().isEmpty())
        hold("Heating"); see("Move down"); assertTrue("nothing in the house was touched", home.calls.isEmpty())
    }

    @Test fun `Android asks before the first widget`() {
        val manager = shadowOf(AppWidgetManager.getInstance(app))
        manager.setAllowedToBindAppWidgets(false)
        val weather = provider("weather")
        manager.addInstalledProvider(weather)
        start()
        newWidget(); tap("Apps")
        until("the apps") { shown("1 widget") }
        choose("com.example.weather"); tap("Add")
        // Android asks first. A no leaves everything as it was.
        val asked = shadowOf(screen.get()).nextStartedActivityForResult
        assertEquals(AppWidgetManager.ACTION_APPWIDGET_BIND, asked.intent.action)
        shadowOf(screen.get()).receiveResult(asked.intent, Activity.RESULT_CANCELED, null); rule.waitForIdle()
        assertTrue(board.isEmpty()); assertTrue(shown("New widget"))
        assertFalse(shown("Added"))
        // A yes puts it in its place.
        tap("Add")
        val again = shadowOf(screen.get()).nextStartedActivityForResult.intent
        manager.bindAppWidgetId(again.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, -1), weather.provider)
        shadowOf(screen.get()).receiveResult(again, Activity.RESULT_OK, null); rule.waitForIdle()
        assertEquals("Weather", board.single().app!!.name); see("Added. Hold it to change or move it.")
    }

    @Test fun `Widget's app removed`() {
        val manager = shadowOf(AppWidgetManager.getInstance(app))
        manager.setAllowedToBindAppWidgets(true)
        val weather = provider("weather")
        manager.addInstalledProvider(weather)
        start()
        newWidget(); tap("Apps"); until("the apps") { shown("1 widget") }
        choose("com.example.weather"); tap("Add")
        until("its place") { board.size == 1 }
        assertEquals("Weather" to Size.Wide, board[0].app!!.name to board[0].size)
        rule.waitForIdle(); assertFalse(shown("no longer on this phone"))

        // Android forgets its widgets with the app, and tells the host.
        manager.removeInstalledProvider(weather); ReflectionHelpers.getField<MutableMap<Int, Any>>(manager, "widgetInfos").remove(board[0].app!!.id)
        app.parts.widgets.host.onAppWidgetRemoved(board[0].app!!.id)
        see("Weather is no longer on this phone.")
        val place = board[0].key

        // The app comes back, and so does its widget, without a question.
        manager.addInstalledProvider(weather); app.parts.widgets.listen(); rule.waitForIdle()
        assertFalse(shown("no longer on this phone")); assertEquals(place, board.single().key)
        manager.removeInstalledProvider(weather); ReflectionHelpers.getField<MutableMap<Int, Any>>(manager, "widgetInfos").remove(board[0].app!!.id)
        app.parts.widgets.host.onAppWidgetRemoved(board[0].app!!.id)
        see("Weather is no longer on this phone.")

        rule.onAllNodesWithText("Choose another").onFirst().performScrollTo().performClick(); rule.waitForIdle()
        see("New widget"); choose("Front door"); tap("Add")
        assertEquals("in the same place", "Front door", board.single().thing!!.name); assertFalse(board.single().key == place)
        assertFalse(shown("no longer on this phone"))
    }

    // ---- Answers ----

    private fun events(words: String): List<JsonElement> = listOf(
        """{"type":"RUN_STARTED","threadId":"c1","runId":"r1"}""", """{"type":"TEXT_MESSAGE_START","messageId":"m1","role":"assistant"}""",
        """{"type":"TEXT_MESSAGE_CONTENT","messageId":"m1","delta":"$words"}""", """{"type":"TEXT_MESSAGE_END","messageId":"m1"}""",
    ).map { wire.parseToJsonElement(it) }

    @Test fun `Keep as widget`() {
        val now = System.currentTimeMillis()
        mac.onSay = { chat, run, said, _ -> mac.started(chat, run, said = said); mac.words(chat, "w1", "Two stops away."); mac.finished(chat, run); null }
        mac.onWidget = { KeptAnswer("", "Where is my parcel?", at = now - 5 * 60_000, events = events("Two stops away.")) }
        start()
        val chat = app.parts.chats.say("Where is my parcel?")
        screen.newIntent(Intent(com.ryderdavid.pilauncher.alerts.Alerts.OPEN, android.net.Uri.fromParts("subject", "talk:$chat", null))); rule.waitForIdle()
        see("Two stops away.")
        rule.onAllNodesWithText("Keep as a widget").onFirst().performScrollTo().performClick(); rule.waitForIdle()
        see("From 5 minutes ago"); see("Two stops away.")
        assertEquals(chat, mac.asked.single { it.first.startsWith("PUT /v1/widgets/") }.second["chat"].toString().trim('"'))

        // The Mac's job worked it out again. The page follows by itself.
        mac.widgets[0] = mac.widgets[0].copy(at = System.currentTimeMillis(), events = events("It is at your door."))
        until("the new answer") { passTime(5_000); shown("It is at your door.") }; see("From just now"); assertFalse(shown("Two stops away."))

        // Without the Mac it stays, and so does its age.
        val again = restarted()
        assertEquals(board, again.all.value); assertEquals(1, again.answers.value.size)

        app.parts.widgets.remove(board.single().key)
        assertTrue(board.isEmpty()); assertEquals("while it can still come back, the Mac keeps it", 1, mac.widgets.size)
        val later = restarted(Widgets.TAKE_BACK + 1_000)
        app.parts.scope.launch { later.look() }
        until("the Mac to forget it") { mac.widgets.isEmpty() }
        assertTrue(later.all.value.isEmpty())
    }

    @Test fun `a question becomes a widget, also when the Mac is away`() {
        mac.onWidget = { KeptAnswer("", "How clear is it tonight?", busy = true) }
        start()
        mac.offline = true
        newWidget(); tap("Ask Pi")
        rule.onNode(hasSetTextAction()).performTextInput("How clear is it tonight?"); rule.waitForIdle()
        tap("Add")
        see("Waiting for your Mac"); assertTrue(mac.widgets.isEmpty())
        mac.offline = false
        until("the Mac to hear of it") { passTime(5_000); shown("Pi is working it out…") }
        assertEquals(1, mac.widgets.size); assertTrue(board.single().answer!!.sent)
        // One that was added on another phone shows here too, and disconnecting takes both away.
        mac.widgets += KeptAnswer("other", "Power today", at = System.currentTimeMillis(), events = events("Low."))
        until("the other one") { passTime(1_000); shown("Power today") }
        app.parts.mac.disconnect()
        until("them to go") { board.isEmpty() && app.parts.widgets.answers.value.isEmpty() }
        assertEquals(Contact.NotPaired, app.parts.mac.now.value.contact)
    }

    @Test fun `small ones share a row`() {
        fun w(key: String, size: Size) = Widget(key, size)
        val list = listOf(w("a", Size.Small), w("b", Size.Small), w("c", Size.Small), w("d", Size.Wide), w("e", Size.Small))
        assertEquals(listOf("ab", "c", "d", "e"), rowsOf(list, true).map { row -> row.joinToString("") { it.key } })
        assertEquals(5, rowsOf(list, false).size)
    }
}
