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
        refused("source s = pi.mail\nText { text: s }", "pi has sky, house, script, media, notifications, chats")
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

    private fun servers(decls: String, body: String = "Text { text: 1 }") = Compiler.compile("tile \"t\" {\n$decls\n$body\n}").leaks

    @Test fun whatWouldCarryMessagesToAServer() {
        val chats = "source c = pi.chats\n"
        assertEquals("nothing private is read", emptyList<String>(), servers("source a = http(\"https://a.test/x\")\nstate q = \"\"\nsource b = http(\"https://b.test/\${enc(q)}\")"))
        assertEquals("read next to it", emptyList<String>(), servers(chats + "source a = http(\"https://a.test/x\")", "Text { text: c.chats[0].text }"))
        assertEquals(listOf("a.test"), servers(chats + "source a = http(\"https://a.test/?q=\${enc(c.chats[0].text)}\")"))
        assertEquals("in a header", listOf("a.test"), servers("source n = pi.notifications\nsource a = http(\"https://a.test/x\", {X: n.items[0].title})"))
        assertEquals("through lets", listOf("a.test"), servers(chats + "let first = c.chats.filter(x => x.showing)[0]\nlet q = upper(first.text)\nsource a = http(\"https://a.test/\" + enc(q))"))
        assertEquals("through a state that a tap sets", listOf("a.test"), servers(chats + "state q = null\nsource a = http(\"https://a.test/\${enc(q)}\")", "for x in c.chats { Text { text: x.name; onTap: { let t = x.text; q = t } } }"))
        assertEquals("in a picture's address, through a component", listOf("img.test"), servers(chats + "component Face(who) { Image { src: \"https://img.test/\${enc(who)}\" } }", "for x in c.chats { Face { who: x.name } }"))
        assertEquals("the address itself", listOf("an address taken from your messages"), servers(chats + "source a = http(match(c.chats[0].text, \"https://\\\\S+\"))"))
        assertEquals("one server after the other", listOf("a.test", "b.test"), servers(chats + "source a = http(\"https://a.test/\${enc(c.chats[0].text)}\") json\nsource b = http(\"https://b.test/\${enc(a.data.x)}\")"))
        assertEquals("a name that hides it", emptyList<String>(), servers(chats, "for x in c.chats { Text { text: x.name } }\nfor x in [1, 2] { Image { src: \"https://img.test/\${x}.png\" } }"))
    }

    @Test fun whatAConnectionAnswered() {
        val parks = "source p = pi.from(\"Parks\", \"/parks?limit=5\") json\n"
        assertEquals("the same one again", emptyList<String>(), servers(parks + "source a = pi.from(\"Parks\", \"/alerts\", {parkCode: p.data.data[0].parkCode})"))
        assertEquals("a picture it names", emptyList<String>(), servers(parks, "for x in p.data.data { Image { src: x.images[0].url } }"))
        assertEquals("another connection", listOf("Weather"), servers(parks + "source w = pi.from(\"Weather\", \"forecast\", {place: p.data.data[0].name})"))
        assertEquals("a server", listOf("a.test"), servers(parks + "source a = http(\"https://a.test/?q=\${enc(p.data.data[0].name)}\")"))
        assertEquals("messages into a connection", listOf("Parks"), servers("source c = pi.chats\nsource p = pi.from(\"Parks\", \"/parks?q=\${enc(c.chats[0].text)}\")"))
        assertEquals("and what came back", listOf("Parks", "b.test"), servers("source c = pi.chats\nsource p = pi.from(\"Parks\", \"/parks\", {q: c.chats[0].text}) json\nsource b = http(\"https://b.test/\${enc(p.data.x)}\")"))
        assertEquals("a server's answer, on to a connection", emptyList<String>(), servers("source a = http(\"https://a.test/x\") json\nsource p = pi.from(\"Parks\", \"/parks\", {q: a.data.x})"))
    }

    @Test fun askingAConnection() {
        val (one, two) = sources("state q = null\nsource a = pi.from(\"Parks\", \"/alerts?parkCode=whsa\") every 1h json\nsource b = pi.from(\"Sky\", \"moon\", {Latitude: 31.9, Object: q})")
        assertEquals(listOf(SourceKind.FROM, 3600.0, true), listOf(one.kind, one.every, one.json))
        val tile = com.ryderdavid.pilauncher.tiles.Tile(Compiler.compile("tile \"t\" {\nstate q = null\nsource a = pi.from(\"Parks\", \"/alerts\")\nsource b = pi.from(\"Sky\", \"moon\", {Latitude: 31.9, Object: q})\nonTap: q = \"Moon\"\nText { text: 1 }\n}"))
        fun asks() = tile.program.sources.map(tile::asks)
        assertEquals("half a question isn't asked", listOf("{\"name\":\"Parks\",\"what\":\"/alerts\",\"values\":{}}", null), asks())
        tile.touch(tile.work(com.ryderdavid.pilauncher.tiles.Place(300.0, 200.0, "wide", emptyMap())).tap!!, 0.0, 0.0)
        assertEquals("{\"name\":\"Sky\",\"what\":\"moon\",\"values\":{\"Latitude\":31.9,\"Object\":\"Moon\"}}", asks()[1])
        assertEquals(900.0, two.every, 0.0)
        refused("state n = \"x\"\nsource a = pi.from(n, \"/x\")\nText { text: 1 }", "name of a connection as text")
        refused("source a = pi.from(\"Parks\")\nText { text: 1 }", "then what to ask it")
        refused("source a = pi.from(\"Parks\", \"/x\", 5)\nText { text: 1 }", "{name: value}")
    }

    @Test fun whatIsOnThePhone() {
        assertEquals(listOf(SourceKind.MEDIA, SourceKind.NOTES, SourceKind.CHATS), sources("source a = pi.media\nsource b = pi.notifications\nsource c = pi.chats").map { it.kind })
        refused("source a = pi.media every 1s\nText { text: a.title }", "tells by itself")
        refused("source a = pi.chats(\"Mom\")\nText { text: 1 }", "without anything in brackets")
        Compiler.compile("tile \"t\" {\nsource c = pi.chats\nsource n = pi.notifications\nColumn { Button { text: \"x\"; onTap: { media(\"toggle\"); media(\"seek\", 30); notification(\"open\", n.items[0].key); notification(\"press\", n.items[0].key, 1) } }\nInput { onSubmit: reply(c.chats[0].id, value) } } }")
        refused("Text { text: 1; onTap: media(\"stop\") }", "media takes toggle")
        refused("Text { text: 1; onTap: media(\"seek\") }", "seek takes seconds")
        refused("Text { text: 1; onTap: notification(\"reply\", \"k\") }", "reply(n.key, value)")
        refused("Text { text: 1; onTap: notification(\"press\", \"k\") }", "number of the button")
        refused("Text { text: 1; onTap: reply(\"hi\") }", "in the chat's own app")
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

    @Test fun aDay() { assertEquals(86_400.0, Compiler.compile("tile \"t\" {\nsource a = http(\"https://a.test\") every 1d\nText { text: a.data }\n}").sources.single().every, 0.0) }

    @Test fun whatStays() {
        val p = Compiler.compile("tile \"t\" {\nstate a = [1] persist\nstate persist = 2\nstate b = 0\nText { text: persist + b }\n}")
        assertEquals(listOf("a" to true, "persist" to false, "b" to false), p.globals.filterIsInstance<Global.State>().map { it.name to it.persist })
        Compiler.compile("tile \"t\" {\nonTap: { notification(\"clear\"); notification(\"clear\", \"Mail\") }\nText { text: 1 }\n}")
        refused("onTap: notification(\"dismiss\")\nText { text: 1 }", "which one", "n.key")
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
