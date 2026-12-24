package com.ryderdavid.pilauncher.tiles

import dev.omalauncher.widgets.lang.Bool
import dev.omalauncher.widgets.lang.CompileError
import dev.omalauncher.widgets.lang.Compiler
import dev.omalauncher.widgets.lang.FALSE
import dev.omalauncher.widgets.lang.Global
import dev.omalauncher.widgets.lang.Json
import dev.omalauncher.widgets.lang.Lst
import dev.omalauncher.widgets.lang.Null
import dev.omalauncher.widgets.lang.Num
import dev.omalauncher.widgets.lang.Obj
import dev.omalauncher.widgets.lang.Program
import dev.omalauncher.widgets.lang.Source
import dev.omalauncher.widgets.lang.SourceKind
import dev.omalauncher.widgets.lang.Str
import dev.omalauncher.widgets.lang.TRUE
import dev.omalauncher.widgets.lang.Value
import dev.omalauncher.widgets.lang.num

/** How things can stand with what a tile reads. [title] stands over its picture, [says] is how Pi is told. */
enum class State(val title: String, val says: String) {
    Now("Now", "with the data of now"), Nothing("Nothing yet", "with nothing yet"), Old("Can't be read since yesterday", "with data from yesterday"), Shut("Not allowed", "when a source isn't allowed or connected")
}

/** A draft tried in every [State], before anything is drawn. Errors mean that it doesn't work. Notes are for Pi to weigh. */
class Trial(text: String, /** What the owner has in the tile it changes. */ private val saved: Map<String, Value> = emptyMap()) {
    private val source = Source(text)
    /** Null when it doesn't compile, and then [errors] says why. */
    val program: Program?
    val errors = ArrayList<String>()
    val notes = ArrayList<String>()

    init {
        program = try { Compiler.compile(text) } catch (e: CompileError) { errors += source.format(e); null }
    }

    /** What a source would say in this state, made from what it says now. */
    private fun shaped(kind: SourceKind, value: Value, state: State): Value {
        val now = (value as? Obj)?.fields ?: return value
        if (kind == SourceKind.CLOCK) return if (state == State.Old) Obj(mapOf("time" to Num((now["time"]?.num() ?: 0.0) + DAY))) else value
        fun none(allowed: Value) = Obj(mapOf("allowed" to allowed, "there" to FALSE, "at" to Null, "error" to Null))
        return when (state) {
            State.Now -> value
            State.Nothing -> none(TRUE)
            State.Shut -> none(FALSE)
            State.Old -> if (now["there"] != TRUE) value else Obj(now + ("error" to Str("It can't be reached")) + if (hasClock) emptyMap() else mapOf("at" to Num((now["at"]?.num() ?: 0.0) - DAY)))
        }
    }
    /** Yesterday's data is today's with a later clock, so hours and days that are over are really over. */
    private val hasClock get() = program!!.sources.any { it.kind == SourceKind.CLOCK }

    /** The tile with every source as it is in [state]. */
    fun tile(values: Map<Global.Source, Value>, state: State, saved: Map<String, Value> = this.saved): Tile = Tile(program!!, saved = saved).also { tile -> for ((one, value) in values) tile.put(one, shaped(one.kind, value, state)) }

    /** Works it out in every state and says what fails. The drawings on a Canvas too, for a usual size. */
    fun run(values: Map<Global.Source, Value>, place: Place) {
        val program = program ?: return
        val read = HashSet<String>()
        var most = 0; var frame = 0
        fun attempt(says: String, make: () -> Tile) = try {
            val tile = make()
            val picture = tile.work(place)
            most = maxOf(most, picture.steps)
            fun draw(parts: List<Part>): Unit = parts.forEach { part -> part.canvas?.let { it.work((part.props["width"] ?: part.props["size"])?.num() ?: (place.width - 2 * program.padding), (part.props["height"] ?: part.props["size"])?.num() ?: 120.0); most = maxOf(most, tile.steps); if (it.moves) frame = maxOf(frame, tile.steps) }; draw(part.parts) }
            draw(picture.parts)
            read += tile.read
        } catch (e: TileFault) { fail(says, e) }
        for (state in State.entries) attempt(if (saved.isEmpty()) state.says else "${state.says} and what the owner has put into it") { tile(values, state) }
        if (saved.isNotEmpty()) attempt("before the owner has put anything into it") { tile(values, State.Now, emptyMap()) }
        // One of several can be missing while the others are there.
        val real = values.keys.filter { it.kind != SourceKind.CLOCK }
        if (real.size > 1) for (gone in real) attempt("when only ${gone.name} has nothing yet") { tile(values, State.Now).also { it.put(gone, shaped(gone.kind, values.getValue(gone), State.Nothing)) } }

        // While something isn't there, the parts that would show the rest may not be there either.
        val whole = values.all { (one, value) -> one.kind == SourceKind.CLOCK || (value as? Obj)?.fields?.get("there") == TRUE }
        if (whole) for (one in program.sources) if (one.name !in read) notes += "${one.name} is read and never used, so leave it out or show it."
        for ((one, value) in values) ((value as? Obj)?.fields?.get("error") as? Str)?.let { notes += "${one.name} couldn't be read: ${it.v}." }
        for ((one, value) in values) if ((value as? Obj)?.fields?.get("allowed") == FALSE) notes += "${one.name} isn't allowed or connected yet. The launcher shows a button for that under the tile, so the picture has no data of it."
        if (frame > Tile.FRAME) notes += "This drawing moves, and takes $frame steps for each frame. Stay under ${Tile.FRAME}, or it gets jerky and costs battery."
        if (most > Tile.HEAVY) notes += "It takes $most steps, which is slow on the phone. Try to stay under ${Tile.HEAVY}."
        if (program.says == null) notes += "There is no says: with one sentence for a screen reader."
    }
    /** For one that only shows when it is drawn. */
    fun fail(says: String, fault: TileFault) {
        val place = fault.pos?.let { source.lineCol(it) }?.let { (line, col) -> "$line:$col: " }.orEmpty()
        val said = place + fault.message
        // The same fault in another state tells nothing new.
        if (errors.none { it.startsWith(said) }) errors += "$said ($says)"
    }

    /** What each source said, cut short, so Pi sees the shape of it. */
    fun samples(values: Map<Global.Source, Value>): List<Pair<String, String>> = values.filterKeys { it.kind != SourceKind.CLOCK }.map { (one, value) -> one.name to sample(value) } +
        saved.map { (name, value) -> "$name (kept, what the owner put in)" to sample(value) }

    companion object {
        private const val DAY = 86_400.0
        private const val ROOM = 2_500

        fun sample(value: Value): String {
            // Fewer and shorter, until it fits.
            for ((items, chars) in listOf(3 to 200, 2 to 80, 1 to 40)) Json.write(short(value, items, chars, 0))?.let { if (it.length <= ROOM) return it }
            return Json.write(short(value, 1, 24, 3)).orEmpty().take(ROOM) + "…"
        }
        private fun short(v: Value, items: Int, chars: Int, deep: Int): Value = when (v) {
            is Str -> if (v.v.length > chars) Str(v.v.take(chars) + "… (${v.v.length} characters)") else v
            is Lst -> if (deep > 8) Str("…") else Lst(v.items.take(items).map { short(it, items, chars, deep + 1) } + if (v.items.size > items) listOf(Str("… ${v.items.size - items} more")) else emptyList())
            is Obj -> if (deep > 8) Str("…") else Obj(LinkedHashMap<String, Value>().apply { v.fields.entries.take(40).forEach { (k, x) -> put(k, short(x, items, chars, deep + 1)) }; if (v.fields.size > 40) put("…", Str("${v.fields.size - 40} more")) })
            is Num, is Bool, Null -> v
            else -> Str(v.toString())
        }
    }
}
