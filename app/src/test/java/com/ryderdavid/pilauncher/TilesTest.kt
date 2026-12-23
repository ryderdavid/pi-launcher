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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import com.ryderdavid.pilauncher.tiles.Act
import com.ryderdavid.pilauncher.tiles.KeptTile
import com.ryderdavid.pilauncher.tiles.LiveTile
import com.ryderdavid.pilauncher.tiles.TileHost
import com.ryderdavid.pilauncher.tiles.Whereabouts
import com.ryderdavid.pilauncher.ui.Ink
import com.ryderdavid.pilauncher.widgets.Size
import com.ryderdavid.pilauncher.widgets.TilePlace
import dev.omalauncher.widgets.lang.SourceKind
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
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

    @Composable private fun Host(live: LiveTile, size: Size, does: (List<Act>) -> Unit = {}) = TileHost("Tile", live, size, picture = { null }, clock = { "1205" }, perform = does, allow = {})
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
}
