package dev.omalauncher.widgets.lang

interface Host {
    fun read(slot: Int): Value

    fun write(
        slot: Int,
        value: Value,
    )

    fun theme(name: String): Int?

    /** Seconds since the tile came on screen. Only a Canvas asks. */
    fun time(): Double = 0.0

    /** Where the tile stands: tileWidth, tileHeight and tileSize. */
    fun place(name: String): Value = Null

    fun act(
        name: String,
        args: List<Value>,
    )

    val budget: Budget

    fun report(message: String) {}
}

class Budget(
    private val limit: Int = 200_000,
    /** Each match gives up after half a second, but a map of them held the main thread past Android's five-second ANR. */
    private val regexNanos: Long = 1_000_000_000L,
) {
    var steps = 0
        private set
    private val depthOnThread = ThreadLocal.withInitial { IntArray(1) }
    private var regexLeft = 0L

    private fun start(): IntArray {
        val depth = depthOnThread.get()
        if (depth[0]++ == 0) {
            steps = 0
            regexLeft = regexNanos
        }
        return depth
    }

    fun <T> run(block: () -> T): T {
        val depth = start()
        try {
            return block()
        } finally {
            depth[0]--
        }
    }

    fun eval(
        ev: Ev,
        env: Env,
    ): Value {
        val depth = start()
        try {
            return ev(env)
        } finally {
            depth[0]--
        }
    }

    fun regexLeft(): Long = if (depthOnThread.get()[0] == 0) Long.MAX_VALUE else regexLeft

    fun regexSpent(nanos: Long) {
        if (depthOnThread.get()[0] > 0) regexLeft -= nanos
    }

    fun tick(n: Int = 1) {
        steps += n
        if (steps > limit) throw WidgetError("too much work in one update (over $limit steps)")
    }
}

class Env(
    val host: Host,
    val parent: Env?,
    val slots: Array<out Any?>,
) {
    fun local(
        depth: Int,
        index: Int,
    ): Value {
        var e = this
        repeat(depth) { e = e.parent!! }
        return when (val s = e.slots[index]) {
            is Value -> s
            is Ev -> s(e).also { @Suppress("UNCHECKED_CAST") (e.slots as Array<Any?>)[index] = it }
            else -> @Suppress("UNCHECKED_CAST") (s as () -> Value)()
        }
    }

    fun child(vararg values: Value) = Env(host, this, values)

    fun childLazy(slots: Array<() -> Value>) = Env(host, this, slots)

    fun lets(values: List<Ev>) = Env(host, this, Array<Any?>(values.size) { values[it] })

    companion object {
        private val NONE = emptyArray<Any?>()

        fun root(host: Host) = Env(host, null, NONE)
    }
}

class Ev internal constructor(
    val const: Value?,
    private val f: (Env) -> Value,
    internal val fast: Fast?,
    private val slow: Ev? = null,
) {
    constructor(const: Value?, f: (Env) -> Value) : this(const, f, null)

    var items: List<Ev>? = null
        internal set

    operator fun invoke(env: Env): Value = const ?: f(env)

    fun num(
        env: Env,
        default: Double,
    ): Double {
        if (fast != null) {
            val d = fast.of(env)
            if (!d.isNaN()) return d
            if (slow != null) return slow(env).let { if (it is Num) it.v else it.num() ?: default }
        }
        val v = invoke(env)
        return if (v is Num) v.v else v.num() ?: default
    }

    companion object {
        fun of(v: Value) = Ev(v, { v }, (v as? Num)?.let { n -> Fast { n.v } })
    }
}

internal fun interface Fast {
    fun of(env: Env): Double
}

class Action(
    val params: List<String>,
    val run: (Env, List<Value>) -> Unit,
)

sealed interface WNode {
    val pos: Int

    class Element(
        val kind: String,
        val props: Map<String, Ev>,
        val tap: Action?,
        /** A slider was let go, or a field has other words in it. */
        val change: Action?,
        /** What was typed is sent. */
        val submit: Action?,
        /** How long each of these takes to its new value, in seconds, or what kind of spring it is on. */
        val glides: Map<String, Ev>,
        /** A Canvas that is drawn anew as time goes on. */
        val moves: Boolean,
        val children: List<WNode>,
        override val pos: Int,
    ) : WNode

    class If(
        val cond: Ev,
        val then: List<WNode>,
        val orElse: List<WNode>,
        override val pos: Int,
    ) : WNode

    class For(
        val list: Ev,
        val key: Ev?,
        val body: List<WNode>,
        override val pos: Int,
    ) : WNode

    class Lets(
        val values: List<Ev>,
        val children: List<WNode>,
        override val pos: Int,
    ) : WNode

    class Use(
        val component: String,
        val args: List<Ev>,
        val wrapper: Map<String, Ev>,
        val body: List<WNode>,
        override val pos: Int,
    ) : WNode

    class Draw(
        val op: String,
        val args: List<Ev>,
        val named: Map<String, Ev>,
        val children: List<WNode>?,
        override val pos: Int,
    ) : WNode
}

sealed interface Global {
    val name: String

    class Source(
        override val name: String,
        val kind: SourceKind,
        val arg: Ev?,
        /** Seconds between two readings. The house tells by itself, and a script says how often it runs. */
        val every: Double,
        val json: Boolean = false,
        val headers: Ev? = null,
    ) : Global

    class State(
        override val name: String,
        val init: Ev,
        /** What it holds is kept for the next time, by its name. */
        val persist: Boolean = false,
    ) : Global

    class Let(
        override val name: String,
        val value: Ev,
    ) : Global
}

enum class SourceKind { WEB, CLOCK, SKY, HOUSE, SCRIPT, MEDIA, NOTES, CHATS, /** An MCP server or an API the owner connected, asked by the Mac. */ FROM }

class Program(
    val name: String,
    /** Of the language it was written for. */
    val version: Int,
    val size: String,
    val padding: Double,
    val background: Ev?,
    /** One sentence for a screen reader. */
    val says: Ev?,
    val globals: List<Global>,
    val root: List<WNode>,
    val onTap: Action?,
    val nodeCount: Int,
    /** Servers that would get text from the owner's chats or notifications. */
    val leaks: List<String> = emptyList(),
) {
    val sources get() = globals.filterIsInstance<Global.Source>()
}
