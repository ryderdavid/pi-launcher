package com.ryderdavid.pilauncher.stand

import com.ryderdavid.pilauncher.ui.Fit
import androidx.compose.ui.platform.LocalDensity
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ryderdavid.pilauncher.pi.Brief
import com.ryderdavid.pilauncher.ui.Glyph
import com.ryderdavid.pilauncher.ui.IconTap
import com.ryderdavid.pilauncher.ui.Ink
import com.ryderdavid.pilauncher.ui.Look
import com.ryderdavid.pilauncher.ui.Paths
import com.ryderdavid.pilauncher.ui.Pi
import com.ryderdavid.pilauncher.ui.PiButton
import com.ryderdavid.pilauncher.ui.Posture
import com.ryderdavid.pilauncher.ui.Role
import com.ryderdavid.pilauncher.ui.RoleMark
import com.ryderdavid.pilauncher.ui.Type
import com.ryderdavid.pilauncher.voice.About
import com.ryderdavid.pilauncher.voice.Hears
import com.ryderdavid.pilauncher.voice.Phase
import com.ryderdavid.pilauncher.voice.TalkNow

@Immutable
class TalkActions(val yes: () -> Unit = {}, val no: () -> Unit = {}, val again: () -> Unit = {}, /** Listens now, over whatever is said. */ val wake: () -> Unit = {}, /** Asks Android for the microphone. */ val allow: () -> Unit = {}, val scope: () -> Unit = {}, val close: () -> Unit = {})

/** Pi's side above, the owner's below, readable from across the room and usable with wet hands. */
@Composable
fun TalkScreen(talk: TalkNow, level: () -> Float, brief: Brief?, time: Long, posture: Posture, act: TalkActions) {
    BackHandler(onBack = act.close)
    KeepOn(talk.phase != Phase.Resting)
    val ground by animateColorAsState(if (talk.role == Role.Pi) Ink.strip else talk.role.color, label = "ground")
    BoxWithConstraints(Modifier.fillMaxSize().background(Pi.colors.page)) {
        val standing = posture.stacked
        val top = if (standing) posture.at else maxHeight * if (bigText()) .43f else .52f
        val gap = if (standing) posture.gap else 0.dp
        CompositionLocalProvider(LocalContentColor provides Color.White) {
            Column(Modifier.fillMaxWidth().height(top).background(ground).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)).padding(start = 26.dp, end = 14.dp, top = 10.dp, bottom = 18.dp)) {
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    Box(Modifier.background(Color.White, CircleShape).padding(2.dp)) { RoleMark(talk.role, 34.dp) }
                    Text(doing(talk), style = Type.row, modifier = Modifier.weight(1f))
                    if (talk.step != null) Text(talk.step, style = Type.row)
                    IconTap(Paths.close, "Stop talking", act.close)
                }
                Column(Modifier.weight(1f).fillMaxWidth().padding(end = 12.dp, top = 12.dp)) {
                    Fit(talk.say, Type.title.copy(fontWeight = FontWeight(600)), 38, if (bigText()) 13 else 20, Modifier.weight(if (talk.detail == null) 1f else .55f, fill = false).fillMaxWidth().semantics { heading() }, LocalContentColor.current)
                    if (talk.detail != null) Text(talk.detail, style = Type.answer, modifier = Modifier.weight(.45f, fill = false).verticalScroll(rememberScrollState()).padding(top = 10.dp))
                }
                if (talk.about == About.DAY && brief != null) DayBits(brief, time, ground, Modifier.padding(top = 12.dp, end = 12.dp))
            }
        }
        if (gap > 0.dp) Box(Modifier.offset(y = top).fillMaxWidth().height(gap).background(Brush.verticalGradient(if (Pi.colors.dark) listOf(Color.Black, Pi.colors.page) else listOf(Color(0xFFAAB4B8), Pi.colors.page))))
        Column(
            Modifier.offset(y = top + gap).fillMaxWidth().height(maxHeight - top - gap).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)).padding(start = 18.dp, end = 18.dp, top = 6.dp, bottom = 10.dp),
            Arrangement.spacedBy(10.dp),
        ) {
            CompositionLocalProvider(LocalContentColor provides Pi.colors.text) { Yours(talk, level, act) }
        }
    }
}

private fun doing(talk: TalkNow) = when (talk.phase) {
    Phase.Speaking -> "${talk.role.title} is talking"
    Phase.Thinking -> "${talk.role.title} is thinking"
    Phase.Asking -> if (talk.hears == Hears.Yes) "Your answer?" else "Tap your answer"
    Phase.Listening -> "Listening"
    Phase.Resting -> "Not listening"
}

@Composable
private fun androidx.compose.foundation.layout.ColumnScope.Yours(talk: TalkNow, level: () -> Float, act: TalkActions) {
    val listens = talk.hears == Hears.Yes && talk.phase != Phase.Resting
    val tight = bigText()
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
        if (listens && !(tight && talk.trouble != null)) Wave(level)
        val says = when {
            talk.trouble != null -> talk.trouble
            talk.hears == Hears.NotAllowed -> "Pi can't hear you yet. The buttons always work."
            talk.phase == Phase.Resting -> "Tap Talk when you want to go on."
            talk.heard.isNotEmpty() -> "“${talk.heard}”"
            else -> "Just talk. You can cut in at any time."
        }
        Text(says, style = Type.answer, maxLines = if (tight) 4 else 3, overflow = TextOverflow.StartEllipsis.takeIf { talk.trouble == null && says.length < 90 } ?: TextOverflow.Ellipsis, modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite })
    }
    Row(Modifier.weight(1f).fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
        if (talk.asks) {
            Big("Yes", act.yes, Modifier.weight(1.6f), 34, Ink.decide, Ink.ink, if (talk.finger) Paths.lock else null)
            Big("No", act.no, Modifier.weight(1f))
        } else if (talk.hears != Hears.NotAllowed) {
            val (label, icon) = if (talk.phase == Phase.Resting) "Talk" to Paths.mic else if (talk.phase == Phase.Speaking) "Let me talk" to Paths.mic else "I'm done" to Paths.check
            Big(label, if (label == "I'm done") act.close else act.wake, Modifier.weight(1.6f), 28, Pi.colors.button, Pi.colors.onButton, icon)
        }
        Big("Say again", act.again, Modifier.weight(1f))
    }
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        if (talk.asks && talk.phase == Phase.Resting && talk.hears == Hears.Yes) PiButton("Talk", act.wake, look = Look.Tile, icon = Paths.mic)
        else if (talk.hears == Hears.NotAllowed) PiButton("Let it hear me", act.allow, look = Look.Tile, icon = Paths.mic.takeIf { !tight })
        else if (!tight) Text("The buttons are for wet hands.", style = Type.body, color = Pi.colors.soft, modifier = Modifier.weight(1f))
        else Box(Modifier)
        Text("At the telescope", style = Type.label, color = Pi.colors.link, modifier = Modifier.clip(RoundedCornerShape(24.dp)).clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = act.scope).padding(horizontal = 12.dp, vertical = 14.dp))
    }
}

@Composable
private fun Big(label: String, tap: () -> Unit, modifier: Modifier, size: Int = 23, back: Color = Pi.colors.tile, ink: Color = Pi.colors.text, icon: String? = null) = Column(
    modifier.fillMaxHeight().clip(RoundedCornerShape(36.dp)).background(back).clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = tap).padding(horizontal = if (bigText()) 6.dp else 12.dp, vertical = if (bigText()) 2.dp else 10.dp),
    Arrangement.spacedBy(6.dp, Alignment.CenterVertically), Alignment.CenterHorizontally,
) {
    if (icon != null && (!bigText() || icon == Paths.lock)) Glyph(icon, 28.dp, ink)
    Fit(label, Type.title.copy(fontWeight = FontWeight(700), textAlign = TextAlign.Center), size, if (bigText()) 9 else 14, color = ink, maxLines = 2)
}

/** Text this large leaves no room for what is only nice to have. */
@Composable
internal fun bigText() = LocalDensity.current.fontScale > 1.3f

/** Moves with the voice, so it shows that something is heard and not only that it listens. */
@Composable
private fun Wave(level: () -> Float) {
    val ink = Pi.colors.text
    val now by rememberUpdatedState(level)
    Box(Modifier.width(100.dp).height(56.dp).drawBehind {
        val wide = 7.dp.toPx(); val step = 12.dp.toPx()
        SHAPE.forEachIndexed { i, part -> val high = (10.dp.toPx() + (size.height - 10.dp.toPx()) * now() * part).coerceAtMost(size.height); drawRoundRect(ink, Offset(i * step, (size.height - high) / 2), Size(wide, high), CornerRadius(wide / 2)) }
    }.semantics { contentDescription = "Listening" })
}
private val SHAPE = floatArrayOf(.35f, .7f, 1f, .5f, .85f, 1f, .6f, .8f)

/** The shape of the day, only to be looked at. */
@Composable
private fun DayBits(brief: Brief, time: Long, ground: Color, modifier: Modifier) {
    val span = (brief.to - brief.from).coerceAtLeast(1)
    val events = brief.events.filter { !it.allDay && it.end > brief.from && it.start < brief.to }.sortedBy { it.start }
    if (events.isEmpty()) return
    val next = events.firstOrNull { it.end > time }
    Column(modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
    if (next != null && !bigText()) Text((if (next.start <= time) "Now: " else "Next: ") + next.about.ifEmpty { next.title }, style = Type.row)
    BoxWithConstraints(Modifier.fillMaxWidth().height(44.dp).clearAndSetSemantics {}) {
        events.forEach { e ->
            val from = maxOf(e.start, brief.from); val to = minOf(e.end, brief.to)
            val wide = (maxWidth * ((to - from).toFloat() / span) - 3.dp).coerceAtLeast(6.dp)
            val on = e === next
            Box(Modifier.offset(maxWidth * ((from - brief.from).toFloat() / span)).width(wide).height(if (on) 44.dp else 34.dp).align(Alignment.BottomStart).clip(RoundedCornerShape(minOf(14.dp, wide / 2))).background(ground).padding(1.dp).background(if (on) Color.White else Color.Black.copy(alpha = .3f), RoundedCornerShape(minOf(13.dp, wide / 2))))
        }
    }
    }
}

@Composable
internal fun KeepOn(on: Boolean) {
    val view = LocalView.current
    DisposableEffect(on) { view.keepScreenOn = on; onDispose { view.keepScreenOn = false } }
}

/** On a half-open phone, in the lower half, where a thumb is. */
@Composable
fun TalkOffer(talk: () -> Unit, modifier: Modifier = Modifier) = Row(
    modifier.clip(RoundedCornerShape(30.dp)).background(Ink.decide).clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = talk).heightIn(min = 60.dp).padding(start = 18.dp, end = 22.dp),
    Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
) { Glyph(Paths.mic, 24.dp, Ink.ink); Text("Talk", style = Type.heading, color = Ink.ink) }
