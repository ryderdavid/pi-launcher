package com.ryderdavid.pilauncher.now

import androidx.compose.runtime.remember
import androidx.compose.runtime.MutableState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role as SemanticRole
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ryderdavid.pilauncher.home.canCarry
import com.ryderdavid.pilauncher.home.carried
import com.ryderdavid.pilauncher.pi.Choice
import com.ryderdavid.pilauncher.pi.Contact
import com.ryderdavid.pilauncher.pi.Entry
import com.ryderdavid.pilauncher.pi.Item
import com.ryderdavid.pilauncher.pi.Notice
import com.ryderdavid.pilauncher.pi.Now
import com.ryderdavid.pilauncher.pi.Reply
import com.ryderdavid.pilauncher.ui.Card
import com.ryderdavid.pilauncher.ui.Glyph
import com.ryderdavid.pilauncher.ui.IconTap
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

/** Everything that can be tapped on Now. */
@Immutable
class NowActions(
    val connect: () -> Unit = {}, val open: (Entry) -> Unit = {}, val yes: (Entry, Choice) -> Unit = { _, _ -> }, val no: (Entry, String?) -> Unit = { _, _ -> }, val takeBack: (Entry) -> Unit = {},
    val undo: (Item) -> Unit = {}, val stop: (Item) -> Unit = {}, val settle: (Item, String) -> Unit = { _, _ -> }, val carryOn: (Entry) -> Unit = {}, val stopRun: (Entry) -> Unit = {},
    val allDone: () -> Unit = {}, val hush: () -> Unit = {}, /** Opens a job that Pi keeps doing. */ val job: ((String) -> Unit)? = null,
)

/** The buttons for something that may or may not have happened. */
private val SETTLE = listOf("happened" to "It happened", "didnt" to "It didn't", "again" to "Do it again")

/** Now, as it stands on Main. [roomy] shows every decision in full, for the open screen. */
@Composable
fun ColumnScope.NowCards(now: Now, time: Long, act: NowActions, roomy: Boolean = false) {
    var more by rememberSaveable { mutableStateOf(false) }
    when (now.contact) {
        Contact.NotPaired -> ConnectCard("Connect Pi", "Pi runs on your Mac. Connect this phone to it once, and what needs you shows up here.", "Connect", act.connect)
        Contact.Revoked -> ConnectCard("This phone was disconnected", "Your Mac no longer accepts it. Your apps still work as usual.", "Connect again", act.connect)
        Contact.Away -> AwayLine(now, time)
        Contact.Good -> Unit
    }
    val needs = now.needs
    needs.forEachIndexed { i, entry ->
        if (i == 0 || roomy || more) key(entry.subject) {
            val whole = remember { mutableStateOf(true) }
            Box(Modifier.carried(entry, canCarry(entry, now) && whole.value && entry.subject !in now.kept) { act.yes(entry, Choice(entry.card!!.items.map { it.id })) }) { DecideCard(entry, now, if (needs.size > 1) "${i + 1} of ${needs.size}" else null, act, whole) }
        }
    }
    if (needs.size > 1 && !roomy) Strip(if (more) "That's all of them" else if (needs.size == 2) "One more needs you" else "${needs.size - 1} more need you", null, tap = { more = !more }) {
        Text(if (more) "Show one" else "Show", style = Type.label, color = Color.White, modifier = Modifier.padding(end = 12.dp))
    }
    if (now.underway.isNotEmpty()) Card(padding = PaddingValues(horizontal = 16.dp, vertical = 2.dp)) { now.underway.forEach { key(it.subject) { EntryRow(it, time, act) } } }
    val done = now.done
    if (done.isNotEmpty()) Card(padding = PaddingValues(horizontal = 16.dp, vertical = 2.dp)) {
        val shown = done.filter { time - it.at < RECENT }.take(if (roomy) 4 else 2)
        shown.forEach { key(it.subject) { EntryRow(it, time, act) } }
        if (shown.size < done.size) TapRow(if (shown.isEmpty()) "What Pi did" else "Everything Pi did", act.allDone)
    }
}
private const val RECENT = 12 * 3_600_000L

@Composable
private fun ConnectCard(title: String, text: String, button: String, connect: () -> Unit) = Card {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        RoleMark(Role.Pi, 34.dp)
        Text(title, style = Type.heading, modifier = Modifier.weight(1f).semantics { heading() })
    }
    Text(text, style = Type.body, modifier = Modifier.padding(top = 8.dp, bottom = 12.dp))
    PiButton(button, connect, Modifier.fillMaxWidth())
}

@Composable
private fun AwayLine(now: Now, time: Long) = Strip(
    if (now.seen == null) "Your Mac can't be reached" else "Your Mac can't be reached. From ${ago(now.seen, time)}.", Paths.desk, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
)

@Composable
private fun Strip(text: String, icon: String?, modifier: Modifier = Modifier, tap: (() -> Unit)? = null, end: @Composable () -> Unit = {}) = Row(
    modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Ink.strip).then(if (tap != null) Modifier.clickable(role = SemanticRole.Button, onClick = tap) else Modifier).heightIn(min = 48.dp).padding(start = 18.dp, end = 6.dp),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
) {
    if (icon != null) Glyph(icon, 20.dp, Color.White)
    Text(text, style = Type.body, color = Color.White, modifier = Modifier.weight(1f).padding(vertical = 8.dp))
    end()
}

/** What was just done, with a way back. It leaves by itself, later for those who need longer to read. */
@Composable
fun NoticeStrip(notice: Notice, hush: () -> Unit, modifier: Modifier = Modifier) {
    val needs = LocalAccessibilityManager.current
    LaunchedEffect(notice.at) {
        delay(needs?.calculateRecommendedTimeoutMillis(notice.lasts, containsText = true, containsControls = notice.action != null) ?: notice.lasts)
        hush()
    }
    Strip(notice.text, null, modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
        if (notice.action != null && notice.run != null) StripButton(notice.action) { hush(); notice.run.invoke() }
    }
}
@Composable
private fun StripButton(label: String, onClick: () -> Unit) = Text(
    label, style = Type.label, color = Ink.decide,
    modifier = Modifier.clip(RoundedCornerShape(22.dp)).clickable(role = SemanticRole.Button, onClick = onClick).heightIn(min = 48.dp).padding(horizontal = 14.dp, vertical = 14.dp),
)

/** One decision: what it is, one tap to do it, one to see it in full, one to leave it. */
@Composable
fun DecideCard(entry: Entry, now: Now, count: String?, act: NowActions, /** False while there is more to it than this card has room for. */ whole: MutableState<Boolean> = remember { mutableStateOf(true) }) {
    val reply = now.replies[entry.subject]
    val hint = now.hints[entry.subject]
    val card = entry.card
    val items = card?.items ?: listOfNotNull(entry.item)
    val haptics = LocalHapticFeedback.current
    Card(Modifier.clickable(onClickLabel = "Show it in full") { act.open(entry) }, color = Ink.decide, padding = PaddingValues(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 12.dp)) {
        val role = Role.of(entry.role)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            RoleMark(role, 30.dp)
            Text("${role.title} needs you" + (card?.askedBy?.let { ", asked by ${Role.of(it).title}" } ?: ""), style = Type.label, modifier = Modifier.weight(1f))
            if (count != null) Text(count, style = Type.note)
        }
        Text(entry.title, style = Type.heading, modifier = Modifier.padding(top = 9.dp, bottom = 3.dp).semantics { heading() })
        if (hint != null) Text(hint, style = Type.label, modifier = Modifier.padding(bottom = 4.dp).semantics { liveRegion = LiveRegionMode.Polite })
        val mine = now.kept[entry.subject]
        val text = if (mine != null) "Your own words are kept. Open it to go on with them." else textOf(entry, items)
        if (text.isNotEmpty()) Text(text, style = Type.body, maxLines = LINES, overflow = TextOverflow.Ellipsis, onTextLayout = { whole.value = !it.hasVisualOverflow })
        items.filter { it.status == "pending" }.flatMap { it.warn }.distinct().forEach { Warning(it) }
        if (entry.detail != null) Text(entry.detail, style = Type.note, maxLines = if (items.any { it.status == "unknown" }) Int.MAX_VALUE else 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
        val unsure = items.firstOrNull { it.status == "unknown" }
        when {
            reply != null -> Row(Modifier.padding(top = 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                Text("Not sent yet. Your answer goes out when your Mac is back.", style = Type.label, modifier = Modifier.weight(1f))
                PiButton("Take back", { act.takeBack(entry) }, look = Look.Outline)
            }
            unsure != null -> SettleButtons(unsure, act)
            card != null -> FlowRow(Modifier.padding(top = 11.dp).fillMaxWidth(), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                // Nobody should say yes to something this card had no room for.
                val here = !entry.brief && items.size <= 3 && whole.value && mine == null
                if (!here) PiButton(if (mine != null) "Go on" else if (entry.brief) "See them" else if (items.size == 1) "Read it all" else if (items.size == 2) "See both" else "See all ${items.size}", { act.open(entry) }, Modifier.weight(1f))
                else PiButton(verbFor(items), { haptics.performHapticFeedback(HapticFeedbackType.Confirm); act.yes(entry, Choice(items.map { it.id })) }, Modifier.weight(1f), icon = if (card.needsFingerprint) Paths.lock else null)
                if (here) PiButton(if (items.any { it.fields.isNotEmpty() }) "Edit" else "Details", { act.open(entry) }, look = Look.Outline)
                IconTap(Paths.close, "Not now", { act.no(entry, null) }, size = 22.dp)
            }
        }
    }
}

/** Everything the yes would do, as far as it isn't in the title already. The brief is only a list to open. */
private fun textOf(entry: Entry, items: List<Item>): String = when {
    items.size == 1 -> items[0].lines.joinToString("\n")
    else -> items.take(3).joinToString("\n") { item ->
        val says = if (entry.brief) item.lines.takeLast(1) else item.lines
        "• ${item.title}" + if (says.isEmpty()) "" else (if (item.title.last().isLetterOrDigit()) ": " else " ") + says.joinToString("\n")
    } + if (items.size > 3) "\nand ${items.size - 3} more" else ""
}
/** What a card on Now has room for. */
private const val LINES = 9

fun verbFor(items: List<Item>) = when (items.size) { 1 -> items[0].verb; 2 -> "Do both"; else -> "Do all ${items.size}" }

@Composable
fun SettleButtons(item: Item, act: NowActions, modifier: Modifier = Modifier) = FlowRow(modifier.padding(top = 11.dp).fillMaxWidth(), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
    SETTLE.forEachIndexed { i, (answer, label) -> PiButton(label, { act.settle(item, answer) }, look = if (i == 0) Look.Main else Look.Outline) }
}

/** One line for something under way or done. Tapping it shows the rest; the button is the likely next tap. */
@Composable
fun EntryRow(entry: Entry, time: Long, act: NowActions) {
    val role = Role.of(entry.role)
    val undo = (entry.card?.items ?: listOfNotNull(entry.item)).filter { it.canUndo }
    val stoppable = (entry.card?.items ?: listOfNotNull(entry.item)).firstOrNull { it.canStopUntil != null }
    val what = entry.item?.lines?.firstOrNull()?.let { "$it. " } ?: ""
    TapRow(
        entry.title, { act.open(entry) }, detail = listOfNotNull(if (entry.section == "done") ago(entry.at, time).replaceFirstChar(Char::uppercase) else null, (what + (entry.detail ?: "")).trim().ifEmpty { null }).joinToString(" · ").ifEmpty { null },
        start = { RoleMark(role, 34.dp) }, lines = 3,
        end = {
            when {
                entry.progress != null -> Ring(entry.progress, role.color)
                stoppable != null -> PiButton("Stop", { act.stop(stoppable) }, look = Look.Quiet)
                undo.size == 1 -> PiButton("Undo", { act.undo(undo[0]) }, look = Look.Quiet)
                entry.run?.canContinue == true -> PiButton("Carry on", { act.carryOn(entry) }, look = Look.Quiet)
                else -> Glyph(Paths.chevron, 18.dp, Pi.colors.soft)
            }
        },
    )
}

@Composable
private fun Ring(part: Float, color: Color) {
    val back = Pi.colors.line
    Canvas(Modifier.size(34.dp).semantics { contentDescription = "${(part * 100).toInt()} percent" }) {
        val w = 4.dp.toPx(); val box = Size(size.width - w * 1.8f, size.height - w * 1.8f); val at = Offset(w * .9f, w * .9f)
        drawArc(back, 0f, 360f, false, at, box, style = Stroke(w))
        drawArc(color, -90f, 360f * part.coerceIn(0f, 1f), false, at, box, style = Stroke(w, cap = StrokeCap.Round))
    }
}
