package com.ryderdavid.pilauncher.house

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.layout.size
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.ryderdavid.pilauncher.pi.Evening
import com.ryderdavid.pilauncher.pi.HouseNow
import com.ryderdavid.pilauncher.pi.HouseRoom
import com.ryderdavid.pilauncher.pi.Kind
import com.ryderdavid.pilauncher.pi.Planned
import com.ryderdavid.pilauncher.pi.Spot
import com.ryderdavid.pilauncher.pi.Thing
import com.ryderdavid.pilauncher.ui.Glyph
import com.ryderdavid.pilauncher.ui.IconTap
import com.ryderdavid.pilauncher.ui.Ink
import com.ryderdavid.pilauncher.ui.Paths
import com.ryderdavid.pilauncher.ui.Type

/** How the house will be at a moment, if everything goes as planned. It is worked out here and sent nowhere. */
fun houseAt(house: HouseNow, evening: Evening?, moment: Long): HouseNow {
    val things = HashMap(house.things.mapValues { (id, _) -> house.shown(id)!! })
    evening?.planned.orEmpty().filter { it.at <= moment }.sortedBy { it.at }.flatMap { it.changes }.forEach { change ->
        val was = things[change.id] ?: return@forEach
        things[change.id] = was.copy(state = change.state ?: was.state, bright = if (change.state == "off") null else change.brightness ?: was.bright ?: 100.takeIf { was.dims && change.state == "on" }, goal = change.temperature ?: was.goal, doing = if (change.temperature != null) null else was.doing)
    }
    return house.copy(things = things, wants = emptyMap())
}

/**
 * The rooms, and a slider that shows how they will be later tonight. Now is live, and a tap there switches a room. Any later
 * moment is a picture: a tap in it goes back to now and switches nothing.
 */
@Composable
fun Tonight(house: HouseNow, evening: Evening?, time: Long, clock: (Long) -> String, act: HouseActions, modifier: Modifier = Modifier, /** Null where it is home, on the open phone. */ close: (() -> Unit)? = null, foot: @Composable () -> Unit = {}) {
    if (close != null) BackHandler(onBack = close)
    // How far through the night, so it stays where it is while time goes on.
    var share by rememberSaveable { mutableFloatStateOf(0f) }
    val to = evening?.to?.takeIf { it > time } ?: (time + 12 * 3_600_000)
    val moment = if (share == 0f) time else time + ((to - time) * share).toLong()
    val later = share > 0f
    val shown = if (later) houseAt(house, evening, moment) else house
    val coming = evening?.planned.orEmpty().filter { it.at > time && it.at < to }
    val now = coming.lastOrNull { it.at <= moment }.takeIf { later }
    val hour = java.time.Instant.ofEpochMilli(moment).atZone(java.time.ZoneId.systemDefault()).hour
    val sky by animateColorAsState(if (hour in 6..8) Color(0xFF2F5E80) else if (hour >= 21 || hour < 6) Ink.deepNight else Ink.night, label = "sky")
    CompositionLocalProvider(LocalContentColor provides Color.White) {
        Column(modifier.fillMaxSize().background(sky).windowInsetsPadding(WindowInsets.safeDrawing).padding(start = 16.dp, end = 12.dp, bottom = 10.dp)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(top = 8.dp), Arrangement.spacedBy(if (close != null) 6.dp else 12.dp), Alignment.CenterVertically) {
                if (close != null) IconTap(Paths.back, "Back", close)
                Text(if (later) clock(moment) else "Now", style = Type.title, softWrap = false, modifier = Modifier.semantics { heading() })
                if (now != null) PlannedMark(now.from)
                Text(if (!later) (if (!house.live) "Your house can't be reached" else "Tap a room to switch it") else now?.let { it.title + if (it.maybe) ", if it applies" else "" } ?: "Nothing changes yet", style = Type.label, modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite })
            }
            val tap = { room: HouseRoom -> if (later) share = 0f else act.flipRoom(room) }
            if (house.plan.isEmpty()) Grid(shown, later, tap, act, Modifier.weight(1f)) else Plan(shown, later, tap, Modifier.weight(1f))
            Night(coming, share, time, to, clock) { share = it }
            foot()
        }
    }
}

private fun warmth(house: HouseNow, room: String) = house.things.values.firstOrNull { it.room == room && it.kind == Kind.Heat && it.answers }?.goal?.let { "${it.toInt()}°" }
private fun drawn(house: HouseNow) = house.rooms.filter { r -> house.things.values.any { it.room == r.id && it.answers && it.kind in setOf(Kind.Light, Kind.Lock, Kind.Door, Kind.Heat) } }

/** Until the owner says where the rooms are, floor by floor, as large as there is room for. */
@Composable
private fun Grid(house: HouseNow, later: Boolean, tap: (HouseRoom) -> Unit, act: HouseActions, modifier: Modifier) = BoxWithConstraints(modifier.fillMaxWidth()) {
    val floors = drawn(house).groupBy { it.floor }
    val across = if (maxWidth > 560.dp) 3 else 2
    val rows = floors.values.sumOf { (it.size + across - 1) / across }
    val names = if (floors.size > 1) floors.size else 0
    val high = ((maxHeight - 30.dp * names) / rows.coerceAtLeast(1) - 6.dp).coerceIn(72.dp, 150.dp)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) {
        floors.forEach { (floor, rooms) ->
            if (floors.size > 1) Text(floor ?: "Elsewhere", style = Type.note, modifier = Modifier.padding(start = 6.dp, top = 4.dp).semantics { heading() })
            rooms.chunked(across).forEach { some ->
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp)) {
                    some.forEach { room -> RoomBox(room, house, later, tap, Modifier.weight(1f).heightIn(min = high)) }
                }
            }
        }
        if (floors.isEmpty()) Text("Give your lights a room in Home Assistant, and the rooms show up here.", style = Type.body, modifier = Modifier.padding(6.dp))
    }
}

/** The owner's own floor plan: each room at its place, in parts of the whole. */
@Composable
private fun Plan(house: HouseNow, later: Boolean, tap: (HouseRoom) -> Unit, modifier: Modifier) = BoxWithConstraints(modifier.fillMaxWidth()) {
    val wide = house.plan.maxOf { it.x + it.w }
    val high = house.plan.maxOf { it.y + it.h }
    val (w, h) = maxWidth / wide to maxHeight / high
    house.plan.forEach { spot: Spot -> house.rooms.firstOrNull { it.id == spot.room }?.let { room -> RoomBox(room, house, later, tap, Modifier.offset(w * spot.x, h * spot.y).size(w * spot.w - 6.dp, h * spot.h - 6.dp)) } }
}

@Composable
private fun RoomBox(room: HouseRoom, house: HouseNow, later: Boolean, tap: (HouseRoom) -> Unit, modifier: Modifier) {
    val lights = house.lights(room.id)
    val on = lights.any { it.on }
    val doors: List<Thing> = house.things.values.filter { it.room == room.id && it.answers && (it.kind == Kind.Lock || it.kind == Kind.Door) }
    val back by animateColorAsState(if (on) Color(0xFFF9E3B4) else Color(0xFF22435F), label = "room")
    val says = listOfNotNull(if (lights.isEmpty()) null else lightsSay(lights), warmth(house, room.id), *doors.map { doorSay(it, it.id in house.wants) }.toTypedArray()).joinToString(", ")
    val canTap = later || house.live && lights.isNotEmpty()
    CompositionLocalProvider(LocalContentColor provides if (on) Ink.ink else Color.White) {
        Column(modifier.clip(RoundedCornerShape(16.dp)).background(back).then(if (canTap) Modifier.clickable(onClickLabel = if (later) "Back to now" else if (on) "Turn off" else "Turn on", role = Role.Button) { tap(room) } else Modifier).semantics(mergeDescendants = true) { stateDescription = if (later) "Planned: $says" else says }.padding(horizontal = 14.dp, vertical = 11.dp), Arrangement.SpaceBetween) {
            Text(room.name, style = Type.row)
            Row(Modifier.padding(top = 6.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { Glyph(if (lights.isEmpty() && doors.isNotEmpty()) Paths.lock else Paths.bulb, 20.dp); Text(says, style = Type.body) }
        }
    }
}

@Composable
private fun Night(coming: List<Planned>, share: Float, from: Long, to: Long, clock: (Long) -> String, move: (Float) -> Unit) = CompositionLocalProvider(LocalContentColor provides Ink.ink) {
    Column(Modifier.fillMaxWidth().padding(top = 10.dp).clip(RoundedCornerShape(30.dp)).background(Color.White).padding(start = 22.dp, end = 22.dp, top = 6.dp, bottom = 12.dp)) {
        fun at(p: Planned) = ((p.at - from).toFloat() / (to - from)).coerceIn(0f, 1f)
        if (coming.isNotEmpty()) BoxWithConstraints(Modifier.fillMaxWidth().height(48.dp)) {
            // Two at nearly the same time are one mark, or neither could be tapped.
            val marks = coming.fold(emptyList<Planned>()) { kept, p -> if (kept.isNotEmpty() && maxWidth * (at(p) - at(kept.last())) < 44.dp) kept else kept + p }
            marks.forEach { p ->
                Box(Modifier.offset(x = (maxWidth * at(p) - 24.dp).coerceIn(0.dp, maxWidth - 48.dp)).size(48.dp).clip(CircleShape).clickable(role = Role.Button) { move((at(p) + .002f).coerceAtMost(1f)) }.semantics { contentDescription = "${clock(p.at)}, ${p.title}" }, Alignment.Center) { PlannedMark(p.from) }
            }
        }
        Slider(share, move, Modifier.fillMaxWidth().semantics { contentDescription = "Move through the night"; stateDescription = if (share == 0f) "Now" else clock(from + ((to - from) * share).toLong()) }, colors = SliderDefaults.colors(thumbColor = Ink.ink, activeTrackColor = Ink.ink, inactiveTrackColor = Color(0xFFDDE3E5)))
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Text("Now", style = Type.note)
            Text(if (coming.isEmpty()) "Nothing is planned tonight" else "Slide to see tonight", style = Type.note, color = Color(0xFF4A5C69), modifier = Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            Text(clock(to), style = Type.note)
        }
    }
}
