package com.ryderdavid.pilauncher.ask

import android.text.format.DateFormat
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role as SemanticRole
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ryderdavid.pilauncher.pi.Block
import com.ryderdavid.pilauncher.pi.BlockState
import com.ryderdavid.pilauncher.pi.wordsIn
import com.ryderdavid.pilauncher.ui.Card
import com.ryderdavid.pilauncher.ui.Glyph
import com.ryderdavid.pilauncher.ui.IconTap
import com.ryderdavid.pilauncher.ui.Ink
import com.ryderdavid.pilauncher.ui.Look
import com.ryderdavid.pilauncher.ui.Paths
import com.ryderdavid.pilauncher.ui.Pi
import com.ryderdavid.pilauncher.ui.PiButton
import com.ryderdavid.pilauncher.ui.SwitchRow
import com.ryderdavid.pilauncher.ui.Type
import com.ryderdavid.pilauncher.ui.WriteBox
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull
import java.time.Duration
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.roundToInt

/** What a block can lead to: remembering what was set, saying something to Pi, or undoing what was done. */
@Immutable
class BlockActions(val set: (BlockState) -> Unit = {}, val say: (String) -> Unit = {}, /** Null when it can't be undone any more. */ val undo: (String) -> (() -> Unit)? = { null })

/** Draws one block of an answer. Nothing in it can act: a button only says something to Pi. */
@Composable
fun AnswerBlock(block: Block, state: BlockState, act: BlockActions, modifier: Modifier = Modifier) {
    val shape = remember(block) { shapeOf(block) }
    Box(modifier.fillMaxWidth()) {
        when (shape) {
            is Timeline -> TimelineBlock(shape)
            is Compare -> CompareBlock(shape, state, act)
            is Slots -> SlotsBlock(shape, state, act)
            is Ticks -> TicksBlock(shape, state, act)
            is Question -> QuestionBlock(shape, state, act)
            is Trend -> TrendBlock(shape)
            is Dial -> DialBlock(shape, state, act)
            is Switches -> SwitchesBlock(shape, state, act)
            is Draft -> DraftBlock(shape, state, act)
            is Progress -> ProgressBlock(shape)
            is Pick -> PickBlock(shape, state, act)
            is Receipt -> ReceiptBlock(shape, act)
            null -> Words(block)
        }
    }
}

// ---- What the blocks share ----

private fun BlockState.int(key: String) = (values[key] as? JsonPrimitive)?.intOrNull
private fun BlockState.float(key: String) = (values[key] as? JsonPrimitive)?.floatOrNull
private fun BlockState.text(key: String) = (values[key] as? JsonPrimitive)?.contentOrNull
private fun BlockState.flags(key: String, size: Int) = (values[key] as? JsonArray)?.map { (it as? JsonPrimitive)?.booleanOrNull == true }?.takeIf { it.size == size }
private fun BlockState.floats(key: String, size: Int) = (values[key] as? JsonArray)?.map { (it as? JsonPrimitive)?.floatOrNull ?: 0f }?.takeIf { it.size == size }
private fun kept(words: String, vararg values: Pair<String, JsonElement>) = BlockState(JsonObject(mapOf(*values)), words)

@Composable
private fun Frame(title: String?, color: Color = Pi.colors.tile, content: @Composable ColumnScope.() -> Unit) = Card(color = color, padding = PaddingValues(16.dp)) {
    if (title != null) Text(title, style = Type.row, modifier = Modifier.padding(bottom = 10.dp).semantics { heading() })
    content()
}

/** Says something to Pi in the owner's name. Once it did, it shows that, until something in the block changes. */
@Composable
private fun TapButton(tap: Tap?, choice: String?, state: BlockState, act: BlockActions, now: BlockState = state) {
    if (tap == null) return
    val haptics = LocalHapticFeedback.current
    PiButton(if (state.sent) "Asked: ${tap.label}" else tap.label, {
        haptics.performHapticFeedback(HapticFeedbackType.Confirm)
        act.set(now.copy(sent = true))
        act.say(tap.words(choice!!))
    }, Modifier.fillMaxWidth().padding(top = 12.dp), enabled = choice != null && !state.sent, icon = if (state.sent) Paths.check else null)
}

private val DATED = Regex("""\d{4}-\d\d-\d\dT(\d\d:\d\d).*""")
/** The words of something that can't be drawn, so nothing Pi said is lost. */
@Composable
private fun Words(block: Block) {
    val words = remember(block) { wordsIn(block.props).filter { it.isNotBlank() }.map { DATED.matchEntire(it)?.groupValues?.get(1) ?: it } }
    if (words.isNotEmpty()) Frame(null) { Text(words.joinToString("\n"), style = Type.body) }
}

// ---- Timeline ----

private fun toneOf(tone: String): Pair<Color, Color> = when (tone) {
    "alert" -> Color(0xFFE0604F) to Ink.ink
    "cool" -> Ink.clear to Ink.ink
    "warm" -> Ink.warm to Ink.ink
    "good" -> Color(0xFF9FD8A4) to Ink.ink
    else -> Color(0xFF4D6A82) to Color.White
}

@Composable
private fun TimelineBlock(shape: Timeline) = Frame(shape.title, Ink.night) {
    val context = LocalContext.current
    val clock = remember { DateTimeFormatter.ofPattern(if (DateFormat.is24HourFormat(context)) "H:mm" else "h:mm", Locale.getDefault()) }
    val spoken = remember { DateTimeFormatter.ofPattern(if (DateFormat.is24HourFormat(context)) "H:mm" else "h:mm a", Locale.getDefault()) }
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val style = Type.note.copy(fontWeight = FontWeight(600))
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val room = maxWidth
        val begin = shape.items.minOf { it.from }
        val whole = Duration.between(begin, shape.items.maxOf { it.to }).toMinutes().coerceAtLeast(1).toFloat()
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            shape.items.forEach { item ->
                val (back, ink) = toneOf(item.tone)
                val label = "${item.label}, ${item.from.format(clock)}"
                val wide = (room * (Duration.between(item.from, item.to).toMinutes() / whole)).coerceAtLeast(12.dp)
                val at = (room * (Duration.between(begin, item.from).toMinutes() / whole)).coerceAtMost(room - wide)
                val needs = with(density) { remember(label, density.fontScale) { measurer.measure(label, style, softWrap = false).size.width }.toDp() } + 1.dp
                val bar = @Composable { inside: Boolean -> Box(Modifier.width(wide).heightIn(min = 34.dp).clip(RoundedCornerShape(10.dp)).background(back).padding(horizontal = if (inside) 12.dp else 0.dp, vertical = 7.dp), Alignment.CenterStart) { if (inside) Text(label, style = style, color = ink) } }
                Box(Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = "${item.label}, ${item.from.format(spoken)}" + if (item.end != null) " to ${item.to.format(spoken)}" else "" }) {
                    when {
                        needs + 24.dp <= wide -> Row { Spacer(Modifier.width(at)); bar(true) }
                        at + wide + 10.dp + needs <= room -> Row(verticalAlignment = Alignment.CenterVertically) { Spacer(Modifier.width(at)); bar(false); Text(label, style = style, modifier = Modifier.padding(start = 10.dp)) }
                        needs + 10.dp <= at -> Row(verticalAlignment = Alignment.CenterVertically) { Text(label, style = style, textAlign = TextAlign.End, modifier = Modifier.width(at).padding(end = 10.dp)); bar(false) }
                        else -> Column(verticalArrangement = Arrangement.spacedBy(4.dp)) { Text(label, style = style, textAlign = if (at > room / 2) TextAlign.End else TextAlign.Start, modifier = Modifier.fillMaxWidth()); Row { Spacer(Modifier.width(at)); bar(false) } }
                    }
                }
            }
        }
    }
}

// ---- Compare ----

@Composable
private fun CompareBlock(shape: Compare, state: BlockState, act: BlockActions) {
    val c = Pi.colors
    var weights by remember(state) { mutableStateOf(state.floats("weights", shape.wants.size) ?: shape.wants.map { it.weight }) }
    var seen by remember(state) { mutableStateOf(state.int("seen")?.takeIf { it in shape.options.indices }) }
    val order = shape.order(weights)
    val current = seen ?: order[0]
    // Works the order out anew: it is called right after a change, before this is drawn again.
    val now = {
        val best = shape.order(weights)[0]
        val put = shape.wants.zip(weights) { want, w -> "${want.name} ${w.roundToInt()}" }.joinToString(", ")
        kept("What matters, out of 100: $put. That puts ${shape.options[best].name} first." + if (seen != null && seen != best) " They are looking at ${shape.options[seen!!].name}." else "",
            "weights" to JsonArray(weights.map { JsonPrimitive(it.roundToInt()) }), "seen" to JsonPrimitive(seen))
    }
    Frame(shape.title, if (c.dark) Color(0xFF1A3150) else Color(0xFFE4ECFB)) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val across = maxWidth / shape.options.size / LocalDensity.current.fontScale >= 92.dp
            Ranked(order, across, 6.dp) {
                shape.options.forEachIndexed { i, option ->
                    val part by animateFloatAsState(shape.score(option, weights), label = "score")
                    val on = i == current
                    val back by animateColorAsState(if (on) c.card else Color.Transparent, label = "option")
                    val bar = if (i == order[0]) (if (c.dark) Color(0xFF7FA8F5) else Ink.desk) else if (c.dark) Color(0xFF5F7C93) else Color(0xFFA9B9C4)
                    val pick = Modifier.clip(RoundedCornerShape(20.dp)).background(back).selectable(on, role = SemanticRole.RadioButton) { seen = i; act.set(now()) }
                        .semantics { stateDescription = "number ${order.indexOf(i) + 1} of ${order.size}" }
                    if (across) Column(pick.padding(horizontal = 6.dp, vertical = 11.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.height(66.dp).fillMaxWidth(.7f), Alignment.BottomCenter) { Box(Modifier.fillMaxWidth().fillMaxHeight(part.coerceIn(.06f, 1f)).background(bar, RoundedCornerShape(9.dp))) }
                        Text(option.name, style = Type.row, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 9.dp))
                        option.facts.forEach { Text(it, style = Type.note, textAlign = TextAlign.Center) }
                    } else Column(pick.padding(horizontal = 14.dp, vertical = 10.dp), Arrangement.spacedBy(4.dp)) {
                        Text(option.name, style = Type.row)
                        Box(Modifier.fillMaxWidth(part.coerceIn(.06f, 1f)).height(12.dp).background(bar, RoundedCornerShape(5.dp)))
                        if (option.facts.isNotEmpty()) Text(option.facts.joinToString(" · "), style = Type.note)
                    }
                }
            }
        }
        shape.options[current].why?.let { Text(it, style = Type.body, modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 10.dp).semantics { liveRegion = LiveRegionMode.Polite }) }
        Column(Modifier.padding(top = 6.dp)) {
            shape.wants.forEachIndexed { i, want ->
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val beside = maxWidth / LocalDensity.current.fontScale >= 260.dp
                    val slider = @Composable { modifier: Modifier ->
                        Slider(
                            weights[i], { v -> seen = null; weights = weights.toMutableList().also { it[i] = v } }, modifier.semantics { contentDescription = "How much ${want.name.lowercase()} matters" },
                            valueRange = 0f..100f, onValueChangeFinished = { act.set(now()) },
                            colors = (if (c.dark) Color(0xFF7FA8F5) else Ink.desk).let { SliderDefaults.colors(thumbColor = it, activeTrackColor = it, inactiveTrackColor = if (c.dark) Color(0xFF3B5678) else Color(0xFFBFCFEC)) },
                        )
                    }
                    if (beside) Row(verticalAlignment = Alignment.CenterVertically) { Text(want.name, style = Type.label, modifier = Modifier.width(104.dp * LocalDensity.current.fontScale)); slider(Modifier.weight(1f)) }
                    else Column { Text(want.name, style = Type.label, modifier = Modifier.padding(top = 6.dp)); slider(Modifier.fillMaxWidth()) }
                }
            }
        }
        TapButton(shape.button, shape.options[current].name, state, act, now())
    }
}

/** Equal places, side by side or under each other. A change of order moves things to their new place. */
@Composable
private fun Ranked(order: List<Int>, across: Boolean, gap: Dp, content: @Composable () -> Unit) {
    val spots = order.indices.map { animateFloatAsState(order.indexOf(it).toFloat(), label = "place") }
    Layout(content, Modifier.fillMaxWidth()) { things, limits ->
        val g = gap.roundToPx(); val n = things.size
        val w = if (across) (limits.maxWidth - g * (n - 1)) / n else limits.maxWidth
        val h = things.maxOf { it.maxIntrinsicHeight(w) }
        val placed = things.map { it.measure(Constraints.fixed(w, h)) }
        layout(limits.maxWidth, if (across) h else h * n + g * (n - 1)) {
            placed.forEachIndexed { i, one -> val at = (spots[i].value * ((if (across) w else h) + g)).roundToInt(); if (across) one.placeRelative(at, 0) else one.placeRelative(0, at) }
        }
    }
}

// ---- Choices ----

@Composable
private fun SlotsBlock(shape: Slots, state: BlockState, act: BlockActions) = Frame(shape.title) {
    val chosen = state.int("chosen")
    val red = if (Pi.colors.dark) Color(0xFFFF9C92) else Ink.keeper
    BoxWithConstraints {
        val columns = (maxWidth / LocalDensity.current.fontScale / 104.dp).toInt().coerceIn(1, 4).let { if (shape.slots.size % it == 1 && it > 2) it - 1 else it }
        Rows(shape.slots.indices.toList(), columns, 8.dp) { i ->
            val on = i == chosen
            Box(
                Modifier.weight(1f).heightIn(min = 48.dp).clip(RoundedCornerShape(14.dp)).background(if (on) red else Color.Transparent).border(2.dp, red, RoundedCornerShape(14.dp))
                    .selectable(on, enabled = !(shape.button == null && state.sent), role = SemanticRole.RadioButton) { choose(shape.slots[i], i, shape.button, act) }.padding(8.dp),
                Alignment.Center,
            ) { Text(shape.slots[i], style = Type.label, textAlign = TextAlign.Center, color = if (on) (if (Pi.colors.dark) Ink.ink else Color.White) else if (Pi.colors.dark) red else Color(0xFF8F201B)) }
        }
    }
    TapButton(shape.button, chosen?.let { shape.slots.getOrNull(it) }, state, act)
}

/** With no button under the choices, the tap itself is the answer. */
private fun choose(label: String, i: Int, button: Tap?, act: BlockActions) {
    act.set(kept("They chose $label.", "chosen" to JsonPrimitive(i)).copy(sent = button == null))
    if (button == null) act.say(label)
}

@Composable
private fun <T> Rows(things: List<T>, columns: Int, gap: Dp, one: @Composable androidx.compose.foundation.layout.RowScope.(T) -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(gap)) {
    things.chunked(columns).forEach { row -> Row(horizontalArrangement = Arrangement.spacedBy(gap)) { row.forEach { one(it) }; repeat(columns - row.size) { Spacer(Modifier.weight(1f)) } } }
}

@Composable
private fun TicksBlock(shape: Ticks, state: BlockState, act: BlockActions) = Frame(shape.title) {
    val done = state.flags("done", shape.items.size) ?: shape.items.map { it.done }
    val ticked = shape.items.filterIndexed { i, _ -> done[i] }.map { it.text }
    val blue = if (Pi.colors.dark) Color(0xFF7FA8F5) else Ink.desk
    shape.items.forEachIndexed { i, item ->
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp)).toggleable(done[i], role = SemanticRole.Checkbox) { on ->
                val next = done.toMutableList().also { it[i] = on }
                act.set(kept("Ticked: ${listed(shape.items.filterIndexed { j, _ -> next[j] }.map { it.text })}.", "done" to JsonArray(next.map(::JsonPrimitive))))
            }.padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(Modifier.size(26.dp).clip(RoundedCornerShape(8.dp)).background(if (done[i]) blue else Color.Transparent).border(2.dp, if (done[i]) blue else Pi.colors.soft, RoundedCornerShape(8.dp)), Alignment.Center) {
                if (done[i]) Glyph(Paths.check, 18.dp, if (Pi.colors.dark) Ink.ink else Color.White, weight = 2.6f)
            }
            Text(item.text, style = Type.body, modifier = Modifier.weight(1f))
        }
    }
    TapButton(shape.button, ticked.takeIf { it.isNotEmpty() }?.let(::listed), state, act)
}

@Composable
private fun QuestionBlock(shape: Question, state: BlockState, act: BlockActions) = Card(color = Ink.decide) {
    val said = state.text("answer")
    Text(shape.question, style = Type.heading, modifier = Modifier.semantics { heading() })
    if (shape.effect != null) Text(shape.effect, style = Type.body, modifier = Modifier.padding(top = 4.dp))
    val answer = { word: String -> act.set(kept("They answered: $word.", "answer" to JsonPrimitive(word)).copy(sent = true)); act.say(word) }
    if (said != null) Text("You said: $said", style = Type.label, modifier = Modifier.padding(top = 10.dp))
    else FlowRow(Modifier.fillMaxWidth().padding(top = 12.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
        PiButton(shape.yes, { answer(shape.yes) }, Modifier.weight(1f))
        PiButton(shape.no, { answer(shape.no) }, Modifier.weight(1f), look = Look.Outline)
    }
}

@Composable
private fun PickBlock(shape: Pick, state: BlockState, act: BlockActions) = Frame(shape.title) {
    val chosen = state.int("chosen")
    val ring = Pi.colors.text
    val open = !(shape.button == null && state.sent)
    if (shape.options.all { it.rgb != null }) BoxWithConstraints {
        Rows(shape.options.indices.toList(), (maxWidth / LocalDensity.current.fontScale / 88.dp).toInt().coerceIn(1, 3), 10.dp) { i ->
            val option = shape.options[i]
            Column(Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).selectable(i == chosen, enabled = open, role = SemanticRole.RadioButton) { choose(option.label, i, shape.button, act) }) {
                Box(Modifier.fillMaxWidth().height(74.dp).border(3.dp, if (i == chosen) ring else Color.Transparent, RoundedCornerShape(16.dp)).padding(6.dp).background(Color(option.rgb!!), RoundedCornerShape(11.dp)))
                Text(option.label, style = Type.label, modifier = Modifier.padding(horizontal = 6.dp))
                if (option.detail != null) Text(option.detail, style = Type.note, color = Pi.colors.soft, modifier = Modifier.padding(horizontal = 6.dp).padding(bottom = 6.dp))
            }
        }
    } else Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        shape.options.forEachIndexed { i, option ->
            val on = i == chosen
            Row(
                Modifier.fillMaxWidth().heightIn(min = 50.dp).clip(RoundedCornerShape(16.dp)).background(Pi.colors.card).border(2.dp, if (on) ring else Color.Transparent, RoundedCornerShape(16.dp))
                    .selectable(on, enabled = open, role = SemanticRole.RadioButton) { choose(option.label, i, shape.button, act) }.padding(horizontal = 14.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                option.rgb?.let { Box(Modifier.size(24.dp).background(Color(it), CircleShape)) }
                Column(Modifier.weight(1f)) {
                    Text(option.label, style = Type.row)
                    if (option.detail != null) Text(option.detail, style = Type.note, color = Pi.colors.soft)
                }
                if (on) Glyph(Paths.check, 20.dp, weight = 2.4f)
            }
        }
    }
    TapButton(shape.button, chosen?.let { shape.options.getOrNull(it)?.label }, state, act)
}

@Composable
private fun SwitchesBlock(shape: Switches, state: BlockState, act: BlockActions) = Frame(shape.title) {
    val on = state.flags("on", shape.items.size) ?: shape.items.map { it.on }
    shape.items.forEachIndexed { i, item ->
        SwitchRow(item.label, on[i], { value ->
            val next = on.toMutableList().also { it[i] = value }
            act.set(kept("On: ${listed(shape.items.filterIndexed { j, _ -> next[j] }.map { it.label })}. Off: ${listed(shape.items.filterIndexed { j, _ -> !next[j] }.map { it.label })}.", "on" to JsonArray(next.map(::JsonPrimitive))))
        })
    }
    TapButton(shape.button, shape.items.filterIndexed { i, _ -> on[i] }.map { it.label }.takeIf { it.isNotEmpty() }?.let(::listed), state, act)
}

// ---- Numbers ----

@Composable
private fun TrendBlock(shape: Trend) = Frame(shape.title) {
    val c = Pi.colors
    val line = if (c.dark) Ink.clear else Ink.scout
    val fill = if (c.dark) Color(0xFF1D4A52) else Color(0xFFCFE6E4)
    val last = shape.points.last()
    Text(amount(last.value, shape.unit), style = Type.title.copy(fontSize = 30.sp))
    val all = shape.points.map { it.value } + listOfNotNull(shape.limit?.value)
    val low = all.min(); val high = all.max(); val span = (high - low).takeIf { it > 0 } ?: 1.0
    val best = shape.points.minOf { it.value } to shape.points.maxOf { it.value }
    Canvas(Modifier.fillMaxWidth().padding(top = 10.dp).height(96.dp).semantics {
        contentDescription = "From ${amount(shape.points[0].value, shape.unit)} on ${shape.points[0].label} to ${amount(last.value, shape.unit)} on ${last.label}. Lowest ${amount(best.first, shape.unit)}, highest ${amount(best.second, shape.unit)}."
    }) {
        val edge = 3.dp.toPx()
        fun y(v: Double) = (edge + (size.height * .82f - edge) * (1 - (v - low) / span)).toFloat()
        val step = size.width / shape.points.size
        val path = Path()
        shape.points.forEachIndexed { i, p -> if (i == 0) path.moveTo(0f, y(p.value)) else path.lineTo(i * step, y(p.value)); path.lineTo((i + 1) * step, y(p.value)) }
        drawPath(Path().apply { addPath(path); lineTo(size.width, size.height); lineTo(0f, size.height); close() }, fill)
        drawPath(path, line, style = Stroke(3.dp.toPx()))
        shape.limit?.let { drawLine(c.text, Offset(0f, y(it.value)), Offset(size.width, y(it.value)), 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 5.dp.toPx()))) }
    }
    Row(Modifier.fillMaxWidth().padding(top = 6.dp), Arrangement.spacedBy(12.dp)) {
        Text(shape.points[0].label, style = Type.tiny, color = c.soft, modifier = Modifier.weight(1f))
        Text(last.label, style = Type.tiny, color = c.soft, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
    }
    shape.limit?.let {
        Row(Modifier.padding(top = 6.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Canvas(Modifier.size(22.dp, 2.dp)) { drawLine(c.text, Offset(0f, size.height / 2), Offset(size.width, size.height / 2), 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 5.dp.toPx()))) }
            Text("${it.label}, ${amount(it.value, shape.unit)}", style = Type.note)
        }
    }
}

@Composable
private fun DialBlock(shape: Dial, state: BlockState, act: BlockActions) = Frame(shape.title) {
    val c = Pi.colors
    val haptics = LocalHapticFeedback.current
    var value by remember(state) { mutableFloatStateOf((state.float("value") ?: shape.value).coerceIn(shape.min, shape.max)) }
    fun near(v: Float) = (shape.min + ((v - shape.min) / shape.step).roundToInt() * shape.step).coerceIn(shape.min, shape.max)
    val shown = { v: Float -> amount(v.toDouble(), shape.unit) }
    val keep by rememberUpdatedState { v: Float -> act.set(kept("Set to ${shown(v)}.", "value" to JsonPrimitive(v))) }
    val turn by rememberUpdatedState { v: Float -> val next = near(v); if (next != value) { value = next; haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick) } }
    val part by animateFloatAsState((value - shape.min) / (shape.max - shape.min), label = "dial")
    val orange = if (c.dark) Ink.warm else Color(0xFFE07F45)
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceEvenly, Alignment.Bottom) {
        IconTap(Paths.minus, "Less", { turn(value - shape.step); keep(value) }, back = c.card)
        Box(Modifier.weight(1f).widthIn(max = 230.dp).padding(horizontal = 10.dp), Alignment.BottomCenter) {
            Canvas(
                Modifier.fillMaxWidth().aspectRatio(1.75f)
                    .semantics {
                        contentDescription = shape.title; stateDescription = shown(value)
                        progressBarRangeInfo = ProgressBarRangeInfo(value, shape.min..shape.max, ((shape.max - shape.min) / shape.step).roundToInt() - 1)
                        setProgress { v -> turn(v); keep(value); true }
                    }
                    .pointerInput(shape) {
                        awaitEachGesture {
                            val down = awaitFirstDown()
                            val middle = Offset(size.width / 2f, size.height * .93f)
                            // Only the ring turns it, so scrolling past the dial changes nothing.
                            if (abs(hypot(down.position.x - middle.x, down.position.y - middle.y) - size.width * .44f) > 30.dp.toPx()) return@awaitEachGesture
                            fun follow(at: Offset) { val angle = atan2(middle.y - at.y, at.x - middle.x).let { if (it < -PI / 2) PI.toFloat() else it.coerceIn(0f, PI.toFloat()) }; turn(shape.min + (1 - angle / PI.toFloat()) * (shape.max - shape.min)) }
                            down.consume(); follow(down.position)
                            while (true) { val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break; if (!change.pressed) break; change.consume(); follow(change.position) }
                            keep(value)
                        }
                    },
            ) {
                val r = size.width * .44f; val w = size.width * .095f
                val at = Offset(size.width / 2 - r, size.height * .93f - r); val box = Size(r * 2, r * 2)
                drawArc(if (c.dark) c.line else Color(0xFFD3DAD8), 180f, 180f, false, at, box, style = Stroke(w, cap = StrokeCap.Round))
                if (part > 0) drawArc(orange, 180f, 180f * part, false, at, box, style = Stroke(w, cap = StrokeCap.Round))
            }
            Text(shown(value), style = Type.title.copy(fontSize = 34.sp), modifier = Modifier.clearAndSetSemantics { })
        }
        IconTap(Paths.plus, "More", { turn(value + shape.step); keep(value) }, back = c.card)
    }
    TapButton(shape.button, shown(value), state, act)
}

@Composable
private fun ProgressBlock(shape: Progress) = Frame(null) {
    Text(shape.title, style = Type.row, modifier = Modifier.semantics { heading() })
    if (shape.detail != null) Text(shape.detail, style = Type.note, color = Pi.colors.soft, modifier = Modifier.padding(top = 2.dp))
    val on = if (Pi.colors.dark) Color(0xFFFF9C92) else Ink.keeper
    val off = if (Pi.colors.dark) Pi.colors.line else Color(0xFFD3DAD8)
    Row(Modifier.fillMaxWidth().padding(top = 11.dp).semantics { contentDescription = "${shape.done} of ${shape.of}"; progressBarRangeInfo = ProgressBarRangeInfo(shape.done.toFloat(), 0f..shape.of.toFloat()) }, Arrangement.spacedBy(4.dp)) {
        repeat(shape.of) { Box(Modifier.weight(1f).height(12.dp).background(if (it < shape.done) on else off, RoundedCornerShape(4.dp))) }
    }
}

// ---- Words ----

@Composable
private fun DraftBlock(shape: Draft, state: BlockState, act: BlockActions) = Frame(shape.to?.let { "To $it" }) {
    var text by rememberSaveable { mutableStateOf(state.text("text") ?: shape.text) }
    val now = kept("The draft now says: $text", "text" to JsonPrimitive(text))
    LaunchedEffect(text) { if (text != (state.text("text") ?: shape.text)) { delay(400); act.set(now) } }
    WriteBox("Draft", text, { text = it }, long = true, named = false, color = Pi.colors.card)
    TapButton(shape.button, text.trim().ifEmpty { null }, state, act, now)
}

@Composable
private fun ReceiptBlock(shape: Receipt, act: BlockActions) = Frame(null) {
    val undo = act.undo(shape.item)
    FlowRow(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Arrangement.spacedBy(4.dp), itemVerticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(34.dp).background(Ink.clear, CircleShape), Alignment.Center) { Glyph(Paths.check, 19.dp, Ink.ink, weight = 2.4f) }
        Text(shape.text, style = Type.body, modifier = Modifier.weight(1f))
        if (undo != null) PiButton("Undo", undo, look = Look.Outline)
    }
}
