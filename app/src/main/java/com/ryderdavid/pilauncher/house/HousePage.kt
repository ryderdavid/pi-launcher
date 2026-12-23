package com.ryderdavid.pilauncher.house

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ryderdavid.pilauncher.pi.Evening
import com.ryderdavid.pilauncher.pi.HouseNow
import com.ryderdavid.pilauncher.pi.HouseRoom
import com.ryderdavid.pilauncher.pi.Kind
import com.ryderdavid.pilauncher.pi.MOVING
import com.ryderdavid.pilauncher.pi.Reach
import com.ryderdavid.pilauncher.pi.Thing
import com.ryderdavid.pilauncher.ui.Gap
import com.ryderdavid.pilauncher.ui.Glyph
import com.ryderdavid.pilauncher.ui.IconTap
import com.ryderdavid.pilauncher.ui.Ink
import com.ryderdavid.pilauncher.ui.PageHead
import com.ryderdavid.pilauncher.ui.Look
import com.ryderdavid.pilauncher.ui.Paths
import com.ryderdavid.pilauncher.ui.PiButton
import com.ryderdavid.pilauncher.ui.Pi
import com.ryderdavid.pilauncher.ui.RoleMark
import com.ryderdavid.pilauncher.ui.SwitchRow
import com.ryderdavid.pilauncher.ui.Type
import com.ryderdavid.pilauncher.ui.ago
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

@Immutable
class HouseActions(
    val flipRoom: (HouseRoom) -> Unit = {}, val flip: (Thing) -> Unit = {}, val dim: (Thing, Int) -> Unit = { _, _ -> }, val run: (Thing) -> Unit = {}, val heat: (Thing, Double) -> Unit = { _, _ -> },
    /** Locks or closes at once. */ val shut: (Thing) -> Unit = {}, /** Unlocks or opens, after a fingerprint. */ val open: (Thing) -> Unit = {}, val blind: (Thing, Boolean) -> Unit = { _, _ -> },
    val room: (HouseRoom) -> Unit = {}, val tonight: () -> Unit = {}, /** Adds a widget. */ val add: (() -> Unit)? = null, val connect: (() -> Unit)? = null,
)

internal val OFF = Color(0xFF22435F)
internal val CHIP = Color(0xFF2A4D6C)
internal val SOFT = Color(0xFFC6D3DC)

/** What is worth knowing first: how many lights are on, and whether it is locked up. */
fun summary(house: HouseNow): String {
    val lights = house.things.values.count { it.kind == Kind.Light && !it.group && it.answers && house.shown(it.id)?.on == true }
    val shuts = house.of(Kind.Lock).filter { !it.on } + house.of(Kind.Door).filter { it.on }
    val open = shuts.map { "${it.name} ${if (it.kind == Kind.Lock) "unlocked" else "open"}" } + house.of(Kind.Sensor).filter { it.sort in setOf("door", "window", "garage_door") && it.state == "on" }.map { "${it.name} open" }
    val first = when (lights) { 0 -> "All lights off"; 1 -> "1 light on"; else -> "$lights lights on" }
    return when {
        open.size > 1 -> "$first, ${open.size} open"
        open.isNotEmpty() -> "$first, ${open[0]}"
        house.of(Kind.Lock).isNotEmpty() -> "$first, locked up"
        else -> first
    }
}

/** The rooms that have something to switch, floor by floor. */
fun roomsWithLights(house: HouseNow) = house.rooms.filter { house.lights(it.id).isNotEmpty() }

/** Everything about the house in one column, on the night. [widgets] are the owner's own, below it. */
@Composable
fun HouseList(house: HouseNow, evening: Evening?, time: Long, clock: (Long) -> String, act: HouseActions, modifier: Modifier = Modifier, /** There is no widget yet. */ empty: Boolean = false, widgets: @Composable ColumnScope.() -> Unit = {}) = Column(modifier.fillMaxWidth().padding(horizontal = 16.dp), Arrangement.spacedBy(10.dp)) {
    val none = house.reach == Reach.None
    val nothing = none && empty
    Row(Modifier.fillMaxWidth().padding(start = 6.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(if (none) "Your widgets" else if (house.things.isEmpty()) "Your house" else if (house.reach == Reach.Coming) "Looking at your house…" else summary(house), style = Type.title, modifier = Modifier.weight(1f).semantics { heading() })
        act.add?.let { IconTap(Paths.plus, "Add a widget", it, back = CHIP) }
    }
    if (!none) {
        Standing(house, time)
        if (house.things.isNotEmpty()) {
            Scenes(house, act)
            Tiles(house, act)
            house.of(Kind.Heat).forEach { Heat(it, house, act) }
            Next(evening, time, clock, act)
        }
    }
    widgets()
    if (nothing) act.add?.let { add ->
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(OFF).padding(18.dp), Arrangement.spacedBy(12.dp)) {
            Text("What do you look at every day?", style = Type.row)
            Text("Put it here: a widget from one of your apps, or a question that Pi keeps answered.", style = Type.body, color = SOFT)
            PiButton("Add a widget", add, look = Look.Decide)
        }
    }
    if (none) act.connect?.let { connect ->
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(OFF).clickable(role = Role.Button, onClick = connect).padding(18.dp), Arrangement.spacedBy(4.dp)) {
            Text("Your lights and locks can live here", style = Type.row)
            Text("Connect Home Assistant on your Mac, and they show up by themselves.", style = Type.note, color = SOFT)
        }
    }
}

/** Says when what is shown isn't from now. */
@Composable
private fun Standing(house: HouseNow, time: Long) {
    val old = house.seen?.let { "This is how it was ${ago(it, time)}." }
    // Most of the time it is there at once. A line that comes and goes would move everything below it, just as a finger comes down.
    var late by remember(house.reach) { mutableStateOf(false) }
    LaunchedEffect(house.reach) { delay(3_000); late = true }
    val text = when {
        house.live && house.lookOnly -> "Look only: nothing here changes the house yet."
        house.live -> return
        house.reach == Reach.Refused -> "Home Assistant no longer accepts this phone's key. Put a new one on your Mac."
        house.reach == Reach.Coming -> if (house.things.isEmpty()) "Looking at your house…" else if (late && old != null) old else return
        else -> "Your house can't be reached. ${old ?: "Check that Tailscale is on."}"
    }
    Text(text, style = Type.body, color = SOFT, modifier = Modifier.padding(horizontal = 6.dp).semantics { liveRegion = LiveRegionMode.Polite })
}

@Composable
private fun Scenes(house: HouseNow, act: HouseActions) {
    val scenes = house.of(Kind.Scene)
    if (scenes.isEmpty()) return
    val wide = scenes.size > 3
    Row(Modifier.fillMaxWidth().then(if (wide) Modifier.horizontalScroll(rememberScrollState()) else Modifier).semantics { contentDescription = "Scenes" }, Arrangement.spacedBy(8.dp)) {
        scenes.forEach { scene ->
            Box((if (wide) Modifier else Modifier.weight(1f)).clip(RoundedCornerShape(24.dp)).background(CHIP).then(if (house.live) Modifier.clickable(role = Role.Button) { act.run(scene) } else Modifier.alpha(if (house.reach == Reach.Coming) 1f else .6f)).heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 10.dp), Alignment.Center) { Text(scene.name, style = Type.label, textAlign = TextAlign.Center) }
        }
    }
}

@Composable
private fun Tiles(house: HouseNow, act: HouseActions) {
    val tiles: List<@Composable RowScope.() -> Unit> = roomsWithLights(house).map<HouseRoom, @Composable RowScope.() -> Unit> { room -> { RoomTile(room, house, act) } } + (house.of(Kind.Lock) + house.of(Kind.Door)).map { door -> { DoorTile(door, house, act) } }
    // Large text needs the whole width.
    val across = if (LocalDensity.current.fontScale > 1.4f) 1 else 2
    tiles.chunked(across).forEach { two -> Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), Arrangement.spacedBy(10.dp)) { two.forEach { it() }; if (two.size < across) Box(Modifier.weight(1f)) } }
}

/** How a room's lights are, in a word. */
fun lightsSay(lights: List<Thing>): String {
    val on = lights.filter { it.on }
    val bright = on.mapNotNull { it.bright }
    return when {
        on.isEmpty() -> "Off"
        bright.size == on.size -> "${bright.average().roundToInt()}%"
        on.size == lights.size || lights.size == 1 -> "On"
        else -> "${on.size} on"
    }
}

@Composable
private fun RowScope.RoomTile(room: HouseRoom, house: HouseNow, act: HouseActions) {
    val lights = house.lights(room.id)
    val on = lights.any { it.on }
    Tile(room.name, Paths.bulb, lightsSay(lights), on, house.live, { act.flipRoom(room) }, Modifier.weight(1f), if (on) Color.White else OFF, more = { act.room(room) }, faded = house.old)
}

fun doorSay(thing: Thing, waiting: Boolean): String = when {
    thing.state == "jammed" -> "Jammed"
    thing.state in MOVING -> thing.state.replaceFirstChar(Char::uppercase) + "…"
    waiting -> "One moment…"
    thing.kind == Kind.Lock -> if (thing.on) "Locked" else "Unlocked"
    else -> if (thing.on) "Open" else "Closed"
}

@Composable
private fun RowScope.DoorTile(thing: Thing, house: HouseNow, act: HouseActions) {
    val shut = if (thing.kind == Kind.Lock) thing.on else !thing.on
    val moving = house.moving(thing.id)
    val does = if (thing.kind == Kind.Lock) (if (shut) "Unlock with your fingerprint" else "Lock") else if (shut) "Open with your fingerprint" else "Close"
    Tile(thing.name, if (thing.kind == Kind.Lock) Paths.lock else Paths.door, doorSay(thing, thing.id in house.wants), null, house.live && !moving, { if (shut) act.open(thing) else act.shut(thing) }, Modifier.weight(1f), if (shut) Color.White else Ink.warm, does = does, faded = house.old)
}

/** [on] is null for something that isn't a switch, such as a lock. While the house can't be reached it only shows. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun Tile(name: String, icon: String, value: String, on: Boolean?, live: Boolean, tap: () -> Unit, modifier: Modifier, color: Color, does: String? = null, more: (() -> Unit)? = null, faded: Boolean = false) {
    val back by animateColorAsState(color, label = "tile")
    val ink = if (color == OFF) Color.White else Ink.ink
    val haptics = LocalHapticFeedback.current
    CompositionLocalProvider(LocalContentColor provides ink) {
        Box(modifier.fillMaxHeight().clip(RoundedCornerShape(26.dp)).background(back).alpha(if (faded) .72f else 1f)) {
            Column(
                Modifier.fillMaxSize().then(
                    if (live) Modifier.combinedClickable(role = if (on == null) Role.Button else Role.Switch, onClickLabel = does, onLongClickLabel = more?.let { "Open $name" }, onLongClick = more) { haptics.performHapticFeedback(if (on == true) HapticFeedbackType.ToggleOff else HapticFeedbackType.ToggleOn); tap() }.semantics { stateDescription = value; if (on != null) toggleableState = if (on) ToggleableState.On else ToggleableState.Off }
                    else Modifier.semantics(mergeDescendants = true) { stateDescription = value },
                ).heightIn(min = 94.dp).padding(start = 16.dp, end = 16.dp, top = 15.dp, bottom = 14.dp), Arrangement.SpaceBetween,
            ) {
                Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), Arrangement.spacedBy(8.dp)) { Glyph(icon, 26.dp); Text(value, style = Type.label, modifier = Modifier.weight(1f), textAlign = TextAlign.End) }
                Text(name, style = Type.row, modifier = Modifier.padding(end = if (more != null) 30.dp else 0.dp))
            }
            if (more != null) IconTap(Paths.chevron, "Open $name", more, Modifier.align(Alignment.BottomEnd), size = 18.dp)
        }
    }
}

internal fun degrees(n: Double?) = n?.let { if (it % 1.0 == 0.0) "${it.toInt()}°" else "$it°" } ?: "–"

@Composable
internal fun Heat(thing: Thing, house: HouseNow, act: HouseActions) = CompositionLocalProvider(LocalContentColor provides Ink.ink) {
    val doing = when (thing.doing) { "heating" -> "warming"; "cooling" -> "cooling"; "idle" -> "resting"; else -> if (thing.on) null else "off" }
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(Ink.warm).alpha(if (house.old) .8f else 1f).padding(start = 18.dp, end = 14.dp, top = 14.dp, bottom = 14.dp).heightIn(min = Gap.touch), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(thing.name, style = Type.row)
            Text(listOfNotNull(thing.warm?.let { "Now ${degrees(it)}" }, doing).joinToString(", "), style = Type.note, modifier = Modifier.padding(top = 2.dp))
        }
        val goal = thing.goal
        if (goal != null && thing.on) {
            if (house.live) IconTap(Paths.minus, "Cooler, ${thing.name}", { act.heat(thing, goal - thing.step) }, back = Color.White)
            Text(degrees(goal), style = Type.title.copy(fontSize = 34.sp, fontWeight = FontWeight(600)), textAlign = TextAlign.Center, softWrap = false, modifier = Modifier.widthIn(min = 70.dp).semantics { contentDescription = "Set to ${degrees(goal)}" })
            if (house.live) IconTap(Paths.plus, "Warmer, ${thing.name}", { act.heat(thing, goal + thing.step) }, back = Color.White)
        }
    }
}

/** The next thing the house does by itself. */
@Composable
private fun Next(evening: Evening?, time: Long, clock: (Long) -> String, act: HouseActions) {
    val next = evening?.planned?.firstOrNull { it.at > time } ?: return
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).clickable(onClickLabel = "See tonight", role = Role.Button, onClick = act.tonight).heightIn(min = 56.dp).padding(horizontal = 6.dp, vertical = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        PlannedMark(next.from)
        Text("${clock(next.at)}: ${next.title}${if (next.maybe) ", if it applies" else ""}", style = Type.body, modifier = Modifier.weight(1f))
        Glyph(Paths.chevron, 20.dp)
    }
}

/** Keeper's own mark for what Pi does, and a clock for the house's own automations. */
@Composable
internal fun PlannedMark(from: String) = if (from == "pi") RoleMark(com.ryderdavid.pilauncher.ui.Role.Keeper, 32.dp) else Box(Modifier.size(32.dp).background(Color(0xFF3F7499), CircleShape), Alignment.Center) { Glyph(Paths.clock, 20.dp, Color.White) }

/** Everything in one room, one by one. */
@Composable
fun RoomPage(room: HouseRoom, house: HouseNow, time: Long, act: HouseActions, close: () -> Unit, foot: @Composable () -> Unit = {}) {
    androidx.activity.compose.BackHandler(onBack = close)
    val here = house.things.values.filter { it.room == room.id }.mapNotNull { house.shown(it.id) }.sortedBy { it.name }
    Box(Modifier.fillMaxSize().background(Pi.colors.page).windowInsetsPadding(androidx.compose.foundation.layout.WindowInsets.safeDrawing), Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 640.dp).fillMaxSize()) {
            PageHead(room.name, close)
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp)) {
                if (!house.live) Text("Your house can't be reached. ${house.seen?.let { "This is how it was ${ago(it, time)}." }.orEmpty()}", style = Type.body, color = Pi.colors.soft, modifier = Modifier.padding(bottom = 8.dp))
                here.filter { it.kind == Kind.Light && !it.group }.forEach { LightRow(it, house, act) }
                here.filter { it.kind == Kind.Switch || it.kind == Kind.Fan }.forEach { t -> if (house.live && t.answers) SwitchRow(t.name, t.on, { act.flip(t) }, start = { Glyph(if (t.kind == Kind.Fan) Paths.fan else Paths.plug, 22.dp) }) else Fact(t.name, if (!t.answers) "Not answering" else if (t.on) "On" else "Off", if (t.kind == Kind.Fan) Paths.fan else Paths.plug) }
                here.filter { it.kind == Kind.Lock || it.kind == Kind.Door || it.kind == Kind.Blind }.forEach { DoorRow(it, house, act) }
                val heats = here.filter { it.kind == Kind.Heat && it.answers }
                if (heats.isNotEmpty()) Column(Modifier.padding(vertical = 8.dp), Arrangement.spacedBy(8.dp)) { heats.forEach { Heat(it, house, act) } }
                here.filter { it.kind == Kind.Sensor && it.answers }.forEach { Fact(it.name, reading(it), if (it.sort == "humidity" || it.sort == "moisture") Paths.drop else if (it.sort == "temperature") Paths.temperature else if (it.sort == "power") Paths.plug else Paths.door) }
                if (here.isEmpty()) Text("There is nothing in this room to show.", style = Type.body)
            }
            foot()
        }
    }
}

/** What a sensor says, in words where it has any. */
fun reading(t: Thing): String = when (t.sort) {
    "door", "window", "garage_door", "opening" -> if (t.state == "on") "Open" else "Closed"
    "motion", "presence", "occupancy" -> if (t.state == "on") "Someone is there" else "Nobody"
    "moisture" -> if (t.state == "on") "Wet" else if (t.state == "off") "Dry" else "${t.state}${t.unit.orEmpty()}"
    "smoke", "gas", "carbon_monoxide" -> if (t.state == "on") "Alarm" else if (t.state == "off") "Fine" else "${t.state} ${t.unit.orEmpty()}".trim()
    else -> t.state.toDoubleOrNull()?.let { if (it % 1.0 == 0.0 || abs1(it) >= 100) it.roundToInt().toString() else "${(it * 10).roundToInt() / 10.0}" }.let { n -> "${n ?: t.state}${if (t.unit == "%" || t.unit?.startsWith("°") == true) t.unit else t.unit?.let { " $it" }.orEmpty()}" }
}
private fun abs1(n: Double) = if (n < 0) -n else n

@Composable
private fun LightRow(light: Thing, house: HouseNow, act: HouseActions) {
    if (!light.answers || !house.live) return Fact(light.name, if (!light.answers) "Not answering" else lightsSay(listOf(light)), Paths.bulb)
    Column(Modifier.fillMaxWidth()) {
        SwitchRow(light.name, light.on, { act.flip(light) }, detail = if (light.on && light.bright != null) "${light.bright}%" else null, start = { Glyph(Paths.bulb, 22.dp) })
        if (light.dims && light.on) {
            var held by remember { mutableStateOf(false) }
            var at by remember { mutableFloatStateOf(0f) }
            Slider(
                if (held) at else (light.bright ?: 100).toFloat(), { held = true; at = it }, Modifier.fillMaxWidth().padding(start = 34.dp).semantics { contentDescription = "How bright, ${light.name}" }, valueRange = 1f..100f,
                onValueChangeFinished = { held = false; act.dim(light, at.roundToInt()) }, colors = SliderDefaults.colors(thumbColor = Pi.colors.button, activeTrackColor = Pi.colors.button, inactiveTrackColor = Pi.colors.tile),
            )
        }
    }
}

@Composable
private fun DoorRow(t: Thing, house: HouseNow, act: HouseActions) {
    val shut = if (t.kind == Kind.Lock) t.on else !t.on
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(vertical = 6.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Glyph(if (t.kind == Kind.Lock) Paths.lock else Paths.door, 22.dp)
        Column(Modifier.weight(1f)) { Text(t.name, style = Type.row); Text(if (!t.answers) "Not answering" else doorSay(t, t.id in house.wants), style = Type.note, color = Pi.colors.soft) }
        if (house.live && t.answers) PiButton(
            if (t.kind == Kind.Lock) (if (shut) "Unlock" else "Lock") else if (shut) "Open" else "Close",
            { if (t.kind == Kind.Blind) act.blind(t, shut) else if (shut) act.open(t) else act.shut(t) }, look = Look.Tile, enabled = !house.moving(t.id),
        )
    }
}

@Composable
private fun Fact(name: String, value: String, icon: String) = Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(vertical = 8.dp).semantics(mergeDescendants = true) {}, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
    Glyph(icon, 22.dp)
    Text(name, style = Type.row, modifier = Modifier.weight(1f))
    Text(value, style = Type.body, color = Pi.colors.soft, textAlign = TextAlign.End)
}
