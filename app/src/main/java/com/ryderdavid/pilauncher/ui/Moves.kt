package com.ryderdavid.pilauncher.ui

import android.animation.ValueAnimator
import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.GraphicsContext
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalGraphicsContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toIntSize
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs

/** Which way the new page comes. Left and Right are for pages next to each other, and say where everything goes. */
enum class Way { Left, Right, Deeper, Back, Up, Down }

/**
 * How one page becomes the next. The page that leaves is a picture of its last moment, so there is only ever one page to touch
 * and to read aloud. "Half" is a side of the open phone: 0 is left or on top. The closed phone has only 0.
 */
@Stable
class Moves(private val scope: CoroutineScope, private val chip: GraphicsContext) {
    private class Seen(val path: List<String>, val sides: List<String?>, val shape: Any)
    private class Motion(val way: Way, val leaving: List<String?>, val coming: List<Boolean>)

    private val pictures = HashMap<String, GraphicsLayer>()
    private var last: Seen? = null
    private var keep = emptySet<String>()
    /** What back leads to, side by side. */
    private var behind: List<String?>? = null
    private var row = emptyList<String>()
    private var still = false
    private var letGo: Job? = null
    private var width = 1f

    private var motion by mutableStateOf<Motion?>(null)
    private var at by mutableFloatStateOf(1f)
    private var speed = 0f
    /** Goes up with every movement, so it can be started. */
    private var count = 0

    /** How far the finger has taken the page sideways. */
    private var drag by mutableFloatStateOf(0f)
    /** The page that the finger is pulling in. */
    var next by mutableStateOf<String?>(null); private set
    /** How far the back gesture is, from 0 to 1. */
    private var pull by mutableFloatStateOf(0f)

    val moving get() = motion != null || drag != 0f || pull != 0f

    /** The next change is not shown: something else covers the screen. */
    fun stayStill() { still = true }
    /** After a screen that isn't one of these pages. */
    fun forget() { last = null; rest() }
    fun close() { letGo?.cancel(); pictures.values.forEach(chip::releaseGraphicsLayer); pictures.clear() }

    private fun rest() { letGo?.cancel(); drag = 0f; next = null; pull = 0f; motion = null; at = 1f }

    /** Told on every drawing of the home screen what is where. The answer changes when there is something to [play]. */
    fun seen(path: List<String>, sides: List<String?>, behind: List<String?>?, keep: Set<String>, row: List<String>, shape: Any): Int {
        this.behind = behind; this.row = row; this.keep = keep
        val was = last; last = Seen(path, sides, shape)
        if (was != null && was.path == path && was.sides == sides && was.shape == shape) return count
        val quiet = still || was == null || was.shape != shape || !on; still = false
        if (quiet || was.sides == sides) { if (quiet || was.path != path) rest(); return count }
        val way = wayOf(was.path, path)
        val from = when (way) { Way.Left, Way.Right -> (abs(drag) / width).coerceAtMost(1f); Way.Back, Way.Down -> pull * HELD; else -> 0f }
        rest()
        motion = Motion(way, was.sides.mapIndexed { i, id -> id.takeIf { it != sides.getOrNull(i) && it !in sides } }, sides.map { it !in was.sides })
        at = from
        return ++count
    }

    private fun wayOf(from: List<String>, to: List<String>): Way {
        val (a, b) = from.last() to to.last()
        // Pages whose names stand next to each other lie next to each other.
        listOf(row, SETTINGS_ROW).forEach { if (a in it && b in it) return if (it.indexOf(b) > it.indexOf(a)) Way.Left else Way.Right }
        return if (b in from) (if (a in LOW) Way.Down else Way.Back) else if (b in LOW) Way.Up else Way.Deeper
    }

    suspend fun play() {
        if (motion == null) return
        val begin = at
        Animatable(begin).animateTo(1f, tween((LONG * (1 - begin)).toInt().coerceAtLeast(SHORT), easing = SETTLE_DOWN), speed) { at = value }
        speed = 0f; motion = null
        (pictures.keys - keep - last?.sides.orEmpty().filterNotNull().toSet()).forEach { chip.releaseGraphicsLayer(pictures.remove(it)!!) }
    }

    // ---- The finger ----
    private val on get() = ValueAnimator.areAnimatorsEnabled()
    fun drag(by: Float, before: Boolean, after: Boolean) {
        val seen = last ?: return
        // On the open phone the page changes when the finger lifts.
        if (!on || seen.sides.size > 1) return
        letGo?.cancel(); if (motion != null) { motion = null; at = 1f }
        val here = row.indexOf(seen.path.last())
        val to = (drag + by).coerceIn(if (after) -width else 0f, if (before) width else 0f)
        next = if (here < 0 || to == 0f) null else row.getOrNull(if (to > 0) here - 1 else here + 1)
        drag = if (next == null) 0f else to
    }
    /** The finger is up. The page that comes takes over the speed, or everything goes back. */
    fun lift(stays: Boolean, fast: Float) {
        speed = if (stays) (abs(fast) / width).coerceAtMost(8f) else 0f
        if (!stays) letGo = scope.launch { Animatable(drag).animateTo(0f, tween(SHORT)) { drag = value }; next = null }
    }

    // ---- Back ----
    /** It gives way at once and then more slowly, so a short gesture already shows what is below. */
    fun pull(far: Float) { if (on) { letGo?.cancel(); if (motion != null) { motion = null; at = 1f }; pull = 1 - (1 - far.coerceIn(0f, 1f)).let { it * it } } }
    fun giveUp() { if (pull != 0f) letGo = scope.launch { Animatable(pull).animateTo(0f, tween(SHORT)) { pull = value } } }
    /** Back was done. If that didn't lead to another page, this one returns. */
    fun pulled() { if (pull != 0f) scope.launch { repeat(3) { withFrameNanos {} }; giveUp() } }

    // ---- Drawing ----
    private fun GraphicsLayerScope.aside(low: Boolean, t: Float, slip: Float = SLIP) {
        if (low) translationY = size.height * slip * t else translationX = size.width * slip * t
        val small = 1 - SMALLER * t; scaleX = small; scaleY = small
    }
    fun GraphicsLayerScope.place(half: Int, name: String) {
        width = size.width.coerceAtLeast(1f)
        val m = motion
        if (m != null) { if (m.coming.getOrElse(half) { false }) when (m.way) {
            Way.Left -> translationX = size.width * (1 - at)
            Way.Right -> translationX = -size.width * (1 - at)
            Way.Deeper, Way.Up -> { aside(m.way == Way.Up, 1 - at); alpha = (at / CLEAR).coerceAtMost(1f) }
            else -> {}
        } } else if (drag != 0f) translationX = if (name == next) drag - size.width * (if (drag > 0) 1 else -1) else drag
        else if (pull != 0f && changes(half)) aside(last?.path?.last() in LOW, pull * HELD, AWAY)
    }
    private fun changes(half: Int) = behind?.let { it.getOrNull(half) != last?.sides?.getOrNull(half) } ?: false

    /** Keeps what is drawn, for when this page leaves. */
    fun picture(name: String): GraphicsLayer = pictures.getOrPut(name) { chip.createGraphicsLayer() }.also { it.alpha = 1f }

    /** What lies under the page: the one it covers, or the one that back leads to. */
    fun DrawScope.under(half: Int) {
        val m = motion
        if (m == null) { if (pull != 0f && changes(half)) draw(behind?.getOrNull(half), 0f, 0f, 1f, 1f); return }
        val name = m.leaving.getOrNull(half) ?: return
        when (m.way) {
            Way.Left -> draw(name, -size.width * at, 0f, 1f, 1f)
            Way.Right -> draw(name, size.width * at, 0f, 1f, 1f)
            Way.Deeper, Way.Up -> draw(name, 0f, 0f, 1f, 1f)
            else -> {}
        }
    }
    /** What lies over it: the page that goes back. */
    fun DrawScope.over(half: Int) {
        val m = motion ?: return
        val name = m.leaving.getOrNull(half) ?: return
        val low = m.way == Way.Down
        if (low || m.way == Way.Back) draw(name, if (low) 0f else size.width * AWAY * at, if (low) size.height * AWAY * at else 0f, 1 - SMALLER * at, 1 - ((at - HELD) / (1 - HELD)).coerceIn(0f, 1f))
    }
    private fun DrawScope.draw(name: String?, x: Float, y: Float, scale: Float, clear: Float) {
        // One from another size of the screen would only confuse.
        val picture = pictures[name]?.takeIf { it.size == size.toIntSize() } ?: return
        picture.alpha = clear
        withTransform({ translate(x, y); scale(scale, scale, Offset(size.width / 2, size.height / 2)) }) { drawLayer(picture) }
    }

    companion object {
        /** All apps and search live at the bottom of the screen, near the thumb. */
        val LOW = setOf("apps", "search")
        private val SETTINGS_ROW = listOf(com.ryderdavid.pilauncher.control.ROLES, com.ryderdavid.pilauncher.control.ENGINE, com.ryderdavid.pilauncher.control.TOOLS, com.ryderdavid.pilauncher.control.SKILLS)
        const val LONG = 260
        /** Leaves at once and arrives softly, so it never feels like waiting. */
        private val SETTLE_DOWN = CubicBezierEasing(.15f, .5f, .2f, 1f)
        private const val SHORT = 120
        /** How far a page slides, as a part of the screen. */
        private const val SLIP = .18f
        /** And how far one goes that leaves. */
        private const val AWAY = .5f
        private const val SMALLER = .04f
        /** How much of the way back the gesture itself goes. The rest follows when the finger lifts. */
        private const val HELD = .4f
        private const val CLEAR = .6f
    }
}

val LocalMoves = staticCompositionLocalOf<Moves?> { null }

@Composable
fun rememberMoves(): Moves {
    val scope = rememberCoroutineScope(); val chip = LocalGraphicsContext.current
    val moves = remember(chip) { Moves(scope, chip) }
    DisposableEffect(moves) { onDispose { moves.close() } }
    return moves
}

/**
 * One side of the screen. [shown] are its pages with their names: the page itself, and while a finger pulls it in, the one next to it.
 * That one keeps everything when it becomes the page.
 */
@Composable
fun Stage(moves: Moves, half: Int, page: String, shown: List<Pair<String, String>>, draw: @Composable (String) -> Unit) =
    Box(Modifier.fillMaxSize().drawWithContent { with(moves) { under(half) }; drawContent(); with(moves) { over(half) } }) {
        shown.forEach { (key, name) ->
            key(key) {
                Box(Modifier.fillMaxSize().graphicsLayer { with(moves) { place(half, key) } }.drawWithContent {
                    val picture = moves.picture(name)
                    picture.record { this@drawWithContent.drawContent() }
                    drawLayer(picture)
                }.then(if (key == page) Modifier else Modifier.clearAndSetSemantics {})) { draw(key) }
            }
        }
    }

/** Back from a page. While the gesture lasts, the page shows where it leads. */
@Composable
fun PageBack(onBack: () -> Unit) {
    val moves = LocalMoves.current
    if (moves == null) { BackHandler(onBack = onBack); return }
    val go by rememberUpdatedState(onBack)
    PredictiveBackHandler { gesture ->
        try { gesture.collect { moves.pull(it.progress) } } catch (e: CancellationException) { moves.giveUp(); throw e }
        go(); moves.pulled()
    }
}

/** A flick sideways goes to the page next to this one. On the closed phone that page comes along with the finger. */
@Composable
fun Modifier.sideways(before: (() -> Unit)? = null, after: (() -> Unit)? = null): Modifier {
    val far = with(LocalDensity.current) { 70.dp.toPx() }
    val quick = with(LocalDensity.current) { 500.dp.toPx() }
    val go by rememberUpdatedState(before to after)
    val moves = LocalMoves.current
    return pointerInput(far, moves) {
        var moved = 0f
        val pace = VelocityTracker()
        detectHorizontalDragGestures(
            onDragStart = { moved = 0f; pace.resetTracking() },
            onDragCancel = { moves?.lift(false, 0f) },
            onDragEnd = {
                val fast = pace.calculateVelocity().x
                // A quick flick counts sooner. One that turns back doesn't count.
                val turnedBack = abs(fast) > quick && (fast > 0) != (moved > 0)
                val to = if (turnedBack || abs(moved) < far && (abs(fast) < quick || abs(moved) < far / 3)) null else if (moved > 0) go.first else go.second
                moves?.lift(to != null, fast); to?.invoke()
            },
        ) { change, by ->
            // The page moves along, so where the finger is on it says nothing about its speed.
            moved += by; pace.addPosition(change.uptimeMillis, Offset(moved, 0f)); moves?.drag(by, go.first != null, go.second != null)
        }
    }
}

/** Plays every change of page. */
@Composable
fun Moves.Plays(turn: Int) = LaunchedEffect(turn) { play() }
