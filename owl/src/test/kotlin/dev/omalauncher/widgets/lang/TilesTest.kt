package dev.omalauncher.widgets.lang

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** What a tile may hold, and what the owner of a wrong one is told. Pi reads these words to correct itself. */
class TilesTest {
    private fun wrong(body: String): String {
        val src = "tile \"t\" {\n$body\n}"
        try {
            Compiler.compile(src)
        } catch (e: CompileError) {
            return Source(src).format(e).lines().first()
        }
        fail("expected this to be refused: $body")
        return ""
    }

    private fun refused(
        body: String,
        vararg words: String,
    ) = wrong(body).let { said -> words.forEach { assertTrue("$body\n  said: $said\n  wanted: $it", it in said) } }

    private fun sources(decls: String) = Compiler.compile("tile \"t\" {\n$decls\nText { text: \"x\" }\n}").sources

    @Test fun `Nobody tapped`() {
        for (trigger in listOf("every 10s { house(\"light.desk\") }", "on n { n = 1 }", "when n > 3 { open(\"Clock\") }", "at \"07:00\" { ask(\"news\") }")) {
            val said = wrong("state n = 0\n$trigger\nText { text: n }")
            assertTrue(said, said.startsWith("3:1:"))
            assertTrue(said, "only when it's touched" in said && "onTap" in said)
        }
        refused("let x = open(\"Clock\")\nText { text: x }", "2:9", "use it in onTap")
        refused("Text { text: \"a\"; onLongPress: open(\"Clock\") }", "launcher's own menu", "use onTap")
        refused("Text { text: \"a\"; onChange: open(\"Clock\") }", "only has onTap")
    }

    @Test fun everySourceSaysWhatItIs() {
        val all = sources("source a = http(\"https://a.test\") every 10m json\nsource b = clock\nsource c = pi.sky\nsource d = pi.house\nsource e = pi.house(\"light\")\nsource f = pi.script(\"agents\") json")
        assertEquals(listOf(SourceKind.WEB, SourceKind.CLOCK, SourceKind.SKY, SourceKind.HOUSE, SourceKind.HOUSE, SourceKind.SCRIPT), all.map { it.kind })
        assertEquals(listOf(600.0, 60.0, 900.0), all.take(3).map { it.every })
        assertEquals(Str("light"), all[4].arg!!.const)
        assertEquals(Str("agents"), all[5].arg!!.const)
        assertTrue(all[5].json)
    }

    @Test fun aWrongSourceSaysWhatWouldWork() {
        refused("source s = cmd(\"date\")\nText { text: s }", "pi.script(\"name\")")
        refused("source s = file(\"~/x\")\nText { text: s }", "pi.script(\"name\")")
        refused("source s = pi.mail\nText { text: s }", "pi has sky, house, script")
        refused("source s = android.battery\nText { text: s }", "a source is http")
        refused("source s = pi.script(\"a\") every 5m\nText { text: s.data }", "how often it runs")
        refused("source s = pi.house every 5m\nText { text: s.there }", "takes no every")
        refused("source s = pi.sky json\nText { text: s.there }", "json goes with")
        refused("Text { text: pi.sky.now.temp }", "source x = pi.sky")
        refused("Text { text: clock }", "source now = clock")
    }

    @Test fun aTapDoesWhatItSays() {
        Compiler.compile(
            """
            tile "t" {
              state open = false
              onTap: open = !open
              Column {
                Text { text: "a"; onTap: open("Spotify") }
                Text { text: "b"; onTap: { link("https://a.test"); call("+1 555 0100") } }
                Text { text: "c"; onTap: { house("light.desk"); house("light.desk", "off"); house("light.desk", "dim", 40) } }
                Text { text: "d"; onTap: { job("Morning brief"); ask("What's on tonight?"); refresh() } }
              }
            }
            """.trimIndent(),
        )
        refused("Text { text: \"a\"; onTap: run(\"date\") }", "a tap runs no commands", "house")
        refused("Text { text: \"a\"; onTap: url(\"https://a.test\") }", "it's link(")
        refused("Text { text: \"a\"; onTap: vibrate() }", "isn't something a tap can do", "open, link, call")
        refused("Text { text: \"a\"; onTap: open() }", "opens an app, by its name")
        refused("Text { text: \"a\"; onTap: link(\"a.test\") }", "whole address")
        refused("Text { text: \"a\"; onTap: house(\"light.desk\", \"blink\") }", "house takes toggle, on, off")
        refused("Text { text: \"a\"; onTap: house(\"light.desk\", \"dim\") }", "take a number")
        refused("Text { text: \"a\"; onTap: house(\"light.desk\", \"off\", 3) }", "nothing else does")
    }

    @Test fun partsThatArentHereSayWhatToUse() {
        refused("let a = [1].concat([2])\nText { text: a }", "2:13", "join two lists or texts with +")
        refused("let a = [1].some(x => x > 0)\nText { text: a }", "it's any(")
        refused("Flow { Text { text: 1 } }", "wrap: true")
        refused("Popup { Text { text: 1 } }", "a state")
        refused("let h = history(1)\nText { text: h }", "let a script keep them")
        refused("meta { owl: 3 }\nText { text: 1 }", "no meta")
        refused("asset a = base64\"AAAA\"\nText { text: 1 }", "holds no files")
        refused("Text { text: 1; style: big }", "unknown name 'big'")
        refused("Text { text: 1; style: \"big\" }", "style is huge, title")
        refused("Text { text: 1; font: \"Comic Sans\" }", "font is sans, serif, mono")
        refused("Image { src: \"pictures/a.png\" }", "https://")
    }

    @Test fun typingAndSliding() {
        val p = Compiler.compile("tile \"t\" {\nstate w = \"\"\nstate b = 40\nColumn {\nInput { text: w; placeholder: \"Say\"; onChange: w = value; onSubmit: ask(value) }\nSlider { value: b; onChange: { b = value; house(\"light.desk\", \"dim\", value) } }\nSlider { value: b; live: true; onChange: b = value }\n} }")
        val (input, once, live) = (p.root.single() as WNode.Element).children.map { it as WNode.Element }
        assertTrue(input.submit != null && input.change != null && input.tap == null && once.change != null && live.change != null)
        refused("Input { placeholder: \"x\" }", "needs onSubmit")
        refused("Slider { value: 3 }", "needs onChange")
        refused("Input { onChange: ask(value) }", "2:9", "every letter", "onSubmit")
        refused("state x = 0\nInput { onChange: { if value == \"go\" { open(\"Maps\") } } }", "every letter")
        refused("Slider { live: true; onChange: house(\"light.a\", \"dim\", value) }", "all along the way")
        refused("Input { onTap: ask(\"x\"); onSubmit: ask(value) }", "no onTap")
        refused("Text { text: 1; onChange: ask(value) }", "that is for Input and Slider")
        refused("Slider { onSubmit: ask(value) }", "Slider only has onChange, not onSubmit")
    }

    @Test fun movement() {
        val p = Compiler.compile("tile \"t\" {\nstate on = false\nonTap: on = !on\nBox { opacity: on ? 1 : 0.3; animate opacity: 0.4; width: on ? 90 : 40; animate width: spring()\nCanvas { height: 40; circle(width / 2 + sin(time * 2) * 20, 20, 5) } }\nCanvas { height: 40; circle(1, 2, 3) }\n}")
        val box = p.root[0] as WNode.Element
        assertEquals(setOf("opacity", "width"), box.glides.keys)
        assertEquals(listOf(true, false), listOf(box.children.single(), p.root[1]).map { (it as WNode.Element).moves })
        refused("Text { text: time }", "only inside a Canvas", "now.time")
        refused("let t = time\nCanvas { circle(t, 1, 1) }", "only inside a Canvas")
        refused("Text { text: 1; animate opacity: 0.3 }", "needs opacity: too")
        refused("Text { text: \"a\"; animate text: 0.3 }", "can't glide", "opacity")
        refused("Text { text: 1; opacity: 1; animate opacity: \"slow\" }", "takes seconds")
        refused("animate opacity: 1\nText { text: 1 }", "inside the part")
    }

    @Test fun theTopOfATile() {
        val p = Compiler.compile("tile \"Sky\" {\n size: large\n padding: 0\n version: 1\n says: \"Clear\"\n background: surface\n Text { text: 1 }\n}")
        assertEquals(listOf("Sky", "large", 0.0, 1), listOf(p.name, p.size, p.padding, p.version))
        assertEquals(Str("Clear"), p.says!!.const)
        assertEquals("wide", Compiler.compile("tile \"a\" { Text { text: 1 } }").size)
        refused("size: 3x2\nText { text: 1 }", "small or wide or large")
        refused("version: 9\nText { text: 1 }", "update the app")
        refused("page: 2\nText { text: 1 }", "no property 'page'")
        refused("", "at least one node")
        assertTrue(runCatching { Compiler.compile("widget \"a\" { Text { text: 1 } }") }.exceptionOrNull()!!.message!!.startsWith("a tile starts with"))
    }
}
