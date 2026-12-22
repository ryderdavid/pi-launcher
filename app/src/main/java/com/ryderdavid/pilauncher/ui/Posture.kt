package com.ryderdavid.pilauncher.ui

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.tappableElement
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

/** From this width the screen has two sides, with the fold between them. */
val WIDE = 600.dp

/** How the phone is held. A book has its crease upright, and a standing phone has it lying across. */
enum class Shape { Cover, Open, Book, Standing }

/** The crease as Android reports it, in the window. */
@Immutable data class Fold(val left: Dp, val top: Dp, val right: Dp, val bottom: Dp, val upright: Boolean, val half: Boolean)

@Immutable
data class Posture(val shape: Shape, /** One side above the other instead of next to it. */ val stacked: Boolean = false, /** Where the crease begins. */ val at: Dp = 0.dp, /** How thick it is. */ val crease: Dp = 0.dp) {
    val open get() = shape != Shape.Cover
    /** What stays empty around the crease. More when half open, because the glass bends there. */
    val gap get() = crease + if (shape == Shape.Open) 12.dp else 28.dp
}

fun postureOf(width: Dp, height: Dp, fold: Fold?): Posture = when {
    // A window that lies on one side of the crease doesn't have one.
    fold != null && fold.upright && fold.left > 0.dp && fold.right < width && (fold.half || width >= WIDE) -> Posture(if (fold.half) Shape.Book else Shape.Open, false, fold.left, fold.right - fold.left)
    fold != null && !fold.upright && fold.top > 0.dp && fold.bottom < height && (fold.half || width >= WIDE) -> Posture(if (fold.half) Shape.Standing else Shape.Open, true, fold.top, fold.bottom - fold.top)
    width >= WIDE -> Posture(Shape.Open, false, width / 2)
    else -> Posture(Shape.Cover)
}

/** The posture now. A new size counts at once. A hinge that only wobbles doesn't. */
@Composable
fun rememberPosture(): Posture {
    val activity = LocalActivity.current
    val size = LocalWindowInfo.current.containerSize
    val density = LocalDensity.current
    val hinge = remember(activity) { if (activity == null) flowOf(null) else WindowInfoTracker.getOrCreate(activity).windowLayoutInfo(activity).map { it.displayFeatures.filterIsInstance<FoldingFeature>().firstOrNull() } }
    val raw by hinge.collectAsState(null)
    var settled by remember { mutableStateOf<FoldingFeature?>(null) }
    LaunchedEffect(raw) {
        if (raw != null && raw?.bounds == settled?.bounds) delay(SETTLE)
        settled = raw
    }
    return remember(size, density, settled) {
        with(density) {
            postureOf(size.width.toDp(), size.height.toDp(), settled?.run { Fold(bounds.left.toDp(), bounds.top.toDp(), bounds.right.toDp(), bounds.bottom.toDp(), orientation == FoldingFeature.Orientation.VERTICAL, state == FoldingFeature.State.HALF_OPENED) })
        }
    }
}
const val SETTLE = 250L

/**
 * One side or two. [main] is called from the same place in every posture, so what was typed in it and
 * how far it was scrolled are still there after unfolding.
 */
@Composable
fun Sides(posture: Posture, other: (@Composable () -> Unit)?, modifier: Modifier = Modifier, /** One above the other, the main side is always on top, clear of the keyboard. */ mainFirst: Boolean = true, main: @Composable () -> Unit) {
    val two = posture.open && other != null
    val first = mainFirst || posture.stacked
    Layout(
        listOf<@Composable () -> Unit>({ Box(if (two) Modifier.side(first, posture.stacked) else Modifier) { main() } }, { if (two) Box(Modifier.side(!first, posture.stacked)) { other?.invoke() } }), modifier,
    ) { (mains, others), room ->
        val (w, h) = room.maxWidth to room.maxHeight
        if (others.isEmpty()) {
            val all = mains.map { it.measure(Constraints.fixed(w, h)) }
            return@Layout layout(w, h) { all.forEach { it.place(0, 0) } }
        }
        val spare = (posture.gap - posture.crease) / 2
        val end = (posture.at - spare).roundToPx()
        val start = (posture.at + posture.crease + spare).roundToPx()
        val size = { one: Boolean -> if (posture.stacked) Constraints.fixed(w, (if (one) end else h - start).coerceAtLeast(0)) else Constraints.fixed((if (one) end else w - start).coerceAtLeast(0), h) }
        val placed = mains.map { it.measure(size(first)) to first } + others.map { it.measure(size(!first)) to !first }
        // The crease is where it is, whichever way the owner reads.
        layout(w, h) { placed.forEach { (part, one) -> if (one) part.place(0, 0) else if (posture.stacked) part.place(0, start) else part.place(start, 0) } }
    }
}

/** The edge at the crease has no status bar, camera or keyboard next to it. Above a side the night shows, so the phone's own icons can be read. */
@Composable
private fun Modifier.side(first: Boolean, stacked: Boolean): Modifier = consumeWindowInsets(
    WindowInsets.safeDrawing.only(if (stacked) (if (first) WindowInsetsSides.Bottom else WindowInsetsSides.Top) else if (first) WindowInsetsSides.Right else WindowInsetsSides.Left),
).windowInsetsPadding(WindowInsets.statusBars.union(WindowInsets.tappableElement.only(WindowInsetsSides.Bottom))).clip(RoundedCornerShape(22.dp))
