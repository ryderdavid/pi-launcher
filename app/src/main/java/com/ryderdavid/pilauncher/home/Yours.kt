package com.ryderdavid.pilauncher.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role as SemanticRole
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.ryderdavid.pilauncher.ask.Clock
import com.ryderdavid.pilauncher.ask.rememberClock
import com.ryderdavid.pilauncher.pi.Days
import com.ryderdavid.pilauncher.pi.Entry
import com.ryderdavid.pilauncher.pi.Item
import com.ryderdavid.pilauncher.pi.Now
import com.ryderdavid.pilauncher.ui.AppTile
import com.ryderdavid.pilauncher.ui.Ink
import com.ryderdavid.pilauncher.ui.Look
import com.ryderdavid.pilauncher.ui.Pi
import com.ryderdavid.pilauncher.ui.PiButton
import com.ryderdavid.pilauncher.ui.Role
import com.ryderdavid.pilauncher.ui.Type
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** One thing on one of the days. */
@Immutable
data class Piece(val id: String, val title: String, val start: Long, val end: Long, val allDay: Boolean = false, val about: String = "", val kind: Kind = Kind.Planned, val entry: Entry? = null) {
    /** In the calendar, offered by Pi, or agreed to and not read back from the calendar yet. */
    enum class Kind { Planned, Offered, Agreed }
}
@Immutable
data class PlannedDay(val day: LocalDate, val start: Long, val end: Long, val pieces: List<Piece>)

private val AGREED = setOf("approved", "executing", "undoing")
private fun Entry.items(): List<Item> = card?.items ?: listOfNotNull(item)

/**
 * The days with what Pi offers laid over them. What was agreed to shows on its day at once, and
 * until the calendar was read again after it.
 */
fun plan(days: Days?, now: Now, time: Long): List<PlannedDay> {
    val known = days?.days.orEmpty().filter { it.end > time }
    if (known.isEmpty()) return emptyList()
    val laid = now.entries.values.sortedBy { it.at }.flatMap { entry ->
        val yes = now.replies[entry.subject]?.approve
        entry.items().mapNotNull { item ->
            val place = item.place ?: return@mapNotNull null
            val kind = when {
                item.status in AGREED || (item.status == "pending" && yes != null && item.id in yes) -> Piece.Kind.Agreed
                item.status == "done" && entry.at >= days!!.at -> Piece.Kind.Agreed
                item.status == "pending" && yes == null && entry.section == "needs" -> Piece.Kind.Offered
                else -> return@mapNotNull null
            }
            Piece("item:${item.id}", place.title.ifEmpty { item.title }, place.start, place.end, place.allDay, item.title, kind, entry) to place.moves
        }
    }
    val moved = laid.filter { it.first.kind == Piece.Kind.Agreed }.mapNotNull { it.second }.toSet()
    return known.map { day ->
        val planned = day.events.filter { it.id !in moved }.map { Piece(it.id, it.title, it.start, it.end, it.allDay, it.about) }
        PlannedDay(LocalDate.parse(day.day), day.start, day.end, planned + laid.map { it.first }.filter { it.start < day.end && it.end > day.start })
    }
}

/** An offer that can be said yes to without opening it: everything it does is on the card. */
fun canCarry(entry: Entry, now: Now) = entry.card?.status == "pending" && entry.section == "needs" && !entry.brief && entry.subject !in now.replies && entry.card.items.size in 1..3 && entry.card.items.none { it.status != "pending" }

@Immutable
class YoursActions(val open: (Entry) -> Unit = {}, /** Asks Desk something about an event. */ val ask: (String) -> Unit = {})

/** The owner's side of the open screen: three days, what goes out, and the apps. */
@Composable
fun YoursSide(state: MainState, act: MainActions, plan: List<PlannedDay>, now: Now, time: Long, more: YoursActions, modifier: Modifier = Modifier, zone: ZoneId = ZoneId.systemDefault(), clock: Clock = rememberClock()) = OnMain(act, modifier) {
    val carry = LocalCarry.current
    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(start = 8.dp, end = 14.dp)) {
        if (plan.isEmpty()) LazyVerticalGrid(GridCells.Adaptive(82.dp), Modifier.weight(1f).padding(top = 14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            items(state.apps, key = { it.id }) { AppTile(it, { act.open(it) }, { act.hold(it) }) }
        } else {
            val offers = now.needs.any { canCarry(it, now) }
            Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 12.dp, bottom = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                Text("Yours", style = Type.heading, modifier = Modifier.semantics { heading() })
                val hint = when { carry?.entry != null -> if (carry.over) "Let go to accept" else "Carry it across"; offers -> "Drag an offer here to accept it"; else -> "Tap an event to hand it over" }
                Text(hint, style = Type.note, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
            }
            var picked by rememberSaveable { mutableStateOf<String?>(null) }
            val piece = plan.firstNotNullOfOrNull { day -> day.pieces.firstOrNull { it.id == picked } }
            val over = carry?.over == true
            CompositionLocalProvider(LocalContentColor provides Pi.colors.text) {
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(Pi.colors.card).then(if (over) Modifier.border(4.dp, Ink.decide, RoundedCornerShape(28.dp)) else Modifier)) {
                    val low = maxHeight < 330.dp
                    val large = LocalDensity.current.fontScale > 1.4f
                    val table: @Composable (Modifier) -> Unit = { ThreeDays(plan, piece?.id, time, zone, clock, carry?.entry, it) { id -> picked = if (picked == id) null else id } }
                    val below: @Composable (Modifier) -> Unit = {
                        if (piece == null) Trays(now, carry?.entry, plan, clock, zone, more, it) else HandOver(piece, clock, zone, { words -> picked = null; more.ask(words) }, { entry -> picked = null; more.open(entry) }, it)
                    }
                    // Too low for one above the other: a phone that stands, or very large text.
                    if (low && maxWidth > 520.dp) Row(Modifier.fillMaxSize().padding(12.dp), Arrangement.spacedBy(12.dp)) { table(Modifier.weight(1.7f).fillMaxHeight()); Box(Modifier.weight(1f).verticalScroll(rememberScrollState())) { below(Modifier.fillMaxWidth()) } }
                    else if (low || large) Column(Modifier.verticalScroll(rememberScrollState()).padding(12.dp), Arrangement.spacedBy(12.dp)) { table(Modifier.fillMaxWidth().height(330.dp)); below(Modifier.fillMaxWidth()) }
                    else Column(Modifier.fillMaxSize().padding(12.dp), Arrangement.spacedBy(12.dp)) { table(Modifier.weight(1f).fillMaxWidth()); below(Modifier.fillMaxWidth()) }
                }
            }
        }
        Dock(state.dock, act, Modifier.padding(vertical = 8.dp))
    }
}

@Composable
private fun ThreeDays(plan: List<PlannedDay>, picked: String?, time: Long, zone: ZoneId, clock: Clock, carried: Entry?, modifier: Modifier, pick: (String) -> Unit) = Column(modifier) {
    fun hour(ms: Long, day: PlannedDay) = when { ms <= day.start -> 0f; ms >= day.end -> 24f; else -> at(ms, zone).let { it.hour + it.minute / 60f } }
    // From eight to six, or wider when the days are.
    val timed = plan.flatMap { day -> day.pieces.filter { !it.allDay }.map { hour(it.start, day) to hour(it.end, day) } }
    val from = minOf(8, timed.minOfOrNull { it.first.toInt() } ?: 8)
    val to = maxOf(18, timed.maxOfOrNull { kotlin.math.ceil(it.second).toInt() } ?: 18)
    val measure = rememberTextMeasurer()
    val density = LocalDensity.current
    val gutter = with(density) { (from..to).maxOf { measure.measure(clock.hour(it), Type.tiny, softWrap = false).size.width }.toDp() } + 8.dp
    Row(Modifier.fillMaxWidth().padding(start = gutter), Arrangement.spacedBy(6.dp)) {
        plan.forEach { day ->
            Column(Modifier.weight(1f)) {
                Text(clock.day(day.day), style = Type.label, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp).semantics { heading(); contentDescription = clock.long(day.day) })
                day.pieces.filter { it.allDay }.take(2).forEach { p -> Block(p, p.id == picked, carried, 1, clock, zone, Modifier.fillMaxWidth().padding(bottom = 4.dp).heightIn(min = 28.dp)) { pick(p.id) } }
            }
        }
    }
    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
        val tall = maxHeight / (to - from)
        val line = with(LocalDensity.current) { Type.tiny.fontSize.toDp() } * 1.25f
        val step = (1..12).first { tall * it >= line * 1.6f || it == 12 }
        Row(Modifier.fillMaxSize(), Arrangement.spacedBy(6.dp)) {
            Box(Modifier.width(gutter - 6.dp).fillMaxHeight().clearAndSetSemantics {}) {
                (from until to step step).forEach { h -> Text(clock.hour(h), style = Type.tiny, color = Pi.colors.soft, textAlign = TextAlign.End, maxLines = 1, softWrap = false, modifier = Modifier.fillMaxWidth().offset(y = tall * (h - from))) }
            }
            plan.forEach { day ->
                val pieces = day.pieces.filter { !it.allDay }.sortedBy { it.start }
                val lanes = remember(pieces) { lanes(pieces) }
                BoxWithConstraints(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(14.dp)).background(Pi.colors.tile)) {
                    val room = maxWidth - 6.dp
                    pieces.forEach { p ->
                        val (lane, of) = lanes.getValue(p.id)
                        val top = tall * (hour(p.start, day) - from)
                        val high = (tall * (hour(p.end, day) - hour(p.start, day)) - 2.dp).coerceAtLeast(line + 6.dp)
                        Block(p, p.id == picked, carried, if (of > 1) 1 else ((high - 8.dp) / line).toInt().coerceAtLeast(1), clock, zone, Modifier.offset(3.dp + room / of * lane, top.coerceAtMost(maxHeight - high)).width(room / of).height(high).padding(horizontal = 1.dp)) { pick(p.id) }
                    }
                    if (time in day.start..<day.end) hour(time, day).takeIf { it >= from && it <= to }?.let { Box(Modifier.offset(y = tall * (it - from) - 1.dp).fillMaxWidth().height(2.dp).background(if (Pi.colors.dark) Ink.decide else Ink.keeper)) }
                }
            }
        }
    }
}
private fun at(ms: Long, zone: ZoneId): LocalDateTime = LocalDateTime.ofInstant(Instant.ofEpochMilli(ms), zone)

/** Things at the same time stand next to each other: which place each has, and of how many. */
private fun lanes(pieces: List<Piece>): Map<String, Pair<Int, Int>> {
    val out = HashMap<String, Pair<Int, Int>>()
    var group = mutableListOf<Pair<Piece, Int>>()
    val ends = mutableListOf<Long>()
    fun close() { group.forEach { (p, lane) -> out[p.id] = lane to ends.size }; group = mutableListOf(); ends.clear() }
    for (p in pieces) {
        if (ends.isNotEmpty() && ends.max() <= p.start) close()
        val lane = ends.indexOfFirst { it <= p.start }.let { if (it < 0) { ends.add(0); ends.lastIndex } else it }
        ends[lane] = p.end; group.add(p to lane)
    }
    close()
    return out
}

@Composable
private fun Block(piece: Piece, on: Boolean, carried: Entry?, lines: Int, clock: Clock, zone: ZoneId, modifier: Modifier, tap: () -> Unit) {
    val role = Role.of(piece.entry?.role)
    val lands = carried != null && piece.entry?.subject == carried.subject
    val offered = piece.kind == Piece.Kind.Offered
    val shape = RoundedCornerShape(9.dp)
    val dash = if (Pi.colors.dark) Ink.decide else Color(0xFF8A6A00)
    val said = (if (lands) "Lands here: " else when (piece.kind) { Piece.Kind.Planned -> ""; Piece.Kind.Offered -> "Offered: "; Piece.Kind.Agreed -> "Agreed: " }) + piece.title + if (piece.allDay) ", all day" else ", ${clock.time(at(piece.start, zone))} to ${clock.time(at(piece.end, zone))}"
    Box(
        modifier.clip(shape)
            .background(when { lands -> Ink.decide; offered -> if (Pi.colors.dark) Color(0xFF3A3520) else Color(0xFFFFF3C4); piece.kind == Piece.Kind.Agreed -> role.color; piece.allDay -> Pi.colors.tile; else -> Pi.colors.card })
            .then(if (on) Modifier.border(2.dp, Pi.colors.text, shape) else if (offered) Modifier.drawBehind { drawRoundRect(dash, style = Stroke(3.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()))), cornerRadius = CornerRadius(9.dp.toPx())) } else Modifier)
            .selectable(on, role = SemanticRole.Button, onClick = tap).semantics { contentDescription = said }.padding(horizontal = 6.dp, vertical = 3.dp),
    ) {
        Text(if (lands) "Lands here" else piece.title, style = Type.tiny.copy(fontWeight = FontWeight(600)), maxLines = lines, overflow = TextOverflow.Ellipsis, modifier = Modifier.clearAndSetSemantics {},
            color = if (lands) Ink.ink else if (piece.kind == Piece.Kind.Agreed) Color.White else Pi.colors.text)
    }
}

/** Where everything lands that has no place on the days. */
@Composable
private fun Trays(now: Now, carried: Entry?, plan: List<PlannedDay>, clock: Clock, zone: ZoneId, more: YoursActions, modifier: Modifier) {
    fun mail(item: Item) = item.action == "mail.send"
    fun onDays(item: Item) = item.place?.let { p -> plan.any { p.start < it.end && p.end > it.start } } == true
    val yes = { entry: Entry, item: Item -> item.status in AGREED || (item.status == "pending" && now.replies[entry.subject]?.approve?.contains(item.id) == true) }
    val all = now.entries.values.sortedByDescending { it.at }.flatMap { e -> e.items().map { e to it } }
    val out = all.firstOrNull { (e, i) -> mail(i) && yes(e, i) }
    val today = plan.first().start
    val rest = all.firstOrNull { (e, i) -> !mail(i) && !onDays(i) && (yes(e, i) || i.status == "done") && e.at >= today }
    val both: @Composable (Modifier) -> Unit = { each ->
        Tray("Going out", out?.let { "${it.second.title.trimEnd('?')}, on its way" } ?: "Nothing waiting", Role.Desk, carried?.items()?.any(::mail) == true, out?.first, more, each)
        Tray("Taken care of", rest?.let { (_, i) -> i.title.trimEnd('?') + (i.place?.let { ", ${clock.day(at(it.start, zone).toLocalDate())}" } ?: "") } ?: "Nothing yet today", Role.of(rest?.first?.role ?: carried?.role), carried?.items()?.any { !mail(it) && !onDays(it) } == true, rest?.first, more, each)
    }
    BoxWithConstraints(modifier) {
        // Side by side, unless that would break words apart.
        if (maxWidth / LocalDensity.current.fontScale < 220.dp) Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) { both(Modifier.fillMaxWidth()) }
        else Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), Arrangement.spacedBy(8.dp)) { both(Modifier.weight(1f).fillMaxHeight()) }
    }
}
@Composable
private fun Tray(name: String, value: String, role: Role, lands: Boolean, entry: Entry?, more: YoursActions, modifier: Modifier) {
    val line = if (Pi.colors.dark) Ink.decide else Color(0xFF8A6A00)
    Column(
        modifier.clip(RoundedCornerShape(18.dp)).background(if (entry != null || lands) role.tint else Pi.colors.tile)
            .then(if (lands) Modifier.drawBehind { drawRoundRect(line, style = Stroke(4.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(8.dp.toPx(), 5.dp.toPx()))), cornerRadius = CornerRadius(18.dp.toPx())) } else Modifier)
            .then(if (entry != null) Modifier.clickable(role = SemanticRole.Button) { more.open(entry) } else Modifier).heightIn(min = 74.dp).padding(horizontal = 12.dp, vertical = 9.dp).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
    ) {
        Text(name, style = Type.note, color = Pi.colors.soft)
        Text(if (lands) "Lands here" else value, style = Type.label, maxLines = if (LocalDensity.current.fontScale > 1.4f) 8 else 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
    }
}

/** What can be done with the event that was tapped. */
@Composable
private fun HandOver(piece: Piece, clock: Clock, zone: ZoneId, ask: (String) -> Unit, open: (Entry) -> Unit, modifier: Modifier) = CompositionLocalProvider(LocalContentColor provides Color.White) {
    Column(modifier.clip(RoundedCornerShape(18.dp)).background(Ink.night).padding(horizontal = 12.dp, vertical = 10.dp).semantics { liveRegion = LiveRegionMode.Polite }) {
        val time = if (piece.allDay) "all day" else "${clock.time(at(piece.start, zone))} to ${clock.time(at(piece.end, zone))}"
        Text(if (piece.kind == Piece.Kind.Planned && piece.about.isNotEmpty()) piece.about else "${piece.title}, $time.", style = Type.body, maxLines = 4, overflow = TextOverflow.Ellipsis)
        FlowRow(Modifier.padding(top = 8.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
            val entry = piece.entry
            if (entry != null) PiButton(if (piece.kind == Piece.Kind.Offered) "See the offer" else "See what was done", { open(entry) }, look = Look.Decide)
            else {
                val day = clock.long(at(piece.start, zone).toLocalDate())
                PiButton("Prepare me", { ask("Prepare me for \"${piece.title}\" on $day, $time.") }, look = Look.Decide)
                PiButton("Move it", { ask("Move \"${piece.title}\" on $day, $time. Suggest times that suit me.") }, look = Look.Outline)
            }
        }
    }
}
