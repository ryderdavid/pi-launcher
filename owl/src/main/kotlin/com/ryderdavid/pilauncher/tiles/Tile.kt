package com.ryderdavid.pilauncher.tiles

import dev.omalauncher.widgets.lang.Action
import dev.omalauncher.widgets.lang.Budget
import dev.omalauncher.widgets.lang.Builtins
import dev.omalauncher.widgets.lang.Env
import dev.omalauncher.widgets.lang.Global
import dev.omalauncher.widgets.lang.Host
import dev.omalauncher.widgets.lang.Null
import dev.omalauncher.widgets.lang.Num
import dev.omalauncher.widgets.lang.Program
import dev.omalauncher.widgets.lang.Str
import dev.omalauncher.widgets.lang.Value
import dev.omalauncher.widgets.lang.WNode
import dev.omalauncher.widgets.lang.WidgetError
import dev.omalauncher.widgets.lang.text
import dev.omalauncher.widgets.lang.textFields
import dev.omalauncher.widgets.lang.textOrNull

/** Where a tile stands, in dp, and the colours it gets there. Inside the tile, tileWidth and tileHeight are what its padding leaves. */
data class Place(val width: Double, val height: Double, val size: String, val colors: Map<String, Int>)

/** A tile worked out for one moment. It holds plain values only, so the screen draws it without working anything out. */
class Picture(val parts: List<Part>, /** One sentence for a screen reader. */ val says: String?, val background: Value, val padding: Double, val tap: Tap?, /** What it took, to compare with the limit. */ val steps: Int)

/** One part, with everything it was told. */
class Part(
    val kind: String, val props: Map<String, Value>, val parts: List<Part> = emptyList(), val tap: Tap? = null, val canvas: Tile.Canvas? = null,
    /** The same for the same part each time the tile is worked out, so what was typed or is gliding goes on. */ val key: String = "",
    val change: Tap? = null, val submit: Tap? = null, /** How each of these gets to a new value. */ val glides: Map<String, Value> = emptyMap(),
)

/** One thing drawn on a Canvas. */
class Stroke(val op: String, val args: List<Value>, val named: Map<String, Value>, val inside: List<Stroke>)

/** What a touch does. It keeps what its place in the tile knew, such as which row of a list it is. */
class Tap internal constructor(internal val action: Action, internal val env: Env)

/** Something a touch asked for. */
data class Act(val name: String, val args: List<Value>)

/** Says what went wrong and, when that is known, at which place in the file. */
class TileFault(message: String, val pos: Int? = null) : RuntimeException(message)

/**
 * One tile at work. It keeps the last answer of each source and what the owner tapped, and turns them into a [Picture].
 *
 * Everything in here belongs on one thread at a time, and never on the main one.
 */
class Tile(val program: Program, limit: Int = LIMIT, /** What the owner put into it earlier, by the names of its states. */ saved: Map<String, Value> = emptyMap()) {
    private val values = Array<Value>(program.globals.size) { Null }
    private val firsts = Array<Value>(program.globals.size) { Null }
    private val lets = arrayOfNulls<Value>(program.globals.size)
    private var place = Place(0.0, 0.0, program.size, emptyMap())
    private val acts = ArrayList<Act>()
    /** The sources it has looked at so far. */
    val read = HashSet<String>()
    /** What the last update took. */
    val steps get() = host.budget.steps
    private var fault: String? = null
    private var moment = 0.0
    /** Where in the tile the part stands that is being worked out: through which loops and components. */
    private var path = ""
    private var count = 0

    private val host: Host = object : Host {
        override val budget = Budget(limit)
        override fun read(slot: Int): Value = when (val global = program.globals[slot]) {
            is Global.Let -> lets[slot] ?: global.value(root).also { lets[slot] = it }
            else -> values[slot].also { if (global is Global.Source) read += global.name }
        }
        override fun write(slot: Int, value: Value) { values[slot] = value; forget() }
        override fun theme(name: String) = place.colors[name]
        override fun place(name: String): Value = when (name) { "tileWidth" -> Num((place.width - 2 * program.padding).coerceAtLeast(0.0)); "tileHeight" -> Num((place.height - 2 * program.padding).coerceAtLeast(0.0)); else -> Str(place.size) }
        override fun time() = moment
        override fun act(name: String, args: List<Value>) { acts += Act(name, args) }
        override fun report(message: String) { fault = message }
    }
    private val root: Env = Env.root(host)

    init { guarded(null) { program.globals.forEachIndexed { slot, global -> if (global is Global.State) {
        firsts[slot] = global.init(root)
        values[slot] = saved[global.name]?.takeIf { global.persist && fits(it, firsts[slot]) } ?: firsts[slot]
    } } } }

    /** Another version may have used the name for something else. */
    private fun fits(value: Value, first: Value) = first == Null || value == Null || value::class == first::class
    /** What has to be there again next time. What still has its first value isn't in it, so a later version can bring a better one. */
    fun held(): Map<String, Value> = buildMap { program.globals.forEachIndexed { slot, global -> if (global is Global.State && global.persist && this@Tile.values[slot] != firsts[slot]) put(global.name, this@Tile.values[slot]) } }

    private fun forget() = lets.fill(null)

    /** What a source answered. True when that is news. */
    fun put(source: Global.Source, value: Value): Boolean {
        val slot = program.globals.indexOf(source)
        if (values[slot] == value) return false
        values[slot] = value; forget()
        return true
    }

    /** The address, thing or script a source asks for now. Null while part of it isn't known yet. */
    fun asks(source: Global.Source): String? = source.arg?.let { guarded(null) { it(root) } }.textOrNull()
    fun headers(source: Global.Source): Map<String, String> = source.headers?.let { guarded(null) { it(root) } }.textFields()

    /** Throws a [TileFault] when it can't be done. The last picture is then still the best there is. */
    fun work(at: Place): Picture {
        if (at != place) { place = at; forget() }
        count = 0; path = ""
        return guarded(null) {
            val parts = parts(program.root, root)
            Picture(parts, program.says?.invoke(root)?.takeIf { it != Null }?.text(), program.background?.invoke(root) ?: Null, program.padding, program.onTap?.let { Tap(it, root) }, host.budget.steps)
        }
    }

    /** Does what a touch does to the tile itself, and returns what it asks of the launcher. [x] and [y] are in dp. */
    fun touch(tap: Tap, x: Double, y: Double): List<Act> = touch(tap, listOf(Num(x), Num(y)))
    /** For a slider or a field, [given] is its new value. */
    fun touch(tap: Tap, given: List<Value>): List<Act> {
        acts.clear(); fault = null
        tap.action.run(tap.env, given)
        fault?.let { throw TileFault(it) }
        return acts.toList()
    }

    private fun <T> guarded(pos: Int?, work: () -> T): T = try {
        host.budget.run(work)
    } catch (e: WidgetError) { throw TileFault(e.message ?: "it failed", pos)
    } catch (_: StackOverflowError) { throw TileFault("too deeply nested", pos)
    } catch (_: OutOfMemoryError) { throw TileFault("out of memory", pos) }

    /** A failure further in knows its place better. */
    private fun <T> at(pos: Int, work: () -> T): T = try { work() } catch (e: WidgetError) { throw TileFault(e.message ?: "it failed", pos) }

    private fun tick(most: Int, what: String) { host.budget.tick(); if (++count > most) throw WidgetError("more than $most $what") }

    private fun parts(nodes: List<WNode>, env: Env): List<Part> = ArrayList<Part>(nodes.size).also { out -> for (node in nodes) part(node, env, out) }

    private fun part(node: WNode, env: Env, out: MutableList<Part>): Unit = at(node.pos) {
        when (node) {
            is WNode.Element -> {
                tick(PARTS, "parts")
                if (node.props["visible"]?.invoke(env)?.truthy == false) return@at
                val canvas = if (node.kind == "Canvas") Canvas(node, env) else null
                out += Part(node.kind, node.props.mapValues { it.value(env) }, if (canvas == null) parts(node.children, env) else emptyList(), node.tap?.let { Tap(it, env) }, canvas, "$path:${node.pos}",
                    node.change?.let { Tap(it, env) }, node.submit?.let { Tap(it, env) }, if (node.glides.isEmpty()) emptyMap() else node.glides.mapValues { it.value(env) })
            }
            is WNode.Use -> {
                val inner = root.child(*Array(node.args.size) { node.args[it](env) })
                within(node.pos) {
                    if (node.wrapper.isEmpty()) for (child in node.body) part(child, inner, out)
                    else if (node.wrapper["visible"]?.invoke(env)?.truthy != false) { tick(PARTS, "parts"); out += Part("Box", node.wrapper.mapValues { it.value(env) }, parts(node.body, inner), key = path) }
                }
            }
            is WNode.If -> for (child in if (node.cond(env).truthy) node.then else node.orElse) part(child, env, out)
            is WNode.For -> each(node, env) { child, inner -> part(child, inner, out) }
            is WNode.Lets -> env.lets(node.values).let { inner -> for (child in node.children) part(child, inner, out) }
            is WNode.Draw -> {}
        }
    }

    private inline fun within(step: Any, work: () -> Unit) { val was = path; path = "$was/$step"; work(); path = was }

    private inline fun each(node: WNode.For, env: Env, body: (WNode, Env) -> Unit) {
        Builtins.iterable(node.list(env)).forEachIndexed { i, item ->
            host.budget.tick()
            val inner = env.child(item, Num(i.toDouble()))
            within(node.key?.invoke(inner) ?: i) { for (child in node.body) body(child, inner) }
        }
    }

    /** A drawing often depends on the room it gets, which is known only once the parts around it are laid out. So it is worked out after that. */
    inner class Canvas internal constructor(private val node: WNode.Element, private val env: Env) {
        /** It is drawn anew as time goes on. */
        val moves get() = node.moves
        /** On the tile's own thread, like everything else. */
        fun work(width: Double, height: Double, /** Seconds since it came on screen. */ time: Double = STILL): List<Stroke> { count = 0; path = ""; moment = time; return guarded(node.pos) { strokes(node.children, env.child(Num(width), Num(height))) } }

        private fun strokes(nodes: List<WNode>, env: Env): List<Stroke> = ArrayList<Stroke>(nodes.size).also { out -> for (child in nodes) stroke(child, env, out) }
        private fun stroke(node: WNode, env: Env, out: MutableList<Stroke>): Unit = at(node.pos) {
            when (node) {
                is WNode.Draw -> { tick(STROKES, "strokes on one Canvas"); out += Stroke(node.op, node.args.map { it(env) }, node.named.mapValues { it.value(env) }, node.children?.let { strokes(it, env) }.orEmpty()) }
                is WNode.If -> for (child in if (node.cond(env).truthy) node.then else node.orElse) stroke(child, env, out)
                is WNode.For -> each(node, env) { child, inner -> stroke(child, inner, out) }
                is WNode.Lets -> env.lets(node.values).let { inner -> for (child in node.children) stroke(child, inner, out) }
                is WNode.Element, is WNode.Use -> {}
            }
        }
    }

    companion object {
        /** Steps in one update before it is stopped: about a quarter of a second on the A35. See D3 in the design. */
        const val LIMIT = 200_000
        /** About 50 ms on the A35. Above it Pi is told to make the tile lighter. */
        const val HEAVY = 20_000
        /** What one frame of a moving drawing may take before Pi is told: see E1 in the design of make-tiles-livelier. */
        const val FRAME = 3_000
        const val PARTS = 500
        const val STROKES = 4_000
        /** The moment a moving drawing shows when it may not move, and in the pictures Pi gets. */
        const val STILL = 2.0
    }
}
