package dev.omalauncher.widgets.lang

/**
 * Turns the text of a tile into a [Program], or says where it is wrong and what to do about it. Those messages are what Pi corrects its
 * drafts by, so each names what would work.
 */
class Compiler private constructor(
    private val ast: TileAst,
) {
    companion object {
        const val MAX_NODES = 500

        private val PHONE = mapOf("media" to SourceKind.MEDIA, "notifications" to SourceKind.NOTES, "chats" to SourceKind.CHATS)

        /** Of the language. It goes up when a tile written for it would not work in an older app. */
        const val VERSION = 1

        fun compile(src: String): Program =
            try {
                Compiler(Parser.parse(src)).program()
            } catch (e: StackOverflowError) {
                throw CompileError("too deeply nested", 0)
            }
    }

    private class Scope(
        val parent: Scope?,
        val names: List<String>,
        var visible: Int = names.size,
    )

    private class Component(
        val params: List<String>,
        val defaults: List<Ev?>,
        val body: List<WNode>,
    )

    private val root = Scope(null, emptyList())

    /** Per compile: its budget is never reset, and compiles run on several threads. */
    private val constHost = ConstHost()
    private val globals = ArrayList<Global?>()
    private val slots = HashMap<String, Int>()
    private val states = HashSet<String>()
    private val components = HashMap<String, Component>()
    private var nodes = 0

    /** random() belongs in a handler or a state's first value: anywhere else it would change at every look. */
    private var chance = false

    /** In an address: a missing part makes the whole of it missing, so nothing half is asked for. */
    private var wholeOnly = false

    private fun <T> chancy(f: () -> T): T {
        val was = chance
        chance = true
        try {
            return f()
        } finally {
            chance = was
        }
    }

    private fun <T> whole(f: () -> T): T {
        val was = wholeOnly
        wholeOnly = true
        try {
            return f()
        } finally {
            wholeOnly = was
        }
    }

    private fun fail(
        msg: String,
        pos: Int,
    ): Nothing = throw CompileError(msg, pos)

    private fun program(): Program {
        val body = ast.body
        body.animations.firstOrNull()?.let { fail("animate belongs inside the part that glides", it.pos) }
        val props = HashMap<String, Prop>()
        for (p in body.props) {
            if (p.name !in TILE_PROPS) fail("a tile has no property '${p.name}' (${TILE_PROPS.joinToString()})", p.pos)
            if (props.put(p.name, p) != null) fail("'${p.name}' is set twice", p.pos)
        }
        val version = props["version"]?.let { constant(it.value, "version").num()?.toInt() ?: fail("version is a number, like version: 1", it.pos) } ?: 1
        if (version > VERSION) fail("this tile needs version $version of the language, and this app knows $VERSION: update the app", props.getValue("version").pos)
        val size = props["size"]?.let { p -> ((p.value as? Expr.Name)?.name ?: ((p.value as? Expr.Lit)?.value as? Str)?.v)?.takeIf { it in SIZES } ?: fail("size is ${SIZES.joinToString(" or ")}", p.pos) } ?: "wide"

        for (d in body.decls) {
            if (d.name in slots) fail("'${d.name}' is already declared", d.pos)
            if (d is Decl.Source || d is Decl.State) reserve(d.name, d.pos)
            if (d is Decl.State) states += d.name
        }
        for (d in body.decls) {
            when (d) {
                is Decl.Source -> globals[slots[d.name]!!] = source(d)
                is Decl.State -> globals[slots[d.name]!!] = Global.State(d.name, chancy { ex(d.init, root) }, d.persist)
                is Decl.Let -> {
                    val g = Global.Let(d.name, ex(d.value, root))
                    if (d.name in slots) fail("'${d.name}' is already declared", d.pos)
                    reserve(d.name, d.pos)
                    globals[slots[d.name]!!] = g
                }
                is Decl.Component -> {
                    if (d.name in components || d.name in KINDS) fail("'${d.name}' is already a node", d.pos)
                    components[d.name] = component(d)
                }
            }
        }
        val rootNodes = items(body.items, root, Children.UI)
        if (rootNodes.isEmpty()) fail("a tile needs at least one node, like Text { text: \"hi\" }", 0)
        return Program(
            name = ast.name ?: "tile",
            version = version,
            size = size,
            padding = props["padding"]?.let { constant(it.value, "padding").num() ?: fail("padding is a number, like padding: 16", it.pos) } ?: 16.0,
            background = props["background"]?.let { ex(it.value, root) },
            says = props["says"]?.let { ex(it.value, root) },
            globals = globals.map { it!! },
            root = rootNodes,
            onTap = handlers("a tile", body.handlers, root, emptySet())["onTap"],
            nodeCount = nodes,
            leaks = Leaks(body).servers(),
        )
    }

    private fun reserve(
        name: String,
        pos: Int,
    ) {
        if (name in Builtins.theme || name in Builtins.constants || name in PLACE || name == "clock") fail("'$name' is a built-in name", pos)
        slots[name] = globals.size
        globals += null
    }

    private fun constant(
        e: Expr,
        what: String,
    ): Value = ex(e, root).const ?: fail("$what must be constant", e.pos)

    private fun source(d: Decl.Source): Global.Source {
        val e = d.expr
        val every = d.every?.let { constant(it, "every").num()?.takeIf { s -> s > 0 } ?: fail("every takes an interval, like every 10m", it.pos) }

        fun noEvery(why: String) {
            if (d.every != null) fail(why, d.every.pos)
        }

        fun noJson() {
            if (d.json) fail("json goes with http(...), pi.script(...) and pi.from(...)", d.pos)
        }
        return when {
            e is Expr.Call && e.name == "http" -> {
                if (e.args.size !in 1..2 || e.named.isNotEmpty()) fail("http(\"https://...\") takes an address and optionally a map of headers", e.pos)
                Global.Source(d.name, SourceKind.WEB, address(e.args[0], root), (every ?: 300.0).coerceAtLeast(5.0), d.json, e.args.getOrNull(1)?.let { ex(it, root) })
            }
            e is Expr.Name && e.name == "clock" -> {
                noJson()
                Global.Source(d.name, SourceKind.CLOCK, null, (every ?: 60.0).coerceAtLeast(1.0))
            }
            pi(e) == "sky" -> {
                noJson()
                if (e is Expr.Call) fail("it's pi.sky, for the place the phone is at", e.pos)
                Global.Source(d.name, SourceKind.SKY, null, (every ?: 900.0).coerceAtLeast(60.0))
            }
            pi(e) == "house" -> {
                noJson()
                noEvery("pi.house tells by itself when something changes; it takes no every")
                val which = (e as? Expr.Call)?.let { it.args.drop(1).singleOrNull()?.takeIf { _ -> it.named.isEmpty() } ?: fail("pi.house(\"light\") takes one kind of thing or one thing, like \"light.kitchen\"; pi.house is all of them", e.pos) }
                Global.Source(d.name, SourceKind.HOUSE, which?.let { ex(it, root) }, 0.0)
            }
            pi(e) in PHONE -> {
                noJson()
                noEvery("pi.${pi(e)} tells by itself when something changes; it takes no every")
                if (e is Expr.Call) fail("it's pi.${e.name}, without anything in brackets", e.pos)
                Global.Source(d.name, PHONE.getValue(pi(e)!!), null, 0.0)
            }
            pi(e) == "script" -> {
                noEvery("a script says itself how often it runs; pi.script(...) takes no every")
                val name = ((e as? Expr.Call)?.args?.drop(1)?.singleOrNull() as? Expr.Lit)?.value as? Str ?: fail("pi.script(\"name\") takes the name of a script, as text", e.pos)
                Global.Source(d.name, SourceKind.SCRIPT, Ev.of(name), 0.0, d.json)
            }
            pi(e) == "from" -> {
                val given = (e as? Expr.Call)?.takeIf { it.named.isEmpty() }?.args?.drop(1).orEmpty()
                val name = (given.firstOrNull() as? Expr.Lit)?.value as? Str
                if (name == null || given.size !in 2..3) fail("pi.from(\"Name\", \"path or tool\", {values}) takes the name of a connection as text, then what to ask it", e.pos)
                val what = whole { ex(given[1], root) }; val values = given.getOrNull(2)?.let { if (it !is Expr.MapLit) fail("the values are written {name: value}", it.pos); ex(it, root) }
                Global.Source(d.name, SourceKind.FROM, Ev(null) { env ->
                    val asked = what(env); val with = values?.invoke(env) as? Obj
                    // Half a question isn't asked.
                    if (asked == Null || with?.fields?.values?.any { it == Null } == true) Null
                    else Str(Json.write(Obj(mapOf("name" to name, "what" to Str(asked.text()), "values" to (with ?: Obj(emptyMap())))))!!)
                }, (every ?: 900.0).coerceAtLeast(60.0), d.json)
            }
            else -> {
                val name = (e as? Expr.Call)?.name
                NOT_HERE[name]?.let { fail("$name(...) isn't here: $it", e.pos) }
                ((e as? Expr.Member)?.e ?: (e as? Expr.Call)?.args?.firstOrNull())?.let { if (it is Expr.Name && it.name == "pi") fail("pi has ${PI_SOURCES.joinToString()}", e.pos) }
                fail("a source is http(\"https://...\"), clock, pi.sky, pi.house, pi.house(\"light.kitchen\"), pi.media, pi.notifications, pi.chats, pi.script(\"name\") or pi.from(\"Name\", \"path\")", e.pos)
            }
        }
    }

    /** `pi.sky` is read as a field, `pi.house("light")` as a call with pi first. */
    private fun pi(e: Expr): String? =
        when {
            e is Expr.Member && (e.e as? Expr.Name)?.name == "pi" -> e.name
            e is Expr.Call && (e.args.firstOrNull() as? Expr.Name)?.name == "pi" -> e.name
            else -> null
        }

    private fun address(
        e: Expr,
        scope: Scope,
    ): Ev {
        val url = whole { ex(e, scope) }
        url.const.textOrNull()?.let { if (!it.startsWith("https://") && !it.startsWith("http://")) fail("an address starts with https:// or http://", e.pos) }
        return url
    }

    private fun component(d: Decl.Component): Component {
        val body = d.body
        if (body.props.isNotEmpty() || body.handlers.isNotEmpty()) fail("a component's body holds nodes; put properties on a node inside it", d.pos)
        val scope = Scope(root, d.params.map { it.first })
        val defaults = d.params.map { (_, def) -> def?.let { ex(it, root) } }
        return Component(d.params.map { it.first }, defaults, items(body.items, scope, Children.UI))
    }

    private fun items(
        list: List<Item>,
        scope: Scope,
        mode: Children,
    ): List<WNode> {
        val lets = list.filterIsInstance<Item.Let>()
        if (lets.isEmpty()) return list.map { item(it, scope, mode) }
        val frame = Scope(scope, lets.map { it.name }, visible = 0)
        val values =
            lets.map { l ->
                ex(l.value, frame).also { frame.visible++ }
            }
        val rest = list.filter { it !is Item.Let }.map { item(it, frame, mode) }
        return listOf(WNode.Lets(values, rest, lets[0].pos))
    }

    private fun noProps(
        body: Body,
        where: String,
    ) {
        body.props.firstOrNull()?.let { fail("properties can't go inside $where; use cond ? a : b on the property instead", it.pos) }
        body.handlers.firstOrNull()?.let { fail("handlers can't go inside $where", it.pos) }
        body.animations.firstOrNull()?.let { fail("animate can't go inside $where", it.pos) }
        body.decls.firstOrNull()?.let { fail("declarations belong at the top of the tile", it.pos) }
    }

    private fun item(
        it: Item,
        scope: Scope,
        mode: Children,
    ): WNode =
        when (it) {
            is Item.If -> {
                noProps(it.then, "if")
                it.orElse?.let { b -> noProps(b, "else") }
                WNode.If(ex(it.cond, scope), items(it.then.items, scope, mode), it.orElse?.let { b -> items(b.items, scope, mode) }.orEmpty(), it.pos)
            }
            is Item.For -> {
                noProps(it.body, "for")
                val list = ex(it.list, scope)
                val inner = Scope(scope, listOfNotNull(it.name, it.index ?: "\u0000index"))
                WNode.For(list, it.key?.let { k -> ex(k, inner) }, items(it.body.items, inner, mode), it.pos)
            }
            is Item.Let -> error("lets are gathered by items()")
            is Item.Call -> {
                if (mode != Children.DRAW) fail("${it.call.name}(...) draws, so it goes inside a Canvas", it.pos)
                draw(it, scope)
            }
            is Item.Node -> {
                if (mode == Children.DRAW) fail("a Canvas holds drawing calls like circle(...), not nodes", it.pos)
                element(it, scope)
            }
        }

    private fun draw(
        it: Item.Call,
        scope: Scope,
    ): WNode.Draw {
        val c = it.call
        val op = DRAW[c.name] ?: fail("unknown drawing call '${c.name}' (${DRAW.keys.joinToString()})", c.pos)
        if (c.args.size !in op.arity) fail("${c.name} takes ${op.arity.first}${if (op.arity.last != op.arity.first) "-${op.arity.last}" else ""} values", c.pos)
        if (op.group && it.body == null) fail("${c.name}(...) wraps drawing calls: ${c.name}(...) { ... }", c.pos)
        if (!op.group && it.body != null) fail("${c.name}(...) takes no { } body", c.pos)
        for ((k, v) in c.named) if (k !in DRAW_NAMED) fail("unknown option '$k' (${DRAW_NAMED.joinToString()})", v.pos)
        nodes++
        return WNode.Draw(
            c.name,
            c.args.map { a -> ex(a, scope) },
            c.named.associate { (k, v) -> k to (enumOrNull(k, v) ?: ex(v, scope)) },
            it.body?.let { b ->
                noProps(b, c.name)
                items(b.items, scope, Children.DRAW)
            },
            it.pos,
        )
    }

    private fun element(
        n: Item.Node,
        scope: Scope,
    ): WNode {
        if (++nodes > MAX_NODES) fail("more than $MAX_NODES nodes; tiles should stay small", n.pos)
        val body = n.body
        body.decls.firstOrNull()?.let { fail("declarations belong at the top of the tile", it.pos) }
        components[n.type]?.let { return use(n, it, scope) }
        val kind = KINDS[n.type] ?: fail(NOT_HERE[n.type]?.let { "${n.type} isn't here: $it" } ?: "unknown node '${n.type}' (${(KINDS.keys + components.keys).joinToString()})", n.pos)

        val props = HashMap<String, Ev>()
        for (p in body.props) {
            if (p.name !in kind.props && p.name !in COMMON) fail("${n.type} has no property '${p.name}' (${(kind.props + COMMON).joinToString()})", p.pos)
            if (p.name in props) fail("'${p.name}' is set twice", p.pos)
            props[p.name] = if (n.type == "Image" && p.name == "src") address(p.value, scope) else prop(p, scope)
        }
        val own = when (n.type) { "Input" -> setOf("onChange", "onSubmit"); "Slider" -> setOf("onChange"); else -> emptySet() }
        val done = handlers(n.type, body.handlers, scope, own)
        if (own.isNotEmpty()) {
            if (done.isEmpty()) fail("${if (n.type == "Input") "an Input needs onSubmit, such as onSubmit: ask(value)" else "a Slider needs onChange, such as onChange: house(\"light.desk\", \"dim\", value)"}", n.pos)
            // Something would happen at every letter, or at every step on the way.
            val change = body.handlers.firstOrNull { it.name == "onChange" }
            if (change != null && acts(change.stmts)) {
                if (n.type == "Input") fail("onChange of an Input runs at every letter, so it only sets states; act in onSubmit", change.pos)
                if (props["live"]?.let { it.const != FALSE } == true) fail("with live: true onChange runs all along the way, so it only sets states; leave live out to act once when the finger lifts", change.pos)
            }
        }
        val glides =
            body.animations.associate { a ->
                if (a.name !in GLIDES) fail("'${a.name}' can't glide (${GLIDES.joinToString()})", a.pos)
                if (a.name !in props) fail("animate ${a.name} says how ${a.name} glides, so the part needs ${a.name}: too", a.pos)
                val how = ex(a.value, scope)
                if (how.const != null && how.const.num() == null && how.const !is Obj) fail("animate ${a.name} takes seconds, like animate ${a.name}: 0.3, or spring()", a.pos)
                a.name to how
            }
        if (kind.children == Children.NONE && body.items.isNotEmpty()) fail("${n.type} can't hold other nodes", body.items[0].pos)
        var moves = false
        val children =
            when (kind.children) {
                Children.NONE -> emptyList()
                Children.UI -> items(body.items, scope, Children.UI)
                Children.DRAW -> {
                    drawing = true
                    timed = false
                    items(body.items, Scope(scope, listOf("width", "height")), Children.DRAW).also {
                        moves = timed
                        drawing = false
                    }
                }
            }
        return WNode.Element(n.type, props, done["onTap"], done["onChange"], done["onSubmit"], glides, moves, children, n.pos)
    }

    /** Whether we are inside a Canvas, and whether it has asked for the time. */
    private var drawing = false
    private var timed = false

    /** Whether any of this does more than set states. */
    private fun acts(stmts: List<Stmt>): Boolean = stmts.any { it is Stmt.Do || it is Stmt.If && (acts(it.then) || acts(it.orElse)) }

    /** [own] are those that only this kind of part has. */
    private fun handlers(
        part: String,
        all: List<Handler>,
        scope: Scope,
        own: Set<String>,
    ): Map<String, Action> {
        val out = LinkedHashMap<String, Action>()
        for (h in all) {
            val takes = own.ifEmpty { setOf("onTap") }
            when {
                h.name == "onLongPress" -> fail("holding a tile opens the launcher's own menu for it; use onTap", h.pos)
                h.name == "onTap" && own.isNotEmpty() -> fail("$part takes the touch itself, so it has ${own.joinToString(" and ")} and no onTap", h.pos)
                h.name !in takes -> fail("$part only has ${takes.joinToString(" and ")}, not ${h.name}" + (if (own.isEmpty() && (h.name == "onChange" || h.name == "onSubmit")) "; that is for Input and Slider" else ""), h.pos)
                h.name in out -> fail("${h.name} is set twice", h.pos)
            }
            out[h.name] = handler(h, scope, if (h.name == "onTap") TAP_PARAMS else listOf("value"))
        }
        return out
    }

    private fun use(
        n: Item.Node,
        c: Component,
        scope: Scope,
    ): WNode {
        val body = n.body
        if (body.items.isNotEmpty()) fail("${n.type} takes no child nodes", body.items[0].pos)
        if (body.handlers.isNotEmpty() || body.animations.isNotEmpty()) fail("put handlers and animate inside the component, or wrap it: Box { onTap: …; ${n.type} { … } }", n.pos)
        val given = body.props.associateBy { it.name }
        for (p in body.props) if (p.name !in c.params && p.name !in COMMON) fail("${n.type} has no parameter '${p.name}' (${c.params.joinToString()})", p.pos)
        val args =
            c.params.mapIndexed { i, name ->
                given[name]?.let { ex(it.value, scope) } ?: c.defaults[i] ?: fail("${n.type} needs '$name'", n.pos)
            }
        val wrapper = body.props.filter { it.name !in c.params }.associate { it.name to prop(it, scope) }
        return WNode.Use(n.type, args, wrapper, c.body, n.pos)
    }

    private fun enumOrNull(
        name: String,
        e: Expr,
    ): Ev? {
        val options = ENUMS[name] ?: return null
        if (e is Expr.Name && e.name in options) return Ev.of(Str(e.name))
        return null
    }

    private fun prop(
        p: Prop,
        scope: Scope,
    ): Ev {
        enumOrNull(p.name, p.value)?.let { return it }
        val ev = ex(p.value, scope)
        // A word that isn't one of the choices would quietly draw as the usual one.
        val word = (ev.const as? Str)?.v
        val options = ENUMS[p.name]
        if (word != null && options != null && word !in options) fail("${p.name} is ${options.joinToString()}", p.pos)
        return ev
    }

    private fun handler(
        h: Handler,
        scope: Scope,
        params: List<String>,
    ): Action {
        // A loop's x or y wins over where it was touched.
        val inner = Scope(scope, params.map { if (it in TAP_PARAMS && lookup(it, scope) is Ref.Local) "" else it })
        val run = chancy { block(h.stmts, inner) }
        return Action(params) { env, values ->
            val e = env.child(*Array(params.size) { values.getOrElse(it) { Null } })
            try {
                env.host.budget.run { run(e) }
            } catch (x: RuntimeException) {
                env.host.report("${h.name}: ${x.message ?: x}")
            } catch (x: StackOverflowError) {
                env.host.report("${h.name}: too deeply nested")
            } catch (x: OutOfMemoryError) {
                env.host.report("${h.name}: out of memory")
            }
        }
    }

    private fun block(
        stmts: List<Stmt>,
        scope: Scope,
    ): (Env) -> Unit {
        val steps = ArrayList<(Env) -> Env>()
        var s = scope
        for (st in stmts) {
            when (st) {
                is Stmt.Let -> {
                    if (st.name in slots || lookup(st.name, s) != null) fail("'${st.name}' is already a name here; give the let a name of its own", st.pos)
                    val v = ex(st.value, s)
                    s = Scope(s, listOf(st.name))
                    steps += { env -> env.child(v(env)) }
                }
                is Stmt.If -> {
                    val cond = ex(st.cond, s)
                    val then = block(st.then, s)
                    val orElse = block(st.orElse, s)
                    steps += { env ->
                        if (cond(env).truthy) then(env) else orElse(env)
                        env
                    }
                }
                else -> {
                    val run = statement(st, s)
                    steps += { env ->
                        run(env)
                        env
                    }
                }
            }
        }
        return { env -> steps.fold(env) { e, step -> step(e) } }
    }

    private fun statement(
        s: Stmt,
        scope: Scope,
    ): (Env) -> Unit =
        when (s) {
            is Stmt.Assign -> {
                val slot = slots[s.name]
                // A state wins, even with a local of its name in reach.
                if (s.name !in states && lookup(s.name, scope) is Ref.Local) fail("'${s.name}' is a let or a value given to the handler, not a state, so it can't be assigned", s.pos)
                if (slot == null) fail("unknown state '${s.name}'; declare it with: state ${s.name} = ...", s.pos)
                if (s.name !in states) fail("'${s.name}' isn't a state and can't be assigned", s.pos)
                val v = ex(s.value, scope);
                { env -> env.host.write(slot, v(env)) }
            }
            is Stmt.Do -> {
                val call = s.call as Expr.Call
                val deed = DEEDS[call.name] ?: fail(NOT_HERE[call.name]?.let { "${call.name}(...) isn't here: $it" } ?: "'${call.name}' isn't something a tap can do (${DEEDS.keys.joinToString()})", call.pos)
                if (call.args.size !in deed.arity || call.named.isNotEmpty()) fail("it's ${deed.usage}", call.pos)
                val args = call.args.map { ex(it, scope) }
                if (call.name == "house") {
                    val word = (args.getOrNull(1)?.const as? Str)?.v
                    if (word != null && word !in HOUSE_WORDS) fail("house takes ${HOUSE_WORDS.joinToString()}", call.args[1].pos)
                    if (word != null && (word == "dim" || word == "heat") != (args.size == 3)) fail("dim and heat take a number, and nothing else does: house(\"light.kitchen\", \"dim\", 40)", call.pos)
                }
                if (call.name == "media") {
                    val word = (args[0].const as? Str)?.v
                    if (word != null && word !in MEDIA_WORDS) fail("media takes ${MEDIA_WORDS.joinToString()}", call.args[0].pos)
                    if (word != null && (word == "seek" || word == "speed") != (args.size == 2)) fail("seek takes seconds and speed a number, and nothing else does: media(\"seek\", 90)", call.pos)
                }
                if (call.name == "notification") {
                    val word = (args[0].const as? Str)?.v
                    if (word != null && word !in NOTE_WORDS) fail("notification takes ${NOTE_WORDS.joinToString()}" + (if (word == "reply") "; to answer it's reply(n.key, value)" else ""), call.args[0].pos)
                    if (word != null && word != "clear" && args.size == 1) fail("$word needs to know which one: notification(\"$word\", n.key)", call.pos)
                    if (word != null && (word == "press") != (args.size == 3)) fail("press takes the number of the button, from 0, and nothing else does: notification(\"press\", n.key, 0)", call.pos)
                }
                if (call.name == "link") (args[0].const as? Str)?.v?.let { if (!it.contains(':')) fail("link takes a whole address, like https://...", call.args[0].pos) };
                { env -> env.host.act(call.name, args.map { it(env) }) }
            }
            is Stmt.If, is Stmt.Let -> throw IllegalStateException("not a single statement")
        }

    private sealed interface Ref {
        class Local(
            val depth: Int,
            val index: Int,
        ) : Ref

        class Slot(
            val index: Int,
        ) : Ref
    }

    private fun lookup(
        name: String,
        scope: Scope,
    ): Ref? {
        var s: Scope? = scope
        var depth = 0
        while (s != null) {
            val i = s.names.subList(0, s.visible).lastIndexOf(name)
            if (i >= 0) return Ref.Local(depth, i)
            depth++
            s = s.parent
        }
        return slots[name]?.let { Ref.Slot(it) }
    }

    private fun ex(
        e: Expr,
        s: Scope,
    ): Ev =
        when (e) {
            is Expr.Lit -> Ev.of(e.value)
            is Expr.Name -> name(e, s)
            is Expr.Interp -> {
                val parts = e.parts.map { ex(it, s) }
                // Command output ends in newlines: values are trimmed, the literal text around them isn't.
                val literal = BooleanArray(e.parts.size) { e.parts[it].let { p -> p is Expr.Lit && p.value is Str } }
                val whole = wholeOnly
                fold(parts) { env ->
                    val sb = StringBuilder()
                    for (i in parts.indices) {
                        val v = parts[i](env)
                        if (whole && v == Null) return@fold Null
                        sb.append(if (literal[i]) v.toString() else v.text())
                        checkText(sb.length)
                    }
                    Str(sb.toString())
                }
            }
            is Expr.ListLit -> {
                val items = e.items.map { ex(it, s) }
                fold(items) { env -> Lst(items.map { it(env) }) }.also { if (it.const == null) it.items = items }
            }
            is Expr.MapLit -> {
                val keys = e.entries.map { it.first }
                val vals = e.entries.map { ex(it.second, s) }
                fold(vals) { env -> Obj(LinkedHashMap<String, Value>().apply { keys.forEachIndexed { i, k -> put(k, vals[i](env)) } }) }
            }
            is Expr.Unary -> {
                val a = ex(e.e, s)
                if (e.op == "!") {
                    fold(listOf(a)) { env -> bool(!a(env).truthy) }
                } else {
                    val slow = fold(listOf(a)) { env -> a(env).num()?.let { Num(-it) } ?: Null }
                    if (numberish(a)) fastOf(a).let { x -> numeric(slow) { env -> -x.of(env) } } else slow
                }
            }
            is Expr.Binary -> {
                val a = ex(e.a, s)
                val b = ex(e.b, s)
                when (e.op) {
                    "&&" -> fold(listOf(a, b)) { env -> a(env).let { if (!it.truthy) it else b(env) } }
                    "||" -> fold(listOf(a, b)) { env -> a(env).let { if (it.truthy) it else b(env) } }
                    "??" -> fold(listOf(a, b)) { env -> a(env).let { if (it != Null) it else b(env) } }
                    else -> {
                        val op = Builtins.operator(e.op)
                        arithmetic(e.op, a, b, fold(listOf(a, b)) { env -> op(a(env), b(env)) })
                    }
                }
            }
            is Expr.Cond -> {
                val c = ex(e.c, s)
                val a = ex(e.a, s)
                val b = ex(e.b, s)
                when {
                    c.const != null -> if (c.const.truthy) a else b
                    numberish(a) && numberish(b) -> {
                        val x = fastOf(a)
                        val y = fastOf(b)
                        Ev(null, { env -> if (c(env).truthy) a(env) else b(env) }, Fast { env -> if (c(env).truthy) x.of(env) else y.of(env) })
                    }
                    else -> Ev(null) { env -> if (c(env).truthy) a(env) else b(env) }
                }
            }
            is Expr.Member -> {
                if ((e.e as? Expr.Name)?.name == "pi" && e.name in PI_SOURCES) fail("pi.${e.name} is read as a source: source x = pi.${e.name}, then x.there", e.pos)
                val o = ex(e.e, s)
                fold(listOf(o)) { env -> Builtins.member(o(env), e.name) }
            }
            is Expr.Index -> {
                val o = ex(e.e, s)
                val i = ex(e.index, s)
                fold(listOf(o, i)) { env -> Builtins.index(o(env), i(env)) }
            }
            is Expr.Call -> call(e, s)
            is Expr.Lambda -> {
                val inner = Scope(s, e.params)
                val body = ex(e.body, inner)
                val n = e.params.size
                Ev(null) { env ->
                    Fn { args ->
                        env.host.budget.tick()
                        // Not env.child(*...): spreading would copy the array.
                        body(Env(env.host, env, Array<Value>(n) { args.getOrElse(it) { Null } }))
                    }
                }
            }
        }

    private fun name(
        e: Expr.Name,
        s: Scope,
    ): Ev {
        when (val ref = lookup(e.name, s)) {
            is Ref.Local -> return Ev(null) { env -> env.local(ref.depth, ref.index) }
            is Ref.Slot -> {
                (globals.getOrNull(ref.index) as? Global.Let)?.value?.const?.let { return Ev.of(it) }
                return Ev(null) { env -> env.host.read(ref.index) }
            }
            null -> {}
        }
        Builtins.constants[e.name]?.let { return Ev.of(it) }
        if (e.name in Builtins.theme) return Ev.of(Col(e.name, 0xff888888.toInt()))
        if (e.name in PLACE) return Ev(null) { env -> env.host.place(e.name) }
        if (e.name == "time") {
            if (!drawing) fail("time runs only inside a Canvas, where it moves the drawing; for the time of day use source now = clock, then now.time", e.pos)
            timed = true
            return Ev(null, { env -> Num(env.host.time()) }, Fast { env -> env.host.time() })
        }
        if (e.name == "clock") fail("clock is read as a source: source now = clock, then now.time", e.pos)
        NOT_HERE[e.name]?.let { fail("'${e.name}' isn't here: $it", e.pos) }
        ENUMS.entries.firstOrNull { e.name in it.value }?.let { (prop, _) ->
            fail("'${e.name}' isn't a value here: a word like it stands alone, as in $prop: ${e.name}; in an expression, quote it: x ? \"${e.name}\" : …", e.pos)
        }
        fail("unknown name '${e.name}'" + (letHint(e.name, s)?.let { ": $it" } ?: ""), e.pos)
    }

    private fun letHint(
        name: String,
        scope: Scope,
    ): String? {
        val below = "it's declared below; a let reads only the lets above it, so move it up"
        var f: Scope? = scope
        while (f != null) {
            if (name in f.names.subList(f.visible, f.names.size)) return below
            f = f.parent
        }
        if (ast.body.decls.any { it is Decl.Let && it.name == name }) return below
        if (name in nodeLets) {
            return "it's a let inside a node, which only the nodes inside that one see, not the node's own properties or anything outside it; put the let on the parent"
        }
        return null
    }

    private val nodeLets: Set<String> by lazy {
        val names = HashSet<String>()

        fun walk(b: Body?) {
            if (b == null) return
            for (i in b.items) {
                when (i) {
                    is Item.Let -> names += i.name
                    is Item.Node -> walk(i.body)
                    is Item.If -> walk(i.then).also { walk(i.orElse) }
                    is Item.For -> walk(i.body)
                    is Item.Call -> walk(i.body)
                }
            }
            for (d in b.decls) if (d is Decl.Component) walk(d.body)
        }
        walk(ast.body)
        names
    }

    private fun fold(
        inputs: List<Ev>,
        f: (Env) -> Value,
    ): Ev {
        if (inputs.all { it.const != null }) {
            return runCatching { Ev.of(f(Env.root(constHost))) }.getOrElse { Ev(null, f) }
        }
        return Ev(null, f)
    }

    private fun call(
        e: Expr.Call,
        s: Scope,
    ): Ev {
        if (e.name in DEEDS && e.name !in Builtins.all) fail("${e.name}(...) is something a tap does; use it in onTap", e.pos)
        if (e.name == "http" || (e.args.firstOrNull() as? Expr.Name)?.name == "pi" && e.name in PI_SOURCES) fail("${e.name}(...) is a source: put it at the top as source x = ...", e.pos)
        val b =
            Builtins.all[e.name] ?: run {
                if (lookup(e.name, s) != null) return own(e, s)
                val hint = letHint(e.name, s)?.let { ": $it" }.orEmpty()
                fail(NOT_HERE[e.name]?.let { "${e.name}(...) isn't here: $it" } ?: "unknown function '${e.name}'$hint", e.pos)
            }
        if ((e.name == "random" || e.name == "shuffle" && e.args.size == 1) && !chance) {
            fail(
                if (e.name == "random") {
                    "random() gives a new number each time it's read; set a state with it in a handler, like onTap: roll = random(1, 6), or use hash(seed, i) in a let"
                } else {
                    "shuffle(list) shuffles anew each time it's read; give it a seed, shuffle(list, seed), with the seed a state set to random(1000000) in a handler"
                },
                e.pos,
            )
        }
        if (e.named.isNotEmpty()) fail("${e.name} takes no named arguments", e.named[0].second.pos)
        if (e.args.size < b.min || e.args.size > b.max) {
            fail("${e.name} takes ${if (b.min == b.max) "${b.min}" else "${b.min}-${b.max}"} arguments, not ${e.args.size}", e.pos)
        }
        val args = e.args.map { ex(it, s) }
        val impl = b.impl
        val run: (Env) -> Value = { env ->
            env.host.budget.tick()
            try {
                impl(Args(List(args.size) { args[it](env) }, env.host))
            } catch (x: WidgetError) {
                throw x
            } catch (x: RuntimeException) {
                throw WidgetError("${e.name}: ${x.message}")
            }
        }
        if (b.pure && args.all { it.const != null }) {
            return runCatching { Ev.of(run(Env.root(constHost))) }.getOrElse { x -> fail(x.message ?: "can't evaluate", e.pos) }
        }
        return numericCall(e.name, args, Ev(null, run))
    }

    /** A function of the tile's own: let half = x => x / 2, then half(3). A let sees only what is above it, so none can call itself. */
    private fun own(
        e: Expr.Call,
        s: Scope,
    ): Ev {
        if (e.named.isNotEmpty()) fail("${e.name} takes no named arguments", e.named[0].second.pos)
        val f = name(Expr.Name(e.name, e.pos), s)
        val args = e.args.map { ex(it, s) }
        return Ev(null) { env -> (f(env) as? Fn ?: throw WidgetError("${e.name} isn't a function here")).call(args.map { it(env) }) }
    }

    private class ConstHost : Host {
        override fun read(slot: Int) = throw IllegalStateException()

        override fun write(
            slot: Int,
            value: Value,
        ) = throw IllegalStateException()

        override fun theme(name: String): Int? = null

        override fun act(
            name: String,
            args: List<Value>,
        ) = throw IllegalStateException()

        override val budget = Budget()
    }
}
