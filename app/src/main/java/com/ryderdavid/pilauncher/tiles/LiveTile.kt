package com.ryderdavid.pilauncher.tiles

import androidx.compose.runtime.Immutable
import dev.omalauncher.widgets.lang.CompileError
import dev.omalauncher.widgets.lang.Compiler
import dev.omalauncher.widgets.lang.FALSE
import dev.omalauncher.widgets.lang.Global
import dev.omalauncher.widgets.lang.Obj
import dev.omalauncher.widgets.lang.Program
import dev.omalauncher.widgets.lang.Source
import dev.omalauncher.widgets.lang.SourceKind
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What shows of a tile now. With a [problem], [picture] is the last one that worked, from [at]. */
@Immutable
data class Shown(val picture: Picture? = null, /** Milliseconds. */ val at: Long = 0, val problem: String? = null, /** What it reads and may not: the owner can allow it. */ val wants: Set<SourceKind> = emptySet())

/**
 * A tile on the phone. All its work happens on a thread that is its own for that moment, never the main one, so a slow tile holds up neither the
 * page nor another tile. It works only while [follow] runs, which is while it is on screen.
 */
class LiveTile(val text: String, private val feeds: (Global.Source, String?, Map<String, String>) -> Flow<dev.omalauncher.widgets.lang.Value>, pool: CoroutineDispatcher = Dispatchers.Default, private val time: () -> Long = System::currentTimeMillis, /** When it is compiled already. */ private val program: Program? = null) {
    @OptIn(ExperimentalCoroutinesApi::class) private val line = pool.limitedParallelism(1)
    private val state = MutableStateFlow(Shown())
    val shown: StateFlow<Shown> = state
    private val said = MutableStateFlow(emptyMap<Global.Source, dev.omalauncher.widgets.lang.Value>())
    /** The last answer of each source. */
    val heard: StateFlow<Map<Global.Source, dev.omalauncher.widgets.lang.Value>> = said
    private var tile: Tile? = null
    private val kick = Channel<Unit>(Channel.CONFLATED)

    /** Null when it doesn't compile, and then [shown] says why. */
    private fun ready(): Tile? = tile ?: try { Tile(program ?: Compiler.compile(text)).also { tile = it } } catch (e: CompileError) { fail(Source(text).format(e)); null } catch (e: TileFault) { fail(say(e)); null }
    private fun fail(why: String) = state.update { it.copy(problem = why) }
    private fun say(fault: TileFault) = Source(text).run { fault.pos?.let { lineCol(it) }?.let { (line, col) -> "$line:$col: " }.orEmpty() } + fault.message

    /** What a source asks for can depend on what another one answered. */
    private data class Asks(val what: String?, val headers: Map<String, String>)

    suspend fun follow(places: Flow<Place>) = withContext(line) {
        val tile = ready() ?: return@withContext
        coroutineScope {
            var place: Place? = null
            val asks = tile.program.sources.associateWith { MutableStateFlow<Asks?>(null) }
            fun askAll() = asks.forEach { (source, now) -> try { now.value = Asks(tile.asks(source), tile.headers(source)) } catch (e: TileFault) { fail(say(e)) } }
            askAll()
            launch { places.distinctUntilChanged().collect { place = it; kick.trySend(Unit) } }
            for ((source, now) in asks) launch { now.collectLatest { ask -> if (ask != null) feeds(source, ask.what, ask.headers).collect { said.update { all -> all + (source to it) }; if (tile.put(source, it)) { note(source, it); askAll(); kick.trySend(Unit) } } } }
            for (go in kick) try {
                val picture = tile.work(place ?: continue)
                state.update { it.copy(picture = picture, at = time(), problem = null) }
            } catch (e: TileFault) { fail(say(e)) }
        }
    }
    private fun note(source: Global.Source, value: dev.omalauncher.widgets.lang.Value) {
        val no = (value as? Obj)?.fields?.get("allowed") == FALSE
        state.update { it.copy(wants = if (no) it.wants + source.kind else it.wants - source.kind) }
    }

    /** Null when it fails. The last drawing then stays, and the tile says why. */
    suspend fun strokes(canvas: Tile.Canvas, width: Double, height: Double, time: Double): List<Stroke>? = withContext(line) { try { canvas.work(width, height, time) } catch (e: TileFault) { fail(say(e)); null } }

    /** Does what a touch does to the tile, and returns what it asks of the launcher. */
    suspend fun touch(tap: Tap, given: List<dev.omalauncher.widgets.lang.Value>): List<Act> = withContext(line) { try { tile?.touch(tap, given).orEmpty().also { kick.trySend(Unit) } } catch (e: TileFault) { fail(say(e)); emptyList() } }
}
