package com.ryderdavid.pilauncher

import android.content.Intent
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import com.ryderdavid.pilauncher.FakeMac.Companion.item
import com.ryderdavid.pilauncher.FakeMac.Companion.needs
import com.ryderdavid.pilauncher.apps.Habits
import com.ryderdavid.pilauncher.apps.Search
import com.ryderdavid.pilauncher.pi.FeedPage
import com.ryderdavid.pilauncher.pi.Link
import com.ryderdavid.pilauncher.pi.Store
import com.ryderdavid.pilauncher.safe.CrashGuard
import com.ryderdavid.pilauncher.safe.SafeActivity
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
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
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = PiApp::class, qualifiers = "w444dp-h701dp-450dpi")
class HomeAppTest {
    @get:Rule val rule = createComposeRule()
    private val app get() = RuntimeEnvironment.getApplication() as PiApp
    private val apps = FakeApps()

    private val mac = FakeMac()
    private var links = FakeLinks()

    @Before fun fakeApps() { app.makeParts = { fakeParts(it, mac, apps, links) } }
    @After fun close() = mac.close()
    private fun see(text: String) = until("\"$text\"") { rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }
    /** The app as it was used an hour ago, and then closed. */
    private fun usedBefore() {
        links = FakeLinks(Link(mac.url, "token-1", "phone-1"))
        val store = Store(app)
        store.apply(FeedPage("feed-1", 1, entries = listOf(needs("a", item("i1", "Thursday works.")).copy(version = 1))), System.currentTimeMillis() - 3_700_000)
        store.close()
    }

    private fun start() = Robolectric.buildActivity(MainActivity::class.java, Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)).setup()

    @Test fun `Press Home`() {
        val home = start()
        rule.onNodeWithText("Ask or open anything").performClick()
        rule.onNode(hasSetTextAction()).performTextInput("cal")
        home.newIntent(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME))
        rule.waitForIdle()
        rule.onNodeWithContentDescription("All apps").assertIsDisplayed()
        rule.onNodeWithText("Ask or open anything").performClick()
        rule.onNodeWithText("Usually now").assertIsDisplayed()
    }

    @Test fun `One letter`() {
        val habits = Habits(app.getSharedPreferences("one-letter", 0))
        val daily = FakeApps.app("Camera")
        repeat(3) { habits.opened(daily.id) }
        val found = Search.find(apps.all.value, "c", { it.name }, { habits.score(it.id) })
        assertEquals("Camera", found.first().name)
        assertEquals("Everything that starts with it is there", setOf("Camera", "Calendar", "Clock"), found.take(3).map { it.name }.toSet())

        start()
        rule.onNodeWithText("Ask or open anything").performClick()
        rule.onNode(hasSetTextAction()).performTextInput("w")
        rule.onNode(hasSetTextAction()).performImeAction()
        assertEquals(listOf("Weather"), apps.opened)
    }

    @Test fun `Typing mistake`() {
        fun first(typed: String) = Search.find(apps.all.value, typed, { it.name }, { 0.0 }).firstOrNull()?.name
        assertEquals("one wrong letter", "Calendar", first("calemdar"))
        assertEquals("one missing letter", "Messages", first("mesages"))
        assertEquals("one letter too many", "Weather", first("weatther"))
        assertEquals("two swapped", "Browser", first("borwser"))
        assertEquals("a mistake while still typing", "Camera", first("cma"))
        assertEquals("an accent or capital is no mistake", "Music", first("MÚSIC"))
        assertEquals("letters of two words", "YouTube Music", first("ym"))
        assertEquals("a forgotten space", "YouTube Music", first("youtubem"))
        assertEquals(null, first("qqqq"))
    }

    @Test fun `Crash loop`() {
        val folder = File(app.noBackupFilesDir, SafeActivity.GUARD_FOLDER).apply { deleteRecursively() }
        var time = 1_000_000L
        val guard = CrashGuard(folder, now = { time })
        assertFalse(guard.start())
        repeat(2) { guard.crashed(IllegalStateException("x")); time += 5_000; assertFalse("crash ${it + 1} starts again as usual", guard.start()) }
        guard.crashed(IllegalStateException("x"))
        assertTrue("the third within a minute opens safe mode", guard.start())
        time += 3_600_000
        assertTrue("it stays in safe mode until the owner tries again", guard.start())

        val main = Robolectric.buildActivity(MainActivity::class.java).create()
        assertTrue(main.get().isFinishing)
        assertEquals(SafeActivity::class.java.name, shadowOf(main.get()).nextStartedActivity.component?.className)

        val safe = Robolectric.buildActivity(SafeActivity::class.java).setup().get()
        val buttons = ArrayList<android.view.View>().also { safe.window.decorView.findViewsWithText(it, "Try again", android.view.View.FIND_VIEWS_WITH_TEXT) }
        buttons.single().performClick()
        assertFalse("and then it starts normally", guard.start())
    }

    @Test fun `slow crashes and healthy starts do not count`() {
        var time = 1_000_000L
        val guard = CrashGuard(File(app.cacheDir, "guard-test").apply { deleteRecursively() }, now = { time })
        fun crash() = guard.crashed(IllegalStateException("x"))
        repeat(6) { crash(); assertFalse("far apart", guard.start()); time += 30_001 }
        time += 60_001
        repeat(6) { crash(); assertFalse("healthy in between", guard.start()); guard.healthy(); time += 1_000 }
        repeat(6) { assertFalse("Android stopping the app is not a crash", guard.start()); time += 1_000 }
        val native = CrashGuard(File(app.cacheDir, "guard-native").apply { deleteRecursively() }, lastEndedBadly = { true }, now = { time })
        repeat(2) { assertFalse(native.start()) }
        assertTrue("a crash only Android noticed counts", native.start())
    }

    @Test fun `Cold start offline`() {
        usedBefore()
        mac.offline = true
        start()
        // In the first picture, before any waiting.
        rule.onNodeWithText("Thursday works.").assertExists()
        see("Your Mac can't be reached. From an hour ago.")
        rule.onNodeWithContentDescription("All apps").performClick()
        rule.onNodeWithText("Weather").performClick()
        assertEquals(listOf("Weather"), apps.opened)
    }

    @Test fun `Service returns`() {
        usedBefore()
        mac.offline = true
        start()
        see("can't be reached")
        rule.onNodeWithText("Edit").performClick()
        rule.onNode(hasSetTextAction() and hasText("Thursday works.")).performTextReplacement("Friday, I mean.")
        mac.put(needs("a", item("i1", "Thursday works.")))
        mac.put(needs("b", item("i2", "Lunch?", title = "Send this to Sam?")))
        mac.offline = false
        until("the news", 40_000) { app.parts.mac.now.value.needs.size == 2 }
        rule.waitForIdle()
        rule.onNode(hasSetTextAction() and hasText("Friday, I mean.")).assertExists()
        rule.onNodeWithContentDescription("Back").performClick()
        see("One more needs you")
        rule.onAllNodesWithText("can't be reached", substring = true).assertCountEquals(0)
    }

    @Test fun `Damaged saved content`() {
        usedBefore()
        val file = app.getDatabasePath("now.db")
        file.writeBytes(ByteArray(8192) { (it * 31).toByte() })
        mac.put(needs("b", item("i2", "Fetched again", title = "Send this to Sam?")))
        start()
        rule.onNodeWithContentDescription("All apps").assertIsDisplayed()
        see("Fetched again")
        assertTrue("the damaged file is set aside", java.io.File(file.path + ".damaged").exists())
    }

    @Test fun `A full disk loses nothing`() {
        val store = com.ryderdavid.pilauncher.pi.Store(app)
        store.save(com.ryderdavid.pilauncher.pi.Reply("card:a", "a", "digest-a", listOf("i1")))
        val db = com.ryderdavid.pilauncher.pi.Store::class.java.getDeclaredField("db").apply { isAccessible = true }.get(store) as android.database.sqlite.SQLiteDatabase
        val limit = android.database.DatabaseUtils.longForQuery(db, "PRAGMA page_count", null)
        android.database.DatabaseUtils.longForQuery(db, "PRAGMA max_page_count=$limit", null)
        store["big"] = "x".repeat(400_000)
        assertEquals("it really was full", null, store["big"])
        assertEquals("the answer waits as before", listOf("card:a"), store.replies().map { it.subject })
        assertFalse(java.io.File(app.getDatabasePath("now.db").path + ".damaged").exists())
        store.close()
        assertEquals(listOf("card:a"), com.ryderdavid.pilauncher.pi.Store(app).replies().map { it.subject })
    }

    @Test fun `crashing a little later than at once counts too`() {
        val guard = CrashGuard(File(app.cacheDir, "guard-later").apply { deleteRecursively() }, now = { android.os.SystemClock.elapsedRealtime() })
        val safe = (1..3).map { guard.start().also { app.parts.healthyAfter(guard); passTime(15_000); guard.crashed(IllegalStateException("x")) } } + guard.start()
        assertEquals(listOf(false, false, false, true), safe)
    }

    @Test fun `Nothing connected`() {
        start()
        rule.onNodeWithText("Connect Pi").assertExists()
        assertTrue("nothing made up is shown", app.parts.mac.now.value.entries.isEmpty())
        rule.onNodeWithText("Connect").performClick()
        see("pi-launcher pair")
        rule.onNodeWithContentDescription("Back").performClick()
        rule.onNodeWithContentDescription("All apps").performClick()
        rule.onNodeWithText("Books").performClick()
        assertEquals(listOf("Books"), apps.opened)
        assertEquals("and nothing was asked of any Mac", 0, mac.asked.size)
    }

    @Test fun `Resized while in use`() {
        val home = start()
        rule.onNodeWithText("Ask or open anything").performClick()
        rule.onNode(hasSetTextAction()).performTextInput("mu")
        RuntimeEnvironment.setQualifiers("w870dp-h657dp")
        home.configurationChange()
        rule.waitForIdle()
        rule.onNode(hasSetTextAction() and hasText("mu")).assertIsDisplayed()
        // Found by the bar on its side. The apps on the other side hold it as well.
        val found = rule.onAllNodesWithText("YouTube Music").fetchSemanticsNodes()
        assertTrue(found.any { it.boundsInRoot.left < app.resources.displayMetrics.widthPixels / 2 })
        // Even when Android throws the screen away and builds it again.
        home.recreate()
        rule.waitForIdle()
        rule.onNode(hasSetTextAction() and hasText("mu")).assertIsDisplayed()
    }

    @Test fun `Large text`() {
        val frame = Frame("cover", 444, 657, false, 2f)
        var shown by mutableStateOf(ScreensTest.screens.keys.first())
        rule.setContent { InFrame(frame) { ScreensTest.screens.getValue(shown)() } }
        for (screen in ScreensTest.screens.keys) {
            shown = screen
            rule.waitForIdle()
            rule.checkReadable(screen, frame, ScreensTest::mayShorten)
        }
    }

    @Test fun `the reading check sees text that is cut`() {
        rule.setContent { InFrame(Frame("cover", 444, 657, false, 1f)) { Box(Modifier.requiredSize(60.dp, 14.dp)) { Text("Far too long for this", maxLines = 1) } } }
        assertThrows(IllegalStateException::class.java) { rule.checkReadable("x", Frame("cover", 444, 657, false, 1f)) }
    }
}
