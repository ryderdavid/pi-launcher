package com.ryderdavid.pilauncher.ask

import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.BoxWithConstraints
import com.ryderdavid.pilauncher.voice.rememberTalked
import com.ryderdavid.pilauncher.voice.TalkAtOnce
import com.ryderdavid.pilauncher.voice.MicTap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role as SemanticRole
import androidx.compose.ui.semantics.contentDescription
import com.ryderdavid.pilauncher.ui.onEnter
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.ryderdavid.pilauncher.apps.AppEntry
import com.ryderdavid.pilauncher.pi.ChatLine
import com.ryderdavid.pilauncher.ui.AppIcon
import com.ryderdavid.pilauncher.ui.Glyph
import com.ryderdavid.pilauncher.ui.IconTap
import com.ryderdavid.pilauncher.ui.Ink
import com.ryderdavid.pilauncher.ui.PageHead
import com.ryderdavid.pilauncher.ui.Paths
import com.ryderdavid.pilauncher.ui.Pi
import com.ryderdavid.pilauncher.ui.Role
import com.ryderdavid.pilauncher.ui.RoleMark
import com.ryderdavid.pilauncher.ui.TapRow
import com.ryderdavid.pilauncher.ui.Type

@Immutable
data class BarState(val typed: String = "", val found: List<AppEntry> = emptyList(), val likely: Likely<AppEntry> = Likely.Nothing, /** Pi means: whoever fits. */ val role: Role = Role.Pi, val keep: Boolean = false, val last: ChatLine? = null, val connected: Boolean = true, /** Listens as soon as it is there. */ val talk: Boolean = false)

@Immutable
class BarActions(
    val type: (String) -> Unit = {}, val open: (AppEntry) -> Unit = {}, val hold: (AppEntry) -> Unit = {}, val run: (Command) -> Unit = {}, val ask: () -> Unit = {}, val role: (Role) -> Unit = {}, val keep: (Boolean) -> Unit = {},
    val openChat: (String) -> Unit = {}, val connect: () -> Unit = {}, val close: () -> Unit = {},
)

/** One place to open and to ask. What fits is just above the typing, the best one nearest the thumb. */
@Composable
fun BarScreen(state: BarState, time: Long, act: BarActions, modifier: Modifier = Modifier) {
    BackHandler(onBack = act.close)
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val typed = state.typed.isNotBlank()
    val field = remember { Any() }
    val talked = rememberTalked(field)
    if (state.talk) TalkAtOnce(field, state.typed, act.type)
    val enter = { when (val next = state.likely) { Likely.Nothing -> Unit; Likely.Ask -> act.ask(); is Likely.Do -> act.run(next.command); is Likely.Open -> act.open(next.thing) } }
    BoxWithConstraints(modifier.fillMaxSize().background(Pi.colors.page)) {
    // Open and with the keyboard up there is little room left, and what was found comes first.
    val tight = maxHeight - WindowInsets.ime.asPaddingValues().calculateBottomPadding() < 400.dp
    val hits = state.found.isNotEmpty() || state.likely is Likely.Do
    val how = state.connected && (!tight || state.keep || typed && !hits)
    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))) {
        if (!tight) PageHead(if (state.keep) "Keep doing it" else if (!typed) "Usually now" else if (state.likely is Likely.Ask) "Ask Pi" else "Found", act.close, close = true)
        LazyColumn(Modifier.weight(1f).widthIn(max = 640.dp).fillMaxWidth().align(Alignment.CenterHorizontally), reverseLayout = true, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)) {
            // With "Keep doing it" the words are always for Pi.
            if (state.keep) { if (!typed) item("how") { Text("Say what, and when if it matters. For example: every weekday morning, tell me if my train is late.", style = Type.body, color = Pi.colors.soft, modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) } }
            else {
                (state.likely as? Likely.Do)?.let { item("do") { Hit(true) { TapRow(it.command.title, { act.run(it.command) }, Modifier.animateItem(), start = { Disc(when (it.command) { is Command.Timer -> Paths.timer; is Command.Alarm -> Paths.clock; Command.Day -> Paths.calendar; is Command.Page -> Paths.globe; Command.Talk -> Paths.mic; Command.Scope -> Paths.scope }) }, end = { Verb(if (it.command == Command.Day || it.command is Command.Page) "Open" else "Start") }) } } }
                if (!typed && state.last != null) item("last") { Hit(false) { ChatRow(state.last, time, Modifier.animateItem(), "Carry on: ${state.last.title}", 42.dp) { act.openChat(state.last.id) } } }
                if (typed && state.found.isEmpty() && state.likely == Likely.Nothing) item("nothing") { Text("Nothing by that name", style = Type.row, color = Pi.colors.soft, modifier = Modifier.padding(horizontal = 10.dp, vertical = 14.dp)) }
                items(state.found, key = { it.id }) { app ->
                    Hit((state.likely as? Likely.Open)?.thing?.id == app.id) { TapRow(app.name, { act.open(app) }, Modifier.animateItem(), detail = if (app.work) "Work app" else null, start = { AppIcon(app, 42.dp) }, end = { Verb("Open") }) }
                }
            }
        }
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)).background(if (Pi.colors.dark) Pi.colors.card else Ink.ink).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)).imePadding(), horizontalAlignment = Alignment.CenterHorizontally) {
            Column(Modifier.widthIn(max = 640.dp).padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 10.dp), Arrangement.spacedBy(8.dp)) {
                if (how) {
                    FlowRow(Modifier.fillMaxWidth().selectableGroup(), Arrangement.SpaceBetween) {
                        Role.entries.forEach { role ->
                            val on = role == state.role
                            Row(
                                Modifier.clip(RoundedCornerShape(24.dp)).background(if (on) Color.White else Color.Transparent).selectable(on, role = SemanticRole.RadioButton) { act.role(role) }.heightIn(min = 48.dp).padding(start = 7.dp, end = 12.dp),
                                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp),
                            ) {
                                Box(Modifier.background(Color.White, CircleShape).padding(1.5.dp)) { RoleMark(role, 23.dp) }
                                Text(role.title, style = Type.label, color = if (on) Ink.ink else Color.White, modifier = Modifier.semantics { if (role == Role.Pi) contentDescription = "Pi, chooses who answers" })
                            }
                        }
                    }
                    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).clip(RoundedCornerShape(26.dp)).background(if (Pi.colors.dark) Pi.colors.tile else Color(0xFF2A3F4F)).padding(2.dp).selectableGroup()) {
                        listOf("Just once" to false, "Keep doing it" to true).forEach { (label, keep) ->
                            val on = state.keep == keep
                            Box(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(24.dp)).background(if (on) Color.White else Color.Transparent).selectable(on, role = SemanticRole.RadioButton) { act.keep(keep) }.heightIn(min = 48.dp).padding(horizontal = 6.dp, vertical = 6.dp), Alignment.Center) {
                                Text(label, style = Type.label, color = if (on) Ink.ink else Color.White, textAlign = TextAlign.Center)
                            }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(29.dp)).background(Color.White).heightIn(min = 58.dp).padding(start = 20.dp, end = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                    val hint = if (!state.connected) "Open anything" else if (state.keep) "What should Pi keep doing?" else "Ask or open anything"
                    Box(Modifier.weight(1f).padding(vertical = 14.dp)) {
                        if (state.typed.isEmpty()) Text(if (talked.on) "Listening" else hint, style = Type.input, color = Color(0xFF4A5C69))
                        BasicTextField(
                            state.typed, { talked.stop(); act.type(it) }, Modifier.fillMaxWidth().focusRequester(focus).onEnter { enter() }.semantics { contentDescription = hint }, textStyle = Type.input.copy(color = Ink.ink), cursorBrush = SolidColor(Ink.ink), maxLines = 4,
                            keyboardOptions = KeyboardOptions(KeyboardCapitalization.None, imeAction = ImeAction.Go), keyboardActions = KeyboardActions(onGo = { enter() }),
                        )
                    }
                    if (!typed || talked.on) MicTap(field, state.typed, act.type, Ink.ink)
                    if (tight && !typed) IconTap(Paths.close, "Close", act.close, tint = Ink.ink)
                    if (typed) {
                        if (!state.connected || state.likely is Likely.Open) IconTap(Paths.close, "Clear", { act.type("") }, tint = Ink.ink)
                        // Always asks, so a question that looks like an app's name can still be asked.
                        if (state.connected) IconTap(Paths.up, "Ask ${state.role.title}", act.ask, tint = Ink.ink, back = Ink.decide)
                    }
                }
            }
        }
    }
    }
}

/** What Enter would do stands out. */
@Composable
private fun Hit(first: Boolean, content: @Composable () -> Unit) = Box(Modifier.clip(RoundedCornerShape(22.dp)).background(if (first) Pi.colors.tile else Color.Transparent).padding(horizontal = 8.dp)) { content() }
@Composable
private fun Verb(text: String) = Text(text, style = Type.label, color = Pi.colors.link, modifier = Modifier.padding(end = 4.dp))
@Composable
private fun Disc(path: String) = Box(Modifier.size(42.dp).background(Ink.night, CircleShape), Alignment.Center) { Glyph(path, 22.dp, Color.White) }
