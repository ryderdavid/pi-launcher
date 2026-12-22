package com.ryderdavid.pilauncher.stand

import androidx.compose.runtime.remember
import com.ryderdavid.pilauncher.ui.Fit
import androidx.compose.ui.unit.Density
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.ryderdavid.pilauncher.pi.Entry
import com.ryderdavid.pilauncher.pi.HouseNow
import com.ryderdavid.pilauncher.pi.Kind
import com.ryderdavid.pilauncher.pi.Notice
import com.ryderdavid.pilauncher.pi.Sky
import com.ryderdavid.pilauncher.pi.Thing
import com.ryderdavid.pilauncher.ui.Glyph
import com.ryderdavid.pilauncher.ui.Paths
import com.ryderdavid.pilauncher.ui.Posture
import com.ryderdavid.pilauncher.ui.Type
import kotlinx.coroutines.delay

/** The only colours at the telescope. None has more than a trace of green or blue, which would undo half an hour of getting used to the dark. */
object Red {
    val lit = Color(0xFFFF1A0D)
    val on = Color(0xFFE0160B)
    val edge = Color(0xFF8C0E07)
    val faint = Color(0xFF3A0705)
    val back = Color(0xFF0D0201)
    /** The most green or blue there may be, of 255. */
    const val TRACE = 0x1C
}

@Immutable
class ScopeActions(
    val pause: (Boolean) -> Unit = {}, val nextFilter: () -> Unit = {}, val heater: (Thing) -> Unit = {}, /** Turns off the lights, or turns those on again that it turned off. */ val dark: (Boolean) -> Unit = {},
    val yes: (Entry) -> Unit = {}, val no: (Entry) -> Unit = {}, val hush: () -> Unit = {}, val leave: () -> Unit = {},
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScopeScreen(clock: String, date: String, session: Session?, house: HouseNow, /** The house was made dark from here. */ dark: Boolean, card: Entry?, waiting: Int, /** The owner's own words are kept on it. */ words: Boolean, notice: Notice?, posture: Posture, act: ScopeActions) {
    BackHandler(onBack = act.leave)
    KeepOn(true)
    var dim by rememberSaveable { mutableIntStateOf(0) }
    var torch by rememberSaveable { mutableStateOf(false) }
    LowLight(if (torch) .35f else LOW[dim])
    CompositionLocalProvider(LocalContentColor provides Red.lit, /* Android's own ripple glitters in white. */ LocalRippleConfiguration provides null) {
        BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black).windowInsetsPadding(WindowInsets.displayCutout)) {
            val keys: @Composable ColumnScope.() -> Unit = {
                Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) {
                    if (notice != null) Said(notice, act.hush)
                    if (card != null) Waiting(card, waiting, words, act)
                    Keys(session, house, dark, act) { torch = true }
                }
                Foot(dim, { dim = (dim + 1) % LOW.size }, act.leave)
            }
            val pad = Modifier.padding(horizontal = 18.dp, vertical = 14.dp)
            if (!posture.stacked && maxWidth > maxHeight) Row(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f).fillMaxHeight().padding(horizontal = 26.dp, vertical = 20.dp)) { Face(clock, date, session, house) }
                Column(Modifier.weight(1f).fillMaxHeight().then(pad), Arrangement.spacedBy(12.dp), content = keys)
            } else {
                val top = if (posture.stacked) posture.at else maxHeight * .47f
                val gap: Dp = if (posture.stacked) posture.gap else 4.dp
                Box(Modifier.fillMaxWidth().height(top).padding(horizontal = 26.dp, vertical = 20.dp)) { Face(clock, date, session, house) }
                Box(Modifier.offset(y = top + gap / 2 - 2.dp).fillMaxWidth().height(4.dp).background(Red.faint))
                Column(Modifier.offset(y = top + gap).fillMaxWidth().height(maxHeight - top - gap).then(pad), Arrangement.spacedBy(12.dp), content = keys)
            }
            // A light to read a chart by.
            if (torch) Box(Modifier.fillMaxSize().background(Red.on).clickable(onClickLabel = "Turn the red light off") { torch = false }, Alignment.Center) { Text("Tap to put it out", style = Type.heading, color = Color.Black) }
        }
    }
}
private val LOW = floatArrayOf(.01f, .06f, .15f)

/** Low, on, and without Android's own white bars, for as long as this is in front. */
@Composable
private fun LowLight(level: Float) {
    val window = LocalActivity.current?.window ?: return
    DisposableEffect(window) {
        val bars = WindowCompat.getInsetsController(window, window.decorView)
        bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        bars.hide(WindowInsetsCompat.Type.systemBars())
        onDispose { bars.show(WindowInsetsCompat.Type.systemBars()); window.attributes = window.attributes.apply { screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE } }
    }
    LaunchedEffect(window, level) { window.attributes = window.attributes.apply { screenBrightness = level } }
}

@Composable
private fun Face(clock: String, date: String, session: Session?, house: HouseNow) {
    val density = LocalDensity.current
    // All of it is large already.
    CompositionLocalProvider(LocalDensity provides Density(density.density, density.fontScale.coerceAtMost(1.3f))) {
        if (session != null) BoxWithConstraints(Modifier.fillMaxSize()) {
            val ring = maxWidth > 330.dp && density.fontScale <= 1.3f || maxWidth > 500.dp
            Row(Modifier.fillMaxSize(), Arrangement.spacedBy(16.dp)) {
                Column(Modifier.weight(1f).fillMaxHeight()) {
                    Fit(session.target, Type.title.copy(fontWeight = FontWeight(600)), 34, 18, Modifier.fillMaxWidth().weight(1f, fill = false).semantics { heading() }, Red.lit)
                    Text("${session.filter}, ${session.minutes} minutes each", style = Type.answer, modifier = Modifier.padding(top = 4.dp))
                    Fit("${session.done} of ${session.of}", Type.clock, 44, 24, Modifier.padding(top = if (ring) 18.dp else 6.dp), Red.lit, maxLines = 1)
                    Text(session.note.ifEmpty { if (session.running) "Running" else "Paused" }, style = Type.input, modifier = Modifier.padding(top = 6.dp))
                    Text(listOfNotNull(clock, house.sky?.short).joinToString("  "), style = Type.input, modifier = Modifier.padding(top = 6.dp))
                }
                if (ring) Box(Modifier.weight(1f).fillMaxHeight(), Alignment.Center) { Ring(session) }
            }
        } else Column(Modifier.fillMaxSize()) {
            Text(date, style = Type.heading)
            Fit(clock, Type.clock, 150, 26, Modifier.weight(1f).fillMaxWidth().semantics { heading() }, Red.lit, maxLines = 1)
            Text(house.sky?.long ?: "No weather. Your house in Home Assistant would tell it here.", style = Type.answer)
            Text("No telescope is connected, so frames and guiding can't show here yet.", style = Type.body, modifier = Modifier.padding(top = 6.dp))
        }
    }
}

@Composable
private fun Ring(session: Session) = Canvas(Modifier.fillMaxSize().padding(8.dp).semantics { contentDescription = "${session.done} of ${session.of} exposures done" }) {
    val r = minOf(size.width, size.height) / 2 - 10.dp.toPx()
    val line = Stroke(14.dp.toPx(), cap = StrokeCap.Round)
    drawCircle(Red.faint, r, style = line)
    val from = center - Offset(r, r)
    drawArc(Red.on, -90f, 360f * session.done / session.of.coerceAtLeast(1), false, from, androidx.compose.ui.geometry.Size(r * 2, r * 2), style = line)
    drawCircle(Color(0xFF4A0C07), r * .52f, center + Offset(r * .06f, -r * .04f)); drawCircle(Color(0xFF7A1109), r * .36f); drawCircle(Color.Black, r * .16f, center + Offset(r * .05f, r * .04f))
    STARS.forEach { (x, y) -> drawCircle(Red.lit, 2.5.dp.toPx(), center + Offset(x * r, y * r)) }
}
private val STARS = listOf(.02f to -.02f, .12f to .1f, -.02f to .14f, -.32f to -.38f, .45f to .34f, -.48f to .16f)

@Composable
private fun Keys(session: Session?, house: HouseNow, dark: Boolean, act: ScopeActions, torch: () -> Unit) {
    val heater = house.things.values.filter { it.name.contains("dew", ignoreCase = true) && it.answers && it.kind in setOf(Kind.Switch, Kind.Light) }.minByOrNull { it.name }?.let { house.shown(it.id) }
    val lit = house.things.values.count { it.kind == Kind.Light && !it.group && it.answers && house.shown(it.id)?.on == true }
    val dew = house.sky?.let { sky -> if (sky.dew != null && sky.warm != null) "${(sky.warm - sky.dew).toInt()}° above dew" else null }
    val keys = buildList<@Composable RowScope.() -> Unit> {
        if (session != null) {
            add { Key(if (session.running) "Pause" else "Carry on", if (session.running) "After this frame" else "From frame ${session.done + 1}", if (session.running) Paths.pause else Paths.chevron, !session.running) { act.pause(session.running) } }
            if (session.nextFilter != null) add { Key("Next filter", session.nextFilter, Paths.scope, false, tap = act.nextFilter) }
        }
        if (heater != null) add { Key(heater.name, (if (heater.on) "On" else "Off") + (dew?.let { ", $it" } ?: ""), Paths.drop, heater.on, house.live) { act.heater(heater) } }
        if (house.things.values.any { it.kind == Kind.Light }) add { Key("House dark", if (dark) "Until you leave" else if (lit == 0) "All lights are off" else if (lit == 1) "One light is on" else "$lit lights are on", Paths.moon, dark, house.live && (dark || lit > 0)) { act.dark(!dark) } }
        if (session == null) add { Key("Red light", "To read by", Paths.bulb, false, tap = torch) }
    }
    keys.chunked(2).forEach { two -> Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) { two.forEach { it() } } }
}

@Composable
private fun RowScope.Key(name: String, says: String, icon: String, on: Boolean, can: Boolean = true, tap: () -> Unit) {
    val ink = if (on) Color.Black else Red.lit
    val haptics = LocalHapticFeedback.current
    Column(
        Modifier.weight(1f).heightIn(min = 108.dp).clip(RoundedCornerShape(34.dp)).background(if (on) Red.on else Red.back).border(3.dp, if (can) Red.edge else Red.faint, RoundedCornerShape(34.dp))
            .toggleable(on, can, Role.Button) { haptics.performHapticFeedback(HapticFeedbackType.ContextClick); tap() }.semantics { stateDescription = says }.padding(horizontal = 18.dp, vertical = 14.dp),
        Arrangement.SpaceBetween,
    ) {
        Glyph(icon, 30.dp, ink)
        Column(Modifier.padding(top = 8.dp)) { Text(name, style = Type.heading, color = ink); Text(says, style = Type.row, color = ink) }
    }
}

/** Something that needs the owner, without a flash and without a sound. */
@Composable
private fun Waiting(entry: Entry, waiting: Int, kept: Boolean, act: ScopeActions) = Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(Red.back).border(2.dp, Red.on, RoundedCornerShape(28.dp)).padding(horizontal = 18.dp, vertical = 12.dp).semantics { liveRegion = LiveRegionMode.Polite }) {
    val items = entry.card?.items.orEmpty()
    Text(entry.title + if (waiting > 1) "  (1 of $waiting)" else "", style = Type.heading)
    var whole by remember(entry.subject, entry.version) { mutableStateOf(true) }
    val one = items.singleOrNull()?.takeIf { !entry.brief && !kept }
    val text = if (one != null) (one.warn + one.lines).joinToString("\n") else items.joinToString("\n") { "• ${it.title}" }
    if (text.isNotEmpty()) Text(text, style = Type.body, maxLines = 4, overflow = TextOverflow.Ellipsis, onTextLayout = { whole = !it.hasVisualOverflow })
    // Android's fingerprint window is white, and there is no page here to read the rest on.
    val waits = when { entry.card?.needsFingerprint == true -> "This one needs your finger, so it waits until you leave."; one == null || !whole -> "There is more to this than fits here, so it waits until you leave."; else -> null }
    if (waits != null) Text(waits, style = Type.label, modifier = Modifier.padding(top = 6.dp))
    Row(Modifier.padding(top = 10.dp), Arrangement.spacedBy(10.dp)) { if (waits == null) Tap(one!!.verb, { act.yes(entry) }, true); if (entry.card?.needsFingerprint != true) Tap("Not now", { act.no(entry) }) }
}

@Composable
private fun Said(notice: Notice, hush: () -> Unit) {
    LaunchedEffect(notice.at) { delay(notice.lasts); hush() }
    Row(Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        Text(notice.text, style = Type.row, modifier = Modifier.weight(1f))
        if (notice.action != null && notice.run != null) Tap(notice.action, { hush(); notice.run.invoke() })
    }
}

@Composable
private fun Tap(label: String, tap: () -> Unit, full: Boolean = false, state: String? = null) = Box(
    Modifier.semantics { if (state != null) stateDescription = state }.heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp)).background(if (full) Red.on else Color.Black).border(2.dp, Red.edge, RoundedCornerShape(24.dp)).clickable(role = Role.Button, onClick = tap).padding(horizontal = 20.dp, vertical = 12.dp), Alignment.Center,
) { Text(label, style = Type.button, color = if (full) Color.Black else Red.lit) }

@Composable
private fun Foot(dim: Int, brighter: () -> Unit, leave: () -> Unit) = Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
    Tap(if (dim == LOW.lastIndex) "Darkest" else "Brighter", brighter, state = "Level ${dim + 1} of ${LOW.size}")
    Tap("Leave", leave)
}
