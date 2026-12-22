package com.ryderdavid.pilauncher

import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkInfo
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTextInput
import com.ryderdavid.pilauncher.ask.Clock
import com.ryderdavid.pilauncher.pi.Article
import com.ryderdavid.pilauncher.pi.DayEvent
import com.ryderdavid.pilauncher.pi.DayOf
import com.ryderdavid.pilauncher.pi.Days
import com.ryderdavid.pilauncher.pi.OwnNote
import com.ryderdavid.pilauncher.pi.Piece
import com.ryderdavid.pilauncher.pi.Saved
import com.ryderdavid.pilauncher.pi.Shelf
import com.ryderdavid.pilauncher.pi.Stop
import com.ryderdavid.pilauncher.read.Room
import com.ryderdavid.pilauncher.read.inShort
import com.ryderdavid.pilauncher.read.picks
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
import org.robolectric.shadows.ShadowNetworkInfo
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.Locale

/** Reading, through the real screens and the phone's own storage. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = PiApp::class, qualifiers = "w444dp-h657dp-port-450dpi")
class ReadingTest {
    @get:Rule val rule = createComposeRule()
    private val app get() = RuntimeEnvironment.getApplication() as PiApp
    private val mac = FakeMac()
    private lateinit var home: ActivityController<MainActivity>

    @Before fun connect() { app.makeParts = { fakeParts(it, mac) } }
    @After fun close() = mac.close()

    private fun shown(text: String) = rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()
    private fun see(text: String) = until("\"$text\"") { shown(text) }
    private fun gone(text: String) = until("\"$text\" to go") { !shown(text) }
    private fun tap(text: String) { rule.onAllNodesWithText(text, substring = true).onFirst().performClick(); rule.waitForIdle() }
    private fun press(name: String) { rule.onNodeWithContentDescription(name).performClick(); rule.waitForIdle() }
    private fun start(open: Boolean = false) {
        if (open) RuntimeEnvironment.setQualifiers("w870dp-h613dp-land-450dpi")
        home = Robolectric.buildActivity(MainActivity::class.java, Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)).setup()
        see("Ask or open anything")
    }
    private fun reading() { see("Reading"); tap("Reading") }

    private val stars = Saved("read_stars", "Stretch without crushing the stars", "https://sky.test/stars", "Sky Notes", "Ada Moor", "2026-11-08", state = "ready", minutes = 4, picture = true, note = OwnNote("Narrowband", "Why the signal hides."))
    private val lab = Saved("read_lab", "A long history of the home server", "https://old.test/lab", "Old Times", added = "2026-10", state = "ready", minutes = 40)
    private val post = Saved("read_post", "A post behind a sign-in", "https://x.test/1", "X", added = "2026-09-01", state = "none", why = "This page has no text that can be shown here. You can read the page itself.")
    private val words = Article("read_stars", stars.url, 4, listOf(Piece("p", "Narrowband data looks empty when it first arrives. The nebula is there."), Piece("img", "The Veil", 0), Piece("h", "Take the stars out")) + (1..30).map { Piece("p", "Paragraph $it. " + "Take the stars out before you stretch them. ".repeat(6).trim()) })
    private fun fill() { mac.shelf = Shelf(connected = true, items = listOf(stars, lab, post)); mac.articles["read_stars"] = words; mac.articles["read_lab"] = words.copy(id = "read_lab", minutes = 40) }
    private fun marks() = mac.shelf.marks["read_stars"].orEmpty()
    private fun writes() = mac.asked.filter { "/v1/reading/" in it.first }

    private val now = LocalDateTime.of(2026, 12, 22, 17, 0)
    private fun ms(at: LocalDateTime) = at.toInstant(ZoneOffset.UTC).toEpochMilli()
    private fun evening(vararg busy: Pair<Int, Int>, read: Long = ms(now)) = Days(read, true, null, (0L..2L).map { d ->
        val day = now.toLocalDate().plusDays(d)
        DayOf(day.toString(), ms(day.atStartOfDay()), ms(day.plusDays(1).atStartOfDay()), if (d > 0) listOf(DayEvent("x$d", "Busy", ms(day.atTime(18, 0)), ms(day.atTime(20, 0)))) else busy.map { (a, b) -> DayEvent("e$a", "Busy", ms(day.atTime(a, 0)), ms(day.atTime(b, 0))) })
    })
    private fun picked(room: Room, items: List<Saved>, stops: Map<String, Stop> = emptyMap(), days: Days? = null) = picks(Shelf(connected = true, items = items), stops, days, room, ms(now), ZoneOffset.UTC, Clock(false, Locale.UK))
    private fun saved(name: String, minutes: Int?, added: String = "2026-12-01") = Saved(name, name, "https://a.test/$name", "A", added = added, state = if (minutes == null) "none" else "ready", minutes = minutes)

    @Test fun `Ten minutes`() {
        val items = listOf(saved("four", 4), saved("ten", 10, "2026-12-20"), saved("eleven", 11, "2026-12-21"), saved("rest of forty", 40), saved("unknown", null), saved("done", 3).copy(done = true))
        val found = picked(Room.Ten, items, mapOf("rest of forty" to Stop(9, share = .8f, at = 5), "eleven" to Stop(1, share = .01f)))
        val offered = listOfNotNull(found.lead, found.carry) + found.more
        assertEquals(setOf("four", "ten", "rest of forty"), offered.map { it.item.title }.toSet())
        assertTrue(offered.all { it.left!! <= 10 })
        assertEquals("what is left of a long one fits", 8 to "rest of forty", found.carry!!.left to found.carry.item.title)
        assertTrue("each says why", offered.all { it.why.isNotEmpty() })
        assertEquals("Saved on 20 December.", found.lead!!.why)
        assertEquals("The shortest thing on your list.", picked(Room.Ten, listOf(saved("four", 4), saved("eleven", 11))).lead!!.why)
        assertEquals("Nothing on your list fits in 10 minutes.", picked(Room.Ten, listOf(saved("eleven", 11))).none)

        fill(); start(); reading()
        see("Stretch without crushing the stars")
        rule.onNodeWithText("10 minutes").performClick(); rule.waitForIdle()
        see("4 minutes. The shortest thing on your list.")
        assertFalse(shown("A long history")); assertFalse(shown("behind a sign-in"))
        rule.onNodeWithText("Deep").performClick(); rule.waitForIdle()
        see("A long history of the home server"); assertFalse(shown("Stretch without"))
        rule.onNodeWithText("All 3").performClick(); rule.waitForIdle()
        see("Stretch without"); see("A long history"); see("A post behind a sign-in")
    }

    @Test fun `every reason is true`() {
        fun why(vararg busy: Pair<Int, Int>) = picked(Room.Tonight, listOf(saved("thirty", 30), saved("eight", 8, "2026-11-01")), days = evening(*busy)).lead!!.let { it.item.title to it.why }
        assertEquals("thirty" to "Your evening is free.", why())
        assertEquals("thirty" to "You're free from 8 pm.", why(17 to 20))
        assertEquals("thirty" to "You're free from 6 pm to 8 pm.", why(20 to 23))
        assertEquals("You're free until 8 pm.", picks(Shelf(connected = true, items = listOf(saved("a", 5))), emptyMap(), evening(20 to 23), Room.Tonight, ms(now.withHour(19)), ZoneOffset.UTC, Clock(false, Locale.UK)).lead!!.why)
        assertEquals("eight" to "Your evening is full, and this is short.", why(17 to 23))
        // A calendar that wasn't read lately says nothing about tonight.
        assertEquals("Saved on 1 December.", picked(Room.Tonight, listOf(saved("thirty", 30)), days = evening(read = ms(now) - 13 * 3_600_000)).lead!!.why)
        assertEquals("You have an open evening today.", picked(Room.Deep, listOf(saved("long", 50)), days = evening()).lead!!.why)
        assertEquals("Saved on 1 December.", picked(Room.Deep, listOf(saved("long", 50)), days = evening(17 to 20)).lead!!.why)
        assertEquals("You have a note about it.", picked(Room.Tonight, listOf(saved("a", 5).copy(note = OwnNote("N", "S")))).lead!!.why)
        assertEquals("Saved in October.", picked(Room.Tonight, listOf(saved("a", 5, "2026-10"))).lead!!.why)
        assertEquals("Saved on 2 May 2025.", picked(Room.Tonight, listOf(saved("a", 5, "2025-05-02"))).lead!!.why)
    }

    @Test fun `Empty list`() {
        start(); reading()
        see("Your reading list is empty")
        see("add a line like this to the note Reading List in Obsidian")
        rule.onNodeWithText("- [ ] [Title](https://address)").assertIsDisplayed()
        mac.shelf = Shelf(connected = false)
        rule.waitForIdle()
        home.newIntent(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)); rule.waitForIdle()
        reading()
        see("There is no reading list yet")
    }

    @Test fun `Read offline`() {
        // On a network that costs nothing, pictures come along too.
        shadowOf(app.getSystemService(ConnectivityManager::class.java)).setActiveNetworkInfo(ShadowNetworkInfo.newInstance(NetworkInfo.DetailedState.CONNECTED, ConnectivityManager.TYPE_WIFI, 0, true, NetworkInfo.State.CONNECTED))
        fill(); start()
        // It came to the phone by itself, without being opened.
        val folder = File(app.noBackupFilesDir, "reading")
        until("the articles on the phone") { File(folder, "read_stars.json").exists() && File(folder, "read_stars-0").exists() }
        reading(); see("Stretch without"); tap("Stretch without")
        see("Narrowband data looks empty")
        rule.onNode(hasScrollToIndexAction()).performScrollToIndex(20); rule.waitForIdle()
        rule.mainClock.advanceTimeBy(500); rule.waitForIdle()
        see("Paragraph 17."); assertFalse(shown("Narrowband data looks empty"))
        until("the place to be kept") { (app.parts.reading.places.value["read_stars"]?.block ?: 0) == 19 }

        mac.offline = true
        home.pause().stop().destroy()
        // As after a restart of the phone: everything comes from what was kept.
        app.parts.reading.let { assertTrue(it.places.value.getValue("read_stars").share in .4f..<.9f) }
        val again = com.ryderdavid.pilauncher.pi.Reading(app.parts.scope, com.ryderdavid.pilauncher.pi.Store(app), app.parts.mac, folder)
        assertEquals(19, again.places.value["read_stars"]!!.block)
        assertEquals(listOf(stars, lab, post), again.shelf.value!!.items)

        start(); reading()
        see("minutes left. Carry on where you stopped.")
        tap("Stretch without")
        see("Paragraph 17."); assertFalse("it opens where it was", shown("Narrowband data looks empty"))
        see("left")
    }

    @Test fun `Page can't be cleaned`() {
        fill(); start(); reading()
        rule.onNodeWithText("All 3").performClick(); rule.waitForIdle()
        see("A post behind a sign-in"); see("Opens the page.")
        rule.onNodeWithText("A post behind a sign-in").performScrollTo().performClick(); rule.waitForIdle()
        until("the page itself") { rule.onAllNodesWithContentDescription("Page at x.test").fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun `Written offline`() {
        fill(); start(); reading(); see("Stretch without"); tap("Stretch without")
        see("Narrowband data looks empty")
        mac.offline = true
        tap("Narrowband data looks empty")
        see("Kept: Narrowband data looks empty when it first arrives.")
        press("In the margin, 1")
        see("1 waiting for your Mac"); see("Your highlight")
        rule.onNode(hasSetTextAction()).performTextInput("Try this on the Veil"); press("Send")
        see("2 waiting for your Mac"); see("Your note")
        assertTrue(marks().isEmpty())

        // The first answer is lost on the way, so the phone has to send it again.
        mac.loseAnswers = 1
        mac.offline = false
        app.parts.mac.hurry()
        until("both in the vault") { marks().size == 2 }
        see("2 saved to Obsidian")
        assertEquals(listOf("keep" to "Narrowband data looks empty when it first arrives. The nebula is there.", "note" to "Try this on the Veil"), marks().map { it.kind to it.text })
        assertTrue("it was sent twice, under one name", writes().size >= 3 && writes().map { it.first }.distinct().size == 2)
        // Kept and taken back before the Mac ever heard of it: the vault never has it.
        mac.offline = true
        press("Back to the article")
        see("Narrowband data looks empty")
        rule.onNode(hasScrollToIndexAction()).performScrollToIndex(4); rule.waitForIdle()
        tap("Paragraph 1."); tap("Paragraph 1.")
        mac.offline = false
        app.parts.mac.hurry()
        until("the last of it") { writes().last().first.startsWith("DELETE") }
        assertEquals(2, marks().size)
    }

    @Test fun `Keep a paragraph`() {
        fill(); start(open = true); reading(); see("Stretch without"); tap("Stretch without")
        see("Narrowband data looks empty"); see("Tap a paragraph to keep it")
        see("Why the signal hides.")
        tap("Narrowband data looks empty")
        see("1 saved to Obsidian")
        rule.onNodeWithText("Narrowband data looks empty when it first arrives.").assertIsDisplayed()
        val left = { text: String -> rule.onAllNodesWithText(text).fetchSemanticsNodes().first().boundsInRoot.left / app.resources.displayMetrics.density }
        assertTrue("the article is on one side and the margin on the other", left("Narrowband data looks empty when it first arrives. The nebula is there.") < 435 && left("Narrowband data looks empty when it first arrives.") > 435)
        assertEquals(1, marks().size)
        rule.onNode(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Kept")).assertExists()
        tap("Undo")
        see("Tap a paragraph to keep it")
        until("the vault to follow") { marks().isEmpty() }
        rule.onNode(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Kept")).assertDoesNotExist()
        assertEquals("One. Two is a longer sentence that ends here.", inShort("One. Two is a longer sentence that ends here. And three."))
        assertTrue(inShort("word ".repeat(60)).let { it.length <= 111 && it.endsWith("word…") })
    }

    @Test fun `a tick can be taken back`() {
        fill(); start(); reading(); see("Stretch without")
        press("Mark as read in Obsidian")
        see("Read: Stretch without crushing the stars")
        until("the tick") { mac.shelf.items.first().done }
        rule.onNodeWithText("Undo").performClick(); rule.waitForIdle()
        until("the tick to go") { !mac.shelf.items.first().done }
        see("Back on your list")
        rule.onNodeWithContentDescription("Mark as read in Obsidian").assertExists()
    }

    @Test fun `what the vault refuses for now stays on the phone and says why`() {
        fill(); mac.vaultSays = "hands_off" to "Nothing was changed. This Mac is set to look only."
        start(open = true); reading(); see("Stretch without"); tap("Stretch without"); see("Narrowband data")
        tap("Narrowband data looks empty")
        see("1 waiting for your Mac"); see("set to look only")
        mac.vaultSays = null
        home.newIntent(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)); rule.waitForIdle()
        reading()
        until("the mark in the vault") { marks().size == 1 }
        // What it refuses for good is said, and dropped.
        mac.vaultSays = "not_on_list" to "This isn't on your reading list any more."
        press("Mark as read in Obsidian")
        see("isn't on your reading list any more")
        assertFalse(app.parts.reading.shelf.value!!.items.first().done)
    }

    @Test fun `asking Desk takes the article along`() {
        var page: String? = null
        mac.onSay = { chat, run, text, body -> page = body["forwardedProps"].toString(); mac.started(chat, run, "desk", text); mac.words(chat, "m", "Stars out first."); mac.finished(chat, run); null }
        fill(); start(open = true); reading(); see("Stretch without"); tap("Stretch without"); see("Narrowband data")
        tap("Sum it up")
        see("Stars out first.")
        assertTrue(page!!.contains("https://sky.test/stars") && page!!.contains("The nebula is there.") && page!!.contains("\"role\":\"desk\""))
        press("Back")
        see("Narrowband data looks empty")
    }

    @Test fun `leaving the Mac takes the articles off the phone`() {
        fill(); start()
        val folder = File(app.noBackupFilesDir, "reading")
        until("the articles on the phone") { File(folder, "read_stars.json").exists() }
        app.parts.mac.disconnect()
        until("them to go") { !folder.exists() }
        assertNull(app.parts.reading.shelf.value)
        assertFalse("there is no page for it without a Mac", shown("Reading"))
    }
}
