package com.ryderdavid.pilauncher.control

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.ryderdavid.pilauncher.ask.Answer
import com.ryderdavid.pilauncher.ask.AnswerBlock
import com.ryderdavid.pilauncher.ask.BlockActions
import com.ryderdavid.pilauncher.pi.BlockState
import com.ryderdavid.pilauncher.ask.SayBar
import com.ryderdavid.pilauncher.now.Page
import com.ryderdavid.pilauncher.pi.Ability
import com.ryderdavid.pilauncher.pi.Needs
import com.ryderdavid.pilauncher.pi.Part
import com.ryderdavid.pilauncher.pi.Trial
import com.ryderdavid.pilauncher.pi.Would
import com.ryderdavid.pilauncher.pi.answerIn
import com.ryderdavid.pilauncher.ui.Heading
import com.ryderdavid.pilauncher.ui.Ink
import com.ryderdavid.pilauncher.ui.Look
import com.ryderdavid.pilauncher.ui.Pi
import com.ryderdavid.pilauncher.ui.PiButton
import com.ryderdavid.pilauncher.ui.Role
import com.ryderdavid.pilauncher.ui.RoleMark
import com.ryderdavid.pilauncher.ui.SwitchRow
import com.ryderdavid.pilauncher.ui.Type

@Immutable
class GrowActions(
    val teach: (String) -> Unit = {}, val touch: (String, Boolean) -> Unit = { _, _ -> }, val tryIt: () -> Unit = {}, val keep: () -> Unit = {}, val remove: () -> Unit = {}, val tell: (String) -> Unit = {}, /** Opens Tools, where a missing access is given. */ val tools: (Needs) -> Unit = {},
    val job: (String) -> Unit = {},
)

private val IDEAS = listOf("Tell me at sunset if a window is still open", "Every Sunday evening, show me the week ahead", "When a parcel mail comes, tell me the day it arrives")

/** The start: say it, and Pi works out the rest. */
@Composable
fun TeachPage(act: GrowActions, notice: @Composable () -> Unit = {}, close: () -> Unit) {
    var words by rememberSaveable { mutableStateOf("") }
    Page("New ability", close, bottom = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { notice(); SayBar(words, { words = it }, false, { act.teach(words.trim()) }, {}, hint = "What should it do?") } }) {
        Text("Say what you want in your own words. Pi works out how, shows you what it needs, and you try it before anything counts.", style = Type.body)
        Heading("For example")
        IDEAS.forEach { PiButton(it, { words = it }, look = Look.Tile) }
    }
}

/** A drafted ability: what it does, what it can touch, a try, and keep or remove. */
@Composable
fun GrowPage(it: Ability, away: Boolean, clock: (Long) -> String, act: GrowActions, notice: @Composable () -> Unit = {}, close: () -> Unit) {
    var words by rememberSaveable(it.id) { mutableStateOf("") }
    val focus = LocalFocusManager.current
    val kept = it.status == "kept"
    Page(if (kept) it.title ?: "Ability" else "New ability", close, bottom = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            notice()
            Text(say(it, away), style = Type.label, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            if (it.status == "draft") FlowRow(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
                PiButton(if (it.tried) "Try again" else "Try it once", act.tryIt, Modifier.weight(1f), look = if (it.tried) Look.Outline else Look.Main, enabled = !it.busy && it.needs.isEmpty())
                PiButton("Keep it", act.keep, Modifier.weight(1f), look = if (it.canKeep) Look.Decide else Look.Tile, enabled = it.canKeep && !it.busy)
            }
            if (!it.busy && !kept) SayBar(words, { w -> words = w }, false, { focus.clearFocus(); act.tell(words.trim()); words = "" }, {}, hint = "Change anything about this")
        }
    }) {
        Text(it.request, style = Type.body, modifier = Modifier.align(Alignment.End).padding(start = 40.dp).clip(RoundedCornerShape(20.dp, 20.dp, 6.dp, 20.dp)).background(Pi.colors.tile).padding(horizontal = 15.dp, vertical = 11.dp))
        if (it.title != null) Preview(it, clock)
        it.missing.forEach { Problem(it) }
        it.needs.forEach { need -> Problem("It needs ${need.title}, which ${Role.of(need.role).title} doesn't have." + if (need.possible) "" else " ${Role.of(need.role).title} can never be given it, so ask for this another way.") { if (need.possible) PiButton("Open Tools", { act.tools(need) }) } }
        // What the owner is waiting to see comes before the list it was made with.
        it.trial?.let { Tried(it) }
        if (it.can.isNotEmpty()) Column {
            Heading("What it can touch", Modifier.padding(bottom = 4.dp))
            it.can.forEach { t ->
                SwitchRow(t.title, t.on, { on -> act.touch(t.name, on) }, detail = listOfNotNull(t.`for`.ifEmpty { null }?.replaceFirstChar(Char::uppercase), if (t.outside) "Leaves your devices" else null).joinToString(". ").ifEmpty { null }, enabled = !it.busy && !kept)
                HorizontalDivider(color = Pi.colors.line)
            }
        }
        if (kept && it.job != null) PiButton("When, and what it may do alone", { act.job(it.job) }, look = Look.Tile)
        if (it.status != "drafting") PiButton("Remove", act.remove, look = Look.Quiet)
    }
}

private fun say(it: Ability, away: Boolean) = when {
    away -> "Your Mac can't be reached. Nothing is lost."
    it.status == "drafting" -> "Pi is working out how…"
    it.status == "failed" -> it.why ?: "Pi couldn't work this out. Say it another way."
    it.status == "kept" -> if (it.missing.isEmpty()) "Kept and working" else "It rests until this is put right"
    it.trial?.going == true -> "Trying it. Nothing real is changed."
    it.needs.isNotEmpty() -> "Not yet: it needs something it can't use"
    !it.tried -> "Try it once before you keep it"
    else -> "Tried once. Nothing was changed. Keep it?"
}

@Composable
private fun Preview(it: Ability, clock: (Long) -> String) = CompositionLocalProvider(LocalContentColor provides Color.White) {
    val who = Role.of(it.role)
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(Ink.night).padding(16.dp), Arrangement.spacedBy(6.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            RoleMark(who, 34.dp)
            Column(Modifier.weight(1f)) { Text(it.title!!, style = Type.heading, modifier = Modifier.semantics { heading() }); Text(listOfNotNull(who.title, it.`when`).joinToString(". "), style = Type.note) }
        }
        it.about?.let { Text(it, style = Type.body) }
        Text(if (it.show == "widget") "Shows as a widget on your home page" else "Shows on Now", style = Type.note)
    }
}

@Composable
private fun Problem(text: String, button: @Composable () -> Unit = {}) = CompositionLocalProvider(LocalContentColor provides Ink.ink) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Ink.decide).padding(14.dp), Arrangement.spacedBy(8.dp)) { Text(text, style = Type.label); button() }
}

/** What came of the try: what it would have said, and what it would have done. */
@Composable
private fun Tried(trial: Trial) {
    if (trial.going) return Text("Trying it…", style = Type.body, color = Pi.colors.soft)
    val parts = remember(trial.events) { answerIn(trial.events) }
    val sets = remember(trial.run) { mutableStateMapOf<Int, BlockState>() }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(Pi.colors.tile).padding(16.dp), Arrangement.spacedBy(10.dp)) {
        Heading("What came of the try")
        if (trial.why != null) Text(trial.why, style = Type.body, color = Pi.colors.bad)
        parts.filterIsInstance<Part.Blocks>().flatMap { it.blocks }.forEachIndexed { i, block -> key(i) { AnswerBlock(block, sets[i] ?: BlockState(), BlockActions({ sets[i] = it }, {})) } }
        val said = parts.filterIsInstance<Part.Words>().joinToString("\n\n") { it.text }.ifBlank { trial.said.orEmpty() }.trim()
        if (said.isNotEmpty()) Answer(said)
        if (trial.would.isNotEmpty()) {
            Text("It would have", style = Type.row)
            trial.would.forEach { WouldRow(it) }
        } else if (trial.why == null) Text("It wouldn't have changed anything.", style = Type.note, color = Pi.colors.soft)
    }
}
@Composable
private fun WouldRow(it: Would) = Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Pi.colors.card).padding(13.dp)) {
    Text(it.title, style = Type.label)
    it.lines.forEach { line -> Text(line, style = Type.body) }
    it.warn.forEach { line -> Text(line, style = Type.note, color = Pi.colors.bad) }
    Text(when (it.level) { "direct" -> "Without asking, with undo"; "fingerprint" -> "After your fingerprint"; else -> "After your yes" }, style = Type.note, color = Pi.colors.soft)
}
