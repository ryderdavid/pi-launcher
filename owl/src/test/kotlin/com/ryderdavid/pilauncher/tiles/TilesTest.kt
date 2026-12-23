package com.ryderdavid.pilauncher.tiles

import dev.omalauncher.widgets.lang.Compiler
import dev.omalauncher.widgets.lang.Json
import dev.omalauncher.widgets.lang.Null
import dev.omalauncher.widgets.lang.Num
import dev.omalauncher.widgets.lang.Obj
import dev.omalauncher.widgets.lang.SourceKind
import dev.omalauncher.widgets.lang.Str
import dev.omalauncher.widgets.lang.num
import dev.omalauncher.widgets.lang.text
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File

/** Tiles at work: data in, a plain picture out. */
class TilesTest {
    private val place = Place(340.0, 300.0, "large", mapOf("accent" to 0xff1560e8.toInt()))
    private fun tile(body: String, limit: Int = Tile.LIMIT) = Tile(Compiler.compile("tile \"t\" {\n$body\n}"), limit)
    private fun Tile.put(kind: SourceKind, json: String) = put(program.sources.first { it.kind == kind }, Json.parse(json))
    private fun words(parts: List<Part>): List<String> = parts.flatMap { listOfNotNull(it.props["text"]?.text()) + words(it.parts) }
    private fun fault(work: () -> Unit): TileFault { try { work() } catch (e: TileFault) { return e }; fail("expected a fault"); throw IllegalStateException() }

    private val start = 1_795_900_000L
    /** Two days from a made-up place. [without] leaves a field of the present out. */
    private fun sky(at: Long = start, without: String? = null): String {
        val hours = (0 until 48).joinToString(",") { """{"at": ${start + it * 3600}, "temp": ${50 + 10 * Math.sin(it / 4.0)}, "chance": ${if (it in 5..9) 60 else 0}}""" }
        val days = (0 until 7).joinToString(",") { val day = start - 40_000 + it * 86_400; """{"at": $day, "high": ${60 + it}, "low": ${40 + it}, "chance": 20, "words": "Clear", "sunrise": ${day + 24_000}, "sunset": ${day + 60_000}}""" }
        val now = listOf("temp" to "51.6", "feels" to "44", "wind" to "12", "humidity" to "40", "words" to "\"Clear\"").filter { it.first != without }.joinToString(",") { "\"${it.first}\": ${it.second}" }
        return """{"allowed": true, "there": true, "at": $at, "units": {"wind": "mph"}, "now": {$now}, "hours": [$hours], "days": [$days]}"""
    }
    private fun skyTile() = Tile(Compiler.compile(File("../app/src/main/assets/tiles/sky.tile").readText())).also { it.put(SourceKind.CLOCK, """{"time": $start}""") }

    @Test fun `the sky tile in every state`() {
        val tile = skyTile()
        assertEquals("nothing came yet", "The sky, nothing yet", tile.work(place).says)
        tile.put(SourceKind.SKY, """{"allowed": false, "there": false}""")
        assertEquals("The sky, waiting for your location", tile.work(place).says)
        tile.put(SourceKind.SKY, sky())
        val picture = tile.work(place)
        assertEquals("Clear, 52 degrees, high 60, low 40", picture.says)
        assertTrue(words(picture.parts).toString(), words(picture.parts).containsAll(listOf("52°", "Clear", "feels 44°, wind 12 mph, 40% humid, 20% rain")))
        fun find(parts: List<Part>): Part? = parts.firstNotNullOfOrNull { if (it.kind == "Canvas") it else find(it.parts) }
        val strokes = find(picture.parts)!!.canvas!!.work(300.0, 96.0)
        assertEquals("one night, five bars of rain, the curve, now, four hours", listOf(6, 1, 1, 4), listOf("rect", "path", "circle", "text").map { op -> strokes.count { it.op == op } })
        val curve = (strokes.first { it.op == "path" }.args[0] as dev.omalauncher.widgets.lang.Lst).items.map { it as dev.omalauncher.widgets.lang.Lst }
        assertEquals(listOf(0.0, 300.0), listOf(curve.first().items[0].num(), curve.last().items[0].num()))
        println("steps: the sky ${picture.steps}")
    }

    @Test fun `One value missing`() {
        val tile = skyTile()
        tile.put(SourceKind.SKY, sky(without = "wind"))
        val said = words(tile.work(place).parts).joinToString(" ")
        assertTrue(said, "wind" !in said && "40% humid" in said && "0 mph" !in said)
    }

    @Test fun `old data says how old it is`() {
        val tile = skyTile()
        tile.put(SourceKind.SKY, sky(at = start - 3 * 3600))
        assertTrue("From 3h ago" in words(tile.work(place).parts))
        tile.put(SourceKind.SKY, sky())
        assertTrue(words(tile.work(place).parts).none { it.startsWith("From") })
    }

    @Test fun `Too much work`() {
        val tile = tile("state n = 1\nonTap: n = 1000\nText { text: sum(range(n).map(a => sum(range(n).map(b => a * b)))) }")
        assertNotNull(tile.work(place))
        tile.touch(tile.work(place).tap!!, 0.0, 0.0)
        val fault = fault { tile.work(place) }
        assertTrue(fault.message!!, "too much work" in fault.message!!)
        assertNotNull("it says where", fault.pos)
        assertTrue("a loop of parts counts too", "more than 500 parts" in fault { tile("for i in range(900) { Text { text: i } }").work(place) }.message!!)
        val drawing = tile("Canvas { for i in range(1000) { for j in range(1000) { circle(i, j, 1) } } }").work(place)
        assertTrue("and one of strokes", "strokes" in fault { drawing.parts.single().canvas!!.work(10.0, 10.0) }.message!!)
    }

    @Test fun `a touch changes the tile and asks things of the launcher`() {
        val tile = tile("state open = false\nstate last = null\nColumn { for name, i in [\"Desk\", \"Hall\"] { Text { text: name; onTap: { open = !open; last = name; house(\"light.\" + lower(name)); if open { ask(\"x\${i}\") } } } }\nText { text: last ?? \"none\"; visible: open } }")
        val before = tile.work(place)
        assertEquals(listOf("Desk", "Hall"), words(before.parts))
        val done = tile.touch(before.parts[0].parts[1].tap!!, 3.0, 4.0)
        assertEquals("a state set in a touch counts at once", listOf(Act("house", listOf(Str("light.hall"))), Act("ask", listOf(Str("x1")))), done)
        assertEquals(listOf("Desk", "Hall", "Hall"), words(tile.work(place).parts))
    }

    @Test fun `a part is the same part when others come and go`() {
        val tile = tile("state more = false\nstate said = \"\"\nonTap: more = !more\ncomponent Line(a) { Text { text: a } }\nColumn {\nif more { Text { text: \"new\" } }\nfor x in (more ? [\"c\", \"a\", \"b\"] : [\"a\", \"b\"]) key x { Line { a: x } }\nInput { onSubmit: said = value }\nText { text: said } }")
        fun keys(p: Picture) = p.parts.single().parts.associate { (it.props["text"]?.text() ?: it.kind) to it.key }
        val before = tile.work(place); tile.touch(before.tap!!, 0.0, 0.0); val after = tile.work(place)
        for (name in listOf("a", "b", "Input")) assertEquals(name, keys(before)[name], keys(after)[name])
        assertEquals("and no two are the same", 6, keys(after).values.toSet().size)
        tile.touch(after.parts.single().parts.first { it.kind == "Input" }.submit!!, listOf(Str("hello")))
        assertEquals("hello", words(tile.work(place).parts).last())
    }

    @Test fun `a drawing at another moment`() {
        val canvas = tile("Canvas { circle(time * 10, 0, 1) }").work(place).parts.single().canvas!!
        assertTrue(canvas.moves)
        assertEquals(listOf(5.0, 20.0), listOf(canvas.work(10.0, 10.0, .5), canvas.work(10.0, 10.0)).map { it.single().args[0].num() })
    }

    @Test fun `components, loops and places`() {
        val tile = tile("let k = 2\ncomponent Pair(a, b = k * 5) { Text { text: \"\${a}:\${b}\" } }\nRow { for x in [1, 5] { Pair { a: x; weight: 1 } }\nPair { a: 7; b: 9 } }\nText { text: \"\${tileSize} \${tileWidth}\" }")
        val picture = tile.work(place)
        assertEquals(listOf("1:10", "5:10", "7:9", "large 308"), words(picture.parts))
        assertEquals(listOf("Box", "Box", "Text"), picture.parts[0].parts.map { it.kind })
        assertEquals("the same tile in another place", "small 128", words(tile.work(place.copy(width = 160.0, size = "small")).parts).last())
    }

    @Test fun `an address waits until all of it is known`() {
        val tile = tile("source who = http(\"https://a.test/me\") json\nsource more = http(\"https://a.test/of/\${enc(who.data.id)}\", {Authorization: \"Bearer x\"}) json\nText { text: more.data.name ?? \"…\" }")
        val (who, more) = tile.program.sources
        assertEquals("https://a.test/me", tile.asks(who))
        tile.put(who, Obj(mapOf("there" to dev.omalauncher.widgets.lang.TRUE, "data" to Json.parse("""{"id": 7}"""))))
        assertEquals("https://a.test/of/7", tile.asks(more))
        assertEquals(mapOf("Authorization" to "Bearer x"), tile.headers(more))
        assertTrue("the same answer twice is no news", !tile.put(who, Obj(mapOf("there" to dev.omalauncher.widgets.lang.TRUE, "data" to Json.parse("""{"id": 7}""")))))
        val waiting = tile("state id = null\nsource more = http(\"https://a.test/\${id}\")\nText { text: 1 }")
        assertNull(waiting.asks(waiting.program.sources.single()))
        assertEquals(Null, Json.parse("null")); assertEquals(Num(1.0), Json.parse("1"))
    }
}
