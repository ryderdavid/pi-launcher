package com.ryderdavid.pilauncher

import android.content.Intent
import android.net.Uri
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.ryderdavid.pilauncher.FakeMac.Companion.item
import com.ryderdavid.pilauncher.FakeMac.Companion.needs
import com.ryderdavid.pilauncher.pi.Article
import com.ryderdavid.pilauncher.pi.Brief
import com.ryderdavid.pilauncher.pi.Claim
import com.ryderdavid.pilauncher.pi.DayEvent
import com.ryderdavid.pilauncher.pi.DayOf
import com.ryderdavid.pilauncher.pi.Days
import com.ryderdavid.pilauncher.pi.Entry
import com.ryderdavid.pilauncher.pi.Every
import com.ryderdavid.pilauncher.pi.Gap
import com.ryderdavid.pilauncher.pi.Looked
import com.ryderdavid.pilauncher.pi.OwnNote
import com.ryderdavid.pilauncher.pi.Piece
import com.ryderdavid.pilauncher.pi.Plan
import com.ryderdavid.pilauncher.pi.Run
import com.ryderdavid.pilauncher.pi.Saved
import com.ryderdavid.pilauncher.pi.Shelf
import com.ryderdavid.pilauncher.pi.Standing
import com.ryderdavid.pilauncher.pi.wire
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId

/** Goes to every page of the whole app on an invented, busy day, and uses everything on it. Takes minutes: -Pslow=true */
@RunWith(ParameterizedRobolectricTestRunner::class)
@Config(sdk = [36], application = PiApp::class, qualifiers = "w444dp-h957dp-port-450dpi")
abstract class QualityRobot(private val page: String, private val open: Boolean) {
    @get:Rule val rule = createComposeRule()
    private val app get() = RuntimeEnvironment.getApplication() as PiApp
    private lateinit var mac: FakeMac
    private lateinit var house: FakeHouse
    private lateinit var apps: FakeApps
    private lateinit var ear: FakeEar
    private var screen: ActivityController<MainActivity>? = null

    // ---- An invented day ----

    private val zone = ZoneId.systemDefault()
    private val today = LocalDate.now(zone)
    /** The times that are shown stay the same however long the robot takes. */
    private val began = System.currentTimeMillis()
    private fun at(day: Int, hour: Int) = today.plusDays(day.toLong()).atTime(hour, 0).atZone(zone).toInstant().toEpochMilli()
    private val events = listOf(DayEvent("e1", "Vendor call", at(0, 13), at(0, 14), about = "Vendor call, 1 pm to 2 pm."), DayEvent("e2", "Dentist", at(1, 10), at(1, 11), about = "Dentist, 10 am to 11 am."))
    private fun fill() {
        val now = System.currentTimeMillis()
        // Every job on Now exists: the service sees to that.
        mac.control.always = sampleAlways(began).let { it.copy(jobs = it.jobs + Standing("d", "Compare three filter wheels", "scout", "Compare three filter wheels.", Plan("request"), "When you ask", true, null, "ask")) }
        mac.control.engine = sampleEngine(began)
        mac.put(needs("a", item("i1", "Wednesday works for me."), why = "Priya asked which evening suits you.", at = now - 2_000))
        mac.put(needs("b", item("i2", "milk", "list.add", "Add to shopping", "Add"), item("i3", "Friday works.", title = "Write to Sam?"), at = now - 1_000))
        mac.put(Entry("news:keeper:parcel", section = "underway", role = "keeper", title = "Your parcel is two stops away", progress = .8f, at = now))
        mac.put(Entry("job:job-brief", section = "underway", kind = "run", role = "desk", title = "Morning brief at work", at = now, run = Run("run-3")))
        mac.put(Entry("item:c", section = "done", kind = "item", role = "desk", title = "Added oat milk", at = now - 7_200_000, item = item("i6", "oat milk", "list.add", "Add to shopping").copy(status = "done", canUndo = true)))
        mac.put(Entry("job:d", section = "done", kind = "run", role = "scout", title = "Compare three filter wheels", detail = "It reached its limit.", at = now - 11_000_000, run = Run("r1", "timed_out", true)))
        val things = needs("brief", item("b1", "Thursday works.", title = "Reply to Priya"), item("b2", "Winter sale", "mail.archive", "Archive 1 mail"), at = now).copy(brief = true, title = "2 small things to clear")
        mac.put(things)
        mac.brief = Brief("$today", now, "Free after 2 pm.", at(0, 8), at(0, 18), events.take(1), listOf(Gap(at(0, 14), at(0, 18))), 4, looked = Looked("r", "waiting", now), card = things.card, every = Every("job-brief", true, "Weekdays at 7:00 am"))
        mac.days = Days(now, true, null, (0..2).map { d -> DayOf(today.plusDays(d.toLong()).toString(), at(d, 0), at(d + 1, 0), events.filter { it.start in at(d, 0)..at(d + 1, 0) }) })
        mac.shelf = Shelf(connected = true, items = listOf(
            Saved("read_stars", "Stretch without crushing the stars", "https://sky.test/stars", "Sky Notes", "Ada Moor", "2026-11-08", state = "ready", minutes = 4, note = OwnNote("Narrowband", "Why the signal hides.")),
            Saved("read_lab", "A long history of the home server", "https://old.test/lab", "Old Times", added = "2026-10", state = "ready", minutes = 40),
        ))
        mac.articles["read_stars"] = Article("read_stars", "https://sky.test/stars", 4, (1..12).map { Piece(if (it == 4) "h" else "p", "Paragraph $it. " + "Take the stars out before you stretch them. ".repeat(3).trim()) })
        mac.onSay = { chat, run, text, _ ->
            mac.started(chat, run, "desk", text); mac.source(chat, 1, "Sky tonight", "https://sky.example/tonight")
            mac.why(chat, "why$run", "fairly", Claim("The clouds go", 1, "clears at 9:40", true))
            EXAMPLES.forEachIndexed { i, it -> mac.blocks(chat, "s$i$run", wire.encodeToString(JsonObject(it.props + ("component" to JsonPrimitive(it.name))))) }
            mac.words(chat, "m$run", "Yes, from **9:40**."); mac.finished(chat, run); null
        }
        mac.sources[1] = "Thin cloud until nine. It clears at 9:40."
        mac.access = house.access()
    }

    // ---- Getting around ----

    /** Everything new: another Mac, another phone, the same page. */
    private fun fresh() {
        screen?.run { pause().stop().destroy() }; stop()
        PiApp::class.java.getDeclaredField("parts\$delegate").apply { isAccessible = true }.set(app, lazy { app.run { makeParts(this) } })
        listOf(app.filesDir, app.noBackupFilesDir, app.cacheDir).forEach { dir -> dir.listFiles()?.forEach { it.deleteRecursively() } }
        app.databaseList().forEach(app::deleteDatabase)
        listOf("habits", "link").forEach { app.getSharedPreferences(it, 0).edit().clear().commit() }
        mac = FakeMac().also { it.feed = "feed-${System.nanoTime()}" }; house = FakeHouse(); apps = FakeApps(); ear = FakeEar(); fill()
        app.makeParts = { fakeParts(it, mac, apps, ear = ear) }
        while (shadowOf(app).nextStartedActivity != null) Unit
        if (open) RuntimeEnvironment.setQualifiers("w870dp-h813dp-land-450dpi")
        screen = Robolectric.buildActivity(MainActivity::class.java, Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)).setup()
        see("Ask or open anything"); see("Send this reply to Priya?"); if (open) see("2 small things to clear")
        // Everything has been read before anything is counted.
        until("the last news") { app.parts.mac.now.value.entries.size >= 7 }
        until("the house") { app.parts.house.now.value.live }
        PAGES.getValue(page)(this)
        settle()
    }
    /** Until nothing new comes in any more. */
    private fun settle() {
        var last = ""; var same = 0
        val end = System.currentTimeMillis() + 5_000
        while (same < 6 && System.currentTimeMillis() < end) { passTime(60); rule.waitForIdle(); Thread.sleep(10); val next = traces(); if (next == last) same++ else { same = 0; last = next } }
    }
    private fun stop() { if (::mac.isInitialized) { app.parts.scope.coroutineContext[kotlinx.coroutines.Job]?.cancel(); house.stop(); mac.close() } }
    private fun shown(text: String) = rule.onAllNodes(hasText(text, substring = true) or hasContentDescription(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
    private fun see(text: String) = until("\"$text\" on $page") { shown(text) }
    private fun tap(text: String) {
        val found = (hasText(text) or hasContentDescription(text)) and hasClickAction()
        until("\"$text\" on $page") { rule.onAllNodes(found).fetchSemanticsNodes().isNotEmpty() }
        val node = rule.onAllNodes(found).onFirst()
        runCatching { node.performScrollTo() }; node.performClick(); rule.waitForIdle()
    }
    private fun write(text: String) { rule.onAllNodes(hasSetTextAction()).onFirst().performTextInput(text); rule.waitForIdle() }

    // ---- What there is, and what it did ----

    /** A sheet covers everything behind it, for a finger and for a screen reader. */
    private fun nodes(): List<SemanticsNode> = rule.onAllNodes(isRoot()).fetchSemanticsNodes().last().let { root -> buildList { fun walk(n: SemanticsNode) { add(n); n.children.forEach(::walk) }; walk(root) } }
    private fun name(node: SemanticsNode): String = node.config.run {
        ((getOrNull(SemanticsProperties.ContentDescription).orEmpty() + getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } + listOfNotNull(getOrNull(SemanticsProperties.EditableText)?.text)).filter { it.isNotBlank() }).joinToString(" ")
    }
    /** What a finger could use now. A choice that is already made and a control that is off do nothing by design. */
    private fun controls() = nodes().filter { n ->
        n.config.getOrNull(SemanticsActions.OnClick) != null && n.config.getOrNull(SemanticsProperties.Disabled) == null && n.config.getOrNull(SemanticsProperties.Selected) != true && n.config.getOrNull(SemanticsActions.SetText) == null
    }
    private fun key(node: SemanticsNode) = "${node.config.getOrNull(SemanticsProperties.Role) ?: "-"} \"${name(node).take(90)}\""
    /** Everything the owner or anyone else could notice. */
    private fun traces() = buildString {
        nodes().forEach { n -> append(name(n)); n.config.run { append(getOrNull(SemanticsProperties.StateDescription), getOrNull(SemanticsProperties.ToggleableState), getOrNull(SemanticsProperties.Selected), getOrNull(SemanticsProperties.Focused), getOrNull(SemanticsProperties.ProgressBarRangeInfo)) }; append(n.boundsInRoot, '\n') }
        append(mac.asked.size, ' ', house.calls.size, ' ', apps.opened.size, ' ', apps.others.size, ' ', ear.starts, ' ', shadowOf(app).peekNextStartedActivity(), ' ', org.robolectric.shadows.ShadowDialog.getShownDialogs().size)
    }

    @Test fun `Every button works`() {
        org.junit.Assume.assumeTrue("only with -Pslow=true", System.getProperty("pi.slow") == "true")
        fresh()
        val all = controls().map(::key).let { keys -> keys.mapIndexed { i, key -> key to keys.take(i).count { it == key } } }
        val dead = mutableListOf<String>(); val lost = mutableListOf<String>()
        for ((key, nth) in all) {
            fresh()
            val found = controls().filter { key(it) == key }.getOrNull(nth)
            if (found == null) { lost += key; continue }
            val node = rule.onNode(SemanticsMatcher("$key #$nth") { it.id == found.id })
            runCatching { node.performScrollTo() }; settle()
            val before = traces()
            node.performClick()
            val end = System.currentTimeMillis() + 2_000
            while (traces() == before && System.currentTimeMillis() < end) { rule.waitForIdle(); passTime(50); Thread.sleep(5) }
            if (traces() == before) dead += key
        }
        println("QUALITY $page ${if (open) "open" else "cover"}: ${all.size} controls, ${dead.size} did nothing${dead.joinToString("") { "\n  dead $it" }}${lost.joinToString("") { "\n  lost $it" }}")
        assertTrue("$page: these did nothing: $dead", dead.isEmpty())
        assertTrue("$page: these came and went: $lost", lost.isEmpty())
        assertTrue("a page without a way on", all.isNotEmpty())
    }

    @Test fun `Screen reader`() {
        fresh()
        val nameless = nodes().filter { n -> (n.config.getOrNull(SemanticsActions.OnClick) != null || n.config.getOrNull(SemanticsActions.SetProgress) != null || n.config.getOrNull(SemanticsActions.SetText) != null) && name(n).none(Char::isLetterOrDigit) }
        assertTrue("$page: ${nameless.map { "${it.boundsInRoot} ${it.config}" }}", nameless.isEmpty())
        // Something that can only be held or dragged can't be reached without a finger on the right spot.
        val held = nodes().filter { n -> n.config.getOrNull(SemanticsActions.SetText) == null && n.config.getOrNull(SemanticsActions.OnLongClick)?.let { it.label.isNullOrBlank() } == true && n.config.getOrNull(SemanticsActions.CustomActions).isNullOrEmpty() }
        assertTrue("$page: holding this has no name: ${held.map(::key)}", held.isEmpty())
        // A screen reader jumps from heading to heading.
        assertTrue("$page has no heading to jump to", nodes().any { it.config.getOrNull(SemanticsProperties.Heading) != null })
    }

    companion object {
        private val PAGES = linkedMapOf<String, QualityRobot.() -> Unit>(
            "now" to {},
            "card" to { tap("Send this reply to Priya?") },
            "two things" to { if (!open) tap("Show"); tap("2 things to check") },
            "running job" to { tap("Morning brief at work") },
            "done" to { tap("Compare three filter wheels") },
            "day" to { if (!open) tap("Show"); tap("See them"); see("Free after 2 pm.") },
            "apps" to { tap("All apps"); see("Books") },
            "search" to { tap("Ask or open anything"); write("ca") },
            "conversation" to { tap("Ask or open anything"); write("Is tonight clear?"); tap("Ask Pi"); see("Yes, from 9:40") },
            "reading" to { tap("Reading"); see("Stretch without crushing the stars") },
            "article" to { tap("Reading"); see("Stretch without crushing the stars"); rule.onAllNodes(hasText("Stretch without crushing the stars", substring = true)).onFirst().performClick(); see("Paragraph 1.") },
            "house" to { tap("House"); see("2 lights on, locked up") },
            "add a widget" to { tap("House"); see("2 lights on, locked up"); tap("Add a widget") },
            "red screen" to { tap("Ask or open anything"); write("telescope"); rule.onAllNodes(hasText("red", substring = true, ignoreCase = true) and hasClickAction()).onFirst().performClick() },
            "roles" to { tap("Settings"); see("One Pi, three roles"); see("1 standing job") },
            "engine" to { tap("Settings"); tap("Engine"); see("Your Mac is ready") },
            "tools" to { tap("Settings"); tap("Tools"); see("Asks to use the house") },
            // On an open phone "House" is also a page beside this one, so the list has to be there first.
            "one tool" to { tap("Settings"); tap("Tools"); see("Asks to use the house"); tap("House"); see("Look") },
            "skills" to { tap("Settings"); tap("Skills") },
            "always" to { tap("Settings"); tap("Always on"); see("Dew heater when it stays clear") },
            "job" to { tap("Settings"); tap("Always on"); tap("Morning brief"); see("What Pi may do alone") },
            "when" to { tap("Settings"); tap("Always on"); tap("Morning brief"); see("What Pi may do alone"); tap("When"); see("When it runs") },
            "teach" to { tap("Settings"); tap("Teach it something new") },
            "this phone" to { tap("Settings"); tap("This phone"); see("Quiet hours"); see("Send mail") },
        )
        fun closed() = PAGES.keys.map { arrayOf<Any>(it, false) }
        fun open(half: Int) = PAGES.keys.chunked((PAGES.size + 1) / 2)[half].map { arrayOf<Any>(it, true) }
    }
}

// Three classes, so that three workers share the minutes this takes. Together: every page, closed and open.
class ProductQualityTest(page: String, open: Boolean) : QualityRobot(page, open) {
    companion object { @JvmStatic @ParameterizedRobolectricTestRunner.Parameters(name = "{0} open={1}") fun all() = closed() }
}
class ProductQualityOpenTest(page: String, open: Boolean) : QualityRobot(page, open) {
    companion object { @JvmStatic @ParameterizedRobolectricTestRunner.Parameters(name = "{0} open={1}") fun all() = open(0) }
}
class ProductQualityOpenToo(page: String, open: Boolean) : QualityRobot(page, open) {
    companion object { @JvmStatic @ParameterizedRobolectricTestRunner.Parameters(name = "{0} open={1}") fun all() = open(1) }
}
