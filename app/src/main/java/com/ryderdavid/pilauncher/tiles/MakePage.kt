package com.ryderdavid.pilauncher.tiles

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role as SemanticRole
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ryderdavid.pilauncher.ask.SayBar
import com.ryderdavid.pilauncher.now.Page
import com.ryderdavid.pilauncher.ui.Heading
import com.ryderdavid.pilauncher.ui.Ink
import com.ryderdavid.pilauncher.ui.Look
import com.ryderdavid.pilauncher.ui.Pi
import com.ryderdavid.pilauncher.ui.PiButton
import com.ryderdavid.pilauncher.ui.Type
import com.ryderdavid.pilauncher.ui.ago
import com.ryderdavid.pilauncher.widgets.Size

@Immutable
class MakeActions(val tell: (String?) -> Unit = {}, val keep: () -> Unit = {}, val drop: () -> Unit = {}, val script: (Boolean) -> Unit = {}, val again: () -> Unit = {})

/** Where the work stands, in one line. */
fun sayOf(it: Making, away: Boolean): String = when {
    it.status == "unsent" -> it.said ?: "Your Mac can't be reached. Your words are kept here."
    away && it.busy -> "Your Mac can't be reached. Nothing is lost."
    it.status == "script" && it.servers.isNotEmpty() -> "This tile would send on what it reads"
    it.status == "script" -> "Pi wants to run a script on your Mac"
    it.status == "waiting" -> "Your phone tries it next"
    it.status == "ready" -> it.said ?: "It works. Keep it?"
    it.status == "stuck" -> it.said ?: "Pi couldn't make this one."
    it.step == "trying" -> if (it.tries > 1) "Your phone is trying draft ${it.tries}…" else "Your phone is trying the first draft…"
    it.step == "looking" -> if (it.draft != null && !it.older) "It works. Pi is looking at it…" else "Pi is correcting draft ${it.tries}…"
    else -> if (it.tile != null) "Pi is changing it…" else "Pi is writing the first draft…"
}

/** A tile on its way: the owner's words, the draft with their own data, and what they can do about it. */
@Composable
fun MakePage(it: Making, name: String?, away: Boolean, act: MakeActions, notice: @Composable () -> Unit = {}, close: () -> Unit, /** Draws the draft at work. */ draft: @Composable (MadeDraft, Modifier) -> Unit) {
    var words by rememberSaveable(it.id) { mutableStateOf("") }
    val focus = LocalFocusManager.current
    Page(if (name != null) "Change $name" else "New tile", close, bottom = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            notice()
            Text(sayOf(it, away), style = Type.label, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            FlowRow(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
                if (it.status == "unsent") PiButton("Try again", act.again, look = Look.Decide)
                else if (it.draft != null && it.status != "script") PiButton("Keep it", act.keep, look = if (it.busy) Look.Outline else Look.Decide)
                if (it.status == "stuck" || it.status == "ready" && it.older) PiButton("Let Pi carry on", { act.tell(null) }, look = if (it.draft == null) Look.Main else Look.Outline)
                if (it.status != "script") PiButton("Drop it", act.drop, look = Look.Quiet)
            }
            if (it.status != "script" && it.status != "unsent") SayBar(words, { w -> words = w }, false, { focus.clearFocus(); act.tell(words.trim()); words = "" }, {}, hint = "What should be different?")
        }
    }) {
        Text(it.words, style = Type.body, modifier = Modifier.align(Alignment.End).padding(start = 40.dp).clip(RoundedCornerShape(20.dp, 20.dp, 6.dp, 20.dp)).background(Pi.colors.tile).padding(horizontal = 15.dp, vertical = 11.dp))
        if (it.scripts.isNotEmpty()) it.scripts.forEach { script -> ScriptCard(script) }.also { _ ->
            Text("Pi read what other people wrote for this tile, so look at what would run. It runs as you, on your Mac, while the tile is on screen.", style = Type.body)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { PiButton("Run it", { act.script(true) }, look = Look.Decide); PiButton("Don't run it", { act.script(false) }, look = Look.Outline) }
        }
        if (it.servers.isNotEmpty()) {
            Text("Each time it refreshes, it would send text from your chats, notifications or connections to:", style = Type.body)
            it.servers.forEach { name -> Text(name, style = Type.row, modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Pi.colors.tile).padding(14.dp)) }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { PiButton("Send it there", { act.script(true) }, look = Look.Decide); PiButton("Don't send it", { act.script(false) }, look = Look.Outline) }
        }
        val good = it.draft
        if (good != null) {
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(32.dp)).background(Ink.night).padding(14.dp), Alignment.Center) {
                CompositionLocalProvider(LocalContentColor provides Color.White) { draft(good, if (sizeOf(good.size) == Size.Small) Modifier.fillMaxWidth(.5f) else Modifier.fillMaxWidth()) }
            }
            if (it.older) Text("The latest draft doesn't work, so this is the one before.", style = Type.note, color = Pi.colors.soft)
            else if (good.line.isNotEmpty()) Text(good.line, style = Type.note, color = Pi.colors.soft)
        } else if (it.scripts.isEmpty() && it.servers.isEmpty()) Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(32.dp)).background(Pi.colors.tile).heightIn(min = 170.dp).padding(18.dp), Alignment.Center) {
            Text(if (it.busy) "The first draft that works shows here, with your own data. You can leave: the work goes on." else if (it.status == "unsent") "Nothing was sent yet." else "There is nothing to show yet.", style = Type.body, color = Pi.colors.soft)
        }
    }
}

@Composable
private fun ScriptCard(script: ShownScript) = Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Pi.colors.tile).padding(14.dp), Arrangement.spacedBy(8.dp)) {
    Heading(script.name)
    Text(script.text.trimEnd(), style = Type.tiny.copy(fontFamily = FontFamily.Monospace), softWrap = false, modifier = Modifier.horizontalScroll(rememberScrollState()))
}

private val IDEAS = listOf("The top five stories on Hacker News", "A tip calculator", "What is using the most memory on my Mac")

/** What the owner wants different about a tile that is on the page. [trouble] is why it stopped. */
@Composable
fun AskChangePage(name: String, trouble: String?, send: (String) -> Unit, notice: @Composable () -> Unit = {}, close: () -> Unit, tile: @Composable () -> Unit) {
    var words by rememberSaveable { mutableStateOf(if (trouble == null) "" else "It stopped working: ${trouble.lineSequence().first().take(200)}") }
    val focus = LocalFocusManager.current
    Page("Change $name", close, bottom = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { notice(); SayBar(words, { words = it }, false, { focus.clearFocus(); send(words.trim()) }, {}, hint = "What should be different?") } }) {
        Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(32.dp)).background(Ink.night).padding(14.dp)) { CompositionLocalProvider(LocalContentColor provides Color.White) { tile() } }
        Text("It stays as it is until you keep the new one.", style = Type.note, color = Pi.colors.soft)
    }
}

/** Every version the owner kept, with the words that led to it. */
@Composable
fun VersionsPage(name: String, it: KnownTile?, time: Long, away: Boolean, back: (Int) -> Unit, notice: @Composable () -> Unit = {}, close: () -> Unit) = Page("Earlier versions", close, bottom = { notice() }) {
    if (it == null) Text(if (away) "Your Mac keeps the versions of $name, and it can't be reached now." else "$name has no earlier versions. Every change you keep adds one.", style = Type.body)
    it?.versions?.forEach { version ->
        val now = version.n == it.version
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Pi.colors.tile).padding(16.dp), Arrangement.spacedBy(4.dp)) {
            Text(version.words.ifEmpty { version.line ?: version.name }, style = Type.row)
            if (version.words.isNotEmpty() && version.line != null) Text(version.line, style = Type.note, color = Pi.colors.soft)
            Text(if (now) "On your page now" else "Kept ${ago(version.at, time)}", style = Type.note, color = Pi.colors.soft)
            if (!now) PiButton("Put this back", { back(version.n) }, look = Look.Outline, modifier = Modifier.padding(top = 6.dp))
        }
    }
}

/** On the page with widgets: what is being made, so the owner finds the way back to it. */
@Composable
fun ColumnScope.MakingRows(all: Collection<Making>, away: Boolean, open: (Making) -> Unit) = all.filter { it.open }.forEach {
    CompositionLocalProvider(LocalContentColor provides Pi.colors.text) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(Pi.colors.card).clickable(role = SemanticRole.Button) { open(it) }.heightIn(min = 72.dp).padding(16.dp), Arrangement.spacedBy(2.dp)) {
            Text(it.words, style = Type.row, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(if (it.status == "ready") "Ready to look at" else sayOf(it, away), style = Type.note, color = Pi.colors.soft)
        }
    }
}

/** Things to ask for, for whoever doesn't know where to begin. */
val TILE_IDEAS: List<String> get() = IDEAS
