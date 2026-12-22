package com.ryderdavid.pilauncher

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import com.ryderdavid.pilauncher.FakeMac.Companion.item
import com.ryderdavid.pilauncher.FakeMac.Companion.needs
import com.ryderdavid.pilauncher.home.AppsScreen
import com.ryderdavid.pilauncher.home.MainActions
import com.ryderdavid.pilauncher.home.MainScreen
import com.ryderdavid.pilauncher.home.MainState
import com.ryderdavid.pilauncher.home.SearchScreen
import com.ryderdavid.pilauncher.now.ConnectPage
import com.ryderdavid.pilauncher.now.DonePage
import com.ryderdavid.pilauncher.now.EntryPage
import com.ryderdavid.pilauncher.now.NoticeStrip
import com.ryderdavid.pilauncher.now.NowActions
import com.ryderdavid.pilauncher.now.NowCards
import com.ryderdavid.pilauncher.now.SettingsActions
import com.ryderdavid.pilauncher.now.SettingsPage
import com.ryderdavid.pilauncher.pi.Contact
import com.ryderdavid.pilauncher.pi.Entry
import com.ryderdavid.pilauncher.pi.Level
import com.ryderdavid.pilauncher.pi.Notice
import com.ryderdavid.pilauncher.pi.Now
import com.ryderdavid.pilauncher.pi.Reply
import com.ryderdavid.pilauncher.pi.Run
import com.ryderdavid.pilauncher.pi.Settings
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Every screen, in every shape. Pictures: ./gradlew :app:testDebugUnitTest --tests '*ScreensTest*' -Ppictures=true */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w1000dp-h1000dp-240dpi")
class ScreensTest(private val screen: String, private val frame: Frame) {
    @get:Rule val rule = createComposeRule()

    @Test fun `fits and can be used`() {
        rule.setContent { InFrame(frame) { screens.getValue(screen)() } }
        rule.waitForIdle()
        rule.photograph(screen, frame)
        rule.checkReadable(screen, frame, mayShorten = ::mayShorten)
    }

    companion object {
        /** App names, and the text of a card on Main, which is one tap away from being shown in full. */
        fun mayShorten(text: String) = text in FakeApps.NAMES || shortened.any { text.contains(it) }
        private val shortened = listOf("Thursday 9 pm works", "• ", "Priya asked", "Thursday now clashes", "ago · ", "Yesterday · ")
        private val apps = FakeApps.NAMES.map(FakeApps::app)
        private val dock = listOf("Phone", "Messages", "Camera", "Browser", "Calendar").map(FakeApps::app)
        private const val NOW = 1_800_000_000_000
        private val unsure = needs("u", item("i4", "Thursday 9 pm works.").copy(status = "unknown", unknownOf = "do"), why = "This may or may not have happened. Please check.", at = NOW)
        private val now = Now(Contact.Good, NOW, listOf(
            needs("a", item("i1", "Thursday 9 pm works for the switch firmware. I’ll post the rollback plan in the channel by noon."), why = "Priya asked which evening suits you.", at = NOW),
            needs("b", item("i2", "Friday 8:30 am, confirmed by text", title = "Move the dentist to Friday?", verb = "Move it"), item("i3", "milk", "list.add", "Add to shopping", "Add"), item("i5", "Front door", title = "Unlock the front door", verb = "Unlock", level = "fingerprint"), why = "Thursday now clashes with your change window.", at = NOW + 1),
            Entry("news:keeper:parcel", section = "underway", role = "keeper", title = "Your parcel is two stops away", detail = "Keeper is watching the door", progress = .8f, at = NOW),
            Entry("item:c", section = "done", kind = "item", role = "desk", title = "Add to shopping", detail = "Done without asking", at = NOW - 600_000, item = item("i6", "oat milk", "list.add", "Add to shopping").copy(status = "done", canUndo = true)),
            Entry("job:d", section = "done", kind = "run", role = "scout", title = "Compare three filter wheels", detail = "It reached its limit of 10 minutes.", at = NOW - 7_200_000, run = Run("r1", "timed_out", true)),
            Entry("job:e", section = "done", kind = "run", role = "pi", title = "Pick tomorrow’s reading", detail = "Three short pieces, about 25 minutes in all.", at = NOW - 90_000_000, run = Run("r2", "done")),
        ).associateBy { it.subject })

        val screens: Map<String, @Composable () -> Unit> = mapOf(
            "main" to { MainScreen(MainState("6:42", "Tuesday 19 January", dock, apps), MainActions()) },
            "main-new" to { MainScreen(MainState("6:42", "Tuesday 19 January", dock, apps), MainActions()) { NowCards(Now(), NOW, NowActions(), it) } },
            "main-now" to { MainScreen(MainState("6:42", "Tuesday 19 January", dock, apps), MainActions(), strip = { NoticeStrip(Notice("Left undone", "Undo") {}, {}, it) }) { NowCards(now, NOW, NowActions(), it) } },
            "main-away" to { MainScreen(MainState("6:42", "Tuesday 19 January", dock, apps), MainActions()) { NowCards(now.copy(contact = Contact.Away, seen = NOW - 3_600_000, replies = mapOf("card:a" to Reply("card:a", "a", "d", listOf("i1"), late = true))), NOW, NowActions(), it) } },
            "main-unsure" to { MainScreen(MainState("6:42", "Tuesday 19 January", dock, apps), MainActions()) { NowCards(now.copy(entries = mapOf("card:u" to unsure)), NOW, NowActions(), it) } },
            "card" to { EntryPage(now.entries.getValue("card:a"), now.copy(hints = mapOf("card:a" to "This changed after you saw it. Before, it said: \"Wednesday 9 pm\"")), NOW, NowActions()) {} },
            "card-several" to { EntryPage(now.entries.getValue("card:b"), now, NOW, NowActions()) {} },
            "card-done" to { EntryPage(now.entries.getValue("item:c"), now, NOW, NowActions()) {} },
            "done" to { DonePage(now, NOW, NowActions()) {} },
            "connect" to { ConnectPage(null, false, "This code was used before or is older than five minutes. Make a new one on your Mac and scan it.", {}, {}, {}) },
            "connect-link" to { ConnectPage("mac.example.ts.net", false, null, {}, {}, {}) },
            "settings" to { SettingsPage("mac.example.ts.net", now, Settings(), listOf(Level("list.add", "Add to a list", "direct", "direct", "direct"), Level("mail.send", "Send mail")), false, false, "0.2.2", NOW, SettingsActions()) {} },
            "apps" to { AppsScreen(apps, {}, {}, {}, {}) },
            "search" to { SearchScreen("ca", apps.filter { it.name.startsWith("Ca") }, {}, {}, {}, {}) },
            "search-nothing" to { SearchScreen("zzz", emptyList(), {}, {}, {}, {}) },
        )

        @JvmStatic @ParameterizedRobolectricTestRunner.Parameters(name = "{0} {1}")
        fun all() = screens.keys.flatMap { screen -> Frame.all.map { arrayOf(screen, it) } }
    }
}
