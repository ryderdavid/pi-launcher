package dev.omalauncher.widgets.lang

/**
 * Finds the web addresses that would carry what somebody wrote to the owner: text from chats or notifications, on whatever way it gets
 * there, through lets, loops, components or a state that a tap sets. In doubt it counts as carrying it, because the owner is only asked once.
 */
internal class Leaks(private val body: Body) {
    /** Names at the top that hold such text. */
    private val dirty = HashSet<String>()
    /** Parameters of components, as "Component.parameter". */
    private val given = HashSet<String>()
    private val components = body.decls.filterIsInstance<Decl.Component>().associateBy { it.name }
    private val found = LinkedHashSet<String>()

    /** The servers, by name. An address that is made up of such text entirely has none. */
    fun servers(): List<String> {
        for (d in body.decls) if (d is Decl.Source && d.expr.let { it is Expr.Member && (it.e as? Expr.Name)?.name == "pi" && it.name in PRIVATE }) dirty += d.name
        if (dirty.isEmpty()) return emptyList()
        // One round can make another name dirty, so it goes on until nothing changes.
        do {
            val before = dirty.size + given.size + found.size
            for (d in body.decls) when (d) {
                is Decl.Let -> if (touches(d.value, emptySet())) dirty += d.name
                is Decl.State -> if (touches(d.init, emptySet())) dirty += d.name
                is Decl.Source -> (d.expr as? Expr.Call)?.takeIf { it.name == "http" }?.let { call ->
                    // What such an address answers may repeat what it was given.
                    if (call.args.any { touches(it, emptySet()) }) { found += server(call.args.firstOrNull()); dirty += d.name }
                }
                is Decl.Component -> walk(d.body, d.params.map { it.first }.filterTo(HashSet()) { "${d.name}.$it" in given })
            }
            walk(body, emptySet())
        } while (dirty.size + given.size + found.size > before)
        return found.toList()
    }

    private fun walk(b: Body, locals: Set<String>) {
        for (h in b.handlers) stmts(h.stmts, locals)
        val names = HashSet(locals)
        for (item in b.items) when (item) {
            is Item.Let -> if (touches(item.value, names)) names += item.name else names -= item.name
            is Item.If -> { walk(item.then, names); item.orElse?.let { walk(it, names) } }
            is Item.For -> walk(item.body, if (touches(item.list, names)) names + listOfNotNull(item.name, item.index) else names - item.name)
            is Item.Call -> item.body?.let { walk(it, names) }
            is Item.Node -> {
                if (item.type == "Image") item.body.props.firstOrNull { it.name == "src" }?.let { if (touches(it.value, names)) found += server(it.value) }
                components[item.type]?.let { c -> for (p in item.body.props) if (c.params.any { it.first == p.name } && touches(p.value, names)) given += "${c.name}.${p.name}" }
                walk(item.body, names)
            }
        }
    }
    private fun stmts(all: List<Stmt>, locals: Set<String>) {
        val names = HashSet(locals)
        for (s in all) when (s) {
            is Stmt.Assign -> if (touches(s.value, names)) dirty += s.name
            is Stmt.Let -> if (touches(s.value, names)) names += s.name
            is Stmt.If -> { stmts(s.then, names); stmts(s.orElse, names) }
            is Stmt.Do -> {}
        }
    }

    private fun touches(e: Expr, locals: Set<String>): Boolean = when (e) {
        is Expr.Lit -> false
        is Expr.Name -> e.name in locals || e.name in dirty
        is Expr.Interp -> e.parts.any { touches(it, locals) }
        is Expr.ListLit -> e.items.any { touches(it, locals) }
        is Expr.MapLit -> e.entries.any { touches(it.second, locals) }
        is Expr.Unary -> touches(e.e, locals)
        is Expr.Binary -> touches(e.a, locals) || touches(e.b, locals)
        is Expr.Cond -> touches(e.c, locals) || touches(e.a, locals) || touches(e.b, locals)
        is Expr.Member -> touches(e.e, locals)
        is Expr.Index -> touches(e.e, locals) || touches(e.index, locals)
        is Expr.Call -> e.name in dirty || e.name in locals || e.args.any { touches(it, locals) } || e.named.any { touches(it.second, locals) }
        is Expr.Lambda -> touches(e.body, locals - e.params.toSet())
    }

    private fun server(address: Expr?): String = HOST.find(start(address))?.groupValues?.get(1) ?: UNKNOWN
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
        /** The address itself comes from such text. */
        const val UNKNOWN = "an address taken from your messages"
        private val HOST = Regex("""^https?://([^/?#]+)(?=[/?#])""")
    }
}
