package dev.omalauncher.widgets.lang

/**
 * Finds who would get what isn't theirs: text from chats or notifications, or what a connection answered, on whatever way it gets there,
 * through lets, loops, components or a state that a tap sets. In doubt it counts as carrying it, because the owner is only asked once.
 *
 * What a connection answered may go back to that same connection, such as an id from its list. And an address that it gave whole, such as
 * that of a picture, may be opened: whoever wrote it knew nothing else of the owner's when they did.
 */
internal class Leaks(private val body: Body) {
    /** Names at the top, and where what they hold comes from: [MESSAGES], or connections by name. */
    private val dirty = HashMap<String, Set<String>>()
    /** Parameters of components, as "Component.parameter". */
    private val given = HashMap<String, Set<String>>()
    private val components = body.decls.filterIsInstance<Decl.Component>().associateBy { it.name }
    private val found = LinkedHashSet<String>()
    private var news = false

    /** The servers and connections, by name. An address that is made up of such text entirely has none. */
    fun servers(): List<String> {
        for (d in body.decls) if (d is Decl.Source) {
            if (d.expr.let { it is Expr.Member && (it.e as? Expr.Name)?.name == "pi" && it.name in PRIVATE }) mark(dirty, d.name, setOf(MESSAGES))
            connection(d.expr)?.let { mark(dirty, d.name, setOf(it)) }
        }
        if (dirty.isEmpty()) return emptyList()
        // One round can make another name dirty, so it goes on until nothing changes.
        do {
            news = false
            for (d in body.decls) when (d) {
                is Decl.Let -> mark(dirty, d.name, from(d.value, emptyMap()))
                is Decl.State -> mark(dirty, d.name, from(d.init, emptyMap()))
                is Decl.Source -> (d.expr as? Expr.Call)?.let { call ->
                    val to = connection(call)
                    // What such an address answers may repeat what it was given.
                    if (call.name == "http") { val carried = call.args.fold(emptySet<String>()) { all, it -> all + from(it, emptyMap()) }; send(call.args.firstOrNull(), carried); mark(dirty, d.name, carried) }
                    else if (to != null) { val carried = call.args.drop(2).fold(emptySet<String>()) { all, it -> all + from(it, emptyMap()) } - to; if (carried.isNotEmpty()) tell(to); mark(dirty, d.name, carried) }
                }
                is Decl.Component -> walk(d.body, d.params.mapNotNull { (name, _) -> given["${d.name}.$name"]?.let { name to it } }.toMap())
            }
            walk(body, emptyMap())
        } while (news)
        return found.toList()
    }

    private fun mark(where: HashMap<String, Set<String>>, name: String, more: Set<String>) { val was = where[name].orEmpty(); if (!was.containsAll(more)) { where[name] = was + more; news = true } }
    private fun tell(to: String) { if (found.add(to)) news = true }
    private fun send(address: Expr?, carried: Set<String>) {
        if (carried.isEmpty()) return
        val to = server(address)
        if (to != null) tell(to) else if (MESSAGES in carried) tell(UNKNOWN)
    }
    /** `pi.from("Name", ...)`, by its name. */
    private fun connection(e: Expr): String? = (e as? Expr.Call)?.takeIf { it.name == "from" && (it.args.firstOrNull() as? Expr.Name)?.name == "pi" }?.let { ((it.args.getOrNull(1) as? Expr.Lit)?.value as? Str)?.v }

    private fun walk(b: Body, locals: Map<String, Set<String>>) {
        for (h in b.handlers) stmts(h.stmts, locals)
        val names = HashMap(locals)
        fun put(name: String, what: Set<String>) { if (what.isEmpty()) names.remove(name) else names[name] = what }
        for (item in b.items) when (item) {
            is Item.Let -> put(item.name, from(item.value, names))
            is Item.If -> { walk(item.then, names); item.orElse?.let { walk(it, names) } }
            is Item.For -> from(item.list, names).let { what -> walk(item.body, if (what.isEmpty()) names - item.name else names + listOfNotNull(item.name, item.index).associateWith { what }) }
            is Item.Call -> item.body?.let { walk(it, names) }
            is Item.Node -> {
                if (item.type == "Image") item.body.props.firstOrNull { it.name == "src" }?.let { send(it.value, from(it.value, names)) }
                components[item.type]?.let { c -> for (p in item.body.props) if (c.params.any { it.first == p.name }) mark(given, "${c.name}.${p.name}", from(p.value, names)) }
                walk(item.body, names)
            }
        }
    }
    private fun stmts(all: List<Stmt>, locals: Map<String, Set<String>>) {
        val names = HashMap(locals)
        for (s in all) when (s) {
            is Stmt.Assign -> mark(dirty, s.name, from(s.value, names))
            is Stmt.Let -> from(s.value, names).let { if (it.isNotEmpty()) names[s.name] = it }
            is Stmt.If -> { stmts(s.then, names); stmts(s.orElse, names) }
            is Stmt.Do -> {}
        }
    }

    /** Where what this gives comes from. */
    private fun from(e: Expr, locals: Map<String, Set<String>>): Set<String> {
        fun all(vararg parts: Expr) = parts.fold(emptySet<String>()) { sum, it -> sum + from(it, locals) }
        fun all(parts: List<Expr>) = all(*parts.toTypedArray())
        fun name(name: String) = locals[name].orEmpty() + dirty[name].orEmpty()
        return when (e) {
            is Expr.Lit -> emptySet()
            is Expr.Name -> name(e.name)
            is Expr.Interp -> all(e.parts)
            is Expr.ListLit -> all(e.items)
            is Expr.MapLit -> all(e.entries.map { it.second })
            is Expr.Unary -> from(e.e, locals)
            is Expr.Binary -> all(e.a, e.b)
            is Expr.Cond -> all(e.c, e.a, e.b)
            is Expr.Member -> from(e.e, locals)
            is Expr.Index -> all(e.e, e.index)
            is Expr.Call -> name(e.name) + all(e.args) + all(e.named.map { it.second })
            is Expr.Lambda -> from(e.body, locals - e.params.toSet())
        }
    }

    private fun server(address: Expr?): String? = HOST.find(start(address))?.groupValues?.get(1)
    /** What the address begins with, as far as it is written out. */
    private fun start(e: Expr?): String = when (e) {
        is Expr.Lit -> (e.value as? Str)?.v.orEmpty()
        is Expr.Interp -> e.parts.firstOrNull()?.let(::start).orEmpty()
        is Expr.Binary -> if (e.op == "+") start(e.a) else ""
        is Expr.Cond -> start(e.a).ifEmpty { start(e.b) }
        else -> ""
    }

    companion object {
        val PRIVATE = setOf("chats", "notifications")
        /** No connection can be called this. */
        private const val MESSAGES = "\u0000messages"
        /** The address itself comes from such text. */
        const val UNKNOWN = "an address taken from your messages"
        private val HOST = Regex("""^https?://([^/?#]+)(?=[/?#])""")
    }
}
