package com.ryderdavid.pilauncher.home

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.round
import androidx.compose.ui.unit.dp
import com.ryderdavid.pilauncher.pi.Entry
import com.ryderdavid.pilauncher.ui.Card
import com.ryderdavid.pilauncher.ui.Ink
import com.ryderdavid.pilauncher.ui.Role
import com.ryderdavid.pilauncher.ui.RoleMark
import com.ryderdavid.pilauncher.ui.Type
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** An offer being carried across the crease. Letting go on the owner's side is the same yes as its button. */
@Stable
class Carry(private val scope: CoroutineScope) {
    var entry by mutableStateOf<Entry?>(null)
        private set
    var size by mutableStateOf(IntSize.Zero)
        private set
    /** Everything is measured in this. */
    var frame: LayoutCoordinates? = null
    var stacked by mutableStateOf(false)
    /** Where the owner's side begins, in pixels. */
    var line = 0f
    private var from = Offset.Zero
    private var going: Job? = null
    var at by mutableStateOf(Offset.Zero)
        private set
    /** It would be done if it was let go here. */
    val over get() = entry != null && (if (stacked) at.y + size.height / 2f else at.x + size.width / 2f) > line

    fun pick(entry: Entry, place: LayoutCoordinates?) {
        val frame = frame?.takeIf { it.isAttached } ?: return
        if (place?.isAttached != true) return
        going?.cancel()
        from = frame.localPositionOf(place, Offset.Zero); size = place.size; at = from; this.entry = entry
    }
    fun move(by: Offset) { at += by }
    fun drop() { entry = null }
    /** Let go too early: it goes back to where it was, and nothing happens. */
    fun goBack() { going?.cancel(); going = scope.launch { Animatable(at, Offset.VectorConverter).animateTo(from) { at = value }; entry = null } }
}
val LocalCarry = staticCompositionLocalOf<Carry?> { null }

/** Lets a card be carried. Sideways next to a crease, so scrolling still works, and after a long press above one. */
@Composable
fun Modifier.carried(entry: Entry, can: Boolean, yes: () -> Unit): Modifier {
    val carry = LocalCarry.current?.takeIf { can } ?: return this
    val haptics = LocalHapticFeedback.current
    val say by rememberUpdatedState(yes)
    val now by rememberUpdatedState(entry)
    val place = remember { arrayOfNulls<LayoutCoordinates>(1) }
    DisposableEffect(carry, entry.subject) { onDispose { if (carry.entry?.subject == entry.subject) carry.drop() } }
    return onGloballyPositioned { place[0] = it }.alpha(if (carry.entry?.subject == entry.subject) .3f else 1f).pointerInput(carry, entry.subject, carry.stacked) {
        var was = false
        val start = { _: Offset -> was = false; haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate); carry.pick(now, place[0]) }
        val move = { change: PointerInputChange ->
            carry.move(change.positionChange()); change.consume()
            if (carry.over != was) { was = carry.over; haptics.performHapticFeedback(HapticFeedbackType.SegmentTick) }
        }
        // Only what was seen when it was picked up is agreed to.
        val end = { if (carry.over && carry.entry?.card?.digest == now.card?.digest) { carry.drop(); haptics.performHapticFeedback(HapticFeedbackType.Confirm); say() } else carry.goBack() }
        if (carry.stacked) detectDragGesturesAfterLongPress(start, { end() }, carry::goBack) { change, _ -> move(change) }
        else detectHorizontalDragGestures(start, { end() }, carry::goBack) { change, _ -> move(change) }
    }
}

/** What is under the finger, above both sides. */
@Composable
fun Carried(carry: Carry) {
    val entry = carry.entry ?: return
    Card(
        Modifier.offset { carry.at.round() }.width(with(LocalDensity.current) { carry.size.width.toDp() }).shadow(14.dp, RoundedCornerShape(28.dp)).clearAndSetSemantics {}, color = Ink.decide,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            RoleMark(Role.of(entry.role), 32.dp)
            Column(Modifier.weight(1f)) {
                Text(entry.title, style = Type.heading, maxLines = 2, overflow = TextOverflow.Ellipsis)
                entry.card?.items?.singleOrNull()?.lines?.firstOrNull()?.let { Text(it, style = Type.note, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp)) }
            }
        }
    }
}
