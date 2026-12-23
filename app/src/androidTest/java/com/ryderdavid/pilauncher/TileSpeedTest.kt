package com.ryderdavid.pilauncher

import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import com.ryderdavid.pilauncher.tiles.Part
import com.ryderdavid.pilauncher.tiles.Place
import com.ryderdavid.pilauncher.tiles.Tile
import com.ryderdavid.pilauncher.tiles.TileFault
import dev.omalauncher.widgets.lang.Compiler
import dev.omalauncher.widgets.lang.Json
import dev.omalauncher.widgets.lang.SourceKind
import org.junit.Assert.assertTrue
import org.junit.Test

/** How long tiles take to work out on a real phone. The step limit in Tile.LIMIT comes from here; see D3 in the design. */
class TileSpeedTest {
    private val place = Place(340.0, 300.0, "large", emptyMap())
    private fun ms(work: () -> Unit): Double { val from = System.nanoTime(); work(); return (System.nanoTime() - from) / 1e6 }
    private fun say(line: String) { Log.i("TileSpeed", line) }
    private fun sky(start: Long): String {
        val hours = (0 until 48).joinToString(",") { """{"at": ${start + it * 3600}, "temp": ${50 + 10 * Math.sin(it / 4.0)}, "chance": ${if (it in 5..9) 60 else 0}}""" }
        val days = (0 until 7).joinToString(",") { val day = start - 40_000 + it * 86_400; """{"at": $day, "high": ${60 + it}, "low": ${40 + it}, "chance": 20, "words": "Clear", "sunrise": ${day + 24_000}, "sunset": ${day + 60_000}}""" }
        return """{"allowed": true, "there": true, "at": $start, "units": {"wind": "mph"}, "now": {"temp": 51.6, "feels": 44, "wind": 12, "humidity": 40, "words": "Clear"}, "hours": [$hours], "days": [$days]}"""
    }
    private fun canvases(parts: List<Part>): List<Tile.Canvas> = parts.flatMap { listOfNotNull(it.canvas) + canvases(it.parts) }

    @Test fun howLongATileTakes() {
        val text = InstrumentationRegistry.getInstrumentation().targetContext.assets.open("tiles/sky.tile").reader().readText()
        val start = 1_795_900_000L
        lateinit var tile: Tile
        say("sky: compile, first %.1f ms".format(ms { tile = Tile(Compiler.compile(text)) }))
        tile.put(tile.program.sources.first { it.kind == SourceKind.CLOCK }, Json.parse("""{"time": $start}"""))
        tile.put(tile.program.sources.first { it.kind == SourceKind.SKY }, Json.parse(sky(start)))
        val whole = { canvases(tile.work(place).parts).forEach { it.work(300.0, 96.0) } }
        say("sky: work, first %.1f ms".format(ms { whole() }))
        val later = List(60) { tile.put(tile.program.sources.first { it.kind == SourceKind.CLOCK }, Json.parse("""{"time": ${start + it}}""")); ms { whole() } }
        say("sky: work, 2nd to 10th %.1f ms, 50th on %.1f ms".format(later.take(9).average(), later.drop(50).average()))

        // Different kinds of work, each at the limit, as a tile that is written badly would be.
        val heavy = mapOf(
            "numbers" to "sum(range(m).map(a => sum(range(1000).map(b => a * b + 1))))",
            "text" to "len(range(m).map(a => join(range(1000).map(b => \"\${a}-\${b}\"), \",\")))",
            "sorting" to "len(range(m).map(a => range(1000).sortBy(b => hash(a, b))))",
            "records" to "len(range(m).map(a => range(1000).map(b => {id: b, name: \"n\${b}\", next: {a: a}}).filter(x => x.id % 2 == 0)))",
            "dates" to "len(range(m).map(a => range(1000).map(b => fmtTime(a * 1000 + b, \"HHmm\"))))",
        )
        for ((name, code) in heavy) {
            val times = ArrayList<Double>()
            var steps = 0
            repeat(6) { round ->
                val one = Tile(Compiler.compile("tile \"t\" {\nstate m = 1\nonTap: m = ${ROWS}\nText { text: $code }\n}"), Int.MAX_VALUE)
                one.touch(one.work(place).tap!!, 0.0, 0.0)
                times += ms { steps = one.work(place).steps }
            }
            say("$name: $steps steps, first %.0f ms, sixth %.0f ms, so %.0f and %.0f steps a ms".format(times.first(), times.last(), steps / times.first(), steps / times.last()))
        }
        val stopped = ms { runCatching { Tile(Compiler.compile("tile \"t\" { Text { text: ${heavy.getValue("records").replace("(m)", "(1000)")} } }")).work(place) }.exceptionOrNull().let { assertTrue("$it", it is TileFault) } }
        say("a runaway stops after %.0f ms at %d steps".format(stopped, Tile.LIMIT))
    }

    private companion object { const val ROWS = 20 }
}
