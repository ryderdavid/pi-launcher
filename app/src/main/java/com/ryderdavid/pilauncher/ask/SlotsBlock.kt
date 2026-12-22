package com.ryderdavid.pilauncher.ask

import android.content.Context
import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role as SemanticRole
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ryderdavid.pilauncher.pi.BlockState
import com.ryderdavid.pilauncher.ui.Glyph
import com.ryderdavid.pilauncher.ui.Ink
import com.ryderdavid.pilauncher.ui.Paths
import com.ryderdavid.pilauncher.ui.Pi
import com.ryderdavid.pilauncher.ui.PiButton
import com.ryderdavid.pilauncher.ui.Type
import com.ryderdavid.pilauncher.ui.WriteBox
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonPrimitive
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** How this phone says times. */
class Clock(private val is24: Boolean, private val locale: Locale = Locale.getDefault()) {
    private fun by(pattern: String) = DateTimeFormatter.ofPattern(pattern, locale)
    private val short = by(if (is24) "H:mm" else "h:mm")
    private val full = by(if (is24) "H:mm" else "h:mm a")
    private val day = by("EEE d")
    private val wholeDay = by(DateFormat.getBestDateTimePattern(locale, "EEEEdMMMM"))
    fun short(at: LocalDateTime): String = at.format(short)
    /** "3 pm", "3:15 pm" or "15:15". */
    fun time(at: LocalDateTime): String = at.format(full).let { if (is24) it else it.replace(":00", "").replace("AM", "am").replace("PM", "pm") }
    fun day(at: LocalDate): String = at.format(day)
    fun long(at: LocalDate): String = at.format(wholeDay)
    /** The way it is said in a message. */
    fun whole(at: LocalDateTime): String = "${long(at.toLocalDate())} at ${time(at)}"
    fun hour(hour: Int): String = if (is24) "$hour" else "${(hour + 11) % 12 + 1}${if (hour < 12) "a" else "p"}"
}
@Composable
fun rememberClock(): Clock { val context: Context = LocalContext.current; return remember { Clock(DateFormat.is24HourFormat(context)) } }

/** Times laid over the owner's real calendar. One tap picks a time, and the message below it follows. */
@Composable
internal fun SlotsBlock(shape: Slots, state: BlockState, act: BlockActions) = Frame(shape.title, soft()) {
    val clock = rememberClock()
    val times = shape.times
    val chosen = state.int("chosen")?.takeIf { it in shape.slots.indices }
    val say = { i: Int -> times?.get(i)?.let(clock::whole) ?: shape.slots[i] }
    val answers = shape.button == null && shape.message == null
    val pick = { i: Int ->
        act.set(kept("They chose ${say(i)}.", "chosen" to JsonPrimitive(i)).copy(sent = answers))
        if (answers) act.say(say(i))
    }
    val locked = answers && state.sent
    BoxWithConstraints {
        val scale = LocalDensity.current.fontScale
        val columns = ((maxWidth - 38.dp * scale) / scale / 84.dp).toInt()
        if (times != null && shape.days != null && columns >= minOf(shape.days.size, 2)) Week(shape, times, chosen, locked, clock, columns.coerceAtMost(4), pick)
        else Plain(shape, times, chosen, locked, clock, (maxWidth / scale / 104.dp).toInt().coerceIn(1, 4), pick)
    }
    chosen?.let { shape.clash(it) }?.let { Text("At the same time as $it", style = Type.label, modifier = Modifier.padding(top = 10.dp).semantics { liveRegion = LiveRegionMode.Polite }) }
    shape.unchecked?.let { Text(it, style = Type.note, color = Pi.colors.soft, modifier = Modifier.padding(top = 10.dp)) }
    if (shape.message != null) Message(shape, shape.message, chosen?.let(say), state, act)
    TapButton(shape.button, chosen?.let(say), state, act)
}

@Composable private fun soft() = if (Pi.colors.dark) Color(0xFF3A2422) else Color(0xFFF8E6E3)
@Composable private fun red() = if (Pi.colors.dark) Color(0xFFFF9C92) else Ink.keeper

/** Days side by side, with what is already in them. */
@Composable
private fun Week(shape: Slots, times: List<LocalDateTime>, chosen: Int?, locked: Boolean, clock: Clock, columns: Int, pick: (Int) -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
    val days = shape.days!!
    val length = shape.minutes.toLong()
    val from = minOf(8, times.minOf { it.hour }, days.flatMap { it.busy }.minOfOrNull { it.from.hour } ?: 8)
    val to = maxOf(17, times.maxOf { endHour(it, it.plusMinutes(length)) }, days.flatMap { it.busy }.maxOfOrNull { endHour(it.from, it.to) } ?: 17).coerceAtMost(24)
    val hour = 27.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
    fun y(at: LocalDateTime) = hour * (at.toLocalTime().toSecondOfDay() / 3600f - from)
    // Two times close together would cover each other, so the later one moves down.
    val spots = days.associate { d ->
        var free = 0.dp
        d.day to times.withIndex().filter { it.value.toLocalDate() == d.date }.sortedBy { it.value }.map { (i, at) -> val top = maxOf(y(at), free); free = top + 48.dp; i to top }
    }
    val tall = maxOf(hour * (to - from), (spots.values.flatten().maxOfOrNull { it.second } ?: 0.dp) + 48.dp)
    days.chunked(columns).forEach { row ->
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp)) {
            Column(Modifier.width(32.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)).clearAndSetSemantics {}) {
                Text(" ", style = Type.label, modifier = Modifier.padding(bottom = 8.dp))
                Box(Modifier.height(tall)) { (from until to step 2).forEach { h -> Text(clock.hour(h), style = Type.tiny, color = Pi.colors.soft, textAlign = TextAlign.End, modifier = Modifier.fillMaxWidth().offset(y = hour * (h - from))) } }
            }
            row.forEach { d ->
                Column(Modifier.weight(1f)) {
                    Text(clock.day(d.date), style = Type.label, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp).semantics { heading(); contentDescription = clock.long(d.date) })
                    Box(Modifier.fillMaxWidth().height(tall).clip(RoundedCornerShape(14.dp)).background(Pi.colors.card)) {
                        d.busy.forEach { b ->
                            val high = (hour * (java.time.Duration.between(b.from, b.to).toMinutes() / 60f)).coerceAtLeast(10.dp)
                            Box(Modifier.fillMaxWidth().padding(horizontal = 4.dp).offset(y = y(b.from)).height(high).clip(RoundedCornerShape(9.dp)).background(Pi.colors.tile).clearAndSetSemantics { contentDescription = "${b.title}, ${clock.time(b.from)} to ${clock.time(b.to)}" }) {
                                if (high >= 24.dp * LocalDensity.current.fontScale) Text(b.title, style = Type.tiny, color = Pi.colors.soft, overflow = TextOverflow.Ellipsis, maxLines = (high / 20.dp / LocalDensity.current.fontScale).toInt().coerceAtLeast(1), modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp))
                            }
                        }
                        spots.getValue(d.day).forEach { (i, top) ->
                            Slot(clock.short(times[i]), clock.whole(times[i]) + (shape.clash(i)?.let { ", at the same time as $it" } ?: ""), i == chosen, locked, shape.clash(i) != null, Modifier.fillMaxWidth().padding(horizontal = 4.dp).offset(y = top).height(44.dp)) { pick(i) }
                        }
                    }
                }
            }
            repeat(columns.coerceAtMost(days.size) - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}
private fun endHour(from: LocalDateTime, to: LocalDateTime) = if (to.toLocalDate() > from.toLocalDate()) 24 else to.hour + if (to.minute > 0) 1 else 0

/** Without a calendar behind them, or with large text: buttons, grouped by day. */
@Composable
private fun Plain(shape: Slots, times: List<LocalDateTime>?, chosen: Int?, locked: Boolean, clock: Clock, wide: Int, pick: (Int) -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    shape.slots.indices.groupBy { times?.get(it)?.toLocalDate() }.forEach { (day, mine) ->
        if (day != null) Text(clock.long(day), style = Type.label, modifier = Modifier.padding(top = 4.dp).semantics { heading() })
        val columns = if (mine.size % wide == 1 && wide > 2) wide - 1 else wide
        Rows(mine, columns, 8.dp) { i ->
            val label = times?.get(i)?.let(clock::time) ?: shape.slots[i]
            Slot(label, (times?.get(i)?.let(clock::whole) ?: label) + (shape.clash(i)?.let { ", at the same time as $it" } ?: ""), i == chosen, locked, shape.clash(i) != null, Modifier.weight(1f).heightIn(min = 48.dp)) { pick(i) }
        }
    }
}

@Composable
private fun Slot(label: String, spoken: String, on: Boolean, locked: Boolean, clash: Boolean, modifier: Modifier, pick: () -> Unit) {
    val red = red()
    val edge = if (clash && !on) Pi.colors.switchOff else red
    Box(
        modifier.clip(RoundedCornerShape(12.dp)).background(if (on) red else Pi.colors.card).border(2.dp, edge, RoundedCornerShape(12.dp))
            .selectable(on, enabled = !locked, role = SemanticRole.RadioButton, onClick = pick).semantics { contentDescription = spoken }.padding(horizontal = 4.dp, vertical = 2.dp),
        Alignment.Center,
    ) { Text(label, style = Type.label, textAlign = TextAlign.Center, color = if (on) (if (Pi.colors.dark) Ink.ink else Color.White) else if (clash) Pi.colors.soft else if (Pi.colors.dark) red else Color(0xFF8F201B)) }
}

/** The words that go with the time. A phone number opens them as a text, which the owner sends. */
@Composable
private fun Message(shape: Slots, message: String, time: String?, state: BlockState, act: BlockActions) = Column(Modifier.padding(top = 14.dp)) {
    val fresh = message.replace("{choice}", time ?: "…")
    var text by rememberSaveable(time) { mutableStateOf(state.text("text") ?: fresh) }
    val now = kept("They chose $time. The message says: $text", "chosen" to JsonPrimitive(state.int("chosen") ?: 0), "text" to JsonPrimitive(text))
    LaunchedEffect(text) { if (time != null && text != (state.text("text") ?: fresh)) { delay(400); act.set(now) } }
    val who = shape.to ?: "them"
    Text((if (shape.phone != null) "Text to " else "Message to ") + who + (shape.phone?.let { ", $it" } ?: ""), style = Type.note, color = Pi.colors.soft, modifier = Modifier.padding(start = 4.dp, bottom = 4.dp))
    WriteBox("Message to $who", text, { text = it }, long = true, named = false, color = Pi.colors.card)
    if (time == null) Text("Pick a time first", style = Type.note, color = Pi.colors.soft, modifier = Modifier.padding(start = 4.dp, top = 8.dp))
    if (shape.phone != null) TextButton(shape.phone, text.trim(), time != null, now, act)
    else if (shape.button == null) TapButton(Tap("Send it", "Send this to $who: {choice}"), text.trim().takeIf { time != null && it.isNotEmpty() }, state, act, now)
}

/** Opens the phone's own messages with the words in place. Nothing is sent until the owner sends it there. */
@Composable
internal fun TextButton(phone: String, text: String, ready: Boolean, state: BlockState, act: BlockActions) {
    val haptics = LocalHapticFeedback.current
    PiButton("Open as a text message", {
        haptics.performHapticFeedback(HapticFeedbackType.Confirm)
        act.set(state.copy(words = state.words + " They opened it as a text message."))
        act.text(phone, text)
    }, Modifier.fillMaxWidth().padding(top = 12.dp), enabled = ready && text.isNotEmpty(), icon = Paths.message)
}
