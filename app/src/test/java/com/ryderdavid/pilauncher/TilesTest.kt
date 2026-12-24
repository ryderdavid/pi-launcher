package com.ryderdavid.pilauncher

import android.app.Application
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextInputSelection
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import com.ryderdavid.pilauncher.tiles.Act
import com.ryderdavid.pilauncher.tiles.Checker
import com.ryderdavid.pilauncher.tiles.Draft
import com.ryderdavid.pilauncher.tiles.KeptTile
import com.ryderdavid.pilauncher.tiles.KnownTile
import com.ryderdavid.pilauncher.tiles.Looks
import com.ryderdavid.pilauncher.tiles.MadeDraft
import com.ryderdavid.pilauncher.tiles.MakeActions
import com.ryderdavid.pilauncher.tiles.MakePage
import com.ryderdavid.pilauncher.tiles.Making
import com.ryderdavid.pilauncher.tiles.ShownScript
import com.ryderdavid.pilauncher.tiles.Version
import com.ryderdavid.pilauncher.tiles.VersionsPage
import com.ryderdavid.pilauncher.tiles.LiveTile
import com.ryderdavid.pilauncher.tiles.TileHost
import com.ryderdavid.pilauncher.tiles.Whereabouts
import com.ryderdavid.pilauncher.ui.Ink
import com.ryderdavid.pilauncher.widgets.Size
import com.ryderdavid.pilauncher.widgets.TilePlace
import dev.omalauncher.widgets.lang.SourceKind
import okhttp3.MediaType.Companion.toMediaType
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import kotlinx.coroutines.flow.first
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

/** The web as tiles see it. What isn't here answers 404, and nothing leaves this Mac. */
class FakeWeb {
    val pages = ConcurrentHashMap<String, () -> String>()
    val asked = CopyOnWriteArrayList<String>()
    @Volatile var offline = false
    val client = OkHttpClient.Builder().addInterceptor { chain ->
        val url = chain.request().url.toString()
        asked += url
        if (offline) throw IOException("No network")
        val page = pages.entries.filter { url.startsWith(it.key) }.maxByOrNull { it.key.length }?.value?.invoke()
        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(if (page == null) 404 else 200).message("").body((page ?: "").toResponseBody("application/json".toMediaType())).build()
    }.build()

    /** Open-Meteo's own shape, about the hours from now on. */
    fun sky(without: String? = null) { pages["https://api.open-meteo.com/"] = {
        val hour = System.currentTimeMillis() / 3_600_000 * 3600; val day = hour - hour % 86_400
        fun list(n: Int, of: (Int) -> Any) = (0 until n).joinToString(",", "[", "]") { of(it).toString() }
        val now = mapOf("temperature_2m" to 51.6, "apparent_temperature" to 44, "relative_humidity_2m" to 40, "wind_speed_10m" to 12, "weather_code" to 0, "is_day" to 0).filterKeys { it != without }.entries.joinToString(",") { "\"${it.key}\":${it.value}" }
        """{"current":{$now},"hourly":{"time":${list(48) { hour + it * 3600 }},"temperature_2m":${list(48) { 50 + 9 * kotlin.math.sin(it / 4.0) }},"precipitation_probability":${list(48) { if (it in 6..11) 20 + 10 * (it - 6) else 0 }},"weather_code":${list(48) { 0 }},"is_day":${list(48) { 1 }}},
            "daily":{"time":${list(7) { day + it * 86_400 }},"weather_code":${list(7) { listOf(0, 2, 61, 3, 0, 71, 0)[it] }},"temperature_2m_max":${list(7) { 60 + it }},"temperature_2m_min":${list(7) { 40 + it }},"precipitation_probability_max":${list(7) { if (it == 2) 80 else 5 }},"sunrise":${list(7) { day + it * 86_400 + 25_000 }},"sunset":${list(7) { day + it * 86_400 + 60_000 }},"moon_phase":${list(7) { .2 }}}}"""
    } }
}
class FakeWhere(override var allowed: Boolean = true, var place: Pair<Double, Double>? = 52.52 to 13.41) : Whereabouts { override suspend fun now() = place }

/** Tiles through the real screens. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = PiApp::class, qualifiers = "w444dp-h957dp-port-450dpi")
class TilesTest {
    @get:Rule val rule = createComposeRule()
    private val app get() = RuntimeEnvironment.getApplication() as PiApp
    private val mac = FakeMac()
    private val home = FakeHouse()
    private val web = FakeWeb()
    private val where = FakeWhere()
    private val apps = FakeApps()
    private var withHouse = true

    @Before fun connect() { app.makeParts = { fakeParts(it, mac, apps = apps, whereabouts = where, web = web.client) } }
    @After fun close() { home.stop(); mac.close() }

    private fun shown(text: String) = rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()
    private fun says(text: String) = rule.onAllNodes(hasContentDescription(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
    private fun see(text: String) = until("\"$text\"") { rule.waitForIdle(); shown(text) }
    private fun hear(text: String) = until("the words \"$text\"") { rule.waitForIdle(); says(text) }
    private fun tap(text: String) { rule.onAllNodes(hasText(text) and hasClickAction()).onFirst().performClick(); rule.waitForIdle() }
    /** The home screen on the page with widgets, with these tiles on it. */
    private fun start(vararg tiles: Pair<String, String>, size: Size = Size.Large) {
        if (withHouse) mac.access = home.access()
        for ((name, body) in tiles) app.parts.tiles.keep(name, if (body.startsWith("tile")) body else "tile \"$name\" {\n$body\n}").let { app.parts.widgets.add(TilePlace(it.id, it.name), size) }
        Robolectric.buildActivity(MainActivity::class.java, Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)).setup()
        see("Ask or open anything")
        if (withHouse) until("the house") { app.parts.house.now.value.live }
        rule.onAllNodesWithText(if (withHouse) "House" else "Widgets").onFirst().performClick(); rule.waitForIdle()
    }
    private val sky get() = app.assets.open("tiles/sky.tile").reader().readText()

    @Test fun `Read a feed`() {
        web.pages["https://news.test/feed"] = { """{"items": [{"title": "Rain on Mars"}, {"title": "A new comet"}]}""" }
        start("News" to "source news = http(\"https://news.test/feed\") every 5m json\nColumn { for item in news.data.items { Text { text: item.title } } }")
        see("Rain on Mars"); see("A new comet")
    }

    @Test fun `Mac off`() {
        web.sky(); mac.offline = true; withHouse = false
        start("Sky" to sky)
        hear("Clear, 52 degrees, high 60, low 40"); see("feels 44°, wind 12"); see("Clear")
    }

    @Test fun `Source away`() {
        var n = 0
        web.pages["https://news.test/feed"] = { n++; "Comet" }
        start("News" to "source news = http(\"https://news.test/feed\") every 5s\nsource now = clock every 1s\nonTap: refresh()\nText { text: \"\${news.data} \${news.at != null} \${news.error ?? \"fine\"}\" }")
        see("Comet true fine")
        web.offline = true
        tap("Comet true fine")
        see("Comet true No network")
    }

    @Test fun `Not connected`() {
        where.allowed = false; withHouse = false
        start("Sky" to sky, "Lights" to "source home = pi.house(\"light\")\nText { text: home.allowed ? \"\${count(home.things)} lights\" : \"No house yet\" }")
        see("once Pi may know where you are"); see("Allow location"); see("No house yet"); see("Connect your house")
        assertTrue("nobody was asked about a place", web.asked.isEmpty())
        where.allowed = true; web.sky(); app.parts.tiles.feeds.refresh()
        hear("Clear, 52 degrees"); until("the button to go") { rule.waitForIdle(); !shown("Allow location") }
    }

    @Test fun `One value missing`() {
        web.sky(without = "wind_speed_10m"); withHouse = false
        start("Sky" to sky)
        see("40% humid"); assertFalse(shown("wind"))
    }

    @Test fun `Tap to act`() {
        start("Desk" to """
            source home = pi.house("light")
            let desk = home.things.find(t => t.id == "light.living_ceiling")
            Column {
              Button { text: "Desk is ${'$'}{desk.on ? "on" : "off"}"; onTap: house("light.living_ceiling") }
              Button { text: "Maps"; onTap: open("maps") }
              Button { text: "Nothing"; onTap: open("com.nobody.knows") }
            }
        """.trimIndent())
        val was = app.parts.house.now.value.things.getValue("light.living_ceiling").on
        see("Desk is ${if (was) "on" else "off"}")
        tap("Desk is ${if (was) "on" else "off"}")
        see("Desk is ${if (was) "off" else "on"}")
        until("the light itself") { app.parts.house.now.value.things.getValue("light.living_ceiling").on != was }
        tap("Maps"); until("the app") { apps.opened == listOf("Maps") }
        tap("Nothing"); see("There is no app called com.nobody.knows")
    }

    @Test fun `A day of use`() {
        web.sky(); start("Sky" to sky); hear("Clear, 52 degrees")
        repeat(24) { tap("Now"); passTime(3_600_000); rule.onAllNodesWithText("House").onFirst().performClick(); rule.waitForIdle(); hear("degrees") }
        assertEquals("no run was started", emptyList<String>(), mac.asked.map { it.first }.filter { "run" in it || "widgets" in it })
    }

    @Test fun `A tile fails later`() {
        web.pages["https://news.test/n"] = { "2" }
        start("Sums" to "source n = http(\"https://news.test/n\") every 5s json\nonTap: refresh()\nText { text: \"sum \${sum(range(n.data ?? 0).map(a => sum(range(n.data).map(b => a * b))))}\" }", "Other" to "Text { text: \"still here\" }")
        see("sum 1")
        web.pages["https://news.test/n"] = { "1000" }
        tap("sum 1")
        see("Sums stopped. This is from"); see("sum 1"); see("still here")
        web.pages["https://news.test/n"] = { "3" }
        tap("sum 1"); see("sum 9"); assertFalse(shown("stopped"))
    }

    @Test fun `a script on the Mac, and then without the Mac`() {
        var n = 0
        mac.scripts["sessions"] = { """{"at": ${System.currentTimeMillis() / 1000.0}, "text": "{\"open\": ${++n}}", "problem": null, "every": 5}""" }
        start("Sessions" to "source s = pi.script(\"sessions\") json\nonTap: refresh()\nText { text: \"\${s.data.open} open, \${s.error ?? \"fine\"}\" }")
        see("1 open, fine")
        tap("1 open, fine"); see("2 open, fine")
        mac.scripts["sessions"] = { """{"at": 1.0, "text": "{\"open\": 2}", "problem": "no such session", "every": 5}""" }
        tap("2 open, fine"); see("2 open, no such session")
        mac.offline = true
        tap("2 open, no such session"); see("2 open, The Mac can't be reached")
    }

    private val parks = "source p = pi.from(\"Parks\", \"/alerts\", {parkCode: \"whsa\"}) every 1h json\nonTap: refresh()\nText { text: \"\${p.data.n} alerts, \${p.error ?? \"fine\"}\" }"
    private fun answered(n: Int, problem: String? = null) = 200 to """{"at": ${System.currentTimeMillis() / 1000.0}, "text": "{\"n\": $n}", "problem": ${problem?.let { "\"$it\"" }}, "every": 3600}"""

    @Test fun `A tile from a connection`() {
        var n = 5; val asks = CopyOnWriteArrayList<String>()
        mac.reads["Parks"] = { asks += it.toString(); answered(++n) }
        start("Parks" to parks); see("6 alerts, fine")
        assertEquals("""{"what":"/alerts","values":{"parkCode":"whsa"},"every":3600}""", asks.single())
        passTime(600_000); settle(); assertEquals("not again before its time", 1, asks.size)
        tap("6 alerts, fine"); see("7 alerts, fine"); assertTrue(asks.last(), "\"now\":true" in asks.last())
        mac.reads["Parks"] = { answered(7, "Parks took too long.") }; tap("7 alerts, fine"); see("7 alerts, Parks took too long.")
        mac.offline = true; tap("7 alerts, Parks took too long."); see("7 alerts, The Mac can't be reached")
        assertTrue("only the Mac is asked", web.asked.isEmpty())
    }

    @Test fun `A connection that is gone`() {
        mac.reads["Parks"] = { answered(6) }; start("Parks" to parks); see("6 alerts, fine"); assertFalse(shown("See Tools"))
        mac.reads.remove("Parks"); tap("6 alerts, fine")
        see("6 alerts, Parks isn't connected."); see("isn't connected or is switched off"); tap("See Tools"); see("Each role gets only what you tick")
    }

    @Test fun `Out of sight`() {
        var reads = 0
        web.pages["https://news.test/n"] = { "${++reads}" }
        val live = app.parts.tiles.live(KeptTile("a", "News", "tile \"News\" { source n = http(\"https://news.test/n\") every 5s\nText { text: \"read \${n.data}\" } }"))
        rule.setContent { InFrame(Frame("cover", 296, 600, false, 1f)) { Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) { Host(live, Size.Wide); Box(Modifier.height(3000.dp)) } } }
        see("read 1"); passTime(6_000); see("read 2")
        rule.onAllNodes(hasScrollAction()).onFirst().performTouchInput { repeat(4) { swipeUp() } }; rule.waitForIdle()
        val then = reads
        repeat(10) { passTime(6_000); Thread.sleep(20) }
        assertTrue("$then, then $reads", reads <= then + 1)
    }

    @Test fun `parts that are spread never touch`() {
        rule.setContent { InFrame(Frame("cover", 296, 600, false, 1f)) { Column { for (wrap in listOf(false, true)) Host(still("Row { justify: spaceBetween; gap: 12; wrap: $wrap; for w in [\"Mostly sunny\", \"Sunny\", \"Some more sun\", \"Sun\"] { Text { text: w; maxLines: 1 } } }"), Size.Wide) } } }
        see("Some more sun")
        for (row in rule.onAllNodesWithText("sun", substring = true, ignoreCase = true).fetchSemanticsNodes().map { it.boundsInRoot }.groupBy { it.top }.values) row.sortedBy { it.left }.zipWithNext { a, b -> assertTrue("$a and $b", b.left - a.right >= 12 * 1.5f - 1) }
    }

    @Composable private fun Host(live: LiveTile, size: Size, does: suspend (List<Act>) -> Boolean = { true }) = TileHost("Tile", live, size, picture = { null }, clock = { "1205" }, perform = does, allow = {})
    private fun still(body: String) = LiveTile(if (body.startsWith("tile")) body else "tile \"t\" {\n$body\n}", app.parts.tiles.feeds::follow)

    @Test fun `Screen reader on a tile`() {
        web.sky()
        val live = still(sky)
        rule.setContent { InFrame(Frame("cover", 296, 600, false, 1f)) { Host(live, Size.Large) } }
        hear("Clear, 52 degrees, high 60, low 40")
        fun all(node: androidx.compose.ui.semantics.SemanticsNode): List<androidx.compose.ui.semantics.SemanticsNode> = listOf(node) + node.children.flatMap(::all)
        val heard = all(rule.onRoot(useUnmergedTree = true).fetchSemanticsNode()).filter { SemanticsProperties.HideFromAccessibility !in it.config }
        assertEquals("only the sentence and the drawing's own", listOf("Clear, 52 degrees, high 60, low 40", "The next 24 hours, from 41 to 59 degrees"), heard.mapNotNull { it.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString() })
        assertTrue(heard.none { SemanticsProperties.Text in it.config })
    }

    private val parts = """
        size: large
        says: null
        Column {
          gap: 10
          Row { justify: spaceBetween; align: bottom; Text { text: "1330"; style: huge }; Text { text: "Title"; style: title }; Text { text: "Heading"; style: heading } }
          Row { wrap: true; Text { text: "body" }; Text { text: "label"; style: label }; Text { text: "muted"; style: muted }; Text { text: "small"; style: small }; Text { text: "mono 0123"; font: mono }; Text { text: "serif"; font: serif; italic: true }; Text { spans: ["in ", {text: "two", color: red, bold: true}, " pieces"] } }
          Row { gap: 10; for c in ["accent", "red", "green", "yellow", "blue", "magenta", "cyan", "orange", "purple", "brown", "muted"] { Box { size: 18; radius: 9; background: c } } }
          Progress { value: 70 }
          Row { Ring { value: 0.7; size: 56 }; Ring { value: 3; max: 4; color: orange; start: 225; sweep: 270; size: 56 }; Sparkline { values: [3, 5, 4, null, 8, 7, 9]; weight: 1; height: 56; area: true } }
          Grid { columns: 3; gap: 8; for d in ["Mon", "Tue", "Wed", "Thu"] { Box { background: surface; radius: 12; padding: [10, 8]; Text { text: d; align: center } } } }
          Row { Button { text: "Plain" }; Button { text: "Red"; color: red }; Button { text: "Filled"; color: background; background: foreground; radius: 24 } }
          Box { height: 40; radius: 12; background: linear(0, 0, 1, 0, [purple, orange]); fill: width; align: center; Text { text: "gradient"; color: white } }
          Canvas {
            height: 90
            rect(0, 0, 50, 40, color: surface, radius: 8)
            circle(80, 20, 18, stroke: accent, width: 3)
            arc(125, 20, 18, 0, 240, color: orange)
            line(150, 5, 190, 35, stroke: red, width: 4, cap: round)
            path([[0, 80], [30, 55], [60, 75], [90, 50]], color: green, width: 3)
            path([[110, 85], [130, 50], [150, 85]], fill: purple, closed: true)
            sprite(["..aa..", ".aaaa.", "aabbaa", ".aaaa."], 170, 55, 6, palette: {a: yellow, b: red})
            rotate(20, 240, 30) { rect(225, 15, 30, 30, color: cyan, radius: 4) }
            text("start", 215, 75, size: 13); text("end", width, 20, align: "end", size: 15, bold: true)
          }
        }
    """.trimIndent()

    @Test fun `every part, light and dark`() {
        var frame by mutableStateOf(Frame("cover", 296, 720, false, 1f))
        val live = still(parts)
        rule.setContent { key(frame) { InFrame(frame) { Column(Modifier.fillMaxSize().background(Ink.night).verticalScroll(rememberScrollState()).padding(6.dp)) { Host(live, Size.Large) } } } }
        for (dark in listOf(false, true)) { frame = frame.copy(dark = dark, width = 420); see("gradient"); settle(); rule.photograph("tile-parts", frame); rule.checkReadable("tile-parts", frame) }
        assertEquals(null, live.shown.value.problem)
    }

    @Test fun `Large tile text`() {
        web.sky()
        var frame by mutableStateOf(Frame("cover", 420, 1400, false, 1f))
        val live = still(sky)
        rule.setContent { key(frame) { InFrame(frame) { Column(Modifier.fillMaxSize().background(Ink.night).padding(6.dp), Arrangement.spacedBy(8.dp)) { Host(live, Size.Large) } } } }
        fun height() = rule.onAllNodes(hasContentDescription("Clear, 52 degrees", substring = true)).onFirst().fetchSemanticsNode().size.height
        hear("Clear, 52 degrees"); settle(); rule.photograph("tile-sky", frame); rule.checkReadable("tile-sky", frame)
        val before = height()
        frame = frame.copy(dark = true); hear("Clear, 52 degrees"); settle(); rule.photograph("tile-sky", frame)
        frame = frame.copy(font = 2f, dark = false); hear("Clear, 52 degrees"); settle(); rule.photograph("tile-sky", frame); rule.checkReadable("tile-sky", frame)
        assertTrue("it grew taller", height() > before)
    }
    /** The drawing on a Canvas comes one step after the rest. */
    private fun settle() = repeat(12) { rule.waitForIdle(); passTime(30); Thread.sleep(15) }

    @Test fun `add the sky from the list`() {
        web.sky(); start()
        rule.onAllNodes(hasContentDescription("Add a widget")).onFirst().performScrollTo().performClick(); rule.waitForIdle(); see("New widget")
        tap("Tiles"); hear("Clear, 52 degrees"); tap("Add")
        until("the tile on the page") { app.parts.widgets.all.value.lastOrNull()?.tile?.name == "Sky" }
        hear("Clear, 52 degrees")
        val id = app.parts.widgets.all.value.last().tile!!.id
        app.parts.widgets.remove(app.parts.widgets.all.value.last().key)
        assertTrue("it can come back", id in app.parts.tiles.all.value)
        until("it to go for good", 60_000) { passTime(5_000); id !in app.parts.tiles.all.value }
    }

    // ---- Typing, sliding and moving ----

    @Test fun `Type and send`() {
        start("Ask" to "state said = \"nothing\"\nColumn { Input { placeholder: \"Ask something\"; clear: true; onSubmit: { said = value; ask(value) } }\nText { text: \"said \${said}\" } }")
        see("said nothing")
        rule.onAllNodes(hasSetTextAction()).onFirst().performScrollTo().performTextInput("When is \"high tide\"?"); rule.waitForIdle()
        rule.onAllNodes(hasContentDescription("Send")).onFirst().performClick()
        until("exactly these words at Pi") { rule.waitForIdle(); mac.asked.any { (path, body) -> path.endsWith("/v1/chats/run") && "When is \\\"high tide\\\"?" in body.toString() } }
    }

    @Test fun `Data arrives while typing`() {
        var n = 1
        web.pages["https://news.test/n"] = { List(n) { "\"row $it\"" }.toString() }
        val live = still("state words = \"\"\nsource rows = http(\"https://news.test/n\") every 5s json\nColumn { for r in rows.data { Text { text: r } }\nInput { text: words; onChange: words = value; onSubmit: words = \"\" }\nText { text: \"typed (\${words})\" } }")
        rule.setContent { InFrame(Frame("cover", 296, 600, false, 1f)) { Host(live, Size.Large) } }
        see("row 0")
        val field = rule.onAllNodes(hasSetTextAction()).onFirst()
        field.performTextInput("tomatoes"); field.performTextInputSelection(androidx.compose.ui.text.TextRange(3)); see("typed (tomatoes)")
        n = 3; passTime(6_000); see("row 2"); settle()
        fun now() = rule.onAllNodes(hasSetTextAction()).onFirst().fetchSemanticsNode().config
        assertEquals("tomatoes", now()[SemanticsProperties.EditableText].text)
        assertEquals("the cursor too", androidx.compose.ui.text.TextRange(3), now()[SemanticsProperties.TextSelectionRange])
        rule.onAllNodes(hasContentDescription("Send")).onFirst().performClick(); see("typed ()"); settle()
        assertEquals("empty once the tile says so", "", now()[SemanticsProperties.EditableText].text)
    }

    @Test fun `quick taps are done in their order`() {
        val did = CopyOnWriteArrayList<String>()
        rule.setContent { InFrame(Frame("cover", 296, 600, false, 1f)) { Host(still("state n = 0\nColumn { Button { text: \"more\"; onTap: { n = n + 1; ask(n) } } }"), Size.Large) { acts -> val slow = did.isEmpty(); kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { Thread.sleep(if (slow) 120 else 1) }; acts.forEach { did += it.args[0].toString() }; true } } }
        see("more"); repeat(5) { rule.onAllNodesWithText("more").onFirst().performClick() }
        until("all five") { rule.waitForIdle(); did.size == 5 }
        assertEquals(listOf("1", "2", "3", "4", "5"), did.toList())
    }

    @Test fun `words that couldn't be sent stay in the field`() {
        rule.setContent { InFrame(Frame("cover", 296, 600, false, 1f)) { Host(still("state w = \"\"\nInput { text: w; clear: true; onChange: w = value; onSubmit: { ask(value); w = \"\" } }"), Size.Large) { false } } }
        until("the field") { rule.waitForIdle(); rule.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isNotEmpty() }
        rule.onAllNodes(hasSetTextAction()).onFirst().performTextInput("On my way"); settle()
        rule.onAllNodes(hasContentDescription("Send")).onFirst().performClick(); settle()
        assertEquals("On my way", rule.onAllNodes(hasSetTextAction()).onFirst().fetchSemanticsNode().config[SemanticsProperties.EditableText].text)
    }

    @Test fun `Slide a light`() {
        val did = mutableListOf<List<Act>>()
        rule.setContent { InFrame(Frame("cover", 296, 600, false, 1f)) { Host(still("state b = 20\nSlider { value: b; step: 5; says: \"Desk\"; onChange: { b = value; house(\"light.desk\", \"dim\", value) } }"), Size.Large) { if (it.isNotEmpty()) did += it; true } } }
        hear("Desk")
        rule.onAllNodes(hasContentDescription("Desk")).onFirst().performTouchInput { down(centerLeft + androidx.compose.ui.geometry.Offset(width * .2f, 0f)); repeat(10) { moveBy(androidx.compose.ui.geometry.Offset(width * .05f, 0f)) } }
        settle(); assertEquals("nothing on the way", 0, did.size)
        rule.onAllNodes(hasContentDescription("Desk")).onFirst().performTouchInput { up() }; settle()
        val act = did.single().single()
        val to = (act.args[2] as dev.omalauncher.widgets.lang.Num).v
        assertTrue("$to", act.name == "house" && to in 50.0..90.0 && to % 5 == 0.0)
    }

    /** Lets frames pass by hand, because something that moves is never idle. */
    private fun frames(ms: Int) = repeat(ms / 16) { androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications(); rule.mainClock.advanceTimeByFrame(); shadowOf(android.os.Looper.getMainLooper()).idle(); Thread.sleep(3) }
    private class Counted(val live: LiveTile) { val moments = CopyOnWriteArrayList<Double>() }
    private var motion by mutableStateOf(true)
    /** A tile that may move or not, and the moments its drawing was worked out for. */
    private fun moving(body: String): Counted {
        val it = Counted(still(body)); val place = com.ryderdavid.pilauncher.tiles.Place(280.0, 300.0, "large", emptyMap())
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Default).launch { it.live.follow(kotlinx.coroutines.flow.flowOf(place)) }
        until("the tile") { it.live.shown.value.picture != null }
        rule.mainClock.autoAdvance = false
        rule.setContent { InFrame(Frame("cover", 296, 600, false, 1f)) { androidx.compose.runtime.CompositionLocalProvider(com.ryderdavid.pilauncher.tiles.LocalMotion provides motion) {
            it.live.shown.collectAsState().value.picture?.let { p -> com.ryderdavid.pilauncher.tiles.TilePicture(p, com.ryderdavid.pilauncher.tiles.TileUse({ c, w, h, t -> it.moments += t; it.live.strokes(c, w, h, t) }, { tap, given -> it.live.touch(tap, given); true })) }
        } } }
        frames(100)
        return it
    }

    @Test fun `Glide`() {
        val tile = moving("state wide = false\nonTap: wide = !wide\nColumn { Box { width: wide ? 200 : 40; height: 60; says: \"bar\"; animate width: 0.5 } }")
        fun wide() = rule.onAllNodes(hasContentDescription("bar"), useUnmergedTree = true).onFirst().fetchSemanticsNode().size.width / 1.5f
        assertEquals(40f, wide(), 1f)
        val before = tile.live.shown.value.picture
        rule.onAllNodes(hasClickAction()).onFirst().performClick()
        until("the new picture") { rule.mainClock.advanceTimeByFrame(); tile.live.shown.value.picture !== before }
        val after = tile.live.shown.value.picture
        val seen = List(8) { frames(80); wide() }
        assertTrue("$seen", seen.any { it > 60 && it < 180 } && seen.zipWithNext().all { (a, b) -> b >= a }); assertEquals(200f, seen.last(), 1f)
        assertTrue("worked out once", tile.live.shown.value.picture === after)
    }

    @Test fun `A moving drawing`() {
        val tile = moving("Text { text: \"still\" }\nCanvas { height: 40; circle(20 + time * 10, 20, 5) }\nCanvas { height: 40; circle(5, 5, 5) }")
        val whole = tile.live.shown.value.picture
        val from = tile.moments.size
        frames(1_600)
        assertTrue("no more than thirty a second", tile.moments.size - from <= 60)
        until("many moments") { frames(32); tile.moments.size > from + 15 }
        val seen = tile.moments.drop(from)
        assertTrue("time goes on", seen.zipWithNext().all { (a, b) -> b > a })
        assertTrue("the rest isn't worked out again", tile.live.shown.value.picture === whole)
    }

    @Test fun `Movement out of sight`() {
        val tile = moving("Canvas { height: 40; circle(20 + time * 10, 20, 5) }")
        frames(500); motion = false; frames(100)
        val then = tile.moments.size; val moment = tile.moments.last()
        frames(1_000); assertEquals(then, tile.moments.size)
        motion = true; until("the next moments") { frames(32); tile.moments.size > then + 2 }
        assertTrue("it goes on from there, not from the start", tile.moments[then] - moment in 0.0.rangeUntil(.6))
    }

    @Test fun `Animations are off`() {
        android.provider.Settings.Global.putFloat(app.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        val live = still("state wide = false\nonTap: wide = !wide\nColumn { Box { width: wide ? 200 : 40; height: 60; says: \"bar\"; animate width: 5 } }\nCanvas { height: 40; circle(20 + time * 10, 20, 5) }")
        rule.setContent { InFrame(Frame("cover", 296, 600, false, 1f)) { Host(live, Size.Large) } }
        hear("bar"); settle()
        rule.onAllNodes(hasClickAction()).onFirst().performClick(); settle()
        assertEquals("there at once", 200f, rule.onAllNodes(hasContentDescription("bar"), useUnmergedTree = true).onFirst().fetchSemanticsNode().size.width / 1.5f, 1f)
        rule.waitForIdle()
    }

    // ---- By asking ----

    @Test fun `The owner wants it small`() {
        val small = "says: \"Tiny\"\nText { text: \"as small as I like\"; fontSize: 9 }"
        val checked = finish("the check") { Checker(TestStage(), app.parts.tiles.feeds) { Looks(352, false, 1f) }.check(Draft("d", "large", "tile \"Tiny\" {\n$small\n}")) }
        assertEquals("nothing that forbids it", emptyList<String>(), checked.errors)
        assertTrue("Pi hears of it once", checked.notes.single().contains("9 sp"))
        start(); ask("Tiny text please")
        move { it.copy(status = "ready", draft = draft("Tiny", small)) }; see("as small as I like"); tap("Keep it")
        until("the tile") { app.parts.widgets.all.value.lastOrNull()?.tile?.name == "Tiny" }; see("as small as I like")
    }

    @Test fun `the pages for making, in light and dark`() {
        val good = MadeDraft("d1", "Sky", "large", sky, "Tonight's hours, with the rain as bars")
        val pages = mapOf<String, @Composable () -> Unit>(
            "make-first" to { MakePage(Making("m", "Tonight's sky for astrophotography, with cloud and when it gets dark", step = "trying", tries = 1), null, false, MakeActions(), {}, {}) { _, _ -> } },
            "make-ready" to { MakePage(Making("m", "Make the rain easier to see", tile = "t", status = "ready", tries = 2, said = "The rain has its own bars now.", draft = good), "Sky", false, MakeActions(), {}, {}) { d, m -> TileHost(d.name, app.parts.makings.live(Making("m", ""), d), Size.Large, m, { null }, { "1205" }, { true }, {}) } },
            "make-script" to { MakePage(Making("m", "My open work next to the news", status = "script", tries = 1, scripts = listOf(ShownScript("open-work", 300, "#!/usr/bin/env python3\nimport json, subprocess\nout = subprocess.run([\"git\", \"status\", \"--short\"], capture_output=True, text=True).stdout\nprint(json.dumps({\"open\": len(out.splitlines())}))"))), null, false, MakeActions(), {}, {}) { _, _ -> } },
            "make-stuck" to { MakePage(Making("m", "How full is my fridge?", status = "stuck", tries = 6, said = "Nothing on your phone or Mac knows how full the fridge is."), null, false, MakeActions(), {}, {}) { _, _ -> } },
            "make-versions" to { VersionsPage("Sky", KnownTile("t", "Sky", "large", "", 2, listOf(Version(2, "Sky", "Make the rain easier to see", "The rain has its own bars", 1_000), Version(1, "Sky", "", "As it came with the app", 1_000))), 90_000_000, false, {}, {}, {}) },
        )
        web.sky(); app.parts
        var page by mutableStateOf("make-first"); var frame by mutableStateOf(Frame("cover", 444, 900, false, 1f))
        rule.setContent { key(page, frame) { InFrame(frame) { pages.getValue(page)() } } }
        for (name in pages.keys) for (f in listOf(Frame("cover", 444, 900, false, 1f), Frame("cover", 444, 900, true, 1f), Frame("narrow", 360, 640, false, 2f))) { page = name; frame = f; settle(); if (name == "make-ready") hear("Clear, 52 degrees"); settle(); rule.photograph(name, f); rule.checkReadable(name, f) { "git" in it || "import" in it } }
    }

    private fun type(words: String) { rule.onAllNodes(hasSetTextAction()).onLast().performTextInput(words); rule.waitForIdle() }
    private fun draft(name: String, body: String, line: String = "") = MadeDraft("d-${body.hashCode()}", name, "large", "tile \"$name\" {\n size: large\n$body\n}", line)
    private val making get() = mac.makings.values.single { it.open }
    private fun move(how: (Making) -> Making) { making.let { mac.makings[it.id] = how(it) } }
    private fun hold(name: String) { rule.onAllNodes(hasText(name)).onFirst().performScrollTo().performTouchInput { longClick() }; rule.waitForIdle() }
    private fun ask(words: String) {
        rule.onAllNodes(hasContentDescription("Add a widget")).onFirst().performScrollTo().performClick(); rule.waitForIdle(); see("New widget"); tap("Tiles")
        type(words); see("You see it before you keep it"); tap("Large"); tap("Make it"); see("Pi is writing the first draft")
        until("the Mac to hear it") { mac.makings.isNotEmpty() }
    }

    @Test fun `asked, looked at and kept`() {
        start(); ask("Show me my parcels")
        assertEquals("Show me my parcels" to "large", making.words to making.size)
        move { it.copy(step = "trying", tries = 1) }; see("Your phone is trying the first draft")
        move { it.copy(status = "ready", tries = 1, said = "It shows two parcels.", draft = draft("Parcels", "Text { text: \"2 parcels v1\" }")) }
        see("It shows two parcels."); see("2 parcels v1")
        // Different, please.
        type("Say when they come"); rule.onAllNodes(hasContentDescription("Send")).onFirst().performClick()
        until("the words") { making.words == "Say when they come" }
        move { it.copy(status = "ready", said = "Now with days.", draft = draft("Parcels", "Text { text: \"Thursday v1\" }")) }
        see("Thursday v1"); tap("Keep it")
        until("the tile on the page") { app.parts.widgets.all.value.lastOrNull()?.let { it.tile?.name == "Parcels" && it.size == Size.Large } == true }
        see("Thursday v1"); assertFalse(shown("Say when they come"))
    }

    @Test fun `gone and back while Pi works`() {
        start(); ask("Show me my parcels")
        rule.onAllNodes(hasContentDescription("Back")).onFirst().performClick(); rule.waitForIdle(); see("lights on")
        see("Show me my parcels"); see("Pi is writing the first draft")
        move { it.copy(status = "ready", said = "Two.", draft = draft("Parcels", "Text { text: \"2 parcels\" }")) }
        passTime(6_000); see("Ready to look at"); tap("Show me my parcels"); see("2 parcels"); see("Keep it")
    }

    @Test fun `a script waits for a yes`() {
        start(); ask("Open work, with the news")
        move { it.copy(status = "script", scripts = listOf(ShownScript("open-work", 60, "#!/bin/sh\ngit status"))) }
        see("Pi wants to run a script on your Mac"); see("git status"); tap("Run it")
        until("the yes") { mac.asked.any { (path, body) -> path.endsWith("/script") && body["yes"].toString() == "true" } }
        see("Pi is writing")
    }

    @Test fun `stuck, and then carrying on`() {
        start(); ask("How full is my fridge?")
        move { it.copy(status = "stuck", said = "Nothing here knows how full the fridge is.") }
        see("Nothing here knows how full the fridge is."); assertFalse(shown("Keep it")); tap("Let Pi carry on")
        until("the go") { mac.asked.any { (path, body) -> path.endsWith("/tell") && body["text"].toString() == "null" } }
        move { it.copy(status = "stuck", said = "Still nothing.") }; see("Still nothing."); tap("Drop it")
        until("the drop") { mac.makings.values.single().status == "dropped" }
        see("lights on")
    }

    @Test fun `words that couldn't be sent stay`() {
        start()
        rule.onAllNodes(hasContentDescription("Add a widget")).onFirst().performScrollTo().performClick(); rule.waitForIdle(); tap("Tiles"); type("Show me my parcels")
        mac.offline = true; tap("Make it"); see("Your words are kept here")
        mac.offline = false; tap("Try again"); see("Pi is writing the first draft"); assertEquals("Show me my parcels", making.words)
    }

    @Test fun `changed by asking, undone, and an earlier one put back`() {
        val old = "Text { text: \"parcels v1\" }"
        start("Parcels" to old)
        val id = app.parts.widgets.all.value.single().tile!!.id
        mac.tiles[id] = KnownTile(id, "Parcels", "large", app.parts.tiles.all.value.getValue(id).text, 1, listOf(Version(1, "Parcels", "Show me my parcels", at = 1)))
        see("parcels v1"); hold("parcels v1"); tap("Change it by asking"); see("It stays as it is until you keep the new one")
        type("Bigger"); rule.onAllNodes(hasContentDescription("Send")).onFirst().performClick(); see("Pi is changing it")
        until("the Mac to hear it") { mac.makings.isNotEmpty() }
        assertEquals(id, making.tile)
        assertTrue("the tile goes along", "parcels v1" in mac.asked.last { it.first.startsWith("PUT") }.second.toString())
        move { it.copy(status = "ready", said = "Bigger now.", draft = draft("Parcels", "Text { text: \"parcels v2\"; style: title }")) }
        see("parcels v2"); assertTrue("not before it is kept", "v1" in app.parts.tiles.all.value.getValue(id).text)
        tap("Keep it"); see("Changed Parcels"); see("parcels v2")
        assertEquals("in its own place", 1, app.parts.widgets.all.value.size)
        hold("parcels v2"); tap("Earlier versions"); see("Bigger"); see("On your page now"); see("Show me my parcels"); tap("Put this back")
        until("the first one") { "v1" in app.parts.tiles.all.value.getValue(id).text }
        // Undo asks the Mac, and shows what the Mac then has.
        mac.control.backs["chg-1"] = { mac.tiles[id] = mac.tiles.getValue(id).let { it.copy(version = 2, text = it.text.replace("v1", "v2")) } }
        tap("Undo"); until("the second one again") { "v2" in app.parts.tiles.all.value.getValue(id).text }
    }

    @Test fun `a border that is only a colour`() {
        val edges = "Row { gap: 10\nBox { size: 40; border: red; says: \"colour\" }\nBox { size: 40; border: 2; borderColor: red; says: \"both\" }\nBox { size: 40; border: transparent; says: \"none\" } }"
        rule.setContent { InFrame(Frame("cover", 296, 600, false, 1f)) { Host(still(edges), Size.Large) } }
        hear("both"); settle()
        val whole = android.graphics.Bitmap.createBitmap(1000, 1400, android.graphics.Bitmap.Config.ARGB_8888)
        rule.runOnIdle { (rule.onAllNodes(hasContentDescription("both"), useUnmergedTree = true).onFirst().fetchSemanticsNode().root as androidx.compose.ui.platform.ViewRootForTest).view.draw(android.graphics.Canvas(whole)) }
        fun red(name: String): Boolean = rule.onAllNodes(hasContentDescription(name), useUnmergedTree = true).onFirst().fetchSemanticsNode().boundsInRoot.let { b -> whole.getPixel(b.center.x.toInt(), b.top.toInt() + 1).let { android.graphics.Color.red(it) > android.graphics.Color.blue(it) + 60 } }
        assertEquals(listOf(true, true, false), listOf(red("colour"), red("both"), red("none")))
    }

    // ---- A page of its own ----

    private val pond = "size: page\nsays: \"The pond\"\nColumn { justify: spaceBetween; Text { text: \"seven fish\" }\nText { text: \"\${tileSize} \${tileHeight > 400}\" }\nText { text: \"the bottom\"; says: \"the bottom\" } }"
    private fun spot(text: String) = rule.onAllNodesWithText(text).onFirst().fetchSemanticsNode().boundsInRoot

    @Test fun `Open a page`() {
        start(); ask("My pond")
        move { it.copy(status = "ready", draft = draft("Pond", pond).copy(size = "page", text = "tile \"Pond\" {\n$pond\n}")) }; see("seven fish"); tap("Keep it")
        until("the page in the row") { rule.waitForIdle(); rule.onAllNodes(hasText("Pond") and hasClickAction()).fetchSemanticsNodes().isNotEmpty() }
        see("seven fish"); see("page true"); assertFalse("not on House too", shown("lights on"))
        // From the row to the bar.
        assertTrue("${spot("seven fish")}", spot("seven fish").top < spot("Pond").bottom + 80); // The line that says "Added" stands between them for a moment.
        assertTrue("${spot("the bottom")} ${spot("Ask or open anything")}", spot("the bottom").bottom > spot("Ask or open anything").top - 400)
        tap("House"); see("lights on"); assertFalse(shown("seven fish")); tap("Pond"); see("seven fish")
    }

    @Test fun `More than fits on a page`() {
        start("Pond" to "size: page\nColumn { for i in range(60) { Text { text: \"fish \${i}\" } } }", size = Size.Page); tap("Pond"); see("fish 0")
        assertTrue(spot("fish 59").top >= spot("Ask or open anything").top || spot("fish 59").isEmpty); rule.onAllNodesWithText("fish 59").onFirst().performScrollTo(); assertTrue(spot("fish 59").bottom < spot("Ask or open anything").top)
    }

    @Test fun `Change a page`() {
        start("Pond" to pond, size = Size.Page); tap("Pond"); see("seven fish"); hold("seven fish"); see("Change it by asking"); see("Earlier versions"); assertFalse("it has no neighbours", shown("Move up"))
        tap("Large"); see("lights on"); see("seven fish"); assertEquals(Size.Large, app.parts.widgets.all.value.single().size)
    }

    @Test fun `Remove a page`() {
        start("Pond" to pond, size = Size.Page); tap("Pond"); see("seven fish"); hold("seven fish"); tap("Remove"); see("lights on"); assertFalse(shown("Pond"))
        tap("Undo"); see("Pond"); tap("Pond"); see("seven fish")
    }

    @Test fun `A picture in an answer`() {
        val png = java.io.ByteArrayOutputStream().also { android.graphics.Bitmap.createBitmap(40, 20, android.graphics.Bitmap.Config.ARGB_8888).compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        val address = "data:image/png;base64," + android.util.Base64.encodeToString(png, android.util.Base64.NO_WRAP)
        app.parts; val asked = web.asked.size
        val picture = finish("the picture") { app.parts.tiles.feeds.picture(address) }!!
        assertEquals(40 to 20, picture.width to picture.height); assertEquals(asked, web.asked.size)
        assertTrue("kept for the next time", picture === finish("the same") { app.parts.tiles.feeds.picture(address) })
        assertEquals(null, finish("none") { app.parts.tiles.feeds.picture("data:image/png;base64,AAAA") })
    }

    // ---- What the owner puts in ----

    private fun packing(v: Int, more: String = "") = "state items = [] persist\nstate open = false\nsays: \"Packing\"\nColumn { Text { text: \"v$v has \${len(items)}\" }\nfor i in items { Text { text: \"\${i.name}$more\" } }\nInput { placeholder: \"Add\"; clear: true; onSubmit: { items = items + [{name: value}]; open = true } } }"
    private fun put(words: String) { until("the field") { rule.waitForIdle(); rule.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isNotEmpty() }
        rule.onAllNodes(hasSetTextAction()).onFirst().performScrollTo().performTextInput(words); rule.waitForIdle(); rule.onAllNodes(hasContentDescription("Send")).onFirst().performClick()
        until("$words in the list") { rule.waitForIdle(); rule.onAllNodes(hasText(words) and hasSetTextAction().not()).fetchSemanticsNodes().isNotEmpty() } }
    /** The tiles as a new start of the app finds them. */
    private fun again() = com.ryderdavid.pilauncher.tiles.Tiles(app, java.io.File(app.noBackupFilesDir, "tiles"), app.parts.tiles.feeds)
    private fun words(live: LiveTile): List<String> {
        val place = com.ryderdavid.pilauncher.tiles.Place(352.0, 360.0, "large", emptyMap())
        val picture = finish("the tile") { kotlinx.coroutines.coroutineScope { val work = launch { live.follow(kotlinx.coroutines.flow.flowOf(place)) }; live.shown.first { it.picture != null || it.problem != null }.also { work.cancel() } } }
        fun all(parts: List<com.ryderdavid.pilauncher.tiles.Part>): List<String> = parts.flatMap { listOfNotNull(it.props["text"]?.toString()) + all(it.parts) }
        return all(picture.picture!!.parts)
    }
    private fun known(id: String) { mac.tiles[id] = KnownTile(id, "Packing", "large", app.parts.tiles.all.value.getValue(id).text, 1, listOf(Version(1, "Packing", "A packing list", at = 1))) }
    private fun change(words: String) { hold(rule.onAllNodesWithText("has", substring = true).onFirst().fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsProperties.Text].first().text); tap("Change it by asking"); type(words); rule.onAllNodes(hasContentDescription("Send")).onLast().performClick(); until("the Mac to hear it") { mac.makings.values.any { it.words == words } } }

    @Test fun `A list after a restart`() {
        start("Packing" to packing(1)); put("socks"); put("a map"); see("v1 has 2")
        val id = app.parts.widgets.all.value.single().tile!!.id
        val after = again()
        assertEquals("only what is marked", setOf("items"), after.held(id).keys)
        assertEquals(listOf("v1 has 2", "socks", "a map"), words(after.live(after.all.value.getValue(id))))
    }

    @Test fun `A list in a changed tile`() {
        start("Packing" to packing(1)); put("socks")
        val id = app.parts.widgets.all.value.single().tile!!.id; known(id)
        change("Bigger"); move { it.copy(status = "ready", draft = draft("Packing", packing(2))) }
        see("v2 has 1"); see("socks"); tap("Keep it"); see("Changed Packing"); see("v2 has 1"); see("socks")
        // A version without a place for it loses nothing either.
        app.parts.tiles.keep("Packing", "tile \"Packing\" {\nstate n = 0 persist\nColumn { Text { text: \"no list has \${n}\" }\nButton { text: \"one more\"; onTap: n = n + 1 } }\n}", id); see("no list has 0"); tap("one more"); see("no list has 1")
        app.parts.tiles.keep("Packing", "tile \"Packing\" {\n${packing(1)}\n}", id); see("v1 has 1"); see("socks")
    }

    @Test fun `Kept values that don't fit`() {
        start("Packing" to packing(1)); put("socks")
        val id = app.parts.widgets.all.value.single().tile!!.id
        app.parts.tiles.keep("Packing", "tile \"Packing\" {\nstate items = 5 persist\nText { text: \"count \${items + 1}\" }\n}", id); see("count 6")
        java.io.File(app.noBackupFilesDir, "tiles/$id.held").writeText("{ broken"); assertEquals(emptyMap<String, Any>(), again().held(id))
    }

    @Test fun `A tile with a list is removed`() {
        start("Packing" to packing(1)); put("socks")
        val id = app.parts.widgets.all.value.single().tile!!.id; val file = java.io.File(app.noBackupFilesDir, "tiles/$id.held"); assertTrue(file.exists())
        hold("socks"); tap("Remove"); see("Widget removed"); tap("Undo"); see("socks")
        hold("socks"); tap("Remove"); until("it to go for good", 60_000) { passTime(5_000); app.parts.tiles.all.value.isEmpty() }
        assertFalse(file.exists()); assertTrue(again().held(id).isEmpty())
    }

    @Test fun `Add to a draft`() {
        start(); ask("A packing list"); move { it.copy(status = "ready", draft = draft("Packing", packing(1))) }; see("v1 has 0"); put("socks")
        // It stays through the next draft too.
        type("Bigger"); rule.onAllNodes(hasContentDescription("Send")).onLast().performClick(); until("the words") { making.words == "Bigger" }
        move { it.copy(status = "ready", draft = draft("Packing", packing(2))) }; see("v2 has 1"); see("socks"); tap("Keep it")
        until("the tile on the page") { app.parts.widgets.all.value.any { it.tile?.name == "Packing" } }; see("v2 has 1"); see("socks")
        assertEquals(setOf("items"), again().held("tile-1").keys)
    }

    @Test fun `Drop a draft with a list`() {
        start("Packing" to packing(1)); put("socks")
        val id = app.parts.widgets.all.value.single().tile!!.id; known(id)
        change("Bigger"); move { it.copy(status = "ready", draft = draft("Packing", packing(2))) }; see("v2 has 1"); put("a map"); see("v2 has 2")
        tap("Drop it"); see("v1 has 1"); assertFalse(shown("a map")); assertEquals(listOf("v1 has 1", "socks"), again().let { words(it.live(it.all.value.getValue(id))) })
    }

    @Test fun `Remove a tile`() {
        start("Parcels" to "Text { text: \"parcels v1\" }", "Other" to "Text { text: \"other\" }")
        val id = app.parts.widgets.all.value.first().tile!!.id
        mac.tiles[id] = KnownTile(id, "Parcels", "large", app.parts.tiles.all.value.getValue(id).text, 1, listOf(Version(1, "Parcels", "Show me my parcels", at = 1)))
        see("parcels v1"); hold("parcels v1"); tap("Remove"); see("Widget removed"); assertFalse(shown("parcels v1"))
        tap("Undo"); see("parcels v1")
        assertEquals("in its place", listOf("Parcels", "Other"), app.parts.widgets.all.value.map { it.tile!!.name })
        assertTrue("the Mac has all of it still", id in mac.tiles.keys && mac.asked.none { it.first.startsWith("DELETE") })
        app.parts.widgets.remove(app.parts.widgets.all.value.first().key)
        until("it to go for good", 60_000) { passTime(5_000); id !in mac.tiles.keys && id !in app.parts.tiles.all.value }
    }
}
