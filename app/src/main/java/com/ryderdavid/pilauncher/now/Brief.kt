package com.ryderdavid.pilauncher.now

import com.ryderdavid.pilauncher.ui.IconTap
import com.ryderdavid.pilauncher.pi.wire
import kotlinx.serialization.encodeToString
import kotlinx.serialization.Serializable
import androidx.compose.runtime.saveable.Saver
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role as SemanticRole
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ryderdavid.pilauncher.ask.Clock
import com.ryderdavid.pilauncher.ask.rememberClock
import com.ryderdavid.pilauncher.pi.Brief
import com.ryderdavid.pilauncher.pi.Card as PiCard
import com.ryderdavid.pilauncher.pi.Choice
import com.ryderdavid.pilauncher.pi.Contact
import com.ryderdavid.pilauncher.pi.Entry
import com.ryderdavid.pilauncher.pi.Item
import com.ryderdavid.pilauncher.pi.Now
import com.ryderdavid.pilauncher.ui.Card
import com.ryderdavid.pilauncher.ui.Glyph
import com.ryderdavid.pilauncher.ui.Ink
import com.ryderdavid.pilauncher.ui.Look
import com.ryderdavid.pilauncher.ui.Paths
import com.ryderdavid.pilauncher.ui.Pi
import com.ryderdavid.pilauncher.ui.PiButton
import com.ryderdavid.pilauncher.ui.Role
import com.ryderdavid.pilauncher.ui.RoleMark
import com.ryderdavid.pilauncher.ui.SwitchRow
import com.ryderdavid.pilauncher.ui.Type
import com.ryderdavid.pilauncher.ui.WriteBox
import com.ryderdavid.pilauncher.ui.ago
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

@Immutable
class BriefActions(/** Desk looks through the mail now. */ val look: () -> Unit = {}, /** Says something to Desk. */ val ask: (String) -> Unit = {}, val connect: () -> Unit = {}, /** Goes through it aloud. */ val talk: (() -> Unit)? = null)

/** The day at a glance, and small things to clear from it with one decision. */
@Composable
fun BriefPage(brief: Brief?, now: Now, time: Long, zone: ZoneId, act: NowActions, more: BriefActions, cleared: MutableState<Cleared?> = rememberSaveable(stateSaver = saveCleared) { mutableStateOf(null) }, close: () -> Unit) {
    val clock = rememberClock()
    // Now knows more than the brief once something was decided.
    val entry = brief?.card?.let { card -> now.entries["card:${card.id}"] ?: Entry("card:${card.id}", section = if (card.status == "pending") "needs" else "done", kind = "card", role = card.role, card = card, brief = true) }
    val clearing = remember(entry?.card, cleared, now.kept) { entry?.card?.let { Clearing(it, now.kept[entry.subject]?.typed.orEmpty(), cleared) } }
    Page(Role.Desk.title, close, head = { more.talk?.let { IconTap(Paths.mic, "Talk it through", it) } }, bottom = if (entry == null || clearing == null || now.contact == Contact.NotPaired || now.contact == Contact.Revoked) null else decideBar(entry, clearing, now, act)) {
        val today = Instant.ofEpochMilli(time).atZone(zone).toLocalDate()
        val old = brief != null && brief.day != today.toString()
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            RoleMark(Role.Desk, 28.dp)
            Text(if (brief == null) clock.long(today) else clock.long(LocalDate.parse(brief.day)), style = Type.label, color = Pi.colors.soft)
        }
        when {
            now.contact == Contact.NotPaired || now.contact == Contact.Revoked -> { Text("Your day shows up here once this phone is connected to your Mac.", style = Type.answer); PiButton("Connect", more.connect) }
            brief == null -> Text(if (now.contact == Contact.Away) "Your Mac can't be reached, so there is no brief yet." else "Reading your calendar", style = Type.answer, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            else -> {
                if (now.contact == Contact.Away || old) Callout(if (now.contact == Contact.Away) "Your Mac can't be reached. This is from ${ago(brief.at, time)}." else "This is from ${ago(brief.at, time)}.")
                Text(brief.line, style = Type.heading, modifier = Modifier.semantics { heading() })
                brief.missing.forEach { Text("${it.source}: ${it.why}", style = Type.body, color = Pi.colors.bad) }
                if (brief.missing.none { it.source.contains("alendar", ignoreCase = true) }) DayStrip(brief, time, zone, clock, more)
                if (entry != null && clearing != null) ToClear(entry, clearing, now, act)
                LookedLine(brief, entry, time, now.contact == Contact.Good, more)
            }
        }
        now.notice?.let { NoticeStrip(it, act.hush) }
    }
}

// ---- The shape of the day ----

private class Piece(val id: String, val label: String, val start: Long, val end: Long, val about: String, val free: Boolean)

@Composable
private fun DayStrip(brief: Brief, time: Long, zone: ZoneId, clock: Clock, more: BriefActions) = Card(color = Ink.night, padding = PaddingValues(start = 16.dp, end = 16.dp, top = 15.dp, bottom = 14.dp)) {
    fun at(ms: Long): LocalDateTime = LocalDateTime.ofInstant(Instant.ofEpochMilli(ms), zone)
    val span = (brief.to - brief.from).coerceAtLeast(1)
    val pieces = remember(brief) {
        brief.events.filter { !it.allDay && it.end > brief.from && it.start < brief.to }.map { Piece(it.id, it.title, maxOf(it.start, brief.from), minOf(it.end, brief.to), it.about, false) } +
            brief.free.map { Piece("free${it.start}", "Free", it.start, it.end, "Nothing from ${clock.time(at(it.start))} to ${clock.time(at(it.end))}.", true) }
    }.sortedBy { it.start }
    // What is on now or comes next, then the free time after it.
    val first = pieces.firstOrNull { !it.free && it.end > time } ?: pieces.firstOrNull { it.free && it.end > time } ?: pieces.lastOrNull()
    var picked by rememberSaveable(brief.day) { mutableStateOf<String?>(null) }
    val shown = pieces.firstOrNull { it.id == picked } ?: first
    // Two things at once share the height.
    val lanes = remember(pieces) { val ends = mutableListOf<Long>(); pieces.associate { p -> val lane = ends.indexOfFirst { it <= p.start }.let { if (it < 0) { ends.add(0); ends.lastIndex } else it }; ends[lane] = p.end; p.id to lane } to ends.size.coerceAtLeast(1) }
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val style = Type.tiny.copy(fontWeight = androidx.compose.ui.text.font.FontWeight(600))
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val room = maxWidth
        fun x(ms: Long) = room * ((ms - brief.from).toFloat() / span)
        val lane = if (lanes.second == 1) 56.dp else 48.dp
        Column {
            Box(Modifier.fillMaxWidth().height(lane * lanes.second)) {
                pieces.forEach { p ->
                    val on = p.id == shown?.id
                    val wide = (x(p.end) - x(p.start) - 3.dp).coerceAtLeast(6.dp)
                    // The whole name if there is room, or else its first word.
                    val label = listOf(p.label, p.label.substringBefore(' ')).firstOrNull { with(density) { measurer.measure(it, style, softWrap = false).size.width.toDp() } + 10.dp <= wide }
                    Box(
                        Modifier.offset(x(p.start), lane * lanes.first.getValue(p.id)).width(wide).height(lane - if (lanes.second == 1) 0.dp else 3.dp).clip(RoundedCornerShape(minOf(13.dp, wide / 2)))
                            .background(if (on) Color.White else if (p.free) Color(0xFF2F8D92) else Color(0xFF4D6A82))
                            .selectable(on, role = SemanticRole.Tab) { picked = p.id }.semantics { contentDescription = "${p.label}, ${clock.time(at(p.start))} to ${clock.time(at(p.end))}" },
                        Alignment.Center,
                    ) { if (label != null) Text(label, style = style, color = if (on || p.free) Ink.ink else Color.White, maxLines = 1) }
                }
                if (time in brief.from..brief.to) Box(Modifier.offset(x(time) - 1.dp).width(2.dp).fillMaxHeight().background(Ink.decide))
            }
            // Every second hour, or fewer when the text is large.
            val hours = (at(brief.from).let { if (it.minute == 0) it else it.plusHours(1).withMinute(0) }).let { a -> generateSequence(a) { it.plusHours(1) }.takeWhile { it.atZone(zone).toInstant().toEpochMilli() <= brief.to }.toList() }
            val each = (1..12).firstOrNull { step -> room / (hours.size.toFloat() / step) >= 34.dp * density.fontScale } ?: 12
            Box(Modifier.fillMaxWidth().padding(top = 7.dp).clearAndSetSemantics {}) {
                hours.filterIndexed { i, _ -> i % each == 0 }.forEach { h ->
                    val label = clock.hour(h.hour)
                    val w = with(density) { measurer.measure(label, Type.tiny).size.width.toDp() }
                    Text(label, style = Type.tiny, color = Color(0xFFB9C8D3), modifier = Modifier.offset((x(h.atZone(zone).toInstant().toEpochMilli()) - w / 2).coerceIn(0.dp, room - w)))
                }
            }
        }
    }
    if (shown != null) Text(shown.about, style = Type.body, modifier = Modifier.padding(top = 9.dp).semantics { liveRegion = LiveRegionMode.Polite })
    if (shown?.free == true && shown.end > time) {
        val from = maxOf(shown.start, time)
        PiButton("Keep it free", { more.ask("Put \"Kept free\" in my calendar today from ${clock.time(at(from))} to ${clock.time(at(shown.end))}.") }, Modifier.padding(top = 8.dp), Look.Outline)
    }
    brief.events.filter { it.allDay }.takeIf { it.isNotEmpty() }?.let { all -> Text("All day: ${all.joinToString(", ") { it.title }}", style = Type.body, modifier = Modifier.padding(top = 9.dp)) }
}

// ---- What can be cleared ----

/** What is ticked and open in the brief. Kept outside the page, so talking it through goes on from the same place. */
@Immutable @Serializable
data class Cleared(val card: String, val digest: String, val on: List<String>, val open: String? = null, val always: List<String> = emptyList(), val typed: Map<String, String> = emptyMap())
/** Anything with a warning waits for the owner's own tick. */
fun clearedOf(card: com.ryderdavid.pilauncher.pi.Card) = Cleared(card.id, card.digest, card.items.filter { it.warn.isEmpty() }.map { it.id })
val saveCleared = Saver<Cleared?, String>({ it?.let { c -> wire.encodeToString(c) } ?: "" }, { if (it.isEmpty()) null else wire.decodeFromString<Cleared>(it) })

private class Clearing(private val card: com.ryderdavid.pilauncher.pi.Card, /** What the owner had typed when it didn't get through. */ private val mine: Map<String, String>, private val kept: MutableState<Cleared?>) {
    private val now get() = kept.value?.takeIf { it.card == card.id } ?: clearedOf(card)
    var on get() = now.on; set(value) { kept.value = now.copy(on = value) }
    var open get() = now.open; set(value) { kept.value = now.copy(open = value) }
    var always get() = now.always; set(value) { kept.value = now.copy(always = value) }
    // What was typed belonged to the words that were there.
    var typed get() = if (now.digest == card.digest) now.typed.ifEmpty { mine } else mine; set(value) { kept.value = now.copy(typed = value, digest = card.digest) }
}

/** The one decision, always in reach. */
private fun decideBar(entry: Entry, c: Clearing, now: Now, act: NowActions): (@Composable () -> Unit)? {
    val card = entry.card!!
    val reply = now.replies[entry.subject]
    val chosen = card.items.filter { it.id in c.on }
    return when {
        reply?.late == true -> { { PiButton("Take my answer back", { act.takeBack(entry) }, Modifier.fillMaxWidth(), Look.Tile) } }
        card.status == "pending" && reply == null -> { {
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                PiButton("Not now", { act.no(entry, null) }, look = Look.Tile)
                PiButton(
                    when (chosen.size) { 0 -> "Tick something first"; 1 -> "Do this one"; else -> "Do these ${chosen.size}" },
                    { c.open = null; act.yes(entry, Choice(chosen.map { it.id }, null, c.always.filter { a -> chosen.any { it.action == a } }, corrections(chosen, c.typed))) },
                    Modifier.weight(1f), Look.Decide, enabled = chosen.isNotEmpty(), icon = if (chosen.any { it.level == "fingerprint" }) Paths.lock else null,
                )
            }
        } }
        else -> null
    }
}

@Composable
private fun ToClear(entry: Entry, c: Clearing, now: Now, act: NowActions) {
    val card = entry.card!!
    val reply = now.replies[entry.subject]
    val asking = card.status == "pending" && reply == null
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(if (Pi.colors.dark) Color(0xFF1B2C4A) else Color(0xFFE4ECFB)).padding(start = 8.dp, end = 8.dp, top = 6.dp, bottom = 14.dp)) {
        now.hints[entry.subject]?.let { Callout(it) }
        card.items.forEachIndexed { i, item ->
            if (i > 0) HorizontalDivider(Modifier.padding(horizontal = 6.dp), color = Pi.colors.line)
            ThingRow(item, asking, item.id in c.on, { c.on = if (it) c.on + item.id else c.on - item.id }, c.open == item.id, { c.open = if (c.open == item.id) null else item.id }, c.typed, { c.typed = it }, act) {
                if (item.canAlways) SwitchRow("Always do this without asking", item.action in c.always, { c.always = if (it) c.always + item.action else c.always - item.action })
            }
        }
        card.fromPi.why?.let { Text(it, style = Type.body, modifier = Modifier.padding(start = 10.dp, end = 10.dp, top = 10.dp)) }
        if (reply?.late == true) Text("Not sent yet. Your answer goes out when your Mac is back.", style = Type.label, modifier = Modifier.padding(start = 10.dp, end = 10.dp, top = 12.dp))
    }
}

@Composable
private fun ThingRow(item: Item, asking: Boolean, on: Boolean, tick: (Boolean) -> Unit, open: Boolean, peek: () -> Unit, typed: Map<String, String>, type: (Map<String, String>) -> Unit, act: NowActions, extra: @Composable () -> Unit) = Column(Modifier.fillMaxWidth().padding(horizontal = 6.dp)) {
    val blue = if (Pi.colors.dark) Color(0xFF7FA8F5) else Ink.desk
    Row(Modifier.fillMaxWidth().heightIn(min = 62.dp), verticalAlignment = Alignment.CenterVertically) {
        val done = item.status == "done"
        Box(Modifier.size(48.dp).then(if (asking) Modifier.toggleable(on, role = SemanticRole.Checkbox, onValueChange = tick).semantics { contentDescription = item.title } else Modifier), Alignment.Center) {
            val full = if (asking) on else done
            // Once it is decided there is nothing left to tick.
            if (asking || done) TickMark(full, blue, if (Pi.colors.dark) Ink.ink else Color.White)
        }
        Row(Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable(role = SemanticRole.Button, onClick = peek).semantics { stateDescription = if (open) "Open" else "Closed" }.heightIn(min = 56.dp).padding(start = 6.dp, top = 6.dp, bottom = 6.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(item.title, style = Type.row)
                val state = stateOf(item)
                // What is ticked gets done, so all of it is here. A reply's subject is the one thing its title says already.
                val words = state ?: item.lines.filterNot { item.title.startsWith("Reply") && it.startsWith("Subject: ") }.joinToString("\n").takeIf { !open && it.isNotEmpty() }
                if (words != null) Text(words, style = Type.note, color = if (item.status == "failed") Pi.colors.bad else Pi.colors.soft, modifier = Modifier.padding(top = 1.dp))
                if (item.status == "pending") item.warn.forEach { Warning(it) }
            }
            Box(Modifier.rotate(if (open) 90f else 0f)) { Glyph(Paths.chevron, 18.dp, Pi.colors.soft) }
        }
    }
    if (open) Column(Modifier.padding(start = 54.dp, bottom = 12.dp), Arrangement.spacedBy(8.dp)) { ItemWords(item, asking, typed, type); if (asking) extra() }
    ItemButtons(item, act, Modifier.padding(start = 54.dp, bottom = 8.dp))
}

/** What became of the look through the mail, and how to have another. */
@Composable
private fun LookedLine(brief: Brief, entry: Entry?, time: Long, connected: Boolean, more: BriefActions) {
    val looked = brief.looked
    val mail = brief.unread?.let { if (it == 0) "No unread mail." else if (it >= 25) "25 or more unread mails." else if (it == 1) "One unread mail." else "$it unread mails." }
    val going = looked != null && looked.status in setOf("queued", "running")
    val said = when {
        brief.missing.any { it.source.contains("Mail") } && looked == null -> null
        looked == null -> brief.every?.let { if (it.on) "Desk looks through your mail for things to clear. ${it.`when`}." else "The morning look through your mail is paused." }
        going -> "Desk is looking through your mail."
        looked.status in setOf("done", "waiting") -> if (entry == null) looked.said ?: "Nothing to clear." else "Desk looked through your mail ${ago(looked.at, time)}."
        else -> "Desk couldn't look through your mail. ${looked.said ?: ""}".trim()
    }
    listOfNotNull(said, mail).takeIf { it.isNotEmpty() }?.let { Text(it.joinToString(" "), style = Type.body, color = Pi.colors.soft, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
    if (brief.every != null && !going && connected && brief.missing.none { it.source.contains("Mail") }) PiButton(if (looked == null) "Look now" else "Look again", more.look, look = Look.Tile)
}
