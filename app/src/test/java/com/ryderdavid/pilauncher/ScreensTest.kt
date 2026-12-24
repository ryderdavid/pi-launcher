package com.ryderdavid.pilauncher

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import com.ryderdavid.pilauncher.control.AlwaysActions
import com.ryderdavid.pilauncher.control.AlwaysPage
import com.ryderdavid.pilauncher.control.EngineActions
import com.ryderdavid.pilauncher.control.EnginePage
import com.ryderdavid.pilauncher.control.GrowActions
import com.ryderdavid.pilauncher.control.GrowPage
import com.ryderdavid.pilauncher.control.JobActions
import com.ryderdavid.pilauncher.control.JobPage
import com.ryderdavid.pilauncher.control.RolesActions
import com.ryderdavid.pilauncher.control.RolesPage
import com.ryderdavid.pilauncher.control.ServiceActions
import com.ryderdavid.pilauncher.control.ServicePage
import com.ryderdavid.pilauncher.control.SkillActions
import com.ryderdavid.pilauncher.control.SkillsPage
import com.ryderdavid.pilauncher.control.TeachPage
import com.ryderdavid.pilauncher.control.ToolsActions
import com.ryderdavid.pilauncher.control.ToolsPage
import com.ryderdavid.pilauncher.control.WhenList
import com.ryderdavid.pilauncher.pi.Ability
import com.ryderdavid.pilauncher.pi.Always
import com.ryderdavid.pilauncher.pi.Plan
import com.ryderdavid.pilauncher.pi.Quiet
import com.ryderdavid.pilauncher.pi.Ran
import com.ryderdavid.pilauncher.pi.Told
import java.time.ZoneId
import com.ryderdavid.pilauncher.ui.Posture
import com.ryderdavid.pilauncher.pi.Sky
import com.ryderdavid.pilauncher.stand.TalkScreen
import com.ryderdavid.pilauncher.stand.TalkActions
import com.ryderdavid.pilauncher.stand.Session
import com.ryderdavid.pilauncher.stand.ScopeScreen
import com.ryderdavid.pilauncher.stand.ScopeActions
import com.ryderdavid.pilauncher.voice.Talking
import com.ryderdavid.pilauncher.voice.TalkNow
import com.ryderdavid.pilauncher.voice.Phase
import com.ryderdavid.pilauncher.voice.Hears
import com.ryderdavid.pilauncher.voice.About
import androidx.compose.foundation.layout.padding
import com.ryderdavid.pilauncher.home.SearchBar
import com.ryderdavid.pilauncher.home.Tab
import com.ryderdavid.pilauncher.home.Tabs
import com.ryderdavid.pilauncher.pi.Article
import com.ryderdavid.pilauncher.pi.Kept
import com.ryderdavid.pilauncher.pi.Mark
import com.ryderdavid.pilauncher.pi.Opened
import com.ryderdavid.pilauncher.pi.OwnNote
import com.ryderdavid.pilauncher.pi.Piece
import com.ryderdavid.pilauncher.pi.Saved
import com.ryderdavid.pilauncher.pi.Shelf
import com.ryderdavid.pilauncher.pi.Stop
import com.ryderdavid.pilauncher.read.ArticleActions
import com.ryderdavid.pilauncher.read.ArticlePage
import com.ryderdavid.pilauncher.read.MarginPage
import com.ryderdavid.pilauncher.read.ReadingActions
import com.ryderdavid.pilauncher.read.ReadingPage
import com.ryderdavid.pilauncher.read.inShort
import com.ryderdavid.pilauncher.ui.Pi
import java.io.File
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import com.ryderdavid.pilauncher.FakeMac.Companion.item
import com.ryderdavid.pilauncher.FakeMac.Companion.needs
import com.ryderdavid.pilauncher.ask.AskActions
import com.ryderdavid.pilauncher.ask.AskScreen
import com.ryderdavid.pilauncher.ask.BarActions
import com.ryderdavid.pilauncher.ask.BarScreen
import com.ryderdavid.pilauncher.ask.BarState
import com.ryderdavid.pilauncher.ask.Command
import com.ryderdavid.pilauncher.ask.Likely
import com.ryderdavid.pilauncher.ask.MoreList
import com.ryderdavid.pilauncher.home.AppsScreen
import com.ryderdavid.pilauncher.home.MainActions
import com.ryderdavid.pilauncher.ask.PageStart
import com.ryderdavid.pilauncher.ask.SourcePage
import com.ryderdavid.pilauncher.ask.WhyActions
import com.ryderdavid.pilauncher.home.CoverMain
import com.ryderdavid.pilauncher.home.NowSide
import com.ryderdavid.pilauncher.home.YoursActions
import com.ryderdavid.pilauncher.home.YoursSide
import com.ryderdavid.pilauncher.home.plan
import com.ryderdavid.pilauncher.pi.Chats
import com.ryderdavid.pilauncher.pi.Claim
import com.ryderdavid.pilauncher.pi.DayOf
import com.ryderdavid.pilauncher.pi.Days
import com.ryderdavid.pilauncher.pi.Place
import com.ryderdavid.pilauncher.pi.Reasons
import com.ryderdavid.pilauncher.pi.Source
import com.ryderdavid.pilauncher.ui.Fold
import com.ryderdavid.pilauncher.ui.Night
import com.ryderdavid.pilauncher.ui.Sides
import com.ryderdavid.pilauncher.ui.postureOf
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.ryderdavid.pilauncher.home.HouseSide
import com.ryderdavid.pilauncher.house.HouseActions
import com.ryderdavid.pilauncher.house.HouseList
import com.ryderdavid.pilauncher.house.RoomPage
import com.ryderdavid.pilauncher.house.Tonight
import com.ryderdavid.pilauncher.pi.Change
import com.ryderdavid.pilauncher.pi.Evening
import com.ryderdavid.pilauncher.pi.HouseNow
import com.ryderdavid.pilauncher.pi.HouseRoom
import com.ryderdavid.pilauncher.pi.Kind
import com.ryderdavid.pilauncher.pi.Planned
import com.ryderdavid.pilauncher.pi.Reach
import com.ryderdavid.pilauncher.pi.Past
import com.ryderdavid.pilauncher.pi.Thing
import com.ryderdavid.pilauncher.pi.wire
import com.ryderdavid.pilauncher.widgets.AddActions
import com.ryderdavid.pilauncher.widgets.AddPage
import com.ryderdavid.pilauncher.widgets.AnswerPlace
import com.ryderdavid.pilauncher.widgets.AppPlace
import com.ryderdavid.pilauncher.widgets.ChangeActions
import com.ryderdavid.pilauncher.widgets.ChangeList
import com.ryderdavid.pilauncher.widgets.Face
import com.ryderdavid.pilauncher.widgets.KeptAnswer
import com.ryderdavid.pilauncher.widgets.Offer
import com.ryderdavid.pilauncher.widgets.Offers
import com.ryderdavid.pilauncher.widgets.Size
import com.ryderdavid.pilauncher.widgets.ThingPlace
import com.ryderdavid.pilauncher.widgets.Widget
import com.ryderdavid.pilauncher.widgets.WidgetActions
import com.ryderdavid.pilauncher.widgets.WidgetBoard
import com.ryderdavid.pilauncher.home.MainState
import com.ryderdavid.pilauncher.now.BriefActions
import com.ryderdavid.pilauncher.now.BriefPage
import com.ryderdavid.pilauncher.now.ConnectPage
import com.ryderdavid.pilauncher.now.DonePage
import com.ryderdavid.pilauncher.now.EntryPage
import com.ryderdavid.pilauncher.now.NoticeStrip
import com.ryderdavid.pilauncher.now.NowActions
import com.ryderdavid.pilauncher.now.NowCards
import com.ryderdavid.pilauncher.now.SettingsActions
import com.ryderdavid.pilauncher.now.SettingsPage
import com.ryderdavid.pilauncher.pi.Block
import com.ryderdavid.pilauncher.pi.Brief
import com.ryderdavid.pilauncher.pi.ChatLine
import com.ryderdavid.pilauncher.pi.Check
import com.ryderdavid.pilauncher.pi.Contact
import com.ryderdavid.pilauncher.pi.DayEvent
import com.ryderdavid.pilauncher.pi.Entry
import com.ryderdavid.pilauncher.pi.Every
import com.ryderdavid.pilauncher.pi.Gap
import com.ryderdavid.pilauncher.pi.Level
import com.ryderdavid.pilauncher.pi.Looked
import com.ryderdavid.pilauncher.pi.Missing
import com.ryderdavid.pilauncher.pi.Notice
import com.ryderdavid.pilauncher.pi.Now
import com.ryderdavid.pilauncher.pi.Part
import com.ryderdavid.pilauncher.pi.Reply
import com.ryderdavid.pilauncher.pi.Run
import com.ryderdavid.pilauncher.pi.Settings
import com.ryderdavid.pilauncher.pi.Talk
import com.ryderdavid.pilauncher.ui.Role
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.ZoneOffset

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
        private val shortened = listOf("Thursday 9 pm works", "• ", "Stand-up", "Vendor call", "Lunch", "Birthday", "Ada’s birthday", "Dentist", "Change prep", "One to one", "Demo", "Priya asked", "Thursday now clashes", "Could you send the quote", "ago · ", "Yesterday · ")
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

        private const val HOUR = 3_600_000L
        /** Friday 15 January 2027, 8 am in UTC. */
        private const val EIGHT = 1_800_000_000_000
        private fun event(name: String, from: Double, long: Double, about: String) = DayEvent(name, name, (EIGHT + from * HOUR).toLong(), (EIGHT + (from + long) * HOUR).toLong(), about = about)
        private val things = listOf(
            item("b1", "Thursday 9 pm works for the switch firmware. I’ll post the rollback plan by noon.", title = "Reply to Priya"), item("b2", "Morning. Could you send the quote before our 1 pm call?", title = "Reply to the vendor").copy(warn = listOf("sales@vendor.test isn't in this conversation")),
            item("b3", "Newsletter: Winter sale", "mail.archive", "Archive 1 mail", "Archive").copy(fields = emptyList(), canAlways = true),
        )
        private val briefCard = needs("brief", *things.toTypedArray(), why = "The quote was promised for Monday.", at = NOW).copy(brief = true, title = "3 small things to clear")
        private val day = Brief(
            "2027-01-15", NOW, "3 things today, the first at 9 am. Free after 2 pm.", EIGHT, EIGHT + 10 * HOUR,
            listOf(event("Change review", 1.0, 1.5, "Change review, 9 am to 10:30 am."), event("Lunch", 4.0, 1.0, "Lunch, 12 pm to 1 pm, at Corner Café. With Sam."), event("Vendor", 4.5, 1.5, "Vendor, 12:30 pm to 2 pm."), DayEvent("Birthday", "Ada’s birthday", EIGHT - 8 * HOUR, EIGHT + 16 * HOUR, true)),
            listOf(Gap(EIGHT + 6 * HOUR, EIGHT + 10 * HOUR)), 12, looked = Looked("r", "waiting", NOW - 60_000), card = briefCard.card, every = Every("j", true, "Every day at 7:00 am"),
        )
        private val withBrief = now.copy(entries = mapOf(briefCard.subject to briefCard), notice = null)
        private val cleared = briefCard.copy(section = "done", card = briefCard.card!!.copy(status = "decided", items = listOf(things[0].copy(status = "approved", canStopUntil = NOW + 8000), things[1].copy(status = "skipped"), things[2].copy(status = "failed", reason = "Fastmail isn't working right now."))))
        private fun brief(brief: Brief?, now: Now = withBrief, time: Long = NOW): @Composable () -> Unit = { BriefPage(brief, now, time, ZoneOffset.UTC, NowActions(), BriefActions()) {} }

        private val chats = listOf(ChatLine("c2", "Compare three filter wheels", "scout", updatedAt = NOW - 4_000_000), ChatLine("c3", "Watch for my parcel", "keeper", "run", NOW - 60_000))
        private val looked = Part.Looked("l", "", listOf(Check("1", "Weather: hourly cloud", Check.State.Done), Check("2", "Read moon.example", Check.State.Failed, "It didn't answer"), Check("3", "Your target list", Check.State.Done)), 0, 2000)
        private val worth = Part.Words("w", "Yes. It clears at **9:40** and the Rosette Nebula stays high until about 2.\n\n- Shoot hydrogen first\n- Then [oxygen](https://sky.example/o3)", open = false)
        private fun ask(talk: Talk, now: Now = this.now): @Composable () -> Unit = { AskScreen(talk, emptyMap(), now, chats, NOW, AskActions(), NowActions(), {}) }

        /** Main as the app puts it together for this size. */
        @Composable
        private fun Main(state: MainState, act: MainActions, strip: @Composable (Modifier) -> Unit = {}, days: Days? = null, now: Now = this.now, half: Boolean = false, cards: @Composable ColumnScope.(Boolean) -> Unit = {}) =
            Open({ NowSide(state, act, strip = strip) { cards(true) } }, { YoursSide(state, act, plan(days, now, NOW), now, NOW, YoursActions(), zone = ZoneOffset.UTC) }, half) { CoverMain(state, act, strip = strip) { cards(false) } }
        /** Two sides when there is room, as the app frames them. [half] is as if the phone was half open. */
        @Composable
        private fun Open(first: @Composable () -> Unit, second: @Composable () -> Unit, half: Boolean = false, moon: Boolean = true, small: @Composable () -> Unit) = BoxWithConstraints {
            val (w, h) = maxWidth to maxHeight
            val fold = if (!half) null else if (h > w) Fold(0.dp, h / 2 - 4.dp, w, h / 2 + 4.dp, false, true) else Fold(w / 2 - 4.dp, 0.dp, w / 2 + 4.dp, h, true, true)
            val posture = postureOf(w, h, fold.takeIf { w >= 600.dp })
            Night(Modifier, posture.open, moon = moon) { Sides(posture, second) { if (posture.open) first() else small() } }
        }
        private fun on(day: Int, from: Double, long: Double, name: String, about: String = "$name.") = event(name, day * 24 + from - 8, long, about)
        private val midnight = EIGHT - 8 * HOUR
        private val three = Days(NOW, true, null, listOf(
            DayOf("2027-01-15", midnight, midnight + 24 * HOUR, listOf(on(0, 9.0, 1.0, "Stand-up"), on(0, 13.0, 1.5, "Vendor call", "Vendor call, 1 pm to 2:30 pm. With Sam."), on(0, 13.5, 1.0, "Lunch"), DayEvent("ada", "Ada’s birthday", midnight, midnight + 24 * HOUR, true))),
            DayOf("2027-01-16", midnight + 24 * HOUR, midnight + 48 * HOUR, listOf(on(1, 10.0, 1.2, "Dentist"), on(1, 14.0, 2.5, "Change prep"))),
            DayOf("2027-01-17", midnight + 48 * HOUR, midnight + 72 * HOUR, listOf(on(2, 11.0, 1.0, "One to one"), on(2, 14.0, 1.2, "Demo"))),
        ))
        private val dentist = needs("d", item("i9", "Sunday 17 January, 8:30 am to 9:45 am", "event.change", "Move the dentist to Sunday", "Move it").copy(fields = emptyList(), place = Place("Dentist", midnight + 48 * HOUR + HOUR * 17 / 2, midnight + 48 * HOUR + HOUR * 39 / 4, moves = "Dentist")), why = "It clashes with your change window.", at = NOW)
        private val offers = Now(Contact.Good, NOW, (listOf(dentist) + now.entries.values.filter { it.subject != "card:b" }).associateBy { it.subject })

        private val sky = listOf(Source(1, "Sky tonight", "sky.example", "https://sky.example/tonight", NOW - 120_000), Source(2, "Gear", "Your note", null, NOW - 100_000), Source(3, "Moon tonight", "moon.example", "https://moon.example", NOW - 90_000))
        private val reasons = Part.Why("y", Reasons("fairly", listOf(Claim("The clouds are gone by 9:40", 1, "It clears at 9:40", true), Claim("You own the filters this needs", 2, "L, R, G, B, H-alpha, O III", true), Claim("The moon sets around 2", 3, "sets at 2 am", false))))
        private val reasoned = Talk("c", "scout", listOf(Part.Mine("m", "Is tonight worth setting up for?"), reasons, Part.Words("w", "Yes, from 9:40 until the moon sets.", false)), sources = sky)
        private val skyText = Chats.Text.Here("Cloud cover for tonight, hour by hour.\n\nThin cloud until nine.\nIt clears\nat 9:40, and stays clear until five in the morning. Wind from the north-west, 8 km/h.\n\n" + "Humidity stays under 60 percent. ".repeat(40))
        private fun withWhy(talk: Talk, picked: Int? = null, text: Chats.Text? = skyText): @Composable () -> Unit = {
            val texts = listOfNotNull(text?.let { (picked ?: 1) to it }).toMap()
            Open({ AskScreen(talk, emptyMap(), now, chats, NOW, AskActions(), NowActions(), {}, picked = picked ?: 1, texts = texts) }, { SourcePage(talk, picked, texts, NOW, WhyActions(), earlier = chats) }) { AskScreen(talk, emptyMap(), now, chats, NOW, AskActions(), NowActions(), {}, texts = texts) }
        }

        private val saved = listOf(
            Saved("read_a", "Stretch narrowband without crushing the stars", "https://sky.example/a", "Sky Notes", "Ada Moor", "2027-01-12", state = "ready", minutes = 14, note = OwnNote("Narrowband", "Why the signal hides in the darkest few percent, and how to lift it.")),
            Saved("read_b", "Threat modelling a home network", "https://lab.example/b", "Home Lab Weekly", added = "2027-01-03", state = "ready", minutes = 24),
            Saved("read_c", "Tool permissions that people actually read", "https://agents.example/c", "Agents", added = "2026-12", state = "ready", minutes = 6, note = OwnNote("Agents", "Permissions.")),
            Saved("read_d", "Four flats are enough", "https://sky.example/d", "Sky Notes", added = "2026-11-02", state = "ready", minutes = 4),
            Saved("read_e", "A thread about keyboards", "https://x.example/e", "X", added = "2026-10", state = "none"),
            Saved("read_f", "A long history of the home server", "https://old.example/f", "Old Times", added = "2026-09-02", done = true, state = "ready", minutes = 40),
        )
        private val article = Article("read_a", "https://sky.example/a", 14, listOf(
            Piece("p", "Narrowband data looks empty when it first arrives. The nebula is there, sitting in the darkest few percent of the image."), Piece("p", "Take the stars out before you stretch. They are already bright, and every push you give the nebula bloats them."),
            Piece("h", "Small steps"), Piece("p", "Then stretch in small steps. Five gentle passes keep more structure than one heroic one."), Piece("li", "• Bring the stars back last, at about half their original strength, and stop there."), Piece("q", "The background is part of the picture."), Piece("code", "stretch --gentle --times 5 --protect-highlights 0.8 --keep-the-background-dark yes"),
        ) + (1..12).map { Piece("p", "Everything after this is a matter of taste, and taste changes. Save each version you like, and look at them again tomorrow.") })
        private val kept = listOf(Mark("m1", "keep", article.blocks[1].t, 1, NOW), Mark("m2", "note", "Try this on the Veil data from May", null, NOW + 1, waits = true))
        private val shelf = Shelf(NOW, true, null, saved, mapOf("read_a" to kept), listOf(Kept("A backup you haven’t restored is a rumour.", "Backups", NOW - 240 * 24 * HOUR)))
        private val halfway = mapOf("read_b" to Stop(4, .5f, .62f, NOW))
        private fun reading(shelf: Shelf?, stops: Map<String, Stop> = halfway, now: Now = this.now, notice: Notice? = null): @Composable () -> Unit = {
            val state = MainState("6:42", "Friday 15 January", dock, apps)
            val act = MainActions(day = {}, tab = {})
            Open({ NowSide(state, act, tab = Tab.Reading) { NowCards(now, NOW, NowActions(), true) } }, { ReadingPage(shelf, stops, three, now, NOW, ZoneOffset.UTC, ReadingActions()) }) {
                ReadingPage(shelf, stops, three, now, NOW, ZoneOffset.UTC, ReadingActions(), head = { Tabs(Tab.Reading, act) }) { notice?.let { NoticeStrip(it, {}, Modifier.padding(horizontal = 14.dp, vertical = 4.dp)) }; SearchBar(act, Modifier.padding(horizontal = 16.dp, vertical = 8.dp), Pi.colors.tile, Pi.colors.text, Pi.colors.soft) }
            }
        }
        private fun book(opened: Opened = Opened.Here(article), item: Saved = saved[0], half: Boolean = false, stop: Stop? = null): @Composable () -> Unit {
            val typed = mutableStateOf("")
            return {
            val act = ArticleActions(ask = {}, margin = {})
            Open({ ArticlePage(item, opened, kept, stop, { File("none") }, 0, ArticleActions(ask = {})) }, { MarginPage(item, kept, null, typed, act) }, half) { ArticlePage(item, opened, kept, stop, { File("none") }, 0, act) { NoticeStrip(Notice("Kept: ${inShort(article.blocks[1].t)}", "Undo") {}, {}) } }
            }
        }

        // ---- An invented house ----
        private val rooms = listOf("Living room" to "Ground floor", "Kitchen" to "Ground floor", "Hall" to "Ground floor", "Studio" to "Upstairs", "Bedroom" to "Upstairs").map { (n, f) -> HouseRoom(n.lowercase(), n, f, if (f == "Upstairs") 1 else 0) }
        private fun light(name: String, room: String, bright: Int?) = Thing("light.${name.lowercase()}", name, Kind.Light, room, if (bright == null) "off" else "on", bright, dims = true)
        private val house = HouseNow(Reach.Live, NOW, rooms, listOf(
            light("Ceiling", "living room", 40), light("Reading lamp by the window", "living room", 80), light("Counter", "kitchen", null), light("Desk", "studio", null), light("Bedside", "bedroom", null),
            Thing("lock.front", "Front door", Kind.Lock, "hall", "locked"), Thing("cover.garage", "Garage", Kind.Door, null, "closed"), Thing("climate.a", "Heating", Kind.Heat, "living room", "heat", warm = 67.0, goal = 68.0, doing = "heating"),
            Thing("scene.a", "Movie", Kind.Scene, state = "unknown"), Thing("scene.b", "Good night", Kind.Scene, state = "unknown"), Thing("scene.c", "All off", Kind.Scene, state = "unknown"),
            Thing("switch.tv", "Television", Kind.Switch, "living room", "on"), Thing("fan.a", "Ceiling fan", Kind.Fan, "living room", "off"), Thing("sensor.a", "Temperature", Kind.Sensor, "living room", "66.4", sort = "temperature", unit = "°F"),
            Thing("cover.b", "Blinds", Kind.Blind, "living room", "open", position = 80), Thing("light.gone", "Old lamp", Kind.Light, "living room", "unavailable"),
        ).associateBy { it.id })
        private val tonight = Evening(NOW, NOW + 12 * HOUR, listOf(Planned(NOW + 2 * HOUR, "House dark for the telescope", "pi", changes = listOf(Change("light.ceiling", "off"))), Planned(NOW + 9 * HOUR, "Kitchen warms up before you're awake", changes = listOf(Change("light.counter", "on", 60)))))
        private val hourOf = { at: Long -> com.ryderdavid.pilauncher.ask.Clock(false, java.util.Locale.US).time(java.time.Instant.ofEpochMilli(at).atZone(ZoneOffset.UTC).toLocalDateTime()) }
        private fun home(house: HouseNow, notice: Notice? = null, evening: Evening? = tonight): @Composable () -> Unit = {
            val act = MainActions(day = {}, tab = {}, house = if (house.reach == Reach.None) "Widgets" else "House")
            val side = @Composable { HouseSide(act, { m -> notice?.let { NoticeStrip(it, {}, m) } }) { HouseList(house, evening, NOW, hourOf, HouseActions(add = {}, connect = {}), empty = true) } }
            Open(side, { if (house.reach == Reach.None) NowSide(MainState("6:42", "Friday 15 January", dock, apps), act, tab = Tab.House) { NowCards(now, NOW, NowActions(), true) } else Tonight(house, evening, NOW, hourOf, HouseActions()) }, moon = false, small = side)
        }

        // ---- Invented widgets ----
        private fun kept(id: String, title: String, words: String, vararg blocks: String, role: String = "desk", at: Long? = NOW - 12 * 60_000, busy: Boolean = false, problem: String? = null) = KeptAnswer(id, title, role, 60, at, busy, problem, buildList {
            blocks.forEachIndexed { i, b -> add(wire.parseToJsonElement("""{"type":"ACTIVITY_SNAPSHOT","messageId":"b$i","activityType":"a2ui-surface","replace":true,"content":{"a2ui_operations":[{"version":"v1.0","updateComponents":{"surfaceId":"s$i","components":[$b]}}]}}""")) }
            if (words.isNotEmpty()) { add(wire.parseToJsonElement("""{"type":"TEXT_MESSAGE_START","messageId":"m","role":"assistant"}""")); add(wire.parseToJsonElement("""{"type":"TEXT_MESSAGE_CONTENT","messageId":"m","delta":"$words"}""")) }
        })
        private val answers = listOf(
            kept("a1", "How many clear hours tonight?", "Six clear hours, from 9:40. The moon sets just before.", """{"id":"p","component":"Trend","title":"Cloud","unit":"%","points":[{"label":"8 PM","value":80},{"label":"10 PM","value":20},{"label":"12 AM","value":5},{"label":"2 AM","value":10}]}""", role = "stars"),
            kept("a2", "Where is my parcel?", "**Two stops away.** The driver should be there before 5 this afternoon, unless traffic on the ring road gets worse.", busy = true), kept("a3", "Is the bin out?", "Yes, since this morning.", problem = "No"), kept("a4", "Price of the lens", "", at = null, busy = true),
        ).associateBy { it.id }
        private fun of(thing: String, size: Size, face: Face = Face.Switch) = Widget("$thing-$face", size, thing = ThingPlace(thing, thing.substringAfter('.'), face))
        private val board = listOf(
            of("light.desk", Size.Small), of("sensor.a", Size.Small), of("climate.a", Size.Large, Face.Dial), of("light.ceiling", Size.Large, Face.Dial), of("sensor.a", Size.Large, Face.Graph), of("scene.b", Size.Small), of("climate.a", Size.Wide),
            Widget("a1", Size.Large, answer = AnswerPlace(sent = true)), Widget("a2", Size.Wide, answer = AnswerPlace(sent = true)), Widget("a3", Size.Small, answer = AnswerPlace(sent = true)), Widget("a4", Size.Small, answer = AnswerPlace(sent = true)),
            Widget("w", Size.Small, app = AppPlace(1, "a/b", "Weather")), Widget("n", Size.Wide, answer = AnswerPlace("When is high tide?")),
        )
        private fun widgets(from: Int, to: Int): @Composable () -> Unit = {
            val side = @Composable { HouseSide(MainActions(day = {}, tab = {}, house = "House"), { }) { Column(Modifier.fillMaxWidth().padding(16.dp), Arrangement.spacedBy(10.dp)) { WidgetBoard(board.subList(from, to), answers, house, NOW, hourOf, WidgetActions(lastDay = { (0..48).map { Past(NOW - (48 - it) * HOUR / 2, 60 + 6 * kotlin.math.sin(it / 7.0)) } }), HouseActions(), { _, _ -> }, { true }) } } }
            Open(side, side, moon = false, small = side)
        }
        private val offered = listOf(Offers("Calendar", "com.example.a", listOf(Offer("1", "Month", Size.Large), Offer("2", "Schedule for the days to come", Size.Wide))), Offers("Weather", "com.example.b", listOf(Offer("3", "Forecast", Size.Wide))))
        private fun adding(things: HouseNow = house, offers: List<Offers>? = offered, mac: Boolean = true): @Composable () -> Unit = { AddPage(things, offers, mac, hourOf, AddActions(), {}) { offer, m -> Text(offer.name, m) } }

        // ---- Standing on a table ----
        private fun standing(half: Boolean, screen: @Composable (Posture) -> Unit): @Composable () -> Unit = {
            BoxWithConstraints { val (w, h) = maxWidth to maxHeight; screen(postureOf(w, h, Fold(0.dp, h / 2 - 4.dp, w, h / 2 + 4.dp, false, true).takeIf { half && w >= 600.dp && h > w })) }
        }
        private fun talks(talk: TalkNow, brief: Brief? = null, half: Boolean = true) = standing(half) { TalkScreen(talk, { .6f }, brief, NOW, it, TalkActions()) }
        private val question = TalkNow("needs", Role.Desk, Phase.Asking, "Send this reply to Priya?", "Thursday 9 pm works for the switch firmware. I’ll post the rollback plan in the channel by noon.", "2 of 4", asks = true, hears = Hears.Yes)
        private fun scope(session: Session?, house: HouseNow = atNight, card: Entry? = null, notice: Notice? = null, half: Boolean = true) = standing(half) { ScopeScreen("11:42", "Friday 15 January", session, house, false, card, if (card == null) 0 else 2, false, notice, it, ScopeActions()) }
        private val atNight = house.copy(things = house.things + ("switch.dew" to Thing("switch.dew", "Dew heater", Kind.Switch, "studio", "on")), sky = Sky("clear-night", 41.4, 33.2, 72.0, 4.0, 3.0, "mph"))
        private val rosette = Session("Rosette Nebula", "Hydrogen", 5, 14, 28, true, "Clear for another two hours.", "Oxygen, at midnight")

        val screens: Map<String, @Composable () -> Unit> = mapOf(
            "talk-brief" to talks(TalkNow(About.DAY, Role.Pi, Phase.Speaking, "Three things today, the first at nine.", hears = Hears.Yes), day),
            "talk-ask" to talks(question),
            "talk-finger" to talks(question.copy(role = Role.Keeper, say = "Unlock the front door?", detail = "Front door, at the hall", step = null, finger = true, heard = "yes unlock it", trouble = null)),
            "talk-listening" to talks(TalkNow("needs", Role.Scout, Phase.Listening, "Yes. It clears at 9:40 and the Rosette Nebula stays high until about two.", heard = "and what about tomorrow", hears = Hears.Yes), half = false),
            "talk-no-microphone" to talks(question.copy(hears = Hears.NotAllowed)),
            "talk-resting" to talks(TalkNow("needs", Role.Pi, Phase.Resting, "Is there anything else?", hears = Hears.Yes)),
            "talk-silent" to talks(question.copy(trouble = Talking.SILENT)),
            "scope" to scope(rosette),
            "scope-none" to scope(null),
            "scope-no-house" to scope(null, HouseNow()),
            "scope-card" to scope(rosette, card = now.entries.getValue("card:a")),
            "scope-finger" to scope(null, card = needs("f", item("i2", "Front door", "house.unlock", "Unlock the front door?", "Unlock", "fingerprint"), at = NOW), notice = Notice("Left undone", "Undo") {}, half = false),
            "widgets-things" to widgets(0, 4),
            "widgets-more" to widgets(4, 8),
            "widgets-answers" to widgets(8, 13),
            "widget-new" to adding(),
            "widget-new-apps" to adding(HouseNow(), mac = false),
            "widget-new-first" to adding(HouseNow(), null),
            "widget-change" to { ChangeList("How many clear hours tonight?", Size.Large, false, false, ChangeActions(again = {}, setUp = {})) },
            "house" to home(house, Notice("Television is off", "Turn on") {}),
            "house-away" to home(house.copy(reach = Reach.Away, seen = NOW - 3 * HOUR)),
            "house-open" to home(house.copy(things = house.things + mapOf("lock.front" to house.things.getValue("lock.front").copy(state = "unlocked"), "cover.garage" to house.things.getValue("cover.garage").copy(state = "opening")), lookOnly = true), evening = null),
            "house-none" to home(HouseNow()),
            "house-first" to home(HouseNow(Reach.Coming)),
            "house-room" to { RoomPage(rooms[0], house, NOW, HouseActions(), {}) },
            "house-room-away" to { RoomPage(rooms[0], house.copy(reach = Reach.Away, seen = NOW - 3 * HOUR), NOW, HouseActions(), {}) },
            "tonight" to { Night(wide = true) { Tonight(house, tonight, NOW, hourOf, HouseActions(), close = {}) } },
            "main-tabs" to { Main(MainState("6:42", "Friday 15 January", dock, apps), MainActions(day = {}, tab = {}), days = three, now = offers) { NowCards(offers, NOW, NowActions(), it) } },
            "reading" to reading(shelf, notice = Notice("Read: Four flats are enough", "Undo") {}),
            "reading-away" to reading(shelf.copy(problem = "Your reading list can't be read on the Mac.", at = NOW - 3 * HOUR), emptyMap(), now.copy(contact = Contact.Away, seen = NOW - 3 * HOUR)),
            "reading-empty" to reading(Shelf(NOW, true)),
            "reading-first" to reading(null, now = now.copy(contact = Contact.Away)),
            "reading-none-fits" to reading(shelf.copy(items = saved.filter { it.id == "read_f" }.map { it.copy(done = false, minutes = 90) }, kept = emptyList()), emptyMap()),
            "article" to book(),
            "article-half" to book(half = true, stop = Stop(3, .3f, .2f)),
            "article-none" to book(Opened.None("This page has no text that can be shown here. You can read the page itself."), saved[4]),
            "article-away" to book(Opened.Away),
            "margin" to { MarginPage(saved[0], kept, "Nothing was changed. This Mac is set to look only. Run \"pi-launcher hands-off off\" on it when you are ready.", mutableStateOf(""), ArticleActions(ask = {}), close = {}) },
            "main-days" to { Main(MainState("6:42", "Friday 15 January", dock, apps), MainActions(day = {}), days = three, now = offers) { NowCards(offers, NOW, NowActions(), it) } },
            "main-days-half" to { Main(MainState("6:42", "Friday 15 January", dock, apps), MainActions(day = {}), days = three, now = offers, half = true) { NowCards(offers, NOW, NowActions(), it) } },
            "why" to withWhy(reasoned),
            "why-left-out" to withWhy(reasoned.copy(role = "desk", without = listOf(2), parts = reasoned.parts + Part.Without("o", listOf("Gear"))), 2, Chats.Text.Here("Mount carries 9 kg.\nFilters: L, R, G, B, H-alpha, O III. All 2 inch.")),
            "why-gone" to withWhy(reasoned, 3, Chats.Text.Gone("This is no longer kept on your Mac, so it can't be checked.")),
            "why-none" to withWhy(Talk("c", "keeper", listOf(Part.Mine("m", "Hello"), Part.Words("w", "Hello.", false)))),
            "source" to { SourcePage(reasoned, 1, mapOf(1 to skyText), NOW, WhyActions(), close = {}) },
            "page-start" to { PageStart(mutableStateOf(""), {}) },
            "page-ask" to { AskScreen(reasoned.copy(role = "desk"), emptyMap(), now, chats, NOW, AskActions(), NowActions(), null) },
            "main" to { Main(MainState("6:42", "Tuesday 19 January", dock, apps), MainActions()) },
            "main-new" to { Main(MainState("6:42", "Tuesday 19 January", dock, apps), MainActions()) { NowCards(Now(), NOW, NowActions(), it) } },
            "main-now" to { Main(MainState("6:42", "Tuesday 19 January", dock, apps), MainActions(), strip = { NoticeStrip(Notice("Left undone", "Undo") {}, {}, it) }) { NowCards(now, NOW, NowActions(), it) } },
            "main-away" to { Main(MainState("6:42", "Tuesday 19 January", dock, apps), MainActions()) { NowCards(now.copy(contact = Contact.Away, seen = NOW - 3_600_000, replies = mapOf("card:a" to Reply("card:a", "a", "d", listOf("i1"), late = true))), NOW, NowActions(), it) } },
            "main-unsure" to { Main(MainState("6:42", "Tuesday 19 January", dock, apps), MainActions()) { NowCards(now.copy(entries = mapOf("card:u" to unsure)), NOW, NowActions(), it) } },
            "card" to { EntryPage(now.entries.getValue("card:a"), now.copy(hints = mapOf("card:a" to "This changed after you saw it. Before, it said: \"Wednesday 9 pm\"")), NOW, NowActions()) {} },
            "card-several" to { EntryPage(now.entries.getValue("card:b"), now, NOW, NowActions()) {} },
            "card-done" to { EntryPage(now.entries.getValue("item:c"), now, NOW, NowActions()) {} },
            "main-brief" to { Main(MainState("6:42", "Tuesday 19 January", dock, apps), MainActions(day = {})) { NowCards(withBrief, NOW, NowActions(), it) } },
            "card-warn" to { EntryPage(needs("w", things[1], at = NOW), now, NOW, NowActions()) {} },
            "brief" to brief(day),
            "brief-cleared" to brief(day, withBrief.copy(entries = mapOf(cleared.subject to cleared))),
            "brief-quiet" to brief(Brief("2027-01-15", NOW, "Nothing is planned today.", EIGHT, EIGHT + 10 * HOUR, free = listOf(Gap(EIGHT, EIGHT + 10 * HOUR)), unread = 0, looked = Looked("r", "done", NOW, "Nothing needs you this morning."), every = Every("j"))),
            "brief-missing" to brief(Brief("2027-01-15", NOW, "Your calendar couldn't be read.", EIGHT, EIGHT + 10 * HOUR, unread = 0, missing = listOf(Missing("Calendar", "Fastmail isn't working right now.")), looked = Looked("r", "running", NOW), every = Every("j")), now.copy(notice = null)),
            "brief-old" to brief(day, withBrief.copy(contact = Contact.Away), NOW + 26 * HOUR),
            "brief-new" to brief(null, Now()),
            "done" to { DonePage(now, NOW, NowActions()) {} },
            "connect" to { ConnectPage(null, false, "This code was used before or is older than five minutes. Make a new one on your Mac and scan it.", {}, {}, {}) },
            "connect-link" to { ConnectPage("mac.example.ts.net", false, null, {}, {}, {}) },
            "settings" to { SettingsPage("mac.example.ts.net", now, Settings(), listOf(Level("list.add", "Add to a list", "direct", "direct", "direct"), Level("mail.send", "Send mail")), false, false, "0.2.2", NOW, SettingsActions()) {} },
            "always" to { AlwaysPage(sampleAlways(NOW), false, NOW, ZoneId.of("UTC"), hourOf, AlwaysActions(), {}) },
            "always-paused" to { AlwaysPage(sampleAlways(NOW).copy(paused = NOW), false, NOW, ZoneId.of("UTC"), hourOf, AlwaysActions(), {}) },
            "always-empty" to { AlwaysPage(Always(NOW, NOW + 24 * HOUR), false, NOW, ZoneId.of("UTC"), hourOf, AlwaysActions(), {}) },
            "always-away" to { AlwaysPage(null, true, NOW, ZoneId.of("UTC"), hourOf, AlwaysActions(), {}) },
            "job" to { JobPage(sampleAlways(NOW).jobs[0].copy(runs = listOf(Ran("r", "job", "done", "Three things today, the first at nine.", queuedAt = NOW - HOUR))), false, false, needs("w", things[1], at = NOW), Quiet(true), Told("job-brief", "half an hour earlier", Ran("x", "change", "done", items = listOf(item("i", "", "job.change").copy(status = "done", canUndo = true, lines = listOf("Before: Weekdays at 7:00 am", "Now: Weekdays at 6:30 am"))))), NOW, hourOf, JobActions()) {} },
            "job-off" to { JobPage(sampleAlways(NOW).jobs[2], false, false, null, Quiet(true), Told("job-price", "purple", trouble = "Pi didn't understand that. Say it another way."), NOW, hourOf, JobActions()) {} },
            "job-when" to { Box(Modifier.fillMaxSize().background(com.ryderdavid.pilauncher.ui.Pi.colors.card)) { WhenList(Plan("daily", time = "07:10", days = listOf(1, 2, 3, 4, 5)), {}) } },
            "job-when-sun" to { Box(Modifier.fillMaxSize().background(com.ryderdavid.pilauncher.ui.Pi.colors.card)) { WhenList(Plan("sun", offset = 45), {}) } },
            "roles" to { RolesPage(sampleRoles, sampleAlways(NOW), listOf(sampleDraft, sampleTried.copy(id = "k", status = "kept", missing = listOf("Keeper no longer has House"))), false, NOW, hourOf, {}, RolesActions()) {} },
            "tools" to { ToolsPage(sampleServices + sampleLinked, false, {}, ToolsActions(add = {})) {} },
            "tool-mail" to { ServicePage(sampleServices[0], false, ServiceActions()) {} },
            "link-new" to { com.ryderdavid.pilauncher.control.NewLinkPage(com.ryderdavid.pilauncher.control.LinkActions(), close = {}) },
            "link-server" to { com.ryderdavid.pilauncher.control.NewLinkPage(com.ryderdavid.pilauncher.control.LinkActions(), close = {}, at = sampleServer, typed = "https://api-public.sky.test/runtime/webhooks/mcp", keyed = "abcdefghijkl") },
            "link-refused" to { com.ryderdavid.pilauncher.control.NewLinkPage(com.ryderdavid.pilauncher.control.LinkActions(), close = {}, at = sampleApi.copy(kind = "refused", problem = "Parks doesn't accept this key"), typed = "https://parks.test/v1", keyed = "abcdefghijkl", placeAt = com.ryderdavid.pilauncher.pi.KeyPlace("header", "X-Api-Key")) },
            "link-api" to { com.ryderdavid.pilauncher.control.NewLinkPage(com.ryderdavid.pilauncher.control.LinkActions(), close = {}, at = sampleApi, typed = "https://parks.test/v1", keyed = "abcdefghijkl", triedAt = com.ryderdavid.pilauncher.pi.TriedApi(true, status = 200, says = "6 in “data”. The first: “White Sands National Park Closed on Friday December 25 for Christmas”", text = "{}"), pathAt = "/alerts?parkCode=whsa", aboutAt = "Alerts, opening hours and campgrounds of the national parks in the US", placeAt = com.ryderdavid.pilauncher.pi.KeyPlace("header", "X-Api-Key")) },
            "link-away" to { com.ryderdavid.pilauncher.control.NewLinkPage(com.ryderdavid.pilauncher.control.LinkActions(), close = {}, at = com.ryderdavid.pilauncher.pi.SeenThere("away", name = "Workshop", problem = "Your Mac waited 12 seconds, and nothing came."), typed = "http://workshop-server.local:8811/mcp") },
            "link-page" to { ServicePage(sampleLinked, false, ServiceActions()) {} },
            "link-page-new" to { ServicePage(sampleLinked.copy(says = "Nothing is on yet", preset = "off", roles = held(false, false, false), parts = sampleLinked.parts.take(2).map { it.copy(set = "off") }), false, ServiceActions()) {} },
            "link-key" to { com.ryderdavid.pilauncher.control.RekeyPage(sampleLinked.connection, "Notes", { _, _, _ -> com.ryderdavid.pilauncher.pi.Got.Not("") }) {} },
            "tool-house" to { ServicePage(sampleServices[1], false, ServiceActions()) {} },
            "skills" to { SkillsPage(sampleSkills, false, {}, SkillActions(), at = "skill-sky") {} },
            "skills-unread" to { SkillsPage(sampleSkills, false, {}, SkillActions(), at = "skill-found") {} },
            "engine" to { EnginePage(sampleEngine(NOW), false, NOW, {}, EngineActions()) {} },
            "engine-away" to { EnginePage(sampleEngine(NOW).copy(handsOff = true), true, NOW, {}, EngineActions()) {} },
            "grow-teach" to { TeachPage(GrowActions()) {} },
            "grow" to { GrowPage(sampleDraft, false, hourOf, GrowActions()) {} },
            "grow-tried" to { GrowPage(sampleTried, false, hourOf, GrowActions()) {} },
            "grow-needs" to { GrowPage(sampleNeeds, false, hourOf, GrowActions()) {} },
            "grow-drafting" to { GrowPage(Ability("a", "Tell me when the space station goes over in a clear sky"), false, hourOf, GrowActions()) {} },
            "apps" to { AppsScreen(apps, {}, {}, {}, {}) },
            "ask" to ask(Talk("c", "keeper", listOf(Part.Mine("m", "Is tonight worth setting up for?"), looked, worth, Part.Blocks("b", listOf(EXAMPLES[0], EXAMPLES[8]))))),
            "ask-busy" to ask(Talk("c", "scout", listOf(Part.Mine("m", "Which filter wheel should I buy?"), Part.Passed("p", "desk", "scout"), looked.copy(tools = looked.tools.take(1) + Check("9", "Reading 41 owner posts"))), setOf("r"))),
            "ask-thinking" to ask(Talk("c", "desk", listOf(Part.Mine("m", "Hello")), setOf("m"))),
            "ask-card" to ask(Talk("c", "desk", listOf(Part.Mine("m", "Tell the group I can do Thursday"), Part.Words("w", "Here it is, ready to go.", false), Part.Entry("card:a"), Part.Entry("item:c"), Part.Entry("card:gone"))), now.copy(entries = now.entries + ("card:a" to now.entries.getValue("card:a").let { it.copy(card = it.card!!.copy(askedBy = "scout")) }))),
            "ask-trouble" to ask(Talk("c", "desk", listOf(Part.Mine("m", "Are you there?"), Part.Stopped("s"), Part.Trouble("t", "r", "The model couldn't be reached.")))),
            "ask-unsent" to ask(Talk("c", "desk", listOf(Part.Mine("m", "Move the dentist to Friday, and tell them I’m sorry about the short notice", "Not sent. Your Mac can't be reached.")))),
            "ask-broken-block" to ask(Talk("c", "desk", listOf(Part.Mine("m", "And?"), Part.Blocks("b", listOf(Block("Hologram", EXAMPLES[0].props))), Part.Words("w", "That is the plan.", false)))),
            "ask-more" to { MoreList(Talk("c", "desk", listOf(worth)), chats, NOW, AskActions()) {} },
            "bar" to { BarScreen(BarState(last = chats[0], found = apps.take(8)), NOW, BarActions()) },
            "bar-app" to { BarScreen(BarState("ca", apps.filter { it.name.startsWith("Ca") }, Likely.Open(apps[2])), NOW, BarActions()) },
            "bar-ask" to { BarScreen(BarState("is tonight worth setting up for?", emptyList(), Likely.Ask, Role.Scout), NOW, BarActions()) },
            "bar-short" to { Box(Modifier.height(300.dp)) { BarScreen(BarState("ca", apps.filter { it.name.startsWith("Ca") }, Likely.Open(apps[2])), NOW, BarActions()) } },
            "bar-timer" to { BarScreen(BarState("timer 10 minutes", emptyList(), Likely.Do(Command.Timer(600, null))), NOW, BarActions()) },
            "bar-keep" to { BarScreen(BarState(keep = true, found = apps.take(3)), NOW, BarActions()) },
            "bar-nothing" to { BarScreen(BarState("zzz", emptyList(), Likely.Nothing, connected = false), NOW, BarActions()) },
            "bar-alone" to { BarScreen(BarState("ma", apps.filter { it.name.startsWith("Ma") }, Likely.Open(apps[6]), connected = false), NOW, BarActions()) },
        )

        @JvmStatic @ParameterizedRobolectricTestRunner.Parameters(name = "{0} {1}")
        fun all() = screens.keys.flatMap { screen -> Frame.all.map { arrayOf(screen, it) } }
    }
}
