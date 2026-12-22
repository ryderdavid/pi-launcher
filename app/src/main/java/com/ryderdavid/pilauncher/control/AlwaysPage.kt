package com.ryderdavid.pilauncher.control

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role as SemanticRole
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.ryderdavid.pilauncher.now.Page
import com.ryderdavid.pilauncher.pi.Always
import com.ryderdavid.pilauncher.pi.Quiet
import com.ryderdavid.pilauncher.pi.Standing
import com.ryderdavid.pilauncher.ui.Fit
import com.ryderdavid.pilauncher.ui.IconTap
import com.ryderdavid.pilauncher.ui.Ink
import com.ryderdavid.pilauncher.ui.Look
import com.ryderdavid.pilauncher.ui.Paths
import com.ryderdavid.pilauncher.ui.Pi
import com.ryderdavid.pilauncher.ui.PiButton
import com.ryderdavid.pilauncher.ui.Role
import com.ryderdavid.pilauncher.ui.RoleMark
import com.ryderdavid.pilauncher.ui.SwitchMark
import com.ryderdavid.pilauncher.ui.Type
import java.time.Instant
import java.time.ZoneId
import kotlin.math.cos
import kotlin.math.sin

@Immutable
class AlwaysActions(val pause: (Boolean) -> Unit = {}, val turn: (Standing, Boolean) -> Unit = { _, _ -> }, val open: (Standing) -> Unit = {}, val add: () -> Unit = {}, /** The job that is open beside this page. */ val shown: String? = null)

/** Everything Pi does by itself: the next day as a 24-hour dial, and each job with its switch. */
@Composable
fun AlwaysPage(always: Always?, away: Boolean, time: Long, zone: ZoneId, clock: (Long) -> String, act: AlwaysActions, close: () -> Unit, bottom: (@Composable () -> Unit)? = null) {
    val paused = always?.paused != null
    val rest: @Composable (Modifier) -> Unit = { m -> if (always?.jobs?.isNotEmpty() == true) PiButton(if (paused) "Resume" else "Pause all", { act.pause(!paused) }, m, look = if (paused) Look.Decide else Look.Tile, icon = if (paused) Paths.chevron else Paths.pause) }
    // Beside a title in large text there is no room for it.
    val large = LocalDensity.current.fontScale > 1.3f
    Page("Always on", close, bottom = bottom, gap = 0.dp, head = { if (!large) rest(Modifier) }) {
        if (large) rest(Modifier.fillMaxWidth().padding(bottom = 12.dp))
        if (always == null) return@Page Text(if (away) "Your Mac can't be reached. What Pi does by itself shows here when it is back." else "Asking your Mac…", style = Type.body, color = Pi.colors.soft)
        Dial(always, time, zone, clock, act.add)
        if (always.jobs.isEmpty()) Text("Nothing yet. Tap the plus and say what Pi should keep doing, such as: every weekday morning, tell me if my train is late.", style = Type.body, color = Pi.colors.soft, modifier = Modifier.padding(top = 18.dp))
        Column(Modifier.padding(top = 8.dp)) { always.jobs.forEach { JobRow(it, paused, time, zone, clock, act) } }
    }
}

@Composable
private fun JobRow(job: Standing, paused: Boolean, time: Long, zone: ZoneId, clock: (Long) -> String, act: AlwaysActions) = Column {
    val haptics = LocalHapticFeedback.current
    Row(Modifier.fillMaxWidth().heightIn(min = 65.dp), Arrangement.spacedBy(13.dp), Alignment.CenterVertically) {
        Row(Modifier.weight(1f).openable(job.id == act.shown) { act.open(job) }.heightIn(min = 65.dp).padding(vertical = 8.dp), Arrangement.spacedBy(13.dp), Alignment.CenterVertically) {
            RoleMark(Role.of(job.role), 32.dp)
            Column(Modifier.weight(1f)) {
                Text(job.title, style = Type.row)
                val more = when { job.running -> "on it now"; !paused && job.resting -> "${Role.of(job.role).title} is off"; job.widget -> "keeps a widget fresh"; else -> null }
                Text(listOfNotNull(job.`when`, more).joinToString(", "), style = Type.note, color = Pi.colors.soft, modifier = Modifier.padding(top = 1.dp))
            }
        }
        Box(Modifier.size(52.dp, 48.dp).toggleable(job.enabled, role = SemanticRole.Switch) { haptics.performHapticFeedback(if (it) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff); act.turn(job, it) }.semantics { contentDescription = job.title }, Alignment.Center) {
            // While everything is paused, each switch still says what comes back, in grey.
            SwitchMark(job.enabled, if (paused) Pi.colors.switchOff else Pi.colors.button)
        }
    }
    HorizontalDivider(color = Pi.colors.line)
}

/** "Next up": the first thing that starts from now on, or null. */
fun nextUp(always: Always, time: Long): Pair<Long, Standing>? =
    if (always.paused != null) null else always.jobs.filter { it.enabled && !it.resting }.flatMap { job -> job.times.filter { it > time }.map { it to job } }.minByOrNull { it.first }

@Composable
private fun Dial(always: Always, time: Long, zone: ZoneId, clock: (Long) -> String, add: () -> Unit) {
    val next = nextUp(always, time)
    val large = LocalDensity.current.fontScale > 1.3f
    val head = if (always.paused != null) "Everything rests" else if (next == null) "Nothing" else clock(next.first)
    val name = if (always.paused != null) "until you resume" else next?.second?.title ?: if (always.jobs.none { it.enabled }) "all jobs are off" else "in the next 24 hours"
    val quiet = always.quiet.takeIf { it.on && it.from != it.to }
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(30.dp)).background(Ink.night)) {
        Canvas(Modifier.matchParentSize()) { hill() }
        Column(Modifier.fillMaxWidth().padding(vertical = 17.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 24.dp), Alignment.Center) {
                val wide = minOf(maxWidth, 300.dp, 272.dp + (maxWidth - 340.dp).coerceAtLeast(0.dp) / 4)
                val said = "The next 24 hours. " + if (next == null) "$head, $name" else "Next up, $name at $head"
                Box(Modifier.size(wide).clearAndSetSemantics { contentDescription = said }, Alignment.Center) {
                    DialFace(always, time, zone, quiet)
                    if (!large) Column(Modifier.fillMaxWidth(.5f), horizontalAlignment = Alignment.CenterHorizontally) {
                        if (next != null) Text("Next up", style = Type.note, color = SOFT)
                        Fit(head, Type.title.copy(textAlign = TextAlign.Center), 29, 15, color = Ink.ink, maxLines = if (next == null) 2 else 1, align = Alignment.Center)
                        Fit(name, Type.label.copy(textAlign = TextAlign.Center), 14, 13, color = Ink.ink, maxLines = 2, align = Alignment.Center)
                    }
                }
            }
            // Large words don't fit inside the clock.
            if (large) Text(if (next == null) "$head, $name" else "$head: $name", style = Type.row, color = Color.White, textAlign = TextAlign.Center, modifier = Modifier.padding(start = 20.dp, end = 72.dp, top = 12.dp).fillMaxWidth())
        }
        if (quiet != null && !large) Text("Quiet\n${hour(quiet.from, clock, zone)}\nto ${hour(quiet.to, clock, zone)}", style = Type.tiny, color = Color.White, modifier = Modifier.padding(start = 16.dp, top = 14.dp))
        IconTap(Paths.plus, "Add something Pi keeps doing", add, Modifier.align(Alignment.BottomEnd).padding(14.dp), tint = Ink.ink, back = Color.White)
    }
}

/** A setting such as 22:30, the way this phone writes times. */
private fun hour(time: String, clock: (Long) -> String, zone: ZoneId): String {
    val (h, m) = time.split(":").map { it.toInt() }
    return clock(java.time.LocalDate.of(2027, 1, 15).atTime(h, m).atZone(zone).toInstant().toEpochMilli())
}

private val SOFT = Color(0xFF4A5C69)
private fun DrawScope.hill() {
    val k = size.width / 380f
    val path = androidx.compose.ui.graphics.Path().apply {
        moveTo(0f, size.height - 80 * k); cubicTo(70 * k, size.height - 106 * k, 130 * k, size.height - 74 * k, 200 * k, size.height - 90 * k); cubicTo(270 * k, size.height - 106 * k, 320 * k, size.height - 118 * k, size.width, size.height - 102 * k)
        lineTo(size.width, size.height); lineTo(0f, size.height); close()
    }
    drawPath(path, Color(0xFF1D4263))
}

/** Midnight at the top, noon at the bottom. A tick for each start, in the colour of who does it. */
@Composable
private fun DialFace(always: Always, time: Long, zone: ZoneId, quiet: Quiet?) {
    val words = rememberTextMeasurer()
    val around = remember(always, zone) { always.jobs.filter { it.enabled && !it.resting }.flatMap { job -> job.times.map { part(it, zone) to Role.of(job.role).color } } }
    val density = LocalDensity.current
    Canvas(Modifier.fillMaxSize()) {
        val r = size.minDimension / 2
        fun at(part: Float, far: Float): Offset { val a = part * 2 * Math.PI; return Offset(center.x + (r * far * sin(a)).toFloat(), center.y - (r * far * cos(a)).toFloat()) }
        drawCircle(Color.White, r)
        if (quiet != null) {
            val from = partOf(quiet.from); val to = partOf(quiet.to)
            drawArc(Color(0xFFCFD9E0), from * 360 - 90, ((to - from + 1) % 1f) * 360, true, Rect(center, r).topLeft, size)
        }
        drawCircle(Color.White, r * .57f)
        val style = TextStyle(fontFamily = Type.tiny.fontFamily, fontSize = with(density) { 11.dp.toSp() }, color = SOFT)
        listOf(0f to "12", .25f to "6", .5f to "12", .75f to "6").forEach { (p, text) -> val t = words.measure(text, style); val c = at(p, .64f); drawText(t, topLeft = Offset(c.x - t.size.width / 2f, c.y - t.size.height / 2f)) }
        if (always.paused == null) around.forEach { (p, color) -> drawLine(color, at(p, .735f), at(p, .9f), 7.dp.toPx() * (r / 136.dp.toPx()), StrokeCap.Round) }
        val now = part(time, zone)
        drawLine(Ink.ink, at(now, .7f), at(now, .985f), 2.5.dp.toPx(), StrokeCap.Round)
    }
}
private fun part(at: Long, zone: ZoneId): Float = Instant.ofEpochMilli(at).atZone(zone).toLocalTime().toSecondOfDay() / 86_400f
private fun partOf(time: String): Float = time.split(":").let { (h, m) -> (h.toInt() * 60 + m.toInt()) / 1440f }
