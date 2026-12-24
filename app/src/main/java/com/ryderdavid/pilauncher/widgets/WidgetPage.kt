package com.ryderdavid.pilauncher.widgets

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventTimeoutCancellationException
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role as SemanticRole
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ryderdavid.pilauncher.ask.Answer
import com.ryderdavid.pilauncher.ask.AnswerBlock
import com.ryderdavid.pilauncher.ask.BlockActions
import com.ryderdavid.pilauncher.ask.Dial
import com.ryderdavid.pilauncher.ask.DialRing
import com.ryderdavid.pilauncher.ask.Point
import com.ryderdavid.pilauncher.ask.Trend
import com.ryderdavid.pilauncher.ask.TrendLines
import com.ryderdavid.pilauncher.ask.shapeOf
import com.ryderdavid.pilauncher.house.Heat
import com.ryderdavid.pilauncher.house.HouseActions
import com.ryderdavid.pilauncher.house.OFF
import com.ryderdavid.pilauncher.house.SOFT
import com.ryderdavid.pilauncher.house.Tile
import com.ryderdavid.pilauncher.house.degrees
import com.ryderdavid.pilauncher.house.doorSay
import com.ryderdavid.pilauncher.house.lightsSay
import com.ryderdavid.pilauncher.house.reading
import com.ryderdavid.pilauncher.pi.BlockState
import com.ryderdavid.pilauncher.pi.HouseNow
import com.ryderdavid.pilauncher.pi.Kind
import com.ryderdavid.pilauncher.pi.Part
import com.ryderdavid.pilauncher.pi.Past
import com.ryderdavid.pilauncher.pi.Reach
import com.ryderdavid.pilauncher.pi.Thing
import com.ryderdavid.pilauncher.pi.answerIn
import com.ryderdavid.pilauncher.tiles.Claim
import com.ryderdavid.pilauncher.tiles.LocalClaim
import com.ryderdavid.pilauncher.ui.Glyph
import com.ryderdavid.pilauncher.ui.Heading
import com.ryderdavid.pilauncher.ui.Ink
import com.ryderdavid.pilauncher.ui.Look
import com.ryderdavid.pilauncher.ui.Paths
import com.ryderdavid.pilauncher.ui.Pi
import com.ryderdavid.pilauncher.ui.PiButton
import com.ryderdavid.pilauncher.ui.Role
import com.ryderdavid.pilauncher.ui.RoleMark
import com.ryderdavid.pilauncher.ui.TapRow
import com.ryderdavid.pilauncher.ui.Type
import com.ryderdavid.pilauncher.ui.ago
import kotlinx.coroutines.delay

@Immutable
class WidgetActions(
    /** Opens what can be changed about it. */ val hold: (Widget) -> Unit = {}, val choose: (Widget) -> Unit = {}, val remove: (Widget) -> Unit = {}, /** Says something to Pi from a block. */ val say: (String) -> Unit = {}, val text: (phone: String, words: String) -> Unit = { _, _ -> },
    /** How a thing was over the last day. */ val lastDay: suspend (String) -> List<Past>? = { null },
)

/** Runs [act] when a finger rests on it, whatever is inside. What is inside then doesn't take the touch as a tap. */
internal fun Modifier.held(claim: Claim, act: () -> Unit) = composed {
    val haptics = LocalHapticFeedback.current
    val now by rememberUpdatedState(act)
    pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            try {
                withTimeout(viewConfiguration.longPressTimeoutMillis) {
                    while (true) {
                        val all = awaitPointerEvent(PointerEventPass.Initial).changes
                        val change = all.firstOrNull { it.id == down.id }
                        if (all.size > 1 || change == null || !change.pressed || (change.position - down.position).getDistance() > viewConfiguration.touchSlop) return@withTimeout
                    }
                }
            } catch (_: PointerEventTimeoutCancellationException) {
                if (claim.taken) return@awaitEachGesture
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                now()
                do { val event = awaitPointerEvent(PointerEventPass.Initial); event.changes.forEach { it.consume() } } while (event.changes.any { it.pressed })
            }
        }
    }
}

/** What it is called, for the sheet and for a screen reader. */
fun nameOf(widget: Widget, answer: KeptAnswer?): String = widget.app?.name ?: widget.thing?.name ?: widget.tile?.name ?: answer?.title ?: widget.answer?.question ?: "Pi's answer"

/** Two small ones that follow each other share a row. */
fun rowsOf(list: List<Widget>, across: Boolean): List<List<Widget>> {
    val rows = mutableListOf<List<Widget>>()
    for (widget in list) { val last = rows.lastOrNull(); if (across && widget.size == Size.Small && last?.size == 1 && last[0].size == Size.Small) rows[rows.lastIndex] = last + widget else rows += listOf(widget) }
    return rows
}

@Composable
fun ColumnScope.WidgetBoard(list: List<Widget>, answers: Map<String, KeptAnswer>, house: HouseNow, time: Long, clock: (Long) -> String, act: WidgetActions, houseAct: HouseActions, /** Draws another app's widget. */ app: @Composable (Widget, Modifier) -> Unit, isGone: (Widget) -> Boolean, /** Draws a tile. */ tile: @Composable (Widget, Modifier) -> Unit = { _, _ -> }) {
    val across = LocalDensity.current.fontScale <= 1.4f
    rowsOf(list, across).forEach { row ->
        key(row[0].key) {
            Row(Modifier.fillMaxWidth().then(if (across && row[0].size == Size.Small) Modifier.height(IntrinsicSize.Min) else Modifier), Arrangement.spacedBy(10.dp)) {
                row.forEach { widget ->
                    key(widget.key) {
                        val name = nameOf(widget, answers[widget.key])
                        val claim = remember { Claim() }
                        Box(Modifier.weight(1f).then(if (across && widget.size == Size.Small) Modifier.fillMaxHeight() else Modifier).held(claim) { act.hold(widget) }.then(if (widget.tile != null) Modifier else Modifier.semantics { contentDescription = "Widget: $name"; customActions = listOf(CustomAccessibilityAction("Change this widget") { act.hold(widget); true }) })) {
                            when {
                                widget.app != null && isGone(widget) -> GonePlace("${widget.app.name} is no longer on this phone.", { act.choose(widget) }, { act.remove(widget) })
                                widget.app != null -> app(widget, Modifier.fillMaxWidth().height(if (widget.size == Size.Large) 360.dp else 170.dp).clip(RoundedCornerShape(28.dp)))
                                widget.tile != null -> CompositionLocalProvider(LocalClaim provides claim) { tile(widget, if (across && widget.size == Size.Small) Modifier.fillMaxHeight() else Modifier) }
                                widget.thing != null -> ThingWidget(widget, widget.thing, house, clock, act, houseAct)
                                else -> AnswerWidget(widget, answers[widget.key], name, time, act)
                            }
                        }
                    }
                }
                if (across && row.size == 1 && row[0].size == Size.Small) Box(Modifier.weight(1f))
            }
        }
    }
}

/** An empty place, offered again. */
@Composable
private fun GonePlace(text: String, choose: () -> Unit, remove: () -> Unit) = Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(OFF).padding(16.dp), Arrangement.spacedBy(10.dp)) {
    Text(text, style = Type.body)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { PiButton("Choose another", choose, look = Look.Decide); PiButton("Remove", remove, look = Look.Outline) }
}

// ---- A thing in the house ----

/** The ways this thing can be shown, by name. */
fun facesOf(thing: Thing): List<Pair<Face, String>> = buildList {
    val number = thing.kind == Kind.Sensor && thing.state.toDoubleOrNull() != null
    add(Face.Switch to if (thing.kind == Kind.Sensor || thing.kind == Kind.Heat) "Reading" else if (thing.kind == Kind.Scene || thing.kind == Kind.Script) "Button" else "Switch")
    if (thing.dims || thing.kind == Kind.Heat && thing.goal != null) add(Face.Dial to "Dial")
    if (number || thing.kind == Kind.Heat) add(Face.Graph to "Graph")
}
fun iconOf(thing: Thing): String = when (thing.kind) {
    Kind.Light -> Paths.bulb; Kind.Lock -> Paths.lock; Kind.Door, Kind.Blind -> Paths.door; Kind.Heat -> Paths.temperature; Kind.Fan -> Paths.fan; Kind.Scene, Kind.Script -> Paths.moon
    Kind.Sensor -> when (thing.sort) { "temperature" -> Paths.temperature; "humidity", "moisture" -> Paths.drop; "power" -> Paths.plug; else -> Paths.door }
    else -> Paths.plug
}

@Composable
private fun ThingWidget(widget: Widget, place: ThingPlace, house: HouseNow, clock: (Long) -> String, act: WidgetActions, houseAct: HouseActions) {
    val thing = house.shown(place.id)
    if (thing == null) return if (house.reach == Reach.Coming || house.reach == Reach.Away) Tile(place.name, Paths.plug, "", null, false, {}, Modifier.fillMaxWidth(), OFF)
        else GonePlace(if (house.reach == Reach.None) "${place.name} shows again once your house is connected." else "${place.name} is no longer in your house.", { act.choose(widget) }, { act.remove(widget) })
    ShowThing(thing, place.face, widget.size, house, clock, act, houseAct)
}

/** Only the large size has room for a dial or a graph. */
@Composable
fun ShowThing(thing: Thing, face: Face, size: Size, house: HouseNow, clock: (Long) -> String, act: WidgetActions, houseAct: HouseActions) {
    val ways = facesOf(thing).map { it.first }
    when {
        !thing.answers -> Tile(thing.name, iconOf(thing), "Not answering", null, false, {}, Modifier.fillMaxWidth(), OFF)
        size == Size.Large && face == Face.Graph && face in ways -> GraphWidget(thing, house, clock, act)
        size == Size.Large && face == Face.Dial && face in ways && thing.on -> DialWidget(thing, house, houseAct)
        thing.kind == Kind.Heat && size != Size.Small -> Heat(thing, house, houseAct)
        else -> PlainThing(thing, house, houseAct)
    }
}

@Composable
private fun PlainThing(t: Thing, house: HouseNow, act: HouseActions) {
    val shut = if (t.kind == Kind.Lock) t.on else !t.on
    val (says, tap, does) = when (t.kind) {
        Kind.Light -> Triple(lightsSay(listOf(t)), { act.flip(t) }, null)
        Kind.Switch, Kind.Fan -> Triple(if (t.on) "On" else "Off", { act.flip(t) }, null)
        Kind.Lock, Kind.Door -> Triple(doorSay(t, t.id in house.wants), { if (shut) act.open(t) else act.shut(t) }, if (t.kind == Kind.Lock) (if (shut) "Unlock with your fingerprint" else "Lock") else if (shut) "Open with your fingerprint" else "Close")
        Kind.Blind -> Triple(doorSay(t, t.id in house.wants), { act.blind(t, shut) }, if (shut) "Open" else "Close")
        Kind.Scene, Kind.Script -> Triple("", { act.run(t) }, "Start")
        Kind.Heat -> Triple(degrees(t.warm), null, null)
        else -> Triple(reading(t), null, null)
    }
    val switch = t.kind == Kind.Light || t.kind == Kind.Switch || t.kind == Kind.Fan
    val white = if (switch) t.on else !(t.kind == Kind.Scene || t.kind == Kind.Script)
    Tile(t.name, iconOf(t), says, if (switch) t.on else null, house.live && tap != null && (switch || !house.moving(t.id)), tap ?: {}, Modifier.fillMaxWidth(), if ((t.kind == Kind.Lock || t.kind == Kind.Door) && !shut) Ink.warm else if (white) Color.White else OFF, does = does, faded = house.old)
}

@Composable
private fun OnCard(house: HouseNow, name: String, icon: String, content: @Composable ColumnScope.() -> Unit) = CompositionLocalProvider(LocalContentColor provides Pi.colors.text) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(Pi.colors.card).alpha(if (house.old) .72f else 1f).padding(16.dp)) {
        Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { Glyph(icon, 24.dp); Text(name, style = Type.row, modifier = Modifier.weight(1f).semantics { heading() }) }
        content()
    }
}

@Composable
private fun DialWidget(t: Thing, house: HouseNow, act: HouseActions) = OnCard(house, t.name, iconOf(t)) {
    val heat = t.kind == Kind.Heat
    val shown = { v: Float -> if (heat) degrees(v.toDouble()) else "${v.toInt()}%" }
    val at = (if (heat) t.goal?.toFloat() else t.bright?.toFloat()) ?: 100f
    val dial = if (heat) Dial(t.name, at, t.least.toFloat(), t.most.toFloat(), t.step.toFloat()) else Dial(t.name, at, 0f, 100f, 5f)
    if (house.live) DialRing(dial, shown) { v -> if (heat) act.heat(t, v.toDouble()) else act.dim(t, v.toInt()) }
    else Waiting({ DialRing(dial, shown) {} }) { Text(shown(at), style = Type.title) }
    if (heat) Text("Now ${degrees(t.warm)}", style = Type.note, color = Pi.colors.soft, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
}

/** What can be said for now, in the space [whole] will take. Nothing below moves when it comes, so no finger hits something else. */
@Composable
private fun Waiting(whole: @Composable ColumnScope.() -> Unit, content: @Composable ColumnScope.() -> Unit) = Box {
    // Only its size counts: it can't be seen, heard or touched, because what is said for now lies over it. Holding and scrolling go through.
    Column(Modifier.fillMaxWidth().alpha(0f).clearAndSetSemantics {}, content = whole)
    Column(Modifier.matchParentSize().pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } }, content = content)
}

@Composable
private fun GraphWidget(t: Thing, house: HouseNow, clock: (Long) -> String, act: WidgetActions) = OnCard(house, t.name, iconOf(t)) {
    var past by remember(t.id) { mutableStateOf<List<Past>?>(null) }
    LaunchedEffect(t.id, house.live) { while (house.live) { act.lastDay(t.id)?.let { past = it }; delay(if (past == null) 5_000 else 10 * 60_000L) } }
    val now = if (t.kind == Kind.Heat) t.warm else t.state.toDoubleOrNull()
    val points = past.orEmpty().map { Point(clock(it.at), it.value) } + listOfNotNull(now?.let { Point("now", it) })
    if (points.size >= 2) TrendLines(Trend(null, if (t.kind == Kind.Heat) "°" else t.unit.orEmpty().take(6), points), joined = "at")
    else Waiting({ TrendLines(Trend(null, "", listOf(Point("now", 0.0), Point("now", 1.0)))) }) {
        Text(if (t.kind == Kind.Heat) degrees(now) else reading(t), style = Type.title)
        Text(if (past == null && !house.old) "Reading the last day…" else "There is nothing from the last day yet.", style = Type.note, color = Pi.colors.soft)
    }
}

// ---- An answer from Pi ----

/** Says how old it is, always. */
fun ageOf(answer: KeptAnswer?, time: Long): String = when {
    answer == null -> "Waiting for your Mac"
    answer.at == null -> if (answer.busy) "Pi is working it out…" else answer.problem ?: "Not worked out yet"
    answer.busy -> "From ${ago(answer.at, time)}. Looking again…"
    answer.problem != null -> "From ${ago(answer.at, time)}. It couldn't be worked out again."
    else -> "From ${ago(answer.at, time)}"
}

@Composable
private fun AnswerWidget(widget: Widget, answer: KeptAnswer?, title: String, time: Long, act: WidgetActions) = CompositionLocalProvider(LocalContentColor provides Pi.colors.text) {
    val parts = remember(answer?.events) { answerIn(answer?.events.orEmpty()) }
    val words = parts.filterIsInstance<Part.Words>().joinToString("\n\n") { it.text }.trim()
    val blocks = parts.filterIsInstance<Part.Blocks>().flatMap { it.blocks }
    val sets = remember(widget.key) { mutableStateMapOf<Int, BlockState>() }
    Column(Modifier.fillMaxWidth().then(if (widget.size == Size.Small) Modifier.fillMaxHeight() else Modifier).clip(RoundedCornerShape(28.dp)).background(Pi.colors.card).heightIn(min = 118.dp).padding(16.dp), Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            if (widget.size != Size.Small) RoleMark(Role.of(answer?.role ?: Role.Desk.id), 28.dp)
            Column(Modifier.weight(1f)) {
                Text(title, style = Type.row, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.semantics { heading() })
                Text(ageOf(answer, time), style = Type.note, color = Pi.colors.soft)
            }
        }
        // A row of two can't hold a block, so the small one keeps to words.
        val shown = when (widget.size) { Size.Small -> emptyList(); Size.Wide -> if (words.isEmpty()) blocks.take(1) else emptyList(); Size.Large, Size.Page -> blocks }
        shown.forEachIndexed { i, block -> key(i) { AnswerBlock(block, sets[i] ?: BlockState(), BlockActions({ sets[i] = it }, act.say, text = act.text)) } }
        if (words.isNotEmpty()) { if (widget.size == Size.Large) Answer(words) else Text(plain(words), style = Type.body, maxLines = if (LocalDensity.current.fontScale > 1.4f) Int.MAX_VALUE else if (widget.size == Size.Small) 5 else 4, overflow = TextOverflow.Ellipsis) }
        else if (shown.isEmpty() && blocks.isNotEmpty()) Text(blocks.mapNotNull { shapeOf(it)?.name }.distinct().joinToString(", ").ifEmpty { "Make it larger to see it." }, style = Type.body)
    }
}
private fun plain(words: String) = words.replace(Regex("""\[([^\]]+)]\([^)]*\)"""), "$1").replace(Regex("""(?m)^\s*(#+|[-*])\s+"""), "").replace("**", "").replace("`", "")

// ---- Changing one ----

/** One choice of a few, in one row that wraps with large text. */
@Composable
internal fun <T> Picks(label: String, all: List<Pair<T, String>>, chosen: T, choose: (T) -> Unit) = Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
    Heading(label)
    FlowRow(Modifier.fillMaxWidth().selectableGroup(), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
        all.forEach { (one, name) ->
            val on = one == chosen
            Box(Modifier.clip(RoundedCornerShape(24.dp)).background(if (on) Pi.colors.button else Pi.colors.tile).selectable(on, role = SemanticRole.RadioButton) { choose(one) }.heightIn(min = 48.dp).padding(horizontal = 18.dp, vertical = 12.dp), Alignment.Center) {
                Text(name, style = Type.label, color = if (on) Pi.colors.onButton else Pi.colors.text)
            }
        }
    }
}
internal val SIZES = listOf(Size.Small to "Small", Size.Wide to "Wide", Size.Large to "Large")
internal val TILE_SIZES = SIZES + (Size.Page to "Own page")

@Immutable
class ChangeActions(val size: (Size) -> Unit = {}, /** It can have a page of its own. */ val page: Boolean = false, val move: (Int) -> Unit = {}, val remove: () -> Unit = {}, /** Null when there is nothing to work out again. */ val again: (() -> Unit)? = null, val setUp: (() -> Unit)? = null, /** For a tile. */ val ask: (() -> Unit)? = null, val versions: (() -> Unit)? = null)

@Composable
fun ChangeList(name: String, size: Size, first: Boolean, last: Boolean, act: ChangeActions) = Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 20.dp)) {
    Text(name, style = Type.heading, modifier = Modifier.padding(bottom = 14.dp).semantics { heading() })
    Picks("Size", if (act.page) TILE_SIZES else SIZES, size, act.size)
    Column(Modifier.padding(top = 8.dp)) {
        act.ask?.let { TapRow("Change it by asking", it) }
        act.versions?.let { TapRow("Earlier versions", it) }
        act.again?.let { TapRow("Look again now", it, end = null) }
        act.setUp?.let { TapRow("Its own settings", it) }
        if (!first) TapRow("Move up", { act.move(-1) }, end = { Glyph(Paths.up, 20.dp, Pi.colors.soft) })
        if (!last) TapRow("Move down", { act.move(1) }, end = { Glyph(Paths.down, 20.dp, Pi.colors.soft) })
        TapRow("Remove", act.remove, end = null)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChangeSheet(name: String, size: Size, first: Boolean, last: Boolean, act: ChangeActions, close: () -> Unit) =
    ModalBottomSheet(close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Pi.colors.card, contentColor = Pi.colors.text) { ChangeList(name, size, first, last, act) }
