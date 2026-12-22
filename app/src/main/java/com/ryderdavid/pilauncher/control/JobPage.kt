package com.ryderdavid.pilauncher.control

import android.app.TimePickerDialog
import android.text.format.DateFormat
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role as SemanticRole
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.material3.LocalContentColor
import com.ryderdavid.pilauncher.ask.SayBar
import com.ryderdavid.pilauncher.now.Callout
import com.ryderdavid.pilauncher.pi.Entry
import com.ryderdavid.pilauncher.pi.Plan
import com.ryderdavid.pilauncher.pi.Quiet
import com.ryderdavid.pilauncher.pi.Ran
import com.ryderdavid.pilauncher.pi.Standing
import com.ryderdavid.pilauncher.pi.Told
import com.ryderdavid.pilauncher.ui.Glyph
import com.ryderdavid.pilauncher.ui.Heading
import com.ryderdavid.pilauncher.ui.IconTap
import com.ryderdavid.pilauncher.ui.Ink
import com.ryderdavid.pilauncher.ui.Look
import com.ryderdavid.pilauncher.ui.PageHead
import com.ryderdavid.pilauncher.ui.Paths
import com.ryderdavid.pilauncher.ui.Pi
import com.ryderdavid.pilauncher.ui.PiButton
import com.ryderdavid.pilauncher.ui.Role
import com.ryderdavid.pilauncher.ui.SwitchRow
import com.ryderdavid.pilauncher.ui.TapRow
import com.ryderdavid.pilauncher.ui.Type
import com.ryderdavid.pilauncher.ui.ago
import com.ryderdavid.pilauncher.widgets.Picks
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

@Immutable
class JobActions(
    val turn: (Boolean) -> Unit = {}, val alone: (String) -> Unit = {}, val quiet: (Boolean) -> Unit = {}, val plan: (Plan) -> Unit = {}, val tell: (String) -> Unit = {}, val untell: (String) -> Unit = {},
    val run: () -> Unit = {}, val drop: () -> Unit = {}, val open: (Entry) -> Unit = {},
)

/** The three words for what Pi may do, everywhere the same. */
val MAY = listOf("look" to "Look only", "ask" to "Ask first", "trust" to "Trust it")
private fun means(may: String) = when (may) {
    "look" -> "Pi reads and tells you. It can't even suggest doing something."
    "trust" -> "Pi does what Tools lets it do alone. Sending, spending and opening doors still ask you."
    else -> "Pi gets everything ready and waits for your yes. Small things you can undo, it just does."
}

/** One job: what it may do alone, when it runs, what it did, and a place to change it in your own words. */
@Composable
fun JobPage(job: Standing?, away: Boolean, paused: Boolean, /** Its card that waits for the owner. */ waiting: Entry?, quiet: Quiet?, told: Told?, time: Long, clock: (Long) -> String, act: JobActions, notice: @Composable () -> Unit = {}, close: () -> Unit) {
    BackHandler(onBack = close)
    val role = Role.of(job?.role)
    var words by rememberSaveable(job?.id) { mutableStateOf("") }
    var timing by rememberSaveable(job?.id) { mutableStateOf(false) }
    val scroll = rememberScrollState()
    val focus = LocalFocusManager.current
    // What came of the words is at the top, and nothing is in front of it.
    LaunchedEffect(told?.words) { if (told != null) scroll.animateScrollTo(0) }
    Column(Modifier.fillMaxSize().background(Pi.colors.page).imePadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(Modifier.weight(1f).verticalScroll(scroll), horizontalAlignment = Alignment.CenterHorizontally) {
            Head(job, role, paused, away, time, clock, act, close)
            if (job != null) Column(Modifier.widthIn(max = 640.dp).fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)).padding(horizontal = 16.dp, vertical = 14.dp), Arrangement.spacedBy(14.dp)) {
                told?.takeIf { it.job == job.id }?.let { Changed(it, act) }
                if (waiting != null) Waiting(waiting) { act.open(waiting) }
                Column(Modifier.clip(RoundedCornerShape(24.dp)).background(Pi.colors.tile).padding(start = 14.dp, end = 14.dp, top = 14.dp, bottom = 6.dp)) {
                    Segments("What Pi may do alone", MAY, job.alone, act.alone)
                    Text(means(job.alone), style = Type.note, color = Pi.colors.soft, modifier = Modifier.padding(top = 9.dp, bottom = 8.dp))
                    HorizontalDivider(color = Pi.colors.line)
                    TapRow("When", { timing = true }, detail = job.`when`)
                    if (quiet?.on == true) {
                        HorizontalDivider(color = Pi.colors.line)
                        SwitchRow("Keep to quiet hours", job.quiet, act.quiet, detail = if (job.quiet) "It waits until they are over." else "It also runs then, without a sound.")
                    }
                }
                Past(job.runs, time)
                if (job.prompt.isNotBlank()) Column { Heading("What Pi was told"); Text(job.prompt, style = Type.body, color = Pi.colors.soft, modifier = Modifier.padding(top = 4.dp)) }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    PiButton("Run it now", act.run, look = Look.Tile, enabled = !job.running)
                    PiButton("Remove", act.drop, look = Look.Quiet)
                }
            }
        }
        Column(Modifier.widthIn(max = 640.dp).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)).padding(horizontal = 16.dp, vertical = 10.dp), Arrangement.spacedBy(8.dp)) {
            notice()
            if (job != null) SayBar(words, { words = it }, false, { focus.clearFocus(); act.tell(words.trim()); words = "" }, {}, hint = "Change anything about this")
        }
    }
    if (timing && job != null) WhenSheet(job.schedule, { act.plan(it); timing = false }) { timing = false }
}

@Composable
private fun Head(job: Standing?, role: Role, paused: Boolean, away: Boolean, time: Long, clock: (Long) -> String, act: JobActions, close: () -> Unit) =
    // White on the role's own colour in both themes, as on the drawing.
    CompositionLocalProvider(LocalContentColor provides Color.White) {
        Column(Modifier.fillMaxWidth().background(role.color).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)), horizontalAlignment = Alignment.CenterHorizontally) {
            Column(Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(bottom = 18.dp)) {
                Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 12.dp, top = 8.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                    IconTap(Paths.back, "Back", close, size = 24.dp)
                    Text(if (job == null) (if (away) "Your Mac can't be reached" else "Asking your Mac…") else stateOf(job, role, paused, time, clock), style = Type.label, modifier = Modifier.weight(1f))
                    if (job != null) PiButton(if (job.enabled) "Pause" else "Resume", { act.turn(!job.enabled) }, look = Look.Decide)
                }
                if (job != null) Text(job.title, style = Type.title, modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp).semantics { heading() })
            }
        }
    }
private fun stateOf(job: Standing, role: Role, paused: Boolean, time: Long, clock: (Long) -> String): String {
    val next = job.nextDue?.takeIf { it > time }
    return when {
        job.running -> "${role.title}, on it now"
        !job.enabled -> "${role.title}, paused"
        paused -> "${role.title}, everything is paused"
        job.resting -> "${role.title} is switched off"
        next == null -> role.title
        next - time < 20 * 3_600_000 -> "${role.title}, next at ${clock(next)}"
        else -> "${role.title}, next on ${java.time.Instant.ofEpochMilli(next).atZone(java.time.ZoneId.systemDefault()).dayOfWeek.getDisplayName(TextStyle.FULL, Locale.getDefault())} at ${clock(next)}"
    }
}

@Composable
private fun Waiting(entry: Entry, open: () -> Unit) = CompositionLocalProvider(LocalContentColor provides Ink.ink) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Ink.decide).padding(16.dp), Arrangement.spacedBy(4.dp)) {
        Text("Pi needs you", style = Type.label)
        Text(entry.title, style = Type.heading)
        PiButton("See it", open, Modifier.padding(top = 8.dp).fillMaxWidth())
    }
}

/** One of three, side by side. With large text they stand below each other. */
@Composable
fun Segments(label: String, all: List<Pair<String, String>>, chosen: String?, choose: (String) -> Unit, modifier: Modifier = Modifier, named: Boolean = true, /** The colours of a chosen one: behind it, and its words. */ look: @Composable (String) -> Pair<Color, Color> = { Pi.colors.button to Pi.colors.onButton }) = Column(modifier.fillMaxWidth()) {
    if (named) Heading(label, Modifier.padding(bottom = 10.dp))
    val shape = Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Pi.colors.page).selectableGroup()
    val one: @Composable (Pair<String, String>, Modifier) -> Unit = { (id, name), m ->
        val on = id == chosen
        val (back, ink) = if (on) look(id) else Color.Transparent to Pi.colors.text
        Box(m.clip(RoundedCornerShape(24.dp)).background(back).selectable(on, role = SemanticRole.RadioButton) { if (!on) choose(id) }.heightIn(min = 48.dp).padding(horizontal = 6.dp, vertical = 10.dp), Alignment.Center) {
            Text(name, style = Type.label, color = ink, textAlign = TextAlign.Center)
        }
    }
    if (LocalDensity.current.fontScale > 1.3f) Column(shape) { all.forEach { one(it, Modifier.fillMaxWidth()) } }
    else Row(shape) { all.forEach { one(it, Modifier.weight(1f)) } }
}

/** What was asked for, and what came of it: before and after, with a way back. */
@Composable
private fun Changed(told: Told, act: JobActions) = Column(Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(8.dp)) {
    Text(told.words, style = Type.body, color = Pi.colors.text, modifier = Modifier.align(Alignment.End).padding(start = 40.dp).clip(RoundedCornerShape(20.dp, 20.dp, 6.dp, 20.dp)).background(Pi.colors.tile).padding(horizontal = 15.dp, vertical = 11.dp))
    val item = told.run?.items?.firstOrNull { it.action == "job.change" }
    val trouble = told.trouble ?: told.run?.takeIf { it.status == "failed" }?.reason
    when {
        trouble != null -> Callout(trouble)
        told.run == null -> Text("Changing it…", style = Type.body, color = Pi.colors.soft)
        item != null -> Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Pi.colors.tile).padding(16.dp), Arrangement.spacedBy(6.dp)) {
            Text(if (item.status == "done") "Changed" else item.title, style = Type.row, modifier = Modifier.semantics { heading() })
            item.lines.forEach { Text(it, style = Type.body) }
            if (item.status == "done" && item.canUndo) PiButton("Undo", { act.untell(item.id) }, look = Look.Outline)
        }
        else -> Text(told.run.result?.ifBlank { null } ?: "Nothing was changed. Try saying it another way.", style = Type.body)
    }
}

@Composable
private fun ColumnScope.Past(runs: List<Ran>, time: Long) {
    var all by rememberSaveable { mutableStateOf(false) }
    val done = runs.filter { it.kind != "change" && !it.going }
    if (done.isEmpty()) return
    Heading("Lately")
    Column {
        done.take(if (all) 20 else 3).forEach { run ->
            val said = when (run.status) { "done" -> run.result?.lineSequence()?.firstOrNull { it.isNotBlank() } ?: "Done"; "cancelled", "stopped" -> "Stopped"; else -> run.reason ?: "It didn't work" }
            Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                Text(said, style = Type.body, maxLines = 4, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                Text(ago(run.endedAt ?: run.queuedAt, time), style = Type.note, color = Pi.colors.soft)
            }
        }
    }
    if (done.size > 3 && !all) PiButton("Show more", { all = true }, look = Look.Quiet)
}

// ---- When it runs ----

private val KINDS = listOf("daily" to "At a time", "every" to "Every so often", "sun" to "With the sun", "request" to "When I ask")
private val EVERY = listOf(15 to "15 minutes", 30 to "30 minutes", 60 to "hour", 180 to "3 hours", 360 to "6 hours", 1440 to "day")
private val AROUND = listOf(-60 to "An hour before", -30 to "30 minutes before", 0 to "Right at it", 30 to "30 minutes after", 60 to "An hour after")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WhenSheet(plan: Plan, save: (Plan) -> Unit, close: () -> Unit) =
    ModalBottomSheet(close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Pi.colors.card, contentColor = Pi.colors.text) { WhenList(plan, save) }

/** Picks when a job runs. What only words can say, such as "when a delivery mail comes", is said on the page behind it. */
@Composable
fun WhenList(plan: Plan, save: (Plan) -> Unit) = Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 20.dp), Arrangement.spacedBy(18.dp)) {
    var now by remember { mutableStateOf(plan) }
    val context = LocalContext.current
    val is24 = DateFormat.is24HourFormat(context)
    val (h, m) = now.time.split(":").map { it.toInt() }
    Text("When it runs", style = Type.title, modifier = Modifier.semantics { heading() })
    if (plan.kind == "mail" || plan.kind == "once") Text("Picking one of these replaces what it does now.", style = Type.body, color = Pi.colors.soft)
    Picks("How", KINDS, now.kind) { now = now.copy(kind = it) }
    when (now.kind) {
        "daily" -> TapRow("At", { TimePickerDialog(context, { _, hour, minute -> now = now.copy(time = "%02d:%02d".format(Locale.ROOT, hour, minute)) }, h, m, is24).show() }, end = {
            Text(LocalTime.of(h, m).format(DateTimeFormatter.ofPattern(if (is24) "H:mm" else "h:mm a")).lowercase(), style = Type.heading); Glyph(Paths.chevron, 18.dp, Pi.colors.soft)
        })
        "every" -> Picks("Every", if (EVERY.any { it.first == now.minutes }) EVERY else EVERY + (now.minutes to "${now.minutes} minutes"), now.minutes) { now = now.copy(minutes = it) }
        "sun" -> {
            Picks("Which", listOf("sunrise" to "Sunrise", "sunset" to "Sunset"), now.event) { now = now.copy(event = it) }
            Picks("How close", if (AROUND.any { it.first == now.offset }) AROUND else AROUND + (now.offset to "${kotlin.math.abs(now.offset)} minutes ${if (now.offset < 0) "before" else "after"}"), now.offset) { now = now.copy(offset = it) }
        }
    }
    if (now.kind == "daily" || now.kind == "sun") Days(now.days) { now = now.copy(days = it) }
    PiButton("Save", { save(now) }, Modifier.fillMaxWidth(), enabled = now.kind in KINDS.map { it.first })
}

@Composable
private fun Days(days: List<Int>, choose: (List<Int>) -> Unit) = Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
    Heading("Days")
    FlowRow(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp), Arrangement.spacedBy(6.dp)) {
        Plan.ALL.forEach { day ->
            val on = day in days
            Box(
                Modifier.clip(RoundedCornerShape(24.dp)).background(if (on) Pi.colors.button else Pi.colors.tile)
                    // One day always stays on: a job without days would never run.
                    .toggleable(on, role = SemanticRole.Checkbox) { val next = if (it) (days + day).sorted() else days - day; if (next.isNotEmpty()) choose(next) }
                    .heightIn(min = 48.dp).widthIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 10.dp), Alignment.Center,
            ) { Text(DayOfWeek.of(day).getDisplayName(TextStyle.SHORT, LocalLocale.current.platformLocale), style = Type.label, color = if (on) Pi.colors.onButton else Pi.colors.text) }
        }
    }
}
