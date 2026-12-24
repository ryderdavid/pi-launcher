package dev.omalauncher.widgets.lang

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.util.Locale
import java.util.concurrent.CountDownLatch
import kotlin.concurrent.thread

class LangTest {
    private class TestHost(
        val program: Program?,
    ) : Host {
        constructor(n: Int) : this(null) {
            slots = Array(n) { Null }
        }

        var slots = Array<Value>(program?.globals?.size ?: 0) { Null }
        val actions = ArrayList<String>()

        override val budget = Budget(10_000)

        init {
            program?.globals?.forEachIndexed { i, g -> if (g is Global.State) slots[i] = g.init(Env.root(this)) }
        }

        override fun read(slot: Int): Value = (program?.globals?.get(slot) as? Global.Let)?.value?.invoke(Env.root(this)) ?: slots[slot]

        override fun write(
            slot: Int,
            value: Value,
        ) {
            slots[slot] = value
        }

        override fun theme(name: String) = if (name == "accent") 0xff7aa2f7.toInt() else null

        override fun place(name: String): Value = if (name == "tileWidth") Num(320.0) else Null

        override fun act(
            name: String,
            args: List<Value>,
        ) {
            actions += "$name ${args.joinToString()}"
        }
    }

    private fun text(
        expr: String,
        decls: String = "",
        setup: (Program, TestHost) -> Unit = { _, _ -> },
    ): String {
        val p = Compiler.compile("tile \"t\" {\n$decls\nText { text: $expr }\n}")
        val host = TestHost(p)
        setup(p, host)
        val el = p.root.single() as WNode.Element
        return el.props["text"]!!(Env.root(host)).toString()
    }

    /** wttr.in gives "-0" for a temperature just under zero. */
    @Test fun numOfMinusZeroShowsAsZero() {
        assertEquals("0°", text("\"${'$'}{num(t)}°\"", "state t = \"-0\""))
        assertEquals("-3°", text("\"${'$'}{num(t)}°\"", "state t = \"-3\""))
    }

    @Test fun listLiteralsKeepTheirItems() {
        val p = Compiler.compile("tile \"t\" {\nstate x = 3\nText { text: [1, x, x * 2] }\nText { text: [1, 2] }\n}")
        val env = Env.root(TestHost(p))
        val (live, fixed) = p.root.map { (it as WNode.Element).props.getValue("text") }
        assertEquals(listOf(1.0, 3.0, 6.0), live.items!!.map { it.num(env, 0.0) })
        assertEquals("[1, 3, 6]", live(env).toString())
        assertNull(fixed.items)
        assertNotNull(fixed.const)
    }

    private fun compileError(src: String): String =
        try {
            Compiler.compile(src)
            fail("expected a compile error")
            ""
        } catch (e: CompileError) {
            Source(src).format(e)
        }

    @Test fun formatWindowsAHugeLine() {
        val short = compileError("tile \"x\" { size: 2x2; let a = 1 @ }")
        assertTrue(short, short.contains("let a = 1 @"))
        assertFalse(short, short.contains("…"))

        val huge = compileError("tile \"x\" {\n  let a = \"${"A".repeat(1_000_000)}\" @\n}")
        assertTrue("message stayed small: ${huge.length}", huge.length < 400)
        assertTrue(huge, huge.contains("…"))
        val lines = huge.lines()
        assertEquals('^', lines.last().trim().single())
        assertTrue(huge, lines.last().indexOf('^') in 2..lines[lines.size - 2].length)
    }

    @Test fun arithmeticAndPrecedence() {
        assertEquals("7", text("1 + 2 * 3"))
        assertEquals("9", text("(1 + 2) * 3"))
        assertEquals("2.5", text("5 / 2"))
        assertEquals("1", text("-3 % 2"))
        assertEquals("true", text("1 < 2 && 2 <= 2"))
    }

    @Test fun iterableWalksListsAndMaps() {
        assertEquals(listOf(Num(1.0), Num(2.0)), Builtins.iterable(Lst(listOf(Num(1.0), Num(2.0)))))
        val entries = Builtins.iterable(Obj(mapOf("a" to Num(1.0))))
        assertEquals("a", (entries.single() as Obj).fields["key"].toString())
        assertEquals(Num(1.0), (entries.single() as Obj).fields["value"])
        assertEquals(emptyList<Value>(), Builtins.iterable(Str("abc")))
        assertEquals(Builtins.MAX_LIST, Builtins.iterable(Lst(List(Builtins.MAX_LIST + 5) { Num(it.toDouble()) })).size)
        assertEquals(Builtins.MAX_LIST, Builtins.iterable(Obj((0..Builtins.MAX_LIST + 5).associate { "k$it" to Null })).size)
    }

    @Test fun everyNumericFastPathMatchesItsBuiltin() {
        val inputs = listOf(0.0, -0.0, 1.0, -2.5, 0.5, 3.7, 1e6, -1e-9, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY)

        fun check(
            name: String,
            xs: List<Double>,
            fast: Double,
        ) {
            val general = runCatching { Builtins.all.getValue(name).impl(Args(xs.map(::Num), null)) }.getOrNull()
            val where = "$name(${xs.joinToString()})"
            if (xs.any { it.isNaN() }) assertTrue("$where: NaN in, $fast out", fast.isNaN())
            if (fast.isNaN()) return
            assertTrue("$where: fast $fast, general $general", general is Num && general.v == fast)
        }
        assertEquals(setOf("floor", "ceil", "abs", "sqrt", "sin", "cos", "tan", "rad", "deg", "sign", "asin", "acos", "round"), Builtins.numeric1.keys)
        for ((name, g) in Builtins.numeric1) for (x in inputs) check(name, listOf(x), g.of(x))
        for ((name, g) in Builtins.numeric2) for (x in inputs) for (y in inputs) check(name, listOf(x, y), g.of(x, y))
        for ((name, g) in Builtins.numeric3) {
            for (x in inputs) for (y in inputs) for (z in inputs) check(name, listOf(x, y, z), g.of(x, y, z))
        }
    }

    @Test fun numericFastPathMatchesGeneral() {
        val p = Compiler.compile("tile {\n state x = 3\n Text { text: floor(x * 2.5) + 1 } }")
        assertTrue((p.root[0] as WNode.Element).props["text"]!!.fast != null)
        assertEquals("8", text("floor(x * 2.5) + 1", "state x = 3"))
        assertEquals("8", text("floor(x * 2.5) + 1", "state x = \"3\""))
        assertEquals("null", text("x * 2 + 1", "state x = null"))
        assertEquals("a6", text("\"a\" + x * 2", "state x = 3"))
        assertEquals("41", text("x + 1", "state x = \"4\""))
        assertEquals("41", text("x + y * 1", "state x = \"4\"\nstate y = 1"))
        assertEquals("3", text("min(x, 3) * 1", "state x = null"))
        assertEquals("2", text("max(x * 2, 1, -5)", "state x = 1"))
        assertEquals("0", text("10 / (x - 3)", "state x = 3"))
        assertEquals("2", text("(x - 10) % 3", "state x = 3"))
        assertEquals("16", text("(x < 3 ? 2 : 1) * 8", "state x = 1"))
        assertEquals("8", text("(x < 3 ? 2 : 1) * 8", "state x = 5"))
        assertEquals("true", text("sin(x) * 1 < 0.5", "state x = \"0\""))
        assertEquals("false", text("x * 2 > 1", "state x = null"))
        assertEquals("3.5", text("lerp(clamp(x, 0, 10), 4, 0.5) + 0", "state x = 3"))
        assertEquals("1.23", text("round(x * 1.2345, 2)", "state x = 1"))
        assertEquals("1.23", text("round(x, 2)", "state x = \"1.2345\""))
        assertEquals("999998000001", text("round(x * 999999, 8)", "state x = 999999"))
        assertEquals("999998000001", text("round(x, 8)", "state x = 999998000001"))
        assertEquals("1e+21", text("round(pow(x, 21))", "state x = 10"))
        assertEquals("null", text("x / 0 + 1", "state x = null"))
        assertEquals("null", text("x % 0 + 1", "state x = null"))
        assertEquals("null", text("pow(x, 0) + 1", "state x = null"))
        assertEquals("1", text("clamp(x, 1, 10) * 1", "state x = null"))
        assertEquals("NaN", text("sqrt(x) * 1", "state x = -1"))
        val failed = runCatching { text("round(sqrt(x))", "state x = -1") }.exceptionOrNull()
        assertTrue(failed?.message.orEmpty().startsWith("round:"))
    }

    @Test fun constantsFold() {
        val p = Compiler.compile("tile { Text { text: \"a${'$'}{1 + 1}\" } }")
        assertEquals(Str("a2"), (p.root[0] as WNode.Element).props["text"]!!.const)
    }

    @Test fun constantLetsFoldWhereTheyAreRead() {
        val p = Compiler.compile("tile { let C = 32\n let D = C * 2\n state s = 1\n let E = s * C\n Text { text: \"${'$'}{C + 1} ${'$'}{E}\" } }")
        assertEquals(Num(64.0), (p.globals.first { it.name == "D" } as Global.Let).value.const)
        assertEquals(null, (p.globals.first { it.name == "E" } as Global.Let).value.const)
        assertEquals(null, (p.root[0] as WNode.Element).props["text"]!!.const)
        assertEquals("33 32", text("\"${'$'}{C + 1} ${'$'}{E}\"", "let C = 32\n state s = 1\n let E = s * C"))
    }

    @Test fun interpolationAndNulls() {
        assertEquals("cpu 42%", text("\"cpu ${'$'}{x}%\"", "state x = 42"))
        assertEquals("…", text("\"${'$'}{s}\"", "source s = http('https://a.test')"))
        assertEquals("none", text("s ?? \"none\"", "source s = http('https://a.test')"))
        assertEquals("fallback", text("\"\" || \"fallback\""))
        assertEquals("  |_ aligned", text("\"${'$'}{s}\"", "state s = \"\\n  |_ aligned \\n\""))
    }

    @Test fun questionMarkDotIsADot() {
        assertEquals("1", text("a?.b?.c", "state a = {b: {c: 1}}"))
        assertEquals("null", text("a?.b.c", "state a = null"))
        assertEquals("0.5", text("a ? 0.5 : 1", "state a = true"))
        assertEquals("2", text("a?.b != null ? a.b : 3", "state a = {b: 2}"))
    }

    @Test fun textNumbersCompareAsNumbers() {
        assertEquals("true", text("s > 9", "state s = \"10\""))
        assertEquals("true", text("s == 10", "state s = \"10\""))
    }

    /** JavaScript writes numbers with no exponent from 1e-6 to 1e21. */
    @Test fun numbersReadWithoutAnExponent() {
        assertEquals("1792231445.5", text("1792231445.5"))
        assertEquals("-12345678.25", text("-12345678.25"))
        assertEquals("10000000000000000", text("10000000000000000"))
        assertEquals("0.0005", text("0.0005"))
        assertEquals("0.0000025", text("0.0000025"))
        assertEquals("0.25", text("0.25"))
        assertEquals("1e-7", text("0.0000001"))
        assertEquals("-2.5e-7", text("-0.00000025"))
        assertEquals("1e+21", text("1000000000000000000000"))
        assertEquals("1.5e+22", text("15000000000000000000000"))
        assertEquals("0", text("-0"))
        assertEquals("{\"t\":1792231445.5}", text("toJson({t: 1792231445.5})"))
    }

    @Test fun listsAndLambdas() {
        assertEquals("[2, 4, 6]", text("[1, 2, 3].map(x => x * 2)"))
        assertEquals("[3, 2]", text("[1, 2, 3].filter(x => x > 1).sortBy(x => -x)"))
        assertEquals("6", text("sum([1, 2, 3])"))
        assertEquals("b", text("[{n: \"a\", v: 1}, {n: \"b\", v: 5}].sortBy(e => -e.v).0.n"))
        assertEquals("[0, 1, 2]", text("range(3)"))
    }

    @Test fun jsonSourcesAndPaths() {
        assertEquals("42", text("info.list[1].v", "source info = http('https://a.test') json") { _, h ->
            h.slots[0] = Json.parse("""{"list":[{"v":1},{"v":42}]}""")
        })
    }

    @Test fun stringHelpers() {
        assertEquals("12.5", text("fixed(12.456, 1)"))
        assertEquals("1.5K", text("fmtBytes(1536)"))
        assertEquals("2h 5m", text("fmtDuration(7500)"))
        assertEquals("[a, b]", text("split(\"a,b\", \",\")"))
        assertEquals("  7", text("pad(7, 3)"))
        assertEquals("[10, 20]", text("match(\"x=10 y=20\", \"x=(\\\\d+) y=(\\\\d+)\")"))
    }

    @Test fun plusKeepsSpacesInStrings() {
        assertEquals("- a", text("\"- \" + \"a\""))
        assertEquals("x y", text("\"x\" + \" \" + \"y\""))
        assertEquals("n: 2", text("\"n: \" + 2"))
    }

    @Test fun letsSeeEarlierLetsAndSources() {
        assertEquals("21", text("b", "state a = 10\nlet b = a * 2 + 1"))
    }

    @Test fun handlersAssignStateAndRunActions() {
        val p = Compiler.compile("tile {\nstate n = 1\nonTap: { n = n + 1; open('Spotify') }\nText { text: n }\n}")
        val host = TestHost(p.globals.size)
        host.slots[0] = Num(1.0)
        p.onTap!!.run(Env.root(host), emptyList())
        assertEquals(Num(2.0), host.slots[0])
        assertEquals(listOf("open Spotify"), host.actions)
    }

    @Test fun httpSources() {
        val p = Compiler.compile("tile {\nsource w = http(\"http://10.0.0.5/a\", {Accept: \"application/json\"}) every 1s json\nText { text: w.data.code }\n}")
        val s = p.sources.single()
        assertEquals(SourceKind.WEB, s.kind)
        assertEquals(5.0, s.every, 0.0)
        assertTrue(s.headers != null && s.json)
        assertTrue(compileError("tile {\nsource w = http(\"file:///etc/passwd\")\nText { text: w }\n}").contains("https:// or http://"))
    }

    @Test fun base64() {
        assertEquals("aGk/Pz4=", text("toBase64(\"hi??>\")"))
        // base64url, unpadded, as a JWT or a link carries JSON.
        assertEquals("hi??>", text("fromBase64(\"aGk_Pz4\")"))
        assertEquals("pc", text("parseJson(fromBase64(\"eyJob3N0IjoicGMifQ\")).host"))
        assertEquals("null", text("fromBase64(\"*\")"))
    }

    @Test fun forLoopsAndLocalLets() {
        val p =
            Compiler.compile(
                """
                tile {
                  Column {
                    for p, i in [1, 2] key p {
                      let doubled = p * 2
                      Text { text: "${'$'}{i}:${'$'}{doubled}" }
                    }
                  }
                }
                """.trimIndent(),
            )
        val col = p.root.single() as WNode.Element
        val loop = col.children.single() as WNode.For
        val lets = loop.body.single() as WNode.Lets
        val t = lets.children.single() as WNode.Element
        val host = TestHost(0)
        val env = Env.root(host).child(Num(2.0), Num(1.0))
        lateinit var frame: Env
        frame = env.childLazy(arrayOf({ lets.values[0](frame) }))
        assertEquals("1:4", t.props["text"]!!(frame).toString())
    }

    @Test fun aLoopsItemNamedXWinsOverWhereItWasTapped() {
        val p =
            Compiler.compile(
                """
                tile {
                  state picked = ""
                  state at = 0
                  Row {
                    for x, i in ["a", "b"] key x { Box { onTap: { picked = x; at = y } } }
                  }
                }
                """.trimIndent(),
            )
        val loop = (p.root.single() as WNode.Element).children.single() as WNode.For
        val host = TestHost(p.globals.size)
        val env = Env.root(host).child(Str("b"), Num(1.0))
        (loop.body.single() as WNode.Element).tap!!.run(env, listOf(Num(7.0), Num(9.0)))
        assertEquals(listOf(Str("b"), Num(9.0)), host.slots.toList())
    }

    @Test fun componentsBindParameters() {
        val p =
            Compiler.compile(
                """
                tile {
                  state v = 3
                  component Stat(label, value, tint = accent) {
                    Text { text: "${'$'}{label}=${'$'}{value}"; color: tint }
                  }
                  Stat { label: "cpu"; value: v * 2; weight: 1 }
                }
                """.trimIndent(),
            )
        val use = p.root.single() as WNode.Use
        assertTrue("weight" in use.wrapper)
        val host = TestHost(p.globals.size)
        host.slots[0] = Num(3.0)
        val caller = Env.root(host)
        val env = Env(host, Env.root(host), Array(use.args.size) { i -> { use.args[i](caller) } })
        assertEquals("cpu=6", ((use.body.single() as WNode.Element).props["text"]!!)(env).toString())
    }

    @Test fun canvasCompiles() {
        val p =
            Compiler.compile(
                """
                tile {
                  Canvas {
                    let r = min(width, height) / 2
                    circle(width / 2, height / 2, r, stroke: accent, width: 2)
                    rotate(90, width / 2, height / 2) {
                      line(width / 2, height / 2, width / 2, 0, stroke: red, cap: round)
                    }
                  }
                }
                """.trimIndent(),
            )
        val lets = (p.root.single() as WNode.Element).children.single() as WNode.Lets
        assertEquals(listOf("circle", "rotate"), lets.children.map { (it as WNode.Draw).op })
    }

    @Test fun spritesAreRunsOfLetters() {
        val s = Sprite.parse(Lst(listOf(Str(".aab."), Str("c..cc"))))
        assertEquals(listOf('a', 'b', 'c', 'c'), s.letters.toList())
        assertEquals(listOf(1, 0, 2, 3, 0, 1, 0, 1, 1, 3, 1, 2), s.runs.toList())
        assertEquals(s.runs.toList(), Sprite.parse(Str("\n    .aab.\n    c..cc\n  ")).runs.toList())
        Compiler.compile("tile {\nCanvas { sprite([\"ab\"], 0, 0, 4, palette: {a: red}) }\n}")
    }

    @Test fun jsonWritesWhatItReads() {
        val v = Json.parse("""{"a": [1, 2.5, null, true], "s": "q\"\\\n\u0001", "o": {}}""")
        assertEquals(v, Json.parse(Json.write(v)!!))
        assertEquals(null, Json.write(Lst(listOf(Col("accent", 0)))))
    }

    @Test fun budgetStopsRunawayWork() {
        try {
            text("range(1000).map(a => range(1000).map(b => a * b))")
            fail("expected the budget to stop this")
        } catch (e: WidgetError) {
            assertTrue(e.message!!.contains("too much work"))
        }
    }

    @Test fun anUpdateOnAnotherThreadLeavesThisThreadsStepsResetting() {
        val budget = Budget(100)
        val inside = CountDownLatch(1)
        val done = CountDownLatch(1)
        val other =
            thread {
                budget.run {
                    inside.countDown()
                    done.await()
                }
            }
        inside.await()
        try {
            repeat(10) { budget.run { budget.tick(50) } }
        } finally {
            done.countDown()
            other.join()
        }
    }

    @Test fun textStopsGrowingPastItsCap() {
        for (expr in listOf(
            "len(reduce(range(n), (s, i) => s + s, \"a\"))",
            "len(reduce(range(n), (s, i) => \"\${s}\${s}\", \"a\"))",
            "len(toJson(reduce(range(n), (s, i) => [s, s], [1])))",
            "len(str(reduce(range(n), (s, i) => [s, s], [1])))",
            "len(join(reduce(range(n), (s, i) => [s + s], [\"a\"]), \",\"))",
        )) {
            try {
                text(expr, "state n = 30")
                fail("expected $expr to stop at the cap")
            } catch (e: WidgetError) {
                assertTrue(e.message, e.message!!.contains("over 4M characters"))
            }
        }
        assertEquals("1048576", text("len(reduce(range(n), (s, i) => s + s, \"a\"))", "state n = 20"))
    }

    @Test fun aRunawayRegexGivesUp() {
        val started = System.nanoTime()
        try {
            text("match(pad(\"\", n, \"a\"), \"(.*a){27}b\")", "state n = 32")
            fail("expected the regex to give up")
        } catch (e: WidgetError) {
            assertTrue(e.message, e.message!!.contains("takes too long"))
        }
        assertTrue((System.nanoTime() - started) / 1_000_000 < 2000)
        try {
            text("match(s, \"(.*a){27}b\")", "state s = \"x\"")
            fail("expected the slow pattern to be refused")
        } catch (e: WidgetError) {
            assertTrue(e.message!!.contains("takes too long"))
        }
        assertEquals("[12, ab]", text("match(s, \"(\\\\d+)-(\\\\w+)\")", "state s = \"x 12-ab\""))
        assertEquals("[1, 2, 3]", text("matchAll(s, \"\\\\d\")", "state s = \"1a2b3\""))
    }

    /** Android's ANR comes at five seconds: a map of matches, each well under half a second, went past it. */
    @Test fun regexesShareOneUpdatesTime() {
        val p =
            Compiler.compile(
                "tile \"t\" {\nstate n = 10\nstate k = 1\n" +
                    "Text { text: map(range(k), i => match(pad(\"\", n, \"a\"), \"(.*a){4}b\")) }\n}",
            )
        val host = TestHost(p)
        val ev = (p.root.single() as WNode.Element).props["text"]!!

        fun timed(): Long {
            val started = System.nanoTime()
            host.budget.eval(ev, Env.root(host))
            return (System.nanoTime() - started) / 1_000_000
        }
        // The faster of two runs: on a slow runner the first one's warm-up (class loading, the regex thread) is slow.
        while (minOf(timed(), timed()) < 60)host.slots[0] = Num((host.slots[0] as Num).v + 4)
        // Once the JIT compiles the regex engine, a match can take a fraction of what it took above; 40 finished in time on CI.
        host.slots[1] = Num(400.0)
        val started = System.nanoTime()
        try {
            host.budget.eval(ev, Env.root(host))
            fail("expected the matches to give up together")
        } catch (e: WidgetError) {
            assertTrue(e.message, e.message!!.contains("in all in one update"))
        }
        assertTrue((System.nanoTime() - started) / 1_000_000 < 1800)
        host.slots[1] = Num(1.0)
        assertEquals("[null]", host.budget.eval(ev, Env.root(host)).toString())
    }

    @Test fun negativeZeroAndNaNCompareAsNumbers() {
        val d = "state x = 0\nstate t = \"-0\"\nstate nan = \"NaN\""
        assertEquals("false", text("-x < 0", d))
        assertEquals("false", text("x * -1 < 0", d))
        assertEquals("true", text("-x >= 0", d))
        assertEquals("false", text("t < 0", d))
        assertEquals("false", text("nan > 5", d))
        assertEquals("false", text("nan < 5", d))
        assertEquals("false", text("num(nan) > 5", d))
        assertEquals("[-1, 0, 2]", text("sort([2, -x, -1])", d))
    }

    @Test fun formattingWhatIsNoNumberGivesNull() {
        val d = "state z = 0"
        assertEquals("null", text("fmtTime(num(\"NaN\") + z, \"HH:mm\")", d))
        assertEquals("null", text("fmtNum(num(\"NaN\") + z)", d))
        assertEquals("null", text("parseTime(\"2026-01-01T00:00:00+99:99\")", d))
        assertEquals("1767225600", text("parseTime(\"2026-01-01T00:00:00Z\")", d))
    }

    @Test fun aRequestWaitsForEveryPartOfIt() {
        val p =
            Compiler.compile(
                "tile \"t\" {\nstate n = null\nstate q = null\n" +
                    "source a = http(\"https://a.example/x?d=\${int(n)}\")\n" +
                    "source c = http(\"https://a.example/x?q=\${enc(q)}\")\n" +
                    "Column { Image { src: \"https://a.example/\${int(n)}.png\" }\nText { text: \"d=\${int(n)}\" } }\n}",
            )
        val host = TestHost(p)
        fun source(name: String) = (p.globals.first { it.name == name } as Global.Source).arg!!(Env.root(host))
        assertEquals(Null, source("a"))
        assertEquals("https://a.example/x?q=", source("c").toString())
        val column = p.root.single() as WNode.Element
        val (image, text) = column.children.map { it as WNode.Element }
        assertEquals(Null, image.props["src"]!!(Env.root(host)))
        assertEquals("d=…", text.props["text"]!!(Env.root(host)).toString())
        host.slots[p.globals.indexOfFirst { it.name == "n" }] = Num(7.0)
        assertEquals("https://a.example/x?d=7", source("a").toString())
    }

    @Test fun errorsPointAtTheProblem() {
        val e = compileError("tile {\n  Text { txt: \"hi\" }\n}")
        assertTrue(e, e.startsWith("2:10: Text has no property 'txt'"))
        assertTrue(compileError("tile {\n  Text { text: nope }\n}").startsWith("2:16: unknown name 'nope'"))
        assertTrue(compileError("tile {\n  Text { text: \"a\" \n}").contains("expected"))
        assertTrue(compileError("tile { Text { text: a } \n state a = 1 \n onTap: b = 2 }").contains("unknown state 'b'"))
        assertTrue(compileError("tile { Column { circle(1, 2, 3) } }").contains("inside a Canvas"))
        assertTrue(compileError("tile { let a = b\n let b = a\n Text { text: a } }").contains("unknown name 'b'"))
    }

    @Test fun errorsSayTheFix() {
        assertTrue(compileError("tile { let n = 1e9\n Text { text: n } }").contains("write 1e9 as 1000000000"))
        assertTrue(compileError("tile { let n = 2.5e-3\n Text { text: n } }").contains("write 2.5e-3 as 0.0025"))
        assertTrue(compileError("tile { let n = 1e+9\n Text { text: n } }").contains("write 1e+9 as 1000000000"))
        assertTrue(compileError("tile { let a = b + 1\n let b = 2\n Text { text: a } }").contains("unknown name 'b': it's declared below"))
        assertTrue(compileError("tile { Column { let a = b\n let b = 2\n Text { text: a } } }").contains("unknown name 'b': it's declared below"))
        assertTrue(compileError("tile { Column { width: k\n let k = 3\n Text { text: k } } }").contains("unknown name 'k': it's a let inside a node"))
        assertEquals("4", text("f(2)", "let f = x => x * 2"))
        assertEquals("[7, 9]", text("[2, 3].map(x => g(x, 1))", "let f = x => x * 2\nlet g = (a, b) => f(a) + b + 2"))
        assertTrue(compileError("tile { let f = x => f(x)\n Text { text: f(2) } }").contains("unknown function 'f'"))
        assertTrue(runCatching { text("n(2)", "state n = 3") }.exceptionOrNull()!!.message!!.contains("isn't a function"))
        assertTrue(compileError("tile { state a = true\n Text { text: \"x\"; style: a ? title : muted } }").contains("as in style: title; in an expression, quote it"))
        assertTrue(compileError("tile { state n = 0\n component Chip(l) { Text { text: l } }\n Chip { l: \"a\"; onTap: n = 1 } }").contains("or wrap it: Box { onTap: …; Chip { … } }"))
        Compiler.compile("tile { state a = true\n Text { text: \"x\"; align: a ? \"start\" : \"end\"; style: a ? \"title\" : \"muted\" } }")
    }

    @Test fun enumsAndThemeColors() {
        val p = Compiler.compile("tile { Text { text: \"x\"; style: muted; color: red; align: center } }")
        val el = p.root.single() as WNode.Element
        assertEquals(Str("muted"), el.props["style"]!!.const)
        assertEquals("red", (el.props["color"]!!.const as Col).theme)
        assertEquals(Str("center"), el.props["align"]!!.const)
    }

    @Test fun enumWordsWinOverNamesTheyShadow() {
        val p = Compiler.compile("tile {\n  source top = clock every 1m\n  component Stat(label) { Text { text: label; style: label } }\n  Row { align: top; Stat { label: \"cpu\" } }\n}")
        val row = p.root.single() as WNode.Element
        assertEquals(Str("top"), row.props["align"]!!.const)
        val text = (row.children.single() as WNode.Use).body.single() as WNode.Element
        assertEquals(Str("label"), text.props["style"]!!.const)
    }

    @Test fun colorLiteralsAndHelpers() {
        val p = Compiler.compile("tile { Text { text: \"x\"; color: #ff000080 } }")
        val c = (p.root.single() as WNode.Element).props["color"]!!.const as Col
        assertEquals(0x80ff0000.toInt(), c.argb)
        assertEquals("#ff808080", text("mix(#000000, #ffffff, 0.5)"))
    }

    @Test fun json() {
        assertEquals(Obj(mapOf("a" to Lst(listOf(Num(1.0), Str("x\n"), TRUE, Null)))), Json.parse("""{"a": [1, "x\n", true, null]}"""))
        assertEquals(Str("not json"), Json.parseOrText("not json"))
    }

    @Test fun chunkMakesRows() {
        assertEquals("[[1, 2], [3, 4], [5]]", text("chunk([1, 2, 3, 4, 5], 2)"))
        assertEquals("[]", text("chunk([], 3)"))
        assertEquals("[[1], [2]]", text("chunk([1, 2], 0)"))
        assertEquals("[[1, 2]]", text("chunk([1, 2], 5)"))
        assertEquals("r0:a,b r1:c", text("join(chunk([\"a\", \"b\", \"c\"], 2).map((row, i) => \"r\" + i + \":\" + join(row, \",\")), \" \")"))
    }

    @Test fun hostileInputFailsAsCompileErrors() {
        // Other scripts' digits are digits to isDigit() but not to toDouble().
        assertTrue(compileError("tile { Text { text: \u0663 } }").contains("unexpected character"))
        assertTrue(compileError("tile { Text { text: 1\u0663 } }").contains("unexpected character"))
        assertTrue(compileError("tile { Text { text: ${"(".repeat(50_000)}1${")".repeat(50_000)} } }").contains("too deeply nested"))
        assertTrue(compileError("tile { Text { text: ${List(100_000) { "1" }.joinToString("+")} } }").contains("too deeply nested"))
        assertTrue(compileError("tile {\n source c = clock every sqrt(-1)\n Text { text: c.time } }").contains("every takes an interval"))
    }

    @Test fun constantFoldingBudgetIsPerCompile() {
        val src = "tile { Text { text: len([${List(1000) { "str(1)" }.joinToString(", ")}]) } }"
        repeat(250) { Compiler.compile(src) }
    }

    @Test fun padWidthIsCapped() {
        assertEquals(Builtins.MAX_LIST, text("pad(\"x\", w)", "state w = 2000000000").length)
    }

    @Test fun jsonNestingIsLimited() {
        try {
            Json.parse("[".repeat(100_000))
            fail("expected a json error")
        } catch (e: WidgetError) {
            assertTrue(e.message!!.contains("nested too deeply"))
        }
        assertEquals(Str("[".repeat(100_000)), Json.parseOrText("[".repeat(100_000)))
        assertEquals(Lst(listOf(Lst(emptyList()))), Json.parse("[[]]"))
    }

    @Test fun encEncodesAValueAsOneUrlComponent() {
        assertEquals("a%20b%2Fc%3Fd%26e%23f%3Dg", text("enc(\"a b/c?d&e#f=g\")"))
        assertEquals("%C3%BC", text("enc(\"ü\")"))
        assertEquals("", text("enc(null)"))
        assertEquals("3", text("enc(3)"))
    }

    @Test fun fmtTimeFollowsLanguageChanges() {
        val was = Locale.getDefault()
        try {
            // Noon on Sunday 4 January 1970 in UTC: the same day from UTC-12 to UTC+11.
            val sunday = "fmtTime(${3 * 86400 + 43200}, \"EEEE MMMM\")"
            Locale.setDefault(Locale.ENGLISH)
            assertEquals("Sunday January", text(sunday))
            Locale.setDefault(Locale.GERMAN)
            assertEquals("Sonntag Januar", text(sunday))
        } finally {
            Locale.setDefault(was)
        }
    }

    private fun <T> inLocale(
        locale: Locale,
        f: () -> T,
    ): T {
        val was = Locale.getDefault()
        Locale.setDefault(locale)
        try {
            return f()
        } finally {
            Locale.setDefault(was)
        }
    }

    private fun widgetError(expr: String): String =
        try {
            text(expr)
            fail("expected an error")
            ""
        } catch (e: WidgetError) {
            e.message!!
        }

    @Test fun parseTimeReadsIsoDates() {
        assertEquals("1792231440", text("parseTime(\"2026-10-17T10:04:00Z\")"))
        assertEquals("1792231440", text("parseTime(\"2026-10-17T12:04:00+02:00\")"))
        assertEquals("1792231440", text("parseTime(\"2026-10-17T12:04+0200\")"))
        assertEquals("1792231440", text("parseTime(\"2026-10-17 05:04:00-05\")"))
        assertEquals("40.25", text("parseTime(\"2026-10-17T10:04:00.250Z\") % 100"))
        assertEquals("1792231440", text("parseTime(\"20261017T100400Z\")"))
        assertEquals("1792195200", text("parseTime(\"2026-10-17\", \"\", \"UTC\")"))
        assertEquals("1792188000", text("parseTime(\"2026-10-17\", null, \"Europe/Berlin\")"))
        assertEquals("1792195200", text("parseTime(\"20261017\", \"\", \"UTC\")"))
        assertEquals("null", text("parseTime(\"tomorrow\")"))
        assertEquals("null", text("parseTime(\"2026-13-40\")"))
        assertEquals("null", text("parseTime(null)"))
    }

    @Test fun parseTimeReadsFeedDates() {
        assertEquals("1792231440", text("parseTime(\"Sat, 17 Oct 2026 10:04:00 GMT\")"))
        assertEquals("1792231440", text("parseTime(\"Sat, 17 Oct 2026 12:04:00 +0200\")"))
        assertEquals("1792231440", text("parseTime(\"Sat, 17 Oct 2026 03:04:00 PDT\")"))
        assertEquals("1792231440", text("parseTime(\"17 Oct 2026 10:04 UT\")"))
    }

    @Test fun parseTimeTakesAPattern() {
        inLocale(Locale.GERMAN) {
            assertEquals("1792231440", text("parseTime(\"Oct 17, 2026 10:04 AM\", \"MMM d, yyyy h:mm a\", \"UTC\")"))
            assertEquals("1792231440", text("parseTime(\"oct 17, 2026 10:04 am\", \"MMM d, yyyy h:mm a\", \"UTC\")"))
        }
        assertEquals("1792231440", text("parseTime(\"17.10.2026 12:04 +02:00\", \"dd.MM.yyyy HH:mm XXX\")"))
        assertEquals("1792195200", text("parseTime(\"17.10.2026\", \"dd.MM.yyyy\", \"UTC\")"))
        val today = java.time.LocalDate.now(java.time.ZoneOffset.UTC).toEpochDay() * 86400
        assertEquals("${today + 10 * 3600 + 4 * 60}", text("parseTime(\"10:04\", \"HH:mm\", \"UTC\")"))
        assertEquals("null", text("parseTime(\"10h04\", \"HH:mm\", \"UTC\")"))
        assertTrue(widgetError("parseTime(\"x\", \"HH:mm{\")").contains("bad time pattern"))
    }

    @Test fun fmtTimeTakesAZoneAndALanguage() {
        assertEquals("05:30", text("fmtTime(0, \"HH:mm\", \"Asia/Kolkata\")"))
        assertEquals("02:00", text("fmtTime(0, \"HH:mm\", \"+02:00\")"))
        assertEquals("Sonntag", text("fmtTime(${3 * 86400 + 43200}, \"EEEE\", \"UTC\", \"de\")"))
        inLocale(Locale.GERMAN) { assertEquals("Sunday", text("fmtTime(${3 * 86400 + 43200}, \"EEEE\", null, \"en\")")) }
        assertEquals("3:07", text("fmtTime(187, \"m:ss\", \"UTC\")"))
        assertTrue(compileError("tile {\n Text { text: fmtTime(0, \"HH\", \"Mars/Olympus\") } }").contains("unknown time zone 'Mars/Olympus'"))
        assertTrue(widgetError("fmtTime(0, \"HH\", str(\"Mars/Olympus\") + tileWidth)").contains("unknown time zone"))
        assertEquals("00", text("fmtTime(0, \"mm\")"))
    }

    @Test fun fmtAgoIsShort() {
        assertEquals("now", text("fmtAgo(0, 59)"))
        assertEquals("5m", text("fmtAgo(0, 300)"))
        assertEquals("2h", text("fmtAgo(0, 7300)"))
        assertEquals("3d", text("fmtAgo(0, 3 * 86400)"))
        assertEquals("2w", text("fmtAgo(0, 20 * 86400)"))
        assertEquals("1y", text("fmtAgo(0, 400 * 86400)"))
        assertEquals("in 10m", text("fmtAgo(600, 0)"))
        assertEquals("null", text("fmtAgo(null, 5)"))
        assertEquals("null", text("fmtAgo(5, null)"))
    }

    @Test fun fmtNumGroupsAndCompacts() {
        inLocale(Locale.ENGLISH) {
            assertEquals("1,234,568", text("fmtNum(1234567.891)"))
            assertEquals("1,234.50", text("fmtNum(1234.5, 2)"))
            assertEquals("-12", text("fmtNum(\"-12.4\")"))
            assertEquals("0", text("fmtNum(-0.2)"))
            assertEquals("950", text("fmtNum(950, {compact: true})"))
            assertEquals("1.5k", text("fmtNum(1500, {compact: true})"))
            assertEquals("2k", text("fmtNum(2000, {compact: true})"))
            assertEquals("12k", text("fmtNum(12345, {compact: true})"))
            assertEquals("1M", text("fmtNum(999999, {compact: true})"))
            assertEquals("2.5B", text("fmtNum(2500000000, {compact: true})"))
            assertEquals("-1.5k", text("fmtNum(-1500, {compact: true})"))
            assertEquals("1.23k", text("fmtNum(1234, {compact: true, digits: 2})"))
            assertEquals("4.5", text("fmtNum(4.5, {compact: true})"))
            assertEquals("+3.2", text("fmtNum(3.2, {digits: 1, sign: true})"))
            assertEquals("-3.2", text("fmtNum(-3.2, {digits: 1, sign: true})"))
            assertEquals("0.0", text("fmtNum(-0.01, {digits: 1, sign: true})"))
            assertEquals("+1.5k", text("fmtNum(1500, {compact: true, sign: true})"))
            assertEquals("null", text("fmtNum(null)"))
            assertTrue(widgetError("fmtNum(1, \"lots\")").contains("fmtNum takes a number of digits"))
        }
        inLocale(Locale.GERMAN) {
            assertEquals("1.234,50", text("fmtNum(1234.5, 2)"))
            assertEquals("1,5k", text("fmtNum(1500, {compact: true})"))
        }
        inLocale(Locale.forLanguageTag("ar-EG")) {
            assertEquals("١k", text("fmtNum(1000, {compact: true})"))
            assertEquals("١٫٥k", text("fmtNum(1500, {compact: true})"))
        }
    }

    @Test fun hashAndSeededShuffleMatchTheQuickshellRuntime() {
        // The same numbers as runtimes/quickshell's JavaScript, which copies these two functions.
        assertEquals("0.10352621669881046", text("hash(\"a\")"))
        assertEquals("0.47707845945842564", text("hash(7)"))
        assertEquals("0.4710701135918498", text("hash(\"seed\", 3)"))
        assertEquals("0.1301283857319504", text("hash(\"ab\", \"c\")"))
        assertEquals("0.9770175418816507", text("hash(\"a\", \"bc\")"))
        assertEquals("0.20254519511945546", text("hash(1792231445.5)"))
        assertEquals("0.31604075129143894", text("hash([1, 2.5])"))
        assertEquals("0.5861964426003397", text("hash({a: 1})"))
        assertEquals("[9, 3, 4, 1, 6, 8, 7, 5, 10, 2]", text("shuffle(range(1, 11), 42)"))
        assertEquals("[b, c, d, a]", text("shuffle([\"a\", \"b\", \"c\", \"d\"], \"x\")"))
    }

    @Test fun randomOnlyInHandlersAndFirstValues() {
        val p = Compiler.compile("tile {\n state roll = random(1, 6)\n state order = []\n onTap: { roll = random(1, 6); order = shuffle(range(5)) }\n Text { text: roll } }")
        val host = TestHost(p)
        val seen = HashSet<Value>()
        repeat(200) {
            p.onTap!!.run(Env.root(host), emptyList())
            seen += host.slots[0]
            assertEquals((0 until 5).map { Num(it.toDouble()) }, (host.slots[1] as Lst).items.sortedBy { (it as Num).v })
        }
        assertEquals((1..6).map { Num(it.toDouble()) }.toSet(), seen)
        val e = compileError("tile {\n let r = random()\n Text { text: r } }")
        assertTrue(e, e.contains("random() gives a new number each time it's read"))
        assertTrue(compileError("tile {\n Text { text: shuffle([1, 2]) } }").contains("give it a seed"))
    }

    @Test fun randomRanges() {
        val p = Compiler.compile("tile {\n state a = 0\n state b = 0\n state c = 0\n onTap: { a = random(); b = random(3); c = random(6, 4) }\n Text { text: a } }")
        val host = TestHost(p)
        repeat(100) {
            p.onTap!!.run(Env.root(host), emptyList())
            val a = (host.slots[0] as Num).v
            assertTrue(a >= 0 && a < 1)
            assertTrue((host.slots[1] as Num).v in setOf(0.0, 1.0, 2.0))
            assertTrue((host.slots[2] as Num).v in setOf(4.0, 5.0, 6.0))
        }
    }

    @Test fun setAndRemoveCopyListsAndMaps() {
        assertEquals("[1, 9, 3]", text("set([1, 2, 3], 1, 9)"))
        assertEquals("[1, 2, 9]", text("set([1, 2, 3], -1, 9)"))
        assertEquals("[1, 2, 3]", text("set([1, 2, 3], 5, 9)"))
        assertEquals("{a: 1, b: 3}", text("set({a: 1, b: 2}, \"b\", 3)"))
        assertEquals("{a: 1, c: 3}", text("set({a: 1}, \"c\", 3)"))
        assertEquals("{a: 1}", text("set(null, \"a\", 1)"))
        assertEquals("[1, 3]", text("remove([1, 2, 3], 1)"))
        assertEquals("[1, 2]", text("remove([1, 2, 3], -1)"))
        assertEquals("[1, 2, 3]", text("remove([1, 2, 3], \"x\")"))
        assertEquals("{b: 2}", text("remove({a: 1, b: 2}, \"a\")"))
        val p = Compiler.compile("tile {\n state xs = [1, 2, 3]\n onTap: xs = set(xs, 0, xs[0] + 10)\n Text { text: xs } }")
        val host = TestHost(p)
        p.onTap!!.run(Env.root(host), emptyList())
        assertEquals("[11, 2, 3]", host.slots[0].toString())
    }

    @Test fun mergeReduceScanGroupBy() {
        assertEquals("{a: 1, b: 3, c: 4}", text("merge({a: 1, b: 2}, {b: 3}, null, {c: 4})"))
        assertEquals("{a: 1, b: 3}", text("{a: 1, b: 2}.merge({b: 3})"))
        assertEquals("24", text("reduce([2, 3, 4], (p, x) => p * x, 1)"))
        assertEquals("3", text("[5, 9, 2].reduce((best, x, i) => x > 8 ? i + 2 : best, 0)"))
        assertEquals("start", text("reduce([], (a, x) => a + x, \"start\")"))
        assertEquals("[1, 3, 6, 10]", text("scan([1, 2, 3, 4], (sum, x) => sum + x, 0)"))
        assertEquals("{odd: [1, 3], even: [2]}", text("groupBy([1, 2, 3], x => x % 2 == 1 ? \"odd\" : \"even\")"))
        assertEquals("[]", text("keys(groupBy([], x => x))"))
    }

    @Test fun toJsonCapitalizeFlattenAndInverseTrig() {
        assertEquals("{\"a\":[1,\"x\",null,true],\"b\":{\"c\":0.5}}", text("toJson({a: [1, \"x\", null, true], b: {c: 0.5}})"))
        assertEquals("\"say \\\"hi\\\"\"", text("toJson(\"say \\\"hi\\\"\")"))
        assertTrue(compileError("tile {\n Text { text: toJson([accent]) } }").contains("toJson takes numbers"))
        assertTrue(widgetError("toJson([tileWidth, accent])").contains("toJson takes numbers"))
        assertEquals("Hello world", text("capitalize(\"hello world\")"))
        assertEquals("", text("capitalize(\"\")"))
        assertEquals("null", text("capitalize(null)"))
        assertEquals("[1, 2, [3, [4]]]", text("flatten([1, [2, [3, [4]]]])"))
        assertEquals("[1, 2, 3, [4]]", text("flatten([1, [2, [3, [4]]]], 2)"))
        assertEquals("[1, 2, 3, 4]", text("flatten([1, [2, [3, [4]]]], 10)"))
        assertEquals("90", text("round(deg(asin(1)))"))
        assertEquals("60", text("round(deg(acos(0.5)))"))
    }

    private fun tap(
        h: String,
        decls: String = "",
    ): String {
        val p = Compiler.compile("tile {\n state a = 0\n state b = 0\n state c = 0\n $decls\n onTap: $h\n Text { text: a } }")
        val host = TestHost(p)
        p.onTap!!.run(Env.root(host), listOf(Num(5.0), Num(7.0)))
        return "a=${host.slots[0]} b=${host.slots[1]} c=${host.slots[2]}" + host.actions.joinToString("") { "; $it" }
    }

    @Test fun aHandlerThatRunsOutOfStackOrMemoryIsReported() {
        val p = Compiler.compile("tile {\n state a = 0\n onTap: { a = 1 }\n Text { text: a } }")
        for (error in listOf(StackOverflowError(), OutOfMemoryError())) {
            val reports = ArrayList<String>()
            val host =
                object : Host by TestHost(p) {
                    override fun write(
                        slot: Int,
                        value: Value,
                    ) = throw error

                    override fun report(message: String) {
                        reports += message
                    }
                }
            p.onTap!!.run(Env.root(host), listOf(Num(5.0), Num(7.0)))
            assertEquals(1, reports.size)
        }
    }

    @Test fun ifInHandlersChooses() {
        assertEquals("a=1 b=0 c=0", tap("{ if x < 6 { a = 1 } else { b = 1 } }"))
        assertEquals("a=0 b=1 c=0", tap("{ if x > 6 { a = 1 } else { b = 1 } }"))
        assertEquals("a=0 b=0 c=1", tap("{ if x > 6 { a = 1 } else if y > 6 { c = 1 } else { b = 1 } }"))
        assertEquals("a=0 b=0 c=0", tap("{ if x > 6 { a = 1 } else if y > 9 { c = 1 } }"))
        assertEquals("a=2 b=0 c=0", tap("if x == 5 { if y == 7 { a = 2 } else { a = 3 } }"))
        assertEquals("a=0 b=0 c=0; ask on", tap("{ if a == 1 { open(\"Clock\") }; if a == 0 { ask(\"on\") } }"))
    }

    @Test fun letInHandlersNamesAValue() {
        assertEquals("a=12 b=0 c=12", tap("{ let sum = x + y; a = sum; a = 100; c = sum; a = sum }"))
        assertEquals("a=1 b=5 c=0", tap("{ let old = a; a = 1; b = old + x }"))
        assertEquals("a=2 b=0 c=0", tap("{ if x == 5 { let k = 2; if y == 7 { a = k } } }"))
        assertTrue(compileError("tile {\n state a = 0\n onTap: { if true { let k = 2 }; a = k }\n Text { text: a } }").contains("unknown name 'k'"))
        assertTrue(compileError("tile {\n state a = 0\n onTap: { a = k; let k = 2 }\n Text { text: a } }").contains("unknown name 'k'"))
        assertEquals("a=[6, 7] b=0 c=0", tap("{ let base = x; a = [1, 2].map(i => i + base) }"))
        assertEquals("a=0 b=0 c=0", tap("{ let = 3 }", "state let = 0"))
    }

    @Test fun ifAndLetInHandlersSayWhatsWrong() {
        assertTrue(compileError("tile {\n state a = 0\n onTap: { let a = 1 }\n Text { text: a } }").contains("'a' is already a name here"))
        assertTrue(compileError("tile {\n state a = 0\n onTap: { let x = 1 }\n Text { text: a } }").contains("'x' is already a name here"))
        assertTrue(compileError("tile {\n state a = 0\n onTap: { let k = 1; k = 2 }\n Text { text: a } }").contains("'k' is a let or a value given to the handler"))
        assertTrue(compileError("tile {\n state a = 0\n onTap: if a a = 1\n Text { text: a } }").contains("expected '{'"))
    }

    @Test fun assigningAStateNamedLikeALocalStillWorks() {
        val p = Compiler.compile("tile {\n state x = 0\n for x in [1, 2] { Text { text: x; onTap: x = 5 } } }")
        val host = TestHost(p)
        ((p.root.single() as WNode.For).body.single() as WNode.Element).tap!!.run(Env.root(host).child(Num(1.0), Num(0.0)), emptyList())
        assertEquals(Num(5.0), host.slots[0])
    }
}
