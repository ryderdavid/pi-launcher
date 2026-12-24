package com.ryderdavid.pilauncher.control

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.border
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role as SemanticRole
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.ryderdavid.pilauncher.ui.PageBack
import com.ryderdavid.pilauncher.ask.Answer
import com.ryderdavid.pilauncher.now.Callout
import com.ryderdavid.pilauncher.pi.Ability
import com.ryderdavid.pilauncher.pi.Always
import com.ryderdavid.pilauncher.pi.Connection
import com.ryderdavid.pilauncher.pi.EngineNow
import com.ryderdavid.pilauncher.pi.RoleOf
import com.ryderdavid.pilauncher.pi.Service
import com.ryderdavid.pilauncher.pi.Skill
import com.ryderdavid.pilauncher.pi.ToolPart
import com.ryderdavid.pilauncher.ui.Glyph
import com.ryderdavid.pilauncher.ui.Heading
import com.ryderdavid.pilauncher.ui.IconTap
import com.ryderdavid.pilauncher.ui.Ink
import com.ryderdavid.pilauncher.ui.Look
import com.ryderdavid.pilauncher.ui.PageHead
import com.ryderdavid.pilauncher.ui.Paths
import com.ryderdavid.pilauncher.ui.Pi
import com.ryderdavid.pilauncher.ui.PiButton
import com.ryderdavid.pilauncher.ui.Role
import com.ryderdavid.pilauncher.ui.RoleMark
import com.ryderdavid.pilauncher.ui.SwitchMark
import com.ryderdavid.pilauncher.ui.SwitchRow
import com.ryderdavid.pilauncher.ui.TapRow
import com.ryderdavid.pilauncher.ui.Type
import com.ryderdavid.pilauncher.ui.ago
import java.util.Locale

/** The five sides of what Pi is and may do. */
enum class Side(val title: String) { Pi("Pi"), Engine("Engine"), Tools("Tools"), Skills("Skills"), Widgets("Widgets") }

/** A page with the five tabs, which stay while the rest scrolls. */
@Composable
fun HubPage(title: String, at: Side, go: (Side) -> Unit, close: () -> Unit, head: @Composable RowScope.() -> Unit = {}, bottom: (@Composable () -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    PageBack(onBack = close)
    Box(Modifier.fillMaxSize().background(Pi.colors.page).windowInsetsPadding(WindowInsets.safeDrawing), Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 640.dp).fillMaxSize()) {
            PageHead(title, close, end = head)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).selectableGroup().padding(horizontal = 14.dp, vertical = 8.dp), Arrangement.spacedBy(2.dp)) {
                Side.entries.forEach { side ->
                    val on = side == at
                    val view = remember { BringIntoViewRequester() }
                    LaunchedEffect(on) { if (on) view.bringIntoView() }
                    Box(Modifier.bringIntoViewRequester(view).clip(RoundedCornerShape(24.dp)).background(if (on) Pi.colors.button else Color.Transparent).selectable(on, role = SemanticRole.Tab) { if (!on) go(side) }.heightIn(min = 48.dp).padding(horizontal = 14.dp), Alignment.Center) {
                        Text(side.title, style = Type.label, color = if (on) Pi.colors.onButton else Pi.colors.text, softWrap = false)
                    }
                }
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 24.dp), Arrangement.spacedBy(10.dp), content = content)
            if (bottom != null) Box(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) { bottom() }
        }
    }
}
@Composable
private fun Waiting(away: Boolean) = Text(if (away) "Your Mac can't be reached. This shows here when it is back." else "Asking your Mac…", style = Type.body, color = Pi.colors.soft)

// ---- Pi: the roles ----

@Immutable
class RolesActions(val turn: (RoleOf, Boolean) -> Unit = { _, _ -> }, val teach: () -> Unit = {}, val always: () -> Unit = {}, val ability: (Ability) -> Unit = {}, val phone: () -> Unit = {})

@Composable
fun RolesPage(roles: List<RoleOf>?, always: Always?, /** Drafts that are not kept yet, and what was kept. */ abilities: List<Ability>?, away: Boolean, time: Long, clock: (Long) -> String, go: (Side) -> Unit, act: RolesActions, bottom: (@Composable () -> Unit)? = null, close: () -> Unit) =
    HubPage("One Pi, three roles", Side.Pi, go, close, bottom = bottom) {
        if (roles == null) Waiting(away) else {
            roles.filter { it.name != Role.Pi.id }.forEach { RoleCard(it) { on -> act.turn(it, on) } }
            val next = always?.let { nextUp(it, time) }
            Tile(Paths.clock, "Always on", when { always == null -> null; always.paused != null -> "Everything is paused"; always.jobs.isEmpty() -> "Nothing yet"; next == null -> "Nothing in the next 24 hours"; else -> "Next: ${next.second.title}, ${clock(next.first)}" }, act.always)
            Tile(Paths.plus, "Teach it something new", null, act.teach)
            abilities?.takeIf { it.isNotEmpty() }?.let { all ->
                Heading("What you taught it", Modifier.padding(top = 8.dp))
                Column { all.forEach { TapRow(it.title ?: it.request, { act.ability(it) }, detail = standing(it), start = { RoleMark(Role.of(it.role), 32.dp) }) } }
            }
        }
        // Always there: without a Mac this is the way to connect one.
        Tile(Paths.phone, "This phone", "Alerts, quiet hours, voice and connection", act.phone)
    }
private fun standing(it: Ability) = when { it.status == "drafting" -> "Pi is working it out"; it.status == "failed" -> "It didn't work out"; it.status == "kept" && it.missing.isNotEmpty() -> "Needs a look. ${it.missing.first()}"; it.status == "kept" -> it.`when` ?: "Kept"; it.tried -> "Tried, not kept yet"; else -> "Not tried yet" }

@Composable
private fun Tile(icon: String, title: String, detail: String?, act: () -> Unit) = Row(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(Pi.colors.tile).clickable(role = SemanticRole.Button, onClick = act).heightIn(min = 64.dp).padding(start = 16.dp, end = 18.dp, top = 10.dp, bottom = 10.dp),
    Arrangement.spacedBy(13.dp), Alignment.CenterVertically,
) {
    Box(Modifier.size(40.dp).background(Pi.colors.button, CircleShape), Alignment.Center) { Glyph(icon, 21.dp, Pi.colors.onButton) }
    Column(Modifier.weight(1f)) { Text(title, style = Type.row); if (detail != null) Text(detail, style = Type.note, color = Pi.colors.soft) }
    Glyph(Paths.chevron, 18.dp, Pi.colors.soft)
}

@Composable
private fun RoleCard(role: RoleOf, turn: (Boolean) -> Unit) {
    val who = Role.of(role.name)
    CompositionLocalProvider(LocalContentColor provides if (role.on) Color.White else Pi.colors.text) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(if (role.on) who.color else Pi.colors.tile).toggleable(role.on, role = SemanticRole.Switch, onValueChange = turn).semantics { contentDescription = role.title }.padding(start = 16.dp, end = 14.dp, top = 11.dp, bottom = 13.dp)) {
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                RoleMark(who, 38.dp, Modifier.border(2.dp, Color.White, CircleShape))
                Column(Modifier.weight(1f)) {
                    Text(role.title, style = Type.heading)
                    Text(if (!role.on) "Off. Its jobs are paused" else when (role.jobs) { 0 -> "No standing jobs"; 1 -> "1 standing job"; else -> "${role.jobs} standing jobs" }, style = Type.note)
                }
                SwitchMark(role.on, Ink.ink)
            }
            Text(role.about, style = Type.body, modifier = Modifier.padding(top = 6.dp))
        }
    }
}

// ---- Tools ----

@Immutable
class ToolsActions(val open: (Service) -> Unit = {}, val give: (Service, String, Boolean) -> Unit = { _, _, _ -> }, /** Why a tick can't be changed. */ val locked: (String) -> Unit = {}, /** The one that is open beside this page. */ val shown: String? = null, /** Adds an MCP server or an API. */ val add: (() -> Unit)? = null)

/** A row that opens a page. The one whose page is already beside it stands out, and has nothing left to do. */
@Composable
fun Modifier.openable(shown: Boolean, open: () -> Unit) =
    if (shown) clip(RoundedCornerShape(16.dp)).background(Pi.colors.tile).semantics { selected = true } else clickable(role = SemanticRole.Button, onClick = open)

private fun iconOf(id: String) = when (id) { "mail" -> Paths.mail; "calendar" -> Paths.calendar; "house" -> Paths.bulb; "web" -> Paths.globe; "lists" -> Paths.queue; "jobs" -> Paths.clock; "mac" -> Paths.desk; else -> Paths.plug }

@Composable
fun ToolsPage(services: List<Service>?, away: Boolean, go: (Side) -> Unit, act: ToolsActions, bottom: (@Composable () -> Unit)? = null, close: () -> Unit) = HubPage("Tools", Side.Tools, go, close, head = { if (act.add != null && LocalDensity.current.fontScale <= 1.3f) PiButton("Add a connection", act.add, look = Look.Tile, icon = Paths.plus) }, bottom = bottom) {
    if (services == null) return@HubPage Waiting(away)
    val roles = listOf(Role.Desk, Role.Scout, Role.Keeper)
    val large = LocalDensity.current.fontScale > 1.3f
    // Beside the title there is no room for it then.
    if (large && act.add != null) PiButton("Add a connection", act.add, look = Look.Tile, icon = Paths.plus)
    Column {
        if (!large) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)); roles.forEach { Text(it.title, style = Type.tiny, color = Pi.colors.soft, softWrap = false, modifier = Modifier.widthIn(min = 52.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center) }
        }
        services.forEach { service ->
            val row: @Composable (Modifier) -> Unit = { m ->
                Row(m.openable(service.id == act.shown) { act.open(service) }.heightIn(min = 66.dp).padding(vertical = 8.dp), Arrangement.spacedBy(11.dp), Alignment.CenterVertically) {
                    Box(Modifier.size(44.dp).background(Pi.colors.tile, RoundedCornerShape(14.dp)), Alignment.Center) { Glyph(iconOf(service.id), 22.dp) }
                    Column(Modifier.weight(1f)) { Text(service.title, style = Type.row); Text(service.says, style = Type.note, color = if (service.problem != null) Pi.colors.bad else Pi.colors.soft) }
                }
            }
            val ticks: @Composable () -> Unit = {
                roles.forEach { role ->
                    val held = service.roles.firstOrNull { it.role == role.id }
                    val free = held?.locked == null && service.connected
                    Row(Modifier.clip(RoundedCornerShape(26.dp)).toggleable(held?.on == true, role = SemanticRole.Checkbox) { if (free) act.give(service, role.id, it) else act.locked(held?.locked ?: "${service.title} isn't connected on your Mac.") }
                        .semantics { contentDescription = "${role.title}: ${service.title}" }.heightIn(min = 52.dp).padding(end = if (large) 12.dp else 0.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(52.dp), Alignment.Center) {
                            if (held?.on == true) Box(Modifier.size(30.dp).background(role.color, CircleShape), Alignment.Center) { Glyph(Paths.check, 18.dp, Color.White) }
                            else if (free) Box(Modifier.size(30.dp).border(2.dp, Pi.colors.switchOff, CircleShape))
                            else Glyph(Paths.lock, 18.dp, Pi.colors.soft)
                        }
                        if (large) Text(role.title, style = Type.label)
                    }
                }
            }
            if (large) { row(Modifier.fillMaxWidth()); FlowRow { ticks() } } else Row(verticalAlignment = Alignment.CenterVertically) { row(Modifier.weight(1f)); ticks() }
            HorizontalDivider(color = Pi.colors.line)
        }
    }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Pi.colors.tile).padding(16.dp), Arrangement.spacedBy(3.dp)) {
        Text("Each role gets only what you tick", style = Type.row)
        Text("So whoever reads the web can never read your mail or open the front door.", style = Type.body, color = Pi.colors.soft)
    }
}

// ---- One service ----

@Immutable
class ServiceActions(
    val preset: (String) -> Unit = {}, val set: (ToolPart, String) -> Unit = { _, _ -> }, val give: (role: String, on: Boolean) -> Unit = { _, _ -> }, val locked: (String) -> Unit = {},
    /** For one the owner added. */ val test: () -> Unit = {}, val key: () -> Unit = {}, val remove: () -> Unit = {}, val onlyLooks: () -> Unit = {}, /** It is being tested now. */ val testing: Boolean = false,
)
internal val GROUPS = listOf("look" to "Look", "change" to "Change", "hard" to "Hard to undo")
private val SETS = listOf("yes" to "Yes", "ask" to "Ask", "off" to "Off")

@Composable
fun ServicePage(service: Service?, away: Boolean, act: ServiceActions, notice: @Composable () -> Unit = {}, close: () -> Unit) {
    PageBack(onBack = close)
    Column(Modifier.fillMaxSize().background(Pi.colors.page), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
            CompositionLocalProvider(LocalContentColor provides Color.White) {
                Column(Modifier.fillMaxWidth().background(Ink.night).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)), horizontalAlignment = Alignment.CenterHorizontally) {
                    Column(Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(bottom = 16.dp)) {
                        Row(Modifier.padding(start = 8.dp, end = 16.dp, top = 8.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                            IconTap(Paths.back, "Back", close, size = 24.dp)
                            Text(if (service == null) (if (away) "Your Mac can't be reached" else "Asking your Mac…") else if (!service.connected) "Not connected on your Mac" else service.problem ?: service.says, style = Type.label)
                        }
                        Text(service?.title.orEmpty(), style = Type.title, modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 6.dp).semantics { heading() })
                        // What only looks has nothing to set all at once.
                        if (service?.connection != null && service.parts.isNotEmpty()) Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp)) {
                            CompositionLocalProvider(LocalContentColor provides Pi.colors.text) { Segments("All of it", listOfNotNull("off" to "Off", ("look" to "Look only").takeIf { service.parts.any { it.group == "look" } }, ("ask" to "Ask first").takeIf { service.parts.any { it.group != "look" } }), service.preset, act.preset, named = false) }
                        } else if (service?.parts?.any { it.group != "look" && it.can.size > 1 } == true) Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp)) {
                            CompositionLocalProvider(LocalContentColor provides Pi.colors.text) { Segments("All of it", MAY, service.preset, act.preset, named = false) }
                        }
                    }
                }
            }
            if (service != null) Column(Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), Arrangement.spacedBy(6.dp)) {
                if (service.connection != null) { LinkedParts(service, service.connection, act); return@Column }
                if (service.parts.isEmpty()) Text(if (service.connected) "Asking your Mac…" else "Connect it on your Mac first.", style = Type.body, color = Pi.colors.soft)
                GROUPS.forEach { (id, name) ->
                    val parts = service.parts.filter { it.group == id }
                    if (parts.isNotEmpty()) { Heading(name, Modifier.padding(top = 10.dp)); parts.forEach { PartRow(it) { to -> act.set(it, to) }; HorizontalDivider(color = Pi.colors.line) } }
                }
            }
        }
        Box(Modifier.widthIn(max = 640.dp).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)).padding(horizontal = 16.dp)) { notice() }
    }
}

@Composable
internal fun PartRow(part: ToolPart, set: (String) -> Unit) = Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), Arrangement.spacedBy(8.dp)) {
    val words: @Composable (Modifier) -> Unit = { m ->
        Column(m) {
            Text(part.title, style = Type.row)
            val more = listOfNotNull(part.detail.ifEmpty { null }, part.fixed?.takeIf { it != part.detail }).joinToString(". ")
            if (more.isNotEmpty()) Text(more, style = Type.note, color = Pi.colors.soft)
        }
    }
    if (part.can.isEmpty()) Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        words(Modifier.weight(1f))
        // Nothing to pick: this one always asks, so it says how.
        Row(Modifier.clip(RoundedCornerShape(18.dp)).background(if (part.set == "off") Pi.colors.tile else Ink.decide).padding(horizontal = 12.dp, vertical = 8.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
            val ink = if (part.set == "off") Pi.colors.text else Ink.ink
            if (part.fingerprint && part.set != "off") Glyph(Paths.lock, 16.dp, ink)
            Text(if (part.set == "off") "Off" else if (part.fingerprint) "Fingerprint" else "Asks", style = Type.label, color = ink)
        }
    } else {
        words(Modifier.fillMaxWidth())
        Box(Modifier.clip(RoundedCornerShape(24.dp)).background(Pi.colors.tile).padding(3.dp)) {
            Segments(part.title, SETS.filter { it.first in part.can }, part.set, set, Modifier.semantics { contentDescription = part.title }, named = false) { if (it == "ask") Ink.decide to Ink.ink else if (it == "off") Pi.colors.switchOff to (if (Pi.colors.dark) Ink.ink else Color.White) else Pi.colors.button to Pi.colors.onButton }
        }
    }
}

// ---- Skills ----

@Immutable
class SkillActions(val open: (Skill) -> Unit = {}, val turn: (Skill, Boolean) -> Unit = { _, _ -> }, val run: (Skill) -> Unit = {}, val job: (String) -> Unit = {})

@Composable
fun SkillsPage(skills: List<Skill>?, away: Boolean, go: (Side) -> Unit, act: SkillActions, bottom: (@Composable () -> Unit)? = null, /** The one that is open at first. */ at: String? = null, close: () -> Unit) = HubPage("Skills", Side.Skills, go, close, bottom = bottom) {
    if (skills == null) return@HubPage Waiting(away)
    var open by rememberSaveable { mutableStateOf(at) }
    if (skills.isEmpty()) Text("No skills yet. A skill is a recipe Pi follows: it makes one when you teach it something new.", style = Type.body, color = Pi.colors.soft)
    skills.forEach { skill -> SkillCard(skill, open == skill.id, { open = if (open == skill.id) null else skill.id; if (open == skill.id) act.open(skill) }, act) }
    Text("Kept on your Mac, in Pi's own folder. Read any skill you didn't write before turning it on.", style = Type.note, color = Pi.colors.soft, modifier = Modifier.padding(top = 4.dp))
}

@Composable
private fun SkillCard(skill: Skill, open: Boolean, toggle: () -> Unit, act: SkillActions) = CompositionLocalProvider(LocalContentColor provides if (open) Color.White else Pi.colors.text) {
    val who = Role.of(skill.role)
    var reading by rememberSaveable(skill.id) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(if (open) (if (who == Role.Pi) Ink.night else who.color) else Pi.colors.tile).padding(start = 16.dp, end = 10.dp, bottom = if (open) 14.dp else 0.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            Column(Modifier.weight(1f).clickable(onClickLabel = if (open) "Close" else "Open", role = SemanticRole.Button, onClick = toggle).heightIn(min = 64.dp).padding(vertical = 11.dp), Arrangement.Center) {
                Text(skill.title, style = Type.row)
                Text(if (skill.unread) "New. Read it before turning it on" else skill.`when`, style = Type.note)
            }
            Box(Modifier.size(52.dp, 48.dp).toggleable(skill.on, role = SemanticRole.Switch) { if (skill.unread && !open) toggle() else act.turn(skill, it) }.semantics { contentDescription = skill.title }, Alignment.Center) { SwitchMark(skill.on, if (open) Ink.ink else Pi.colors.button) }
        }
        if (open) Column(Modifier.padding(end = 6.dp), Arrangement.spacedBy(10.dp)) {
            Text(skill.about, style = Type.body)
            if (skill.uses.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { skill.uses.forEach { Text(it, style = Type.tiny, modifier = Modifier.border(1.dp, LocalContentColor.current, RoundedCornerShape(14.dp)).padding(horizontal = 11.dp, vertical = 5.dp)) } }
            // One from a file is shown in full at once: reading it is the point.
            if (skill.text != null && (reading || skill.from == "file")) Text(skill.text, style = Type.body, modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color(0x33000000)).padding(14.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PiButton("Run it now", { act.run(skill) }, look = Look.Decide, enabled = skill.on)
                if (skill.job != null) PiButton("Change when", { act.job(skill.job) }, look = Look.Outline)
                if (skill.text != null && !reading && skill.from != "file") PiButton("Read it", { reading = true }, look = Look.Quiet)
            }
        }
    }
}

// ---- Engine ----

@Immutable
class EngineActions(val check: () -> Unit = {}, val fix: (Connection) -> Unit = {}, val backup: (Boolean) -> Unit = {})
private val PURPLE = Color(0xFF64479A)

@Composable
fun EnginePage(engine: EngineNow?, away: Boolean, time: Long, go: (Side) -> Unit, act: EngineActions, bottom: (@Composable () -> Unit)? = null, close: () -> Unit) = HubPage("Engine", Side.Engine, go, close, bottom = bottom, head = { if (engine != null) PiButton("Check now", act.check, look = Look.Quiet) }) {
    if (engine == null) return@HubPage Waiting(away)
    CompositionLocalProvider(LocalContentColor provides Color.White) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(if (away) Color(0xFF4A5C69) else PURPLE).padding(18.dp)) {
            Text(if (away) "Your Mac can't be reached" else "Your Mac is ready", style = Type.heading, modifier = Modifier.semantics { heading() })
            Text(if (away) "This is how it was before." else "Pi is awake, with ${when (engine.running) { 0 -> "nothing running"; 1 -> "one job running"; else -> "${engine.running} jobs running" }}.", style = Type.body)
            if (engine.ms != null && !away) { Text("${engine.ms} ms", style = Type.clock.copy(fontSize = Type.clock.fontSize * .77f), modifier = Modifier.padding(top = 20.dp)); Text("to your Mac and back", style = Type.note) }
        }
    }
    if (engine.handsOff) Callout("Pi may only look for now. To let it change things, run \"pi-launcher hands-off off\" on your Mac.")
    val bad = engine.connections.filter { it.state == "expired" || it.state == "away" }
    bad.forEach { Broken(it, time) { act.fix(it) } }
    Heading("Connections", Modifier.padding(top = 8.dp))
    Column { engine.connections.filter { it !in bad }.forEach { TwoWords(it.title, if (it.state == "ok") "Works" + (it.okAt?.let { at -> ", ${ago(at, time)}" } ?: "") else "Not used yet") } }
    Heading("Who thinks about what", Modifier.padding(top = 8.dp))
    Column {
        engine.work.forEach { work ->
            Column(Modifier.fillMaxWidth().padding(vertical = 9.dp)) {
                Text(work.title, style = Type.row)
                Text(work.detail, style = Type.note, color = Pi.colors.soft)
                val first = work.models.firstOrNull { it.on }
                if (first != null) Text(first.name + (if (first.free) ", on your Mac" else "") + (work.models.filter { it.on }.drop(1).firstOrNull()?.let { if (it.name == first.name) ", by two routes" else ". Then ${it.name}" } ?: ""), style = Type.label, modifier = Modifier.padding(top = 2.dp))
            }
            HorizontalDivider(color = Pi.colors.line)
        }
    }
    SwitchRow("Use another model when the first is busy", engine.backup, act.backup, detail = "Counts toward the same daily limit")
    TwoWords("Spent today", "${money(engine.spentToday)} of ${money(engine.dailyCap)}")
    if (engine.keys.isNotEmpty()) {
        Column(Modifier.padding(top = 8.dp)) { Heading("Keys"); Text("Kept on your Mac. They are never shown.", style = Type.note, color = Pi.colors.soft) }
        Column { engine.keys.forEach { TwoWords(it.name, it.lastUsed?.let { at -> "Used ${ago(at, time)}" } ?: "Not used yet") } }
    }
    Text("Pi's service ${engine.version}", style = Type.note, color = Pi.colors.soft)
}
private fun money(cost: Double) = "$" + "%.2f".format(Locale.US, cost)

@Composable
private fun TwoWords(name: String, value: String) = FlowRow(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(vertical = 8.dp), Arrangement.SpaceBetween, Arrangement.Center, itemVerticalAlignment = Alignment.CenterVertically) { Text(name, style = Type.row, modifier = Modifier.padding(end = 12.dp)); Text(value, style = Type.note, color = Pi.colors.soft) }

/** What is wrong, since when, and the one thing that fixes it. */
@Composable
fun Broken(it: Connection, time: Long, fix: () -> Unit) = CompositionLocalProvider(LocalContentColor provides Ink.ink) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Ink.decide).padding(16.dp), Arrangement.spacedBy(4.dp)) {
        Text(it.problem ?: "${it.title} doesn't work", style = Type.row)
        if (it.okAt != null) Text("It last worked ${ago(it.okAt, time)}.", style = Type.note)
        it.fix?.let { f -> PiButton(f.label, fix, Modifier.padding(top = 6.dp, bottom = 4.dp)); if (f.then.isNotEmpty()) Text(f.then, style = Type.body) }
    }
}
