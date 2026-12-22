package com.ryderdavid.pilauncher.now

import androidx.compose.foundation.layout.RowScope
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role as SemanticRole
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.ryderdavid.pilauncher.pi.Choice
import com.ryderdavid.pilauncher.pi.Contact
import com.ryderdavid.pilauncher.pi.Entry
import com.ryderdavid.pilauncher.pi.Item
import com.ryderdavid.pilauncher.pi.Level
import com.ryderdavid.pilauncher.pi.Now
import com.ryderdavid.pilauncher.pi.Quiet
import com.ryderdavid.pilauncher.pi.Settings
import com.ryderdavid.pilauncher.ui.Glyph
import com.ryderdavid.pilauncher.ui.Heading
import com.ryderdavid.pilauncher.ui.Ink
import com.ryderdavid.pilauncher.ui.Look
import com.ryderdavid.pilauncher.ui.PageHead
import com.ryderdavid.pilauncher.ui.Paths
import com.ryderdavid.pilauncher.ui.Pi
import com.ryderdavid.pilauncher.ui.PiButton
import com.ryderdavid.pilauncher.ui.Role
import com.ryderdavid.pilauncher.ui.RoleMark
import com.ryderdavid.pilauncher.ui.SwitchRow
import com.ryderdavid.pilauncher.ui.TapRow
import com.ryderdavid.pilauncher.ui.Type
import com.ryderdavid.pilauncher.ui.WriteBox
import com.ryderdavid.pilauncher.ui.ago

/** A page on the plain background, with its buttons always in reach at the bottom. */
@Composable
fun Page(title: String, close: () -> Unit, modifier: Modifier = Modifier, bottom: (@Composable () -> Unit)? = null, gap: Dp = 14.dp, head: @Composable RowScope.() -> Unit = {}, content: @Composable ColumnScope.() -> Unit) {
    BackHandler(onBack = close)
    Box(modifier.fillMaxSize().background(Pi.colors.page).windowInsetsPadding(WindowInsets.safeDrawing).imePadding(), Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 640.dp).fillMaxSize()) {
            PageHead(title, close, end = head)
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 14.dp), Arrangement.spacedBy(gap), content = content)
            if (bottom != null) Box(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) { bottom() }
        }
    }
}

internal val saveMap = androidx.compose.runtime.saveable.listSaver<Map<String, String>, String>({ m -> m.flatMap { listOf(it.key, it.value) } }, { it.chunked(2).associate { (k, v) -> k to v } })

/** One card in full: every item, every correction, a word to Pi, and "always". */
@Composable
fun EntryPage(entry: Entry, now: Now, time: Long, act: NowActions, close: () -> Unit) {
    val card = entry.card
    val items = card?.items ?: listOfNotNull(entry.item)
    val reply = now.replies[entry.subject]
    val asking = card != null && entry.section == "needs" && card.status == "pending" && reply == null
    var off by rememberSaveable(entry.subject) { mutableStateOf(listOf<String>()) }
    // What the owner had written, when it didn't get through.
    val kept = now.kept[entry.subject]
    var note by rememberSaveable(entry.subject, kept != null) { mutableStateOf(kept?.note ?: "") }
    var always by rememberSaveable(entry.subject) { mutableStateOf(listOf<String>()) }
    // A correction belongs to the text it was made on. When that text changes, the new one is shown.
    var typed by rememberSaveable(entry.subject, card?.digest, kept != null, stateSaver = saveMap) { mutableStateOf(kept?.typed.orEmpty()) }
    val chosen = items.filter { it.id !in off }
    val role = Role.of(entry.role)
    Page(
        if (entry.section == "needs") "${role.title} needs you" else if (entry.section == "underway") "Under way" else "Done", close,
        bottom = when {
            asking -> { {
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                    PiButton("Not now", { act.no(entry, note); close() }, look = Look.Tile)
                    PiButton(
                        if (chosen.size == items.size) verbFor(items) else if (chosen.size == 1) chosen[0].verb else "Do these ${chosen.size}",
                        {
                            act.yes(entry, Choice(chosen.map { it.id }, note, always.filter { a -> chosen.any { it.action == a } }, corrections(chosen, typed)))
                        },
                        Modifier.weight(1f), Look.Decide, enabled = chosen.isNotEmpty(), icon = if (chosen.any { it.level == "fingerprint" }) Paths.lock else null,
                    )
                }
            } }
            reply?.late == true -> { { PiButton("Take my answer back", { act.takeBack(entry) }, Modifier.fillMaxWidth(), Look.Tile) } }
            entry.run?.canContinue == true -> { { PiButton("Carry on", { act.carryOn(entry); close() }, Modifier.fillMaxWidth()) } }
            entry.run != null && entry.section == "underway" -> { { PiButton("Stop", { act.stopRun(entry); close() }, Modifier.fillMaxWidth(), Look.Tile, icon = Paths.stop) } }
            else -> null
        },
    ) {
        now.hints[entry.subject]?.let { Callout(it) }
        if (reply?.late == true) Callout("Not sent yet. Your answer goes out when your Mac is back.")
        if (items.size != 1) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            RoleMark(role, 34.dp); Text(entry.title, style = Type.heading, modifier = Modifier.weight(1f))
        }
        items.forEach { item -> ItemBlock(item, items.size > 1 && asking, asking, item.id !in off, { on -> off = if (on) off - item.id else off + item.id }, typed, { typed = it }, act) }
        if (!asking && items.none { it.status == "unknown" }) entry.detail?.let { Text(it, style = Type.body) }
        card?.fromPi?.let { said ->
            said.why?.let { Said("Why", it) }
            said.next?.let { Said("Then", it) }
        }
        if (asking) {
            items.filter { it.canAlways && it.id !in off }.distinctBy { it.action }.forEach { item ->
                SwitchRow("Always do this without asking", item.action in always, { on -> always = if (on) always + item.action else always - item.action }, detail = if (items.size > 1) item.title else "You can undo each one, and change this in Settings.")
            }
            WriteBox("A note for Pi", note, { note = it }, hint = "Such as: make it shorter next time", long = true)
        }
        if (act.job != null && entry.kind == "run" && entry.subject.startsWith("job:")) PiButton("When, and what it may do alone", { act.job.invoke(entry.subject.removePrefix("job:")) }, look = Look.Tile)
        if (entry.section == "done") Text(ago(entry.at, time).replaceFirstChar(Char::uppercase), style = Type.note, color = Pi.colors.soft)
    }
}

/** A tick box. Its row or box is what gets tapped. */
@Composable
internal fun TickMark(on: Boolean, back: Color, ink: Color) = Box(
    Modifier.size(28.dp).clip(RoundedCornerShape(10.dp)).then(if (on) Modifier.background(back) else Modifier.background(Pi.colors.card).border(2.dp, Pi.colors.switchOff, RoundedCornerShape(10.dp))), Alignment.Center,
) { if (on) Glyph(Paths.check, 18.dp, ink, weight = 2.6f) }

/** Corrections as the text boxes know them. */
internal val com.ryderdavid.pilauncher.pi.Draft.typed get() = edits.flatMap { (item, fields) -> fields.map { "$item/${it.key}" to it.value } }.toMap()

/** Only the text the owner really changed. */
internal fun corrections(chosen: List<Item>, typed: Map<String, String>) = chosen.associate { item -> item.id to item.fields.mapNotNull { f -> typed["${item.id}/${f.key}"]?.takeIf { it != f.value }?.let { f.key to it } }.toMap() }.filterValues { it.isNotEmpty() }

/** Something the service noticed itself, which Pi can't leave out. */
@Composable
internal fun Warning(text: String) = Row(Modifier.padding(top = 4.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
    val onYellow = androidx.compose.material3.LocalContentColor.current == Ink.ink && !Pi.colors.dark || Pi.colors.dark && androidx.compose.material3.LocalContentColor.current == Ink.ink
    val color = if (onYellow) Color(0xFF7A1610) else Pi.colors.bad
    Glyph(Paths.bell, 18.dp, color); Text(text, style = Type.label, color = color)
}

@Composable
internal fun Callout(text: String) = Text(text, style = Type.label, color = Ink.ink, modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Ink.decide).padding(14.dp).semantics { liveRegion = LiveRegionMode.Polite })

@Composable
private fun Said(name: String, text: String) = Column { Text(name, style = Type.note, color = Pi.colors.soft); Text(text, style = Type.body, modifier = Modifier.padding(top = 2.dp)) }

@Composable
private fun ItemBlock(item: Item, tick: Boolean, asking: Boolean, on: Boolean, setOn: (Boolean) -> Unit, typed: Map<String, String>, type: (Map<String, String>) -> Unit, act: NowActions) = Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
    Row(
        Modifier.fillMaxWidth().then(if (tick) Modifier.toggleable(on, role = SemanticRole.Checkbox, onValueChange = setOn).heightIn(min = 48.dp) else Modifier),
        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
    ) {
        if (tick) TickMark(on, Pi.colors.button, Pi.colors.onButton)
        Text(item.title, style = Type.heading, modifier = Modifier.weight(1f))
        if (item.level == "fingerprint") Glyph(Paths.lock, 20.dp, Pi.colors.soft)
    }
    if (item.status == "pending") item.warn.forEach { Warning(it) }
    ItemWords(item, asking && on, typed, type)
    stateOf(item)?.let { Text(it, style = Type.label, color = if (item.status == "failed") Pi.colors.bad else Pi.colors.soft) }
    ItemButtons(item, act)
}

/** What it says, with a box for each part that can be corrected. */
@Composable
internal fun ColumnScope.ItemWords(item: Item, asking: Boolean, typed: Map<String, String>, type: (Map<String, String>) -> Unit) {
    // A line that can be corrected is shown as its text box, not twice.
    val editable = asking && item.fields.isNotEmpty()
    val lines = if (editable) item.lines.filter { line -> item.fields.none { it.value == line } } else item.lines
    lines.forEach { Text(it, style = Type.body) }
    if (editable) item.fields.forEach { field ->
        val key = "${item.id}/${field.key}"
        WriteBox(field.label, typed[key] ?: field.value, { type(typed + (key to it)) }, long = field.long)
    }
    if (item.edited) Text("You corrected this", style = Type.note, color = Pi.colors.soft)
}

/** What became of it. Null while it waits for the owner. */
internal fun stateOf(item: Item): String? = when (item.status) {
    "done" -> "Done"; "failed" -> item.reason ?: "It didn't work"; "skipped" -> item.reason ?: "Skipped"; "undone" -> "Undone"
    "executing", "approved" -> "On its way"; "unknown" -> "This may or may not have happened. Please check."; else -> null
}

@Composable
internal fun ItemButtons(item: Item, act: NowActions, modifier: Modifier = Modifier) {
    if (item.status == "unknown") SettleButtons(item, act, modifier)
    if (item.canStopUntil != null || item.canUndo) FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (item.canStopUntil != null) PiButton("Stop", { act.stop(item) }, look = Look.Tile)
        if (item.canUndo) PiButton("Undo", { act.undo(item) }, look = Look.Tile)
    }
}

/** Everything Pi finished in the last week, each with its way back. */
@Composable
fun DonePage(now: Now, time: Long, act: NowActions, close: () -> Unit) {
    BackHandler(onBack = close)
    Box(Modifier.fillMaxSize().background(Pi.colors.page).windowInsetsPadding(WindowInsets.safeDrawing), Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 640.dp).fillMaxSize()) {
            PageHead("What Pi did", close)
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp)) {
                items(now.done, key = { it.subject }) { EntryRow(it, time, act) }
                item { Text("Things leave this list after a week.", style = Type.note, color = Pi.colors.soft, modifier = Modifier.padding(vertical = 14.dp)) }
            }
            now.notice?.let { NoticeStrip(it, act.hush, Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) }
        }
    }
}

/** [host] is set when a link was opened, and then only the owner's own tap connects to it. */
@Composable
fun ConnectPage(host: String?, busy: Boolean, problem: String?, scan: () -> Unit, use: (String?) -> Unit, close: () -> Unit) {
    var typed by rememberSaveable { mutableStateOf("") }
    var writing by rememberSaveable { mutableStateOf(false) }
    Page("Connect Pi", close, bottom = {
        if (host != null) PiButton(if (busy) "Connecting" else "Connect to this Mac", { use(null) }, Modifier.fillMaxWidth(), enabled = !busy)
        else PiButton(if (busy) "Connecting" else "Scan the code", scan, Modifier.fillMaxWidth(), enabled = !busy)
    }) {
        if (host != null) {
            Text("Connect this phone to $host?", style = Type.heading)
            Text("Only do this if you just made this code on your own Mac. That Mac will decide what shows up on your home screen.", style = Type.body)
        } else {
            Step(1, "On your Mac, open Terminal and run:", "pi-launcher pair")
            Step(2, "Scan the code it shows.", null)
            Text("The code works once, for five minutes. Tailscale has to be on, on both.", style = Type.body, color = Pi.colors.soft)
            if (writing) {
                WriteBox("The link under the code", typed, { typed = it }, hint = "pilauncher://pair?…", keyboard = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Uri))
                PiButton("Use this link", { use(typed.trim()) }, look = Look.Tile, enabled = typed.isNotBlank() && !busy)
            } else PiButton("Paste a link instead", { writing = true }, look = Look.Tile)
        }
        if (problem != null) Callout(problem)
    }
}
@Composable
private fun Step(number: Int, text: String, code: String?) = Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
    Box(Modifier.size(30.dp).clip(RoundedCornerShape(15.dp)).background(Pi.colors.tile), Alignment.Center) { Text("$number", style = Type.label.copy(fontSize = androidx.compose.ui.unit.TextUnit(15f / androidx.compose.ui.platform.LocalDensity.current.fontScale, androidx.compose.ui.unit.TextUnitType.Sp))) }
    Column(Modifier.weight(1f).padding(top = 4.dp)) {
        Text(text, style = Type.row)
        if (code != null) Text(code, style = Type.row, color = Color.White, modifier = Modifier.padding(top = 8.dp).clip(RoundedCornerShape(14.dp)).background(Ink.night).padding(horizontal = 14.dp, vertical = 10.dp))
    }
}

/** What the settings page can do. Null settings mean the Mac hasn't been asked or can't be reached. */
class SettingsActions(val stands: Boolean = true, val setStands: (Boolean) -> Unit = {}, val connect: () -> Unit = {}, val disconnect: () -> Unit = {}, val quiet: (Quiet) -> Unit = {}, val pickTime: (String, (String) -> Unit) -> Unit = { _, _ -> }, val urgent: (String, Boolean) -> Unit = { _, _ -> }, val level: (Level, Boolean) -> Unit = { _, _ -> }, val alerts: () -> Unit = {}, val homeApp: () -> Unit = {})

@Composable
fun SettingsPage(host: String?, now: Now, settings: Settings?, levels: List<Level>?, alertsOn: Boolean, isHome: Boolean, version: String, time: Long, act: SettingsActions, close: () -> Unit) = Page("Settings", close, gap = 2.dp) {
    var leaving by rememberSaveable { mutableStateOf(false) }
    if (!isHome) TapRow("Make Pi the home screen", act.homeApp, detail = "Press Home to come here from any app")
    Heading("Your Mac", Modifier.padding(top = 18.dp))
    if (host == null) TapRow("Connect Pi", act.connect, detail = "Pi runs on your Mac")
    else {
        TapRow(host, { leaving = !leaving }, detail = if (now.contact == Contact.Good) "Connected" else "Can't be reached now" + (now.seen?.let { ". Last heard ${ago(it, time)}" } ?: ""), end = { Text(if (leaving) "Keep" else "Disconnect", style = Type.label, color = Pi.colors.link) })
        if (leaving) PiButton("Disconnect this phone", act.disconnect, Modifier.fillMaxWidth(), Look.Tile)
        Heading("Alerts", Modifier.padding(top = 18.dp))
        if (!alertsOn) TapRow("Let Pi alert you", act.alerts, detail = "Notifications are off for this app")
        if (settings != null) {
            SwitchRow("Quiet hours", settings.quiet.on, { act.quiet(settings.quiet.copy(on = it)) }, detail = "What needs you waits on Now without a sound")
            if (settings.quiet.on) {
                TapRow("From", { act.pickTime(settings.quiet.from) { act.quiet(settings.quiet.copy(from = it)) } }, end = { Text(settings.quiet.from, style = Type.row) })
                TapRow("Until", { act.pickTime(settings.quiet.to) { act.quiet(settings.quiet.copy(to = it)) } }, end = { Text(settings.quiet.to, style = Type.row) })
                levels?.filter { it.level != "direct" }?.takeIf { it.isNotEmpty() }?.let { kinds ->
                    Heading("May sound during quiet hours", Modifier.padding(top = 18.dp))
                    kinds.forEach { SwitchRow(it.label, it.action in settings.urgent, { on -> act.urgent(it.action, on) }) }
                }
            }
        } else Text("Quiet hours are kept on your Mac. They show here when it can be reached.", style = Type.body, color = Pi.colors.soft)
        levels?.filter { it.min == "direct" }?.takeIf { it.isNotEmpty() }?.let { kinds ->
            Heading("May do without asking", Modifier.padding(top = 18.dp))
            kinds.forEach { SwitchRow(it.label, it.level == "direct", { on -> act.level(it, on) }, detail = "Each one is listed with undo") }
        }
    }
    if (host != null) {
        Heading("Voice", Modifier.padding(top = 18.dp))
        SwitchRow("Talk when it stands", act.stands, act.setStands, detail = "Stand the half-open phone on a table during a brief or an answer, and Pi carries on aloud")
    }
    Text("Pi $version", style = Type.note, color = Pi.colors.soft)
}
