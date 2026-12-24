package com.ryderdavid.pilauncher.control

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.ryderdavid.pilauncher.pi.FoundTool
import com.ryderdavid.pilauncher.pi.Got
import com.ryderdavid.pilauncher.pi.KeyPlace
import com.ryderdavid.pilauncher.pi.Linked
import com.ryderdavid.pilauncher.pi.NewLink
import com.ryderdavid.pilauncher.pi.SeenThere
import com.ryderdavid.pilauncher.pi.Service
import com.ryderdavid.pilauncher.pi.ToolPart
import com.ryderdavid.pilauncher.pi.TriedApi
import com.ryderdavid.pilauncher.ui.Glyph
import com.ryderdavid.pilauncher.ui.Heading
import com.ryderdavid.pilauncher.ui.Ink
import com.ryderdavid.pilauncher.ui.Look
import com.ryderdavid.pilauncher.ui.PageBack
import com.ryderdavid.pilauncher.ui.PageHead
import com.ryderdavid.pilauncher.ui.Paths
import com.ryderdavid.pilauncher.ui.Pi
import com.ryderdavid.pilauncher.ui.PiButton
import com.ryderdavid.pilauncher.ui.Role
import com.ryderdavid.pilauncher.ui.SwitchMark
import com.ryderdavid.pilauncher.ui.TapRow
import com.ryderdavid.pilauncher.ui.Type
import com.ryderdavid.pilauncher.ui.WriteBox
import com.ryderdavid.pilauncher.ui.ago
import kotlinx.coroutines.launch
import androidx.compose.ui.semantics.Role as SemanticRole

/** What the page for adding one needs from the Mac. */
@Immutable
class LinkActions(
    val look: suspend (url: String, key: String, place: KeyPlace?) -> Got<SeenThere> = { _, _, _ -> Got.Not("") }, val tryPath: suspend (url: String, key: String, place: KeyPlace, path: String) -> Got<TriedApi> = { _, _, _, _ -> Got.Not("") },
    val add: suspend (NewLink) -> Got<Service> = { Got.Not("") }, /** Opens the page of what was added, by its id. */ val done: (String) -> Unit = {},
)
private val ADDRESS = KeyboardOptions(KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = KeyboardType.Uri)
/** The keyboard doesn't learn from this one. */
private val SECRET = KeyboardOptions(KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = KeyboardType.Password)
private val NAMES = mapOf("header" to "X-Api-Key", "query" to "api_key", "body" to "api_key")

/** Pages here: a title, what scrolls, and one line at the bottom with what comes next. */
@Composable
private fun LinkPage(title: String, close: () -> Unit, notice: @Composable () -> Unit, bar: (@Composable androidx.compose.foundation.layout.RowScope.() -> Unit)?, content: @Composable ColumnScope.() -> Unit) {
    PageBack(onBack = close)
    Box(Modifier.fillMaxSize().background(Pi.colors.page).windowInsetsPadding(WindowInsets.safeDrawing).imePadding(), Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 640.dp).fillMaxSize()) {
            PageHead(title, close)
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 24.dp), Arrangement.spacedBy(20.dp), content = content)
            Box(Modifier.padding(horizontal = 16.dp)) { notice() }
            if (bar != null) { HorizontalDivider(color = Pi.colors.line); Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { bar() } }
        }
    }
}
@Composable private fun Soft(text: String, modifier: Modifier = Modifier) = Text(text, modifier, style = Type.note, color = Pi.colors.soft)
@Composable private fun Wrong(text: String) = Text(text, Modifier.padding(start = 4.dp, top = 6.dp).semantics { liveRegion = LiveRegionMode.Polite }, style = Type.label, color = Pi.colors.bad)

/** The address stays at the top, and what the Mac found there grows under it. */
@Composable
fun NewLinkPage(act: LinkActions, notice: @Composable () -> Unit = {}, close: () -> Unit, /** For pictures: how far it is. */ at: SeenThere? = null, typed: String = "", keyed: String = "", triedAt: TriedApi? = null, pathAt: String = "", aboutAt: String = "", placeAt: KeyPlace? = null) {
    val scope = rememberCoroutineScope()
    var url by rememberSaveable { mutableStateOf(typed) }
    // Never saved: a key is on this phone only while the page is open.
    var key by remember { mutableStateOf(keyed) }
    var seen by remember { mutableStateOf(at) }
    var place by remember { mutableStateOf(placeAt ?: at?.place ?: KeyPlace()) }
    var name by rememberSaveable { mutableStateOf(at?.name.orEmpty()) }
    var about by rememberSaveable { mutableStateOf(aboutAt) }
    var path by rememberSaveable { mutableStateOf(pathAt) }
    var tried by remember { mutableStateOf(triedAt) }
    var posts by rememberSaveable { mutableStateOf(false) }
    var looks by remember { mutableStateOf(setOf<String>()) }
    var single by rememberSaveable { mutableStateOf(false) }
    var places by rememberSaveable { mutableStateOf(at?.kind == "refused" || triedAt?.refused == true) }
    var busy by remember { mutableStateOf(false) }
    var trouble by remember { mutableStateOf<String?>(null) }
    val there = seen
    fun work(what: suspend () -> Unit) { if (busy) return; busy = true; trouble = null; scope.launch { try { what() } finally { busy = false } } }
    fun look(withPlace: Boolean) = work {
        when (val got = act.look(url, key, place.takeIf { withPlace })) {
            is Got.Not -> trouble = got.why
            is Got.Here -> {
                seen = got.it; tried = null
                if (name.isBlank()) name = got.it.name
                if (!withPlace) place = got.it.place
                places = got.it.kind == "refused"
            }
        }
    }
    fun tryIt() = work { when (val got = act.tryPath(url, key, place, path)) { is Got.Not -> trouble = got.why; is Got.Here -> { tried = got.it; if (got.it.refused && key.isNotBlank()) places = true } } }
    fun add(kind: String) = work {
        val new = NewLink(name, kind, url, about, key, place, path.takeIf { kind == "api" }, posts, there?.tools.orEmpty().filter { it.reads == null && it.tool in looks }.associate { it.tool to it.shape })
        when (val got = act.add(new)) { is Got.Not -> trouble = got.why; is Got.Here -> { key = ""; act.done(got.it.id) } }
    }
    val refused = there?.kind == "refused" || tried?.refused == true && key.isNotBlank()
    val known = there?.kind == "mcp" || there?.kind == "api"

    LinkPage("Add a connection", close, notice, if (there?.kind == "signin" || there?.kind == "away") null else ({
        Soft(if (known) "Nothing is on yet. You choose that next." else if (busy) "Your Mac is asking…" else "", Modifier.weight(1f))
        when {
            known -> PiButton("Add it", { add(there.kind) }, look = Look.Decide, enabled = !busy && name.isNotBlank() && place.whole && (there.kind == "mcp" || about.isNotBlank()))
            there != null -> PiButton(if (there.kind == "refused") "Try again" else "Try the key", { look(true) }, look = Look.Decide, enabled = !busy && key.isNotBlank() && place.whole)
            else -> PiButton("Look", { look(false) }, look = Look.Decide, enabled = !busy && url.isNotBlank())
        }
    })) {
        Column {
            AddressField(url) { url = it; if (there != null) { seen = null; tried = null; name = ""; place = KeyPlace(); places = false; looks = emptySet() }; trouble = null }
            trouble?.let { Wrong(it) }
        }
        when (there?.kind) {
            null -> Start()
            "away" -> Away(there, busy, { look(places) }) { if (name.isBlank()) name = there.name; add(if (url.trimEnd('/').endsWith("/mcp")) "mcp" else "api") }
            "signin" -> {
                Found(there.title ?: there.name, "An MCP server that wants you to sign in")
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Pi.colors.tile).padding(16.dp)) { Text("Pi can't sign in to servers yet. If this one also takes a key, its help says where to get one, and you can put it in here.", style = Type.body) }
                KeyField(key, { key = it }, null); if (key.isNotBlank()) PiButton("Try the key", { look(true) }, enabled = !busy)
            }
            "locked", "refused" -> {
                Column {
                    KeyField(key, { key = it }, "It wants a key first".takeIf { !refused })
                    if (refused) { Wrong(there.problem ?: "${there.name} doesn't accept this key"); Soft("Either the key is wrong, or it belongs somewhere else. The service's help says where.", Modifier.padding(start = 4.dp, top = 2.dp)) }
                }
                if (places) Places(place) { place = it } else PlaceRow(place) { places = true }
            }
            "mcp" -> {
                Found(there.title ?: there.name, "An MCP server with ${there.tools.size} ${if (there.tools.size == 1) "tool" else "tools"}")
                WriteBox("Name", name, { name = it })
                KeyPart(key, { key = it }, place, { place = it }, places, { places = true }, null)
                val silent = there.tools.filter { it.reads == null }
                if (silent.isNotEmpty()) OnlyLook(name.ifBlank { there.name }, silent.size == there.tools.size, silent.all { it.tool in looks }, single, { looks = silent.map { it.tool }.toSet() }, { looks = emptySet() }) { single = true }
                if (there.tools.isNotEmpty()) Column {
                    Heading("What it can do", Modifier.padding(bottom = 4.dp))
                    there.tools.forEach { tool -> FoundRow(tool, tool.tool in looks, single) { on -> looks = if (on) looks + tool.tool else looks - tool.tool }; HorizontalDivider(color = Pi.colors.line) }
                }
            }
            "api" -> {
                Soft("It answers, but it isn't an MCP server. So it's an API, and Pi needs a sentence from you.", Modifier.padding(horizontal = 4.dp))
                WriteBox("Name", name, { name = it })
                WriteBox("What is it for?", about, { about = it }, hint = "Such as: alerts and opening hours of national parks, by their four-letter code", long = true)
                KeyPart(key, { key = it; tried = null }, place, { place = it; tried = null; if (it.where == "body") posts = true }, places, { places = true }, tried?.problem.takeIf { refused })
                Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.Bottom) {
                        WriteBox("Try it with", path, { path = it; tried = null }, Modifier.weight(1f), hint = "/items?limit=5", keyboard = ADDRESS)
                        PiButton(if (busy) "…" else "Try it", { tryIt() }, Modifier.heightIn(min = 52.dp), enabled = !busy)
                    }
                    tried?.takeIf { !refused }?.let { Answer(it) }
                }
                Row(Modifier.fillMaxWidth().toggleable(posts, role = SemanticRole.Switch) { posts = it }.heightIn(min = 60.dp).padding(vertical = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { Text("It looks things up with POST", style = Type.row); Soft("Off, Pi asks you before each POST. Few services need this.") }
                    SwitchMark(posts)
                }
            }
        }
    }
}

@Composable
private fun Start() {
    Soft("An MCP server or an API. Your Mac asks the address what it is, and shows you before anything is saved.", Modifier.padding(horizontal = 4.dp))
    Column {
        Heading("Good to have ready", Modifier.padding(bottom = 4.dp))
        listOf(Triple(Paths.globe, "Its address", "It's in the service's own help, often under “API” or “MCP”"), Triple(Paths.key, "A key, if it needs one", "Your Mac keeps it. This phone, Pi and your tiles never do")).forEach { (icon, title, detail) ->
            Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(vertical = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Mark(icon); Column(Modifier.weight(1f)) { Text(title, style = Type.row); Soft(detail) } }
            HorizontalDivider(color = Pi.colors.line)
        }
    }
}
@Composable private fun Mark(icon: String) = Box(Modifier.size(44.dp).background(Pi.colors.tile, RoundedCornerShape(14.dp)), Alignment.Center) { Glyph(icon, 22.dp) }
@Composable private fun Found(title: String, detail: String) = Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Mark(Paths.plug); Column(Modifier.weight(1f)) { Text(title, style = Type.heading); Soft(detail) } }

@Composable
private fun Away(it: SeenThere, busy: Boolean, again: () -> Unit, save: () -> Unit) {
    Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(6.dp)) {
        Text("That didn't work", style = Type.heading)
        Text(it.problem ?: "Nothing answers there.", style = Type.body)
        Soft("Is it switched on, and is the address right? Your Mac has to reach it, not this phone.")
    }
    FlowRow(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) { PiButton(if (busy) "Asking…" else "Try again", again, enabled = !busy); PiButton("Save it anyway", save, look = Look.Outline, enabled = !busy) }
    Soft("Saved now, it shows as out of reach under Tools, until it answers.")
}

/** Always the kind with several lines: a field that turned into it halfway lost the letter that was being typed. */
@Composable private fun AddressField(url: String, change: (String) -> Unit) = WriteBox("Address", url, { change(it.replace("\n", "")) }, hint = "Paste it here", long = true, keyboard = ADDRESS)

// ---- The key ----

@Composable
private fun KeyField(key: String, change: (String) -> Unit, says: String?, label: String = "Key") = Column {
    WriteBox(label, key, change, hint = "Paste it here", keyboard = SECRET, secret = true)
    if (says != null) Soft(says, Modifier.padding(start = 4.dp, top = 6.dp))
}
@Composable
private fun KeyPart(key: String, change: (String) -> Unit, place: KeyPlace, put: (KeyPlace) -> Unit, open: Boolean, show: () -> Unit, wrong: String?) = Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
    KeyField(key, change, null, "Key, if it needs one")
    if (wrong != null) Wrong(wrong)
    if (open) Places(place, put) else if (key.isNotBlank() || place.where != "bearer") PlaceRow(place, show)
}
private fun sentAs(place: KeyPlace) = when (place.where) { "header" -> "Sent in a header called ${place.name}"; "query" -> "Sent at the end of the address, as ${place.name}"; "body" -> "Sent along as ${place.name}"; else -> "Sent the usual way" }
@Composable private fun PlaceRow(place: KeyPlace, open: () -> Unit) = TapRow(sentAs(place), open, Modifier.padding(horizontal = 4.dp), detail = "Your Mac keeps the key and sends it only to this address")

/** Services differ in where they want their key, and only their help says it. */
@Composable
private fun Places(place: KeyPlace, put: (KeyPlace) -> Unit) = Column(Modifier.fillMaxWidth().selectableGroup()) {
    Heading("Where does the key go?", Modifier.padding(bottom = 4.dp))
    listOf(Triple("bearer", "The usual way", "Authorization: Bearer"), Triple("header", "In a header of its own", null), Triple("query", "At the end of the address", "?api_key=…"), Triple("body", "In what is sent", "As one of the values")).forEach { (where, title, detail) ->
        val on = place.where == where
        Row(Modifier.fillMaxWidth().selectable(on, role = SemanticRole.RadioButton) { if (!on) put(KeyPlace(where, if (where == "bearer") "" else NAMES.getValue(where))) }.heightIn(min = 60.dp).padding(vertical = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Text(title, style = Type.row); if (detail != null) Soft(detail) }
            Box(Modifier.size(24.dp).border(if (on) 7.dp else 2.dp, if (on) Pi.colors.button else Pi.colors.switchOff, CircleShape))
        }
        if (on && where != "bearer") WriteBox(if (where == "header") "What the header is called" else "What it is called there", place.name, { put(place.copy(name = it.trim())) }, Modifier.padding(bottom = 14.dp), keyboard = ADDRESS)
        HorizontalDivider(color = Pi.colors.line)
    }
}

// ---- What was found ----

/** Some servers don't say whether their tools change anything. Only the owner can. */
@Composable
private fun OnlyLook(name: String, all: Boolean, said: Boolean, single: Boolean, say: () -> Unit, unsay: () -> Unit, one: (() -> Unit)?) = Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Pi.colors.tile).padding(16.dp), Arrangement.spacedBy(6.dp)) {
    if (said) {
        Text("They only look things up", style = Type.row)
        Text("You said so. If one changes later, Pi holds it back until you look again.", style = Type.body, color = Pi.colors.soft)
        PiButton("That isn't so", unsay, look = Look.Outline)
    } else {
        Text(if (all) "$name doesn't say if its tools change anything" else "$name doesn't say if some of its tools change anything", style = Type.row)
        Text("Until you do, Pi asks you before it uses one, and tiles can't." + if (one == null) " Below you can say it for each: Yes means that it only looks." else "", style = Type.body, color = Pi.colors.soft)
        FlowRow(Modifier.padding(top = 2.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) { PiButton("They only look things up", say); if (one != null && !single) PiButton("One by one", one, look = Look.Quiet) }
    }
}
@Composable
private fun FoundRow(tool: FoundTool, looks: Boolean, single: Boolean, say: (Boolean) -> Unit) {
    val choose = single && tool.reads == null
    Row(Modifier.fillMaxWidth().then(if (choose) Modifier.toggleable(looks, role = SemanticRole.Switch, onValueChange = say).semantics { contentDescription = "${tool.title} only looks things up" } else Modifier).heightIn(min = 60.dp).padding(vertical = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Text(tool.title, style = Type.row); if (tool.about.isNotBlank()) Text(tool.about, style = Type.note, color = Pi.colors.soft) }
        if (choose) SwitchMark(looks) else if (tool.reads == false) Pill("Changes things", true)
    }
}
@Composable
private fun Pill(text: String, on: Boolean) = Box(Modifier.clip(RoundedCornerShape(18.dp)).background(if (on) Ink.decide else Pi.colors.tile).padding(horizontal = 12.dp, vertical = 8.dp)) { Text(text, style = Type.label, color = if (on) Ink.ink else Pi.colors.text) }

@Composable
private fun Answer(it: TriedApi) {
    var whole by remember(it) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Pi.colors.tile).padding(16.dp).semantics { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(4.dp)) {
        if (it.ok) Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) { Glyph(Paths.check, 18.dp); Text("It works", style = Type.label) }
        Text((if (it.ok) it.says else it.problem).orEmpty(), style = Type.body, color = if (it.ok) Pi.colors.text else Pi.colors.bad)
        if (whole) Text(it.text.take(6_000), style = Type.note, color = Pi.colors.soft)
        else if (it.text.isNotBlank()) Text("See the whole answer", Modifier.clip(RoundedCornerShape(12.dp)).clickable(role = SemanticRole.Button) { whole = true }.heightIn(min = 48.dp).padding(vertical = 14.dp), style = Type.label, color = Pi.colors.link)
    }
}

// ---- The page of one ----

/** Who may use it, what it can do, and the connection itself. */
@Composable
internal fun ColumnScope.LinkedParts(service: Service, link: Linked, act: ServiceActions) {
    Heading("Who may use it", Modifier.padding(top = 6.dp))
    Row(Modifier.fillMaxWidth()) {
        listOf(Role.Desk, Role.Scout, Role.Keeper).forEach { role ->
            val held = service.roles.firstOrNull { it.role == role.id }
            Column(Modifier.weight(1f).clip(RoundedCornerShape(20.dp)).toggleable(held?.on == true, role = SemanticRole.Checkbox) { if (held?.locked == null) act.give(role.id, it) else act.locked(held.locked) }.semantics(mergeDescendants = true) { contentDescription = "${role.title}: ${service.title}" }.padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(44.dp), Alignment.Center) {
                    if (held?.on == true) Box(Modifier.size(30.dp).background(role.color, CircleShape), Alignment.Center) { Glyph(Paths.check, 18.dp, Color.White) }
                    else if (held?.locked == null) Box(Modifier.size(30.dp).border(2.dp, Pi.colors.switchOff, CircleShape)) else Glyph(Paths.lock, 18.dp, Pi.colors.soft)
                }
                Text(role.title, style = Type.label)
            }
        }
    }
    if (link.about.isNotBlank()) Soft(link.about)
    if (service.parts.isEmpty()) Text(if (link.problem != null) "Its tools show here once it answers." else "It has no tools.", Modifier.padding(top = 10.dp), style = Type.body, color = Pi.colors.soft)
    val unsaid = service.parts.filter { it.silent && it.group != "look" }
    if (unsaid.isNotEmpty()) Box(Modifier.padding(top = 10.dp)) { OnlyLook(service.title, unsaid.size == service.parts.size, false, true, act.onlyLooks, {}, null) }
    listOf("Look" to service.parts.filter { it.group == "look" }, "Change" to service.parts.filter { it.group != "look" }).forEach { (title, parts) ->
        if (parts.isEmpty()) return@forEach
        Heading(title, Modifier.padding(top = 14.dp))
        if (title == "Change") Soft("You see what Pi wants to do, and decide each time.")
        Column { parts.forEach { LinkedRow(it) { to -> act.set(it, to) }; HorizontalDivider(color = Pi.colors.line) } }
    }
    Heading("The connection", Modifier.padding(top = 14.dp))
    Column {
        TapRow("Test it now", act.test, detail = if (act.testing) "Asking…" else link.problem ?: link.okAt?.let { "It worked ${ago(it, System.currentTimeMillis())}" } ?: "Not tried yet", end = null)
        HorizontalDivider(color = Pi.colors.line)
        if (link.onMac) Soft("It is written in connections.json on your Mac, so its address and key are changed there.", Modifier.padding(vertical = 12.dp))
        else {
            TapRow(if (link.hasKey) "Put in a new key" else "Key and address", act.key, detail = link.host)
            HorizontalDivider(color = Pi.colors.line)
            TapRow("Remove", act.remove, detail = "You can undo it for a moment. Then its key is deleted too", end = null)
        }
    }
}
@Composable
private fun LinkedRow(part: ToolPart, set: (String) -> Unit) {
    // Three ways: it doesn't say what it does, so the owner may know better.
    if (part.can.size > 2 && part.group != "look") return PartRow(part, set)
    val on = part.set != "off"
    Row(Modifier.fillMaxWidth().toggleable(on, role = SemanticRole.Switch) { set(if (!it) "off" else if (part.group == "look") "yes" else "ask") }.semantics { contentDescription = part.title }.heightIn(min = 60.dp).padding(vertical = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Text(part.title, style = Type.row); if (part.detail.isNotBlank()) Soft(part.detail) }
        if (part.group == "look") SwitchMark(on) else Pill(if (on) "Asks" else "Off", on)
    }
}

/** A new key, or another address. The Mac tries it first. */
@Composable
fun RekeyPage(link: Linked?, name: String, save: suspend (url: String?, key: String, place: KeyPlace?) -> Got<Service>, notice: @Composable () -> Unit = {}, close: () -> Unit) {
    val scope = rememberCoroutineScope()
    var url by rememberSaveable(link?.url) { mutableStateOf(link?.url.orEmpty()) }
    var key by remember { mutableStateOf("") }
    var place by remember(link?.place) { mutableStateOf(link?.place ?: KeyPlace()) }
    var places by rememberSaveable { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var trouble by remember { mutableStateOf<String?>(null) }
    val moved = link != null && (url.trim() != link.url || place != link.place || key.isNotBlank())
    LinkPage(name, close, notice, {
        Soft(if (busy) "Your Mac is trying it…" else "The old one stays until the new one works.", Modifier.weight(1f))
        PiButton("Save", { busy = true; trouble = null; scope.launch {
            when (val got = save(url.takeIf { it.trim() != link?.url }, key, place.takeIf { it != link?.place })) { is Got.Not -> { trouble = got.why; if (got.code == "refused") places = true }; is Got.Here -> { key = ""; close() } }
            busy = false
        } }, look = Look.Decide, enabled = moved && !busy && place.whole)
    }) {
        if (link == null) { Soft("Asking your Mac…"); return@LinkPage }
        Column { KeyField(key, { key = it; trouble = null }, null, if (link.hasKey) "A new key" else "Key"); trouble?.let { Wrong(it) } }
        if (places) Places(place) { place = it } else PlaceRow(place) { places = true }
        AddressField(url) { url = it; trouble = null }
    }
}
