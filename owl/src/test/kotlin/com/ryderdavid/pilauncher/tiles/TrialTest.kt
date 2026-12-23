package com.ryderdavid.pilauncher.tiles

import dev.omalauncher.widgets.lang.Json
import dev.omalauncher.widgets.lang.Lst
import dev.omalauncher.widgets.lang.Num
import dev.omalauncher.widgets.lang.SourceKind
import dev.omalauncher.widgets.lang.Str
import dev.omalauncher.widgets.lang.Value
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** A draft tried in every state. Pi corrects itself by these words. */
class TrialTest {
    private val place = Place(352.0, 360.0, "large", emptyMap())
    private fun trial(body: String, vararg said: Pair<String, String>): Trial = Trial(if (body.startsWith("tile")) body else "tile \"t\" {\n$body\n}").also { t ->
        t.program?.let { p -> t.run(p.sources.associateWith { one -> said.toMap()[one.name]?.let(Json::parse) ?: Json.parse("""{"time": 1795900000}""") }, place) }
    }
    private fun web(data: String) = """{"allowed": true, "there": true, "at": 1795899000, "error": null, "data": $data}"""

    @Test fun `one that doesn't compile`() {
        val t = trial("Text { colour: red }")
        assertNull(t.program)
        assertTrue(t.errors.single(), t.errors.single().startsWith("2:8: Text has no property 'colour'"))
    }

    @Test fun `a fault that shows only in one state`() {
        val t = trial("says: \"x\"\nsource news = http(\"https://a.test\") json\nText { text: news.there ? news.data.title : match(str(news.there), \"(\") }", "news" to web("""{"title": "Comet"}"""))
        assertEquals(1, t.errors.size)
        assertTrue(t.errors.single(), t.errors.single().startsWith("4:1:") && "(with nothing yet)" in t.errors.single())
        val two = trial("says: \"x\"\nsource a = http(\"https://a.test\")\nsource b = http(\"https://b.test\")\nText { text: a.there != b.there ? match(str(a.there), \"(\") : \"fine\" }", "a" to web("1"), "b" to web("2"))
        assertTrue(two.errors.toString(), "when only a has nothing yet" in two.errors.single())
    }

    @Test fun `a fault inside a drawing`() {
        val t = trial("says: \"x\"\nCanvas { height: 40\n for i in range(1000) { for j in range(1000) { circle(i, j, 1) } } }")
        assertTrue(t.errors.toString(), "strokes" in t.errors.single())
    }

    @Test fun `yesterday's data`() {
        val body = "says: \"x\"\nsource now = clock\nsource s = http(\"https://a.test\") json\nText { text: now.time - s.at }"
        val t = Trial("tile \"t\" {\n$body\n}")
        val values = t.program!!.sources.associateWith { if (it.kind == SourceKind.CLOCK) Json.parse("""{"time": 1795900000}""") else Json.parse(web("1")) }
        fun age(state: State) = (t.tile(values, state).work(place).parts.single().props["text"] as Num).v
        assertEquals(listOf(1000.0, 87_400.0), listOf(age(State.Now), age(State.Old)))
        assertEquals(emptyList<String>(), t.errors)
    }

    @Test fun `notes`() {
        val t = trial("source a = http(\"https://a.test\")\nsource b = pi.sky\nText { text: a.data ?? \"…\" }", "a" to """{"allowed": true, "there": false, "at": null, "error": "It answered 404", "data": null}""", "b" to """{"allowed": false, "there": false}""")
        assertEquals(emptyList<String>(), t.errors)
        assertTrue("nothing about use while something is missing", t.notes.none { "never used" in it })
        val unused = trial("says: \"x\"\nsource a = http(\"https://a.test\")\nsource b = clock\nText { text: a.data }", "a" to web("1"))
        assertEquals(listOf("b is read and never used, so leave it out or show it."), unused.notes)
        for (wanted in listOf("a couldn't be read: It answered 404", "b isn't allowed", "no says:")) assertTrue("$wanted in ${t.notes}", t.notes.any { wanted in it })
        val heavy = trial("says: \"x\"\nText { text: sum(range(30).map(a => sum(range(1000).map(b => a * b)))) }")
        assertTrue(heavy.notes.toString(), heavy.notes.single().contains("slow on the phone")); assertEquals(emptyList<String>(), heavy.errors)
    }

    @Test fun `the sky tile has nothing against it`() {
        val sky = File("src/test/resources/noaa/openmeteo.json").readText().let { Sky.of(Json.parse(it), 1_798_053_300.0, true)!! }
        val said = Json.write(dev.omalauncher.widgets.lang.Obj(mapOf("allowed" to dev.omalauncher.widgets.lang.TRUE, "there" to dev.omalauncher.widgets.lang.TRUE, "at" to Num(1_798_053_300.0), "error" to dev.omalauncher.widgets.lang.Null) + sky))!!
        val t = trial(File("../app/src/main/assets/tiles/sky.tile").readText(), "sky" to said, "clk" to """{"time": 1798053400}""")
        assertEquals(emptyList<String>(), t.errors + t.notes)
    }

    @Test fun `a sample shows the shape and stays short`() {
        val many: Value = Lst(List(500) { Json.parse("""{"id": $it, "title": "${"long ".repeat(100)}"}""") })
        val said = Trial.sample(many)
        assertTrue(said, said.length <= 2_600 && "\"id\":0" in said && "497 more" in said && "500 characters" in said)
        assertEquals("""{"a":[1,2]}""", Trial.sample(Json.parse("""{"a": [1, 2]}""")))
        assertTrue(Trial.sample(Str("x".repeat(9_000_00))).length < 300)
    }
}
