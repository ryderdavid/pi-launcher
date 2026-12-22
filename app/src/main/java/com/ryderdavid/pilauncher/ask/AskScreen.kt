package com.ryderdavid.pilauncher.ask

import com.ryderdavid.pilauncher.voice.rememberTalked
import com.ryderdavid.pilauncher.voice.MicTap
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import kotlinx.coroutines.launch
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.key
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.LiveRegionMode
import com.ryderdavid.pilauncher.ui.onEnter
import androidx.compose.ui.semantics.Role as SemanticRole
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.ryderdavid.pilauncher.now.DecideCard
import com.ryderdavid.pilauncher.now.EntryRow
import com.ryderdavid.pilauncher.now.NowActions
import com.ryderdavid.pilauncher.pi.BlockState
import com.ryderdavid.pilauncher.pi.ChatLine
import com.ryderdavid.pilauncher.pi.Chats
import com.ryderdavid.pilauncher.pi.Contact
import com.ryderdavid.pilauncher.pi.Check
import com.ryderdavid.pilauncher.pi.Now
import com.ryderdavid.pilauncher.pi.Part
import com.ryderdavid.pilauncher.pi.Talk
import com.ryderdavid.pilauncher.ui.Card
import com.ryderdavid.pilauncher.ui.Glyph
import com.ryderdavid.pilauncher.ui.IconTap
import com.ryderdavid.pilauncher.ui.Ink
import com.ryderdavid.pilauncher.ui.Look
import com.ryderdavid.pilauncher.ui.Paths
import com.ryderdavid.pilauncher.ui.Pi
import com.ryderdavid.pilauncher.ui.PiButton
import com.ryderdavid.pilauncher.ui.Role
import com.ryderdavid.pilauncher.ui.RoleMark
import com.ryderdavid.pilauncher.ui.TapRow
import com.ryderdavid.pilauncher.ui.Type
import com.ryderdavid.pilauncher.ui.ago

/** Everything that can be tapped in a conversation. */
@Immutable
class AskActions(
    val say: (String) -> Unit = {}, val stop: () -> Unit = {}, val giveTo: (Role) -> Unit = {}, val again: (String) -> Unit = {}, /** Gives back the words that never arrived. */ val takeBack: (String) -> String? = { null },
    val carryOn: (String) -> Unit = {}, val set: (key: String, name: String, state: BlockState) -> Unit = { _, _, _ -> },
    /** Keeps the answer on the owner's page. */ val widget: () -> Unit = {}, /** Goes on aloud. */ val talk: (() -> Unit)? = null,
    val fresh: () -> Unit = {}, val openChat: (String) -> Unit = {}, val studio: () -> Unit = {}, val lookEarlier: () -> Unit = {}, val look: suspend () -> Unit = {},
    /** Shows where a reason comes from. */ val source: (Int) -> Unit = {},
    /** Opens a text message with the words filled in. */ val text: (phone: String, words: String) -> Unit = { _, _ -> },
)

@Composable
fun AskScreen(talk: Talk, blocks: Map<String, BlockState>, now: Now, earlier: List<ChatLine>, time: Long, act: AskActions, cards: NowActions, /** Null beside a page, which is what back closes. */ close: (() -> Unit)?, modifier: Modifier = Modifier,
    draft: MutableState<String> = rememberSaveable(talk.id) { mutableStateOf("") }, picked: Int? = null, texts: Map<Int, Chats.Text> = emptyMap(), strip: @Composable (Modifier) -> Unit = {},
) {
    if (close != null) BackHandler(onBack = close)
    var typed by draft
    var more by remember { mutableStateOf(false) }
    val list = rememberLazyListState()
    val newest = talk.parts.lastOrNull()
    // The last question, or an answer that is worked out again, goes to the top and the answer grows below it, so nothing moves while it is read.
    val turn = talk.parts.indexOfLast { it is Part.Mine || it is Part.Without }.coerceAtLeast(0)
    // Coming back to it, or unfolding, leaves it where it was.
    var placed by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(talk.parts.getOrNull(turn)?.key) { val key = talk.parts.getOrNull(turn)?.key; if (key != null && key != placed) { list.scrollToItem(turn); placed = key } }
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    Column(modifier.fillMaxSize().background(if (close == null) Role.of(talk.role).tint else Pi.colors.page).windowInsetsPadding(WindowInsets.safeDrawing).imePadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        val role = Role.of(talk.role)
        Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 10.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (close != null) IconTap(Paths.back, "Back", close, size = 24.dp)
            RoleMark(role, 30.dp, Modifier.padding(start = if (close == null) 8.dp else 0.dp))
            Text(if (close == null) "Reading this page with you" else role.title, style = if (close == null) Type.body else Type.heading, color = if (close == null) Pi.colors.soft else Color.Unspecified, modifier = Modifier.weight(1f).padding(start = 10.dp).semantics { heading() })
            IconTap(Paths.plus, "New question", act.fresh)
            IconTap(Paths.more, "More", { act.lookEarlier(); more = true })
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), Alignment.TopCenter) {
            val room = maxHeight - 28.dp
            val show: @Composable (Part) -> Unit = { ShowPart(it, it === newest, talk, blocks, now, time, act, cards, picked, texts) { words -> typed = words } }
            LazyColumn(Modifier.fillMaxSize().wrapContentWidth().widthIn(max = 640.dp).fillMaxWidth(), list, PaddingValues(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                items(answerFirst(talk.parts.take(turn)), key = { it.key }, contentType = { it::class }) { show(it) }
                if (newest != null) item("turn") {
                    Column(Modifier.fillMaxWidth().heightIn(min = room), Arrangement.spacedBy(14.dp)) {
                        answerFirst(talk.parts.drop(turn)).forEach { key(it.key) { show(it) } }
                        if (talk.busy && (newest is Part.Mine || newest is Part.Passed || newest == null || (newest is Part.Words && !newest.open) || newest is Part.Blocks || newest is Part.Why || newest is Part.Without || (newest is Part.Looked && newest.tools.none { it.state == Check.State.Busy }))) Thinking(role)
                        if (!talk.busy && (newest as? Part.Mine)?.problem == null) Others(role, act.giveTo, if (canKeep(talk)) act.widget else null)
                    }
                }
            }
            // Only when something worth seeing is below, not for a few leftover lines.
            val below by remember(density) { derivedStateOf { list.layoutInfo.run { val end = visibleItemsInfo.lastOrNull(); end != null && (end.index < totalItemsCount - 1 || end.offset + end.size - viewportEndOffset > 90 * density.density) } } }
            if (below) IconTap(Paths.down, "Further down", { scope.launch { list.animateScrollBy(room.value * density.density * 0.8f) } }, Modifier.align(Alignment.BottomCenter).widthIn(max = 640.dp).fillMaxWidth().wrapContentWidth(Alignment.End).padding(end = 12.dp, bottom = 8.dp), tint = Pi.colors.onButton, back = Pi.colors.button)
        }
        strip(Modifier.padding(horizontal = 16.dp).widthIn(max = 640.dp))
        SayBar(typed, { typed = it }, talk.busy, { act.say(typed); typed = "" }, act.stop, Modifier.padding(horizontal = 16.dp, vertical = 10.dp).widthIn(max = 640.dp), back = if (close == null) Pi.colors.card else Pi.colors.tile)
    }
    if (more) MoreSheet(talk, earlier, time, act) { more = false }
}

/** Pi gives its reasons before its words. The answer is what the owner wants first. */
fun answerFirst(parts: List<Part>): List<Part> {
    val out = parts.toMutableList()
    for (i in 0 until out.lastIndex) if (out[i] is Part.Why && out[i + 1] is Part.Words) { val why = out[i]; out[i] = out[i + 1]; out[i + 1] = why }
    return out
}

@Composable
private fun ShowPart(part: Part, last: Boolean, talk: Talk, blocks: Map<String, BlockState>, now: Now, time: Long, act: AskActions, cards: NowActions, picked: Int?, texts: Map<Int, Chats.Text>, retype: (String) -> Unit) {
    when (part) {
        is Part.Mine -> Mine(part, { act.again(part.key) }) { act.takeBack(part.key)?.let(retype) }
        is Part.Words -> Answer(part.text, live = part.open)
        is Part.Looked -> Looked(part, Role.of(talk.role))
        is Part.Blocks -> Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            part.blocks.forEachIndexed { i, block ->
                val key = "${part.key}/$i"
                val name = remember(block) { shapeOf(block)?.name ?: block.name }
                AnswerBlock(block, blocks[key] ?: BlockState(), BlockActions({ act.set(key, name, it) }, act.say, { id -> now.entries["item:$id"]?.item?.takeIf { it.canUndo }?.let { item -> { cards.undo(item) } } }, act.text))
            }
        }
        is Part.Entry -> EntryPart(part.key, now, time, cards, act.look)
        is Part.Passed -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            RoleMark(Role.of(part.to), 28.dp); Text("${Role.of(part.from).title} passed this to ${Role.of(part.to).title}", style = Type.body, color = Pi.colors.soft)
        }
        is Part.Trouble -> Column(Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(8.dp)) {
            Text(part.text, style = Type.answer)
            if (last) PiButton("Try again", { act.carryOn(part.run) })
        }
        is Part.Why -> WhyPart(part.why, talk, picked, texts, act.source)
        is Part.Without -> Text(if (part.titles.isEmpty()) "Counting everything again." else "Worked out again without ${part.titles.joinToString(" and ")}.", style = Type.note, color = Pi.colors.soft, modifier = Modifier.padding(horizontal = 4.dp).semantics { liveRegion = LiveRegionMode.Polite })
        is Part.Stopped -> Text("You stopped this.", style = Type.note, color = Pi.colors.soft, modifier = Modifier.padding(horizontal = 4.dp))
    }
}

@Composable
private fun Mine(part: Part.Mine, again: () -> Unit, takeBack: () -> Unit) = Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End) {
    SelectionContainer {
        Text(part.text, style = Type.input, color = Color.White, modifier = Modifier.padding(start = 48.dp).clip(RoundedCornerShape(24.dp, 24.dp, 6.dp, 24.dp)).background(if (Pi.colors.dark) Ink.strip else Ink.ink).padding(horizontal = 17.dp, vertical = 13.dp))
    }
    if (part.problem != null) {
        Text(part.problem, style = Type.note, color = Pi.colors.bad, modifier = Modifier.padding(top = 6.dp, bottom = 6.dp).semantics { liveRegion = LiveRegionMode.Polite })
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), verticalArrangement = Arrangement.spacedBy(8.dp)) { PiButton("Change it", takeBack, look = Look.Tile); PiButton("Try again", again) }
    }
}

/** What Pi said, a little larger than everything else on the page. */
@Composable
fun Answer(text: String, modifier: Modifier = Modifier, live: Boolean = false) {
    val link = Pi.colors.link
    val parts = remember(text) { pieces(text) }
    SelectionContainer(modifier.fillMaxWidth().padding(horizontal = 4.dp).then(if (live) Modifier else Modifier.semantics { liveRegion = LiveRegionMode.Polite })) {
        Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
            parts.forEach { piece ->
                val words = remember(piece, link) { inline(piece.text, link) }
                when (piece.kind) {
                    Piece.Kind.Text -> Text(words, style = Type.answer)
                    Piece.Kind.Title -> Text(words, style = Type.heading, modifier = Modifier.semantics { heading() })
                    Piece.Kind.Point -> Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) { Text(piece.mark, style = Type.answer, color = Pi.colors.soft); Text(words, style = Type.answer) }
                    Piece.Kind.Code -> Text(piece.text, style = Type.body.copy(fontFamily = FontFamily.Monospace), modifier = Modifier.fillMaxWidth().background(Pi.colors.tile, RoundedCornerShape(16.dp)).padding(14.dp))
                }
            }
        }
    }
}

/** One line for all that was looked at. A tap shows each. */
@Composable
private fun Looked(part: Part.Looked, role: Role) {
    var open by rememberSaveable(part.key) { mutableStateOf(false) }
    val busy = part.tools.lastOrNull { it.state == Check.State.Busy }
    val seconds = ((part.to - part.from + 500) / 1000).toInt()
    val line = when {
        busy != null -> busy.label
        part.tools.size == 1 -> part.tools[0].label
        else -> "Checked ${part.tools.size} things in ${if (seconds <= 1) "a second" else "$seconds seconds"}"
    }
    val turn by animateFloatAsState(if (open) 90f else 0f, label = "turn")
    Column {
        Row(
            Modifier.clip(RoundedCornerShape(24.dp)).clickable(role = SemanticRole.Button) { open = !open }.heightIn(min = 48.dp).padding(horizontal = 4.dp).semantics { stateDescription = if (open) "Shown in full" else "Short" },
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Pulse(busy != null) { RoleMark(role, 28.dp) }
            Text(if (busy != null) "$line…" else line, style = Type.body, color = Pi.colors.soft, modifier = Modifier.weight(1f, fill = false))
            Glyph(Paths.chevron, 16.dp, Pi.colors.soft, Modifier.rotate(turn))
        }
        AnimatedVisibility(open) {
            Column(Modifier.padding(start = 42.dp, bottom = 4.dp), Arrangement.spacedBy(6.dp)) {
                part.tools.forEach { Text(it.label + if (it.state == Check.State.Failed) ". It didn't work" + (it.why?.let { why -> ": $why" } ?: ".") else "", style = Type.note, color = Pi.colors.soft) }
            }
        }
    }
}

@Composable
private fun Thinking(role: Role) = Row(Modifier.heightIn(min = 48.dp).padding(horizontal = 4.dp).semantics { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
    Pulse(true) { RoleMark(role, 28.dp) }
    Text("${role.title} is thinking", style = Type.body, color = Pi.colors.soft)
}

@Composable
private fun Pulse(on: Boolean, content: @Composable () -> Unit) {
    if (!on) return content()
    val beat by rememberInfiniteTransition(label = "pulse").animateFloat(1f, .45f, infiniteRepeatable(tween(750), RepeatMode.Reverse), label = "pulse")
    Box(Modifier.graphicsLayer { alpha = beat }) { content() }
}

/** The real card or what was done, as Now shows it. The conversation only says which one. */
@Composable
private fun EntryPart(key: String, now: Now, time: Long, act: NowActions, look: suspend () -> Unit) {
    val entry = now.entries[key]
    // The conversation can be ahead of Now. Nothing is said about a card before Now was asked for it.
    var looked by remember(key) { mutableStateOf(false) }
    if (entry == null) LaunchedEffect(key) { look(); looked = true }
    when {
        entry == null && !looked -> Unit
        entry == null -> Text(if (now.contact != Contact.Good) "This shows when your Mac can be reached." else if (key.startsWith("card:")) "This no longer waits for you." else "This is done.", style = Type.note, color = Pi.colors.soft, modifier = Modifier.padding(horizontal = 4.dp))
        entry.section == "needs" -> DecideCard(entry, now.replies[key], now.hints[key], null, act)
        else -> Card(color = Pi.colors.tile, padding = PaddingValues(horizontal = 16.dp, vertical = 2.dp)) { EntryRow(entry, time, act) }
    }
}

/** There is an answer, and it is whole. */
private fun canKeep(talk: Talk) = !talk.busy && talk.parts.indexOfLast { it is Part.Words || it is Part.Blocks } > talk.parts.indexOfLast { it is Part.Mine }

/** What else could be done with this. One tap and it is. */
@Composable
private fun Others(role: Role, giveTo: (Role) -> Unit, widget: (() -> Unit)?) = FlowRow(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
    if (widget != null) Row(Modifier.clip(RoundedCornerShape(24.dp)).background(Pi.colors.tile).clickable(role = SemanticRole.Button, onClick = widget).heightIn(min = 48.dp).padding(start = 13.dp, end = 16.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Glyph(Paths.grid, 20.dp); Text("Keep as a widget", style = Type.label)
    }
    Role.entries.filter { it != Role.Pi && it != role }.forEach { other ->
        Row(Modifier.clip(RoundedCornerShape(24.dp)).background(Pi.colors.tile).clickable(role = SemanticRole.Button) { giveTo(other) }.heightIn(min = 48.dp).padding(start = 9.dp, end = 16.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            RoleMark(other, 28.dp); Text("Ask ${other.title}", style = Type.label)
        }
    }
}

@Composable
fun SayBar(typed: String, type: (String) -> Unit, busy: Boolean, send: () -> Unit, stop: () -> Unit, modifier: Modifier = Modifier, hint: String = "Say more", back: Color = Pi.colors.tile) {
  val field = remember { Any() }
  val talked = rememberTalked(field)
  Row(
    modifier.fillMaxWidth().clip(RoundedCornerShape(29.dp)).background(back).heightIn(min = 58.dp).padding(start = 20.dp, end = 5.dp), verticalAlignment = Alignment.CenterVertically,
) {
    Box(Modifier.weight(1f).padding(vertical = 14.dp)) {
        if (typed.isEmpty()) Text(if (talked.on) "Listening" else hint, style = Type.input, color = Pi.colors.soft)
        BasicTextField(
            typed, { talked.stop(); type(it) }, Modifier.fillMaxWidth().onEnter { if (typed.isNotBlank()) send() }.semantics { contentDescription = hint }, textStyle = Type.input.copy(color = Pi.colors.text), cursorBrush = SolidColor(Pi.colors.text), maxLines = 5,
            keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = ImeAction.Send), keyboardActions = KeyboardActions(onSend = { if (typed.isNotBlank()) send() }),
        )
    }
    if (typed.isBlank() || talked.on) MicTap(field, typed, type)
    if (typed.isNotBlank()) IconTap(Paths.up, "Send", { talked.stop(); send() }, tint = Ink.ink, back = Ink.decide)
    else if (busy) IconTap(Paths.stop, "Stop", stop, tint = Pi.colors.onButton, back = Pi.colors.button)
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MoreSheet(talk: Talk, earlier: List<ChatLine>, time: Long, act: AskActions, close: () -> Unit) =
    ModalBottomSheet(close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Pi.colors.card, contentColor = Pi.colors.text) { MoreList(talk, earlier, time, act, close) }

@Composable
fun MoreList(talk: Talk, earlier: List<ChatLine>, time: Long, act: AskActions, close: () -> Unit) = Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 20.dp)) {
    act.talk?.let { TapRow("Talk it through", { close(); it() }, detail = "Pi reads the answer aloud and listens", start = { Glyph(Paths.mic, 24.dp) }) }
    if (canKeep(talk)) TapRow("Keep as a widget", { close(); act.widget() }, detail = "Stays on your page and is kept up to date", start = { Glyph(Paths.grid, 24.dp) })
    if (talk.parts.any { it is Part.Words }) TapRow("Continue in Pi Studio", { close(); act.studio() }, detail = "Shares what was said here", start = { Glyph(Paths.share, 24.dp) })
    val others = earlier.filter { it.id != talk.id }
    if (others.isNotEmpty()) Text("Earlier", style = Type.label, modifier = Modifier.padding(top = 10.dp).semantics { heading() })
    others.take(30).forEach { ChatRow(it, time) { close(); act.openChat(it.id) } }
}

@Composable
fun ChatRow(chat: ChatLine, time: Long, modifier: Modifier = Modifier, title: String = chat.title, mark: Dp = 34.dp, open: () -> Unit) =
    TapRow(title, open, modifier, detail = if (chat.running != null) "Still working" else ago(chat.updatedAt, time).replaceFirstChar(Char::uppercase), start = { RoleMark(Role.of(chat.role), mark) })

/** The conversation in plain words, for another app. */
fun summary(talk: Talk): String {
    var role = talk.parts.firstNotNullOfOrNull { (it as? Part.Passed)?.from } ?: talk.role
    val said = talk.parts.mapNotNull { part ->
        when (part) {
            is Part.Mine -> "Me: ${part.text}"
            is Part.Words -> "${Role.of(role).title}: ${part.text}"
            is Part.Passed -> { role = part.to; null }
            is Part.Looked -> part.tools.filter { it.state == Check.State.Done }.joinToString(", ") { it.label }.ifEmpty { null }?.let { "($it)" }
            else -> null
        }
    }
    // The newest matters most when it is too long to share whole.
    val kept = said.takeLastWhile(object : (String) -> Boolean { var left = 12_000; override fun invoke(line: String): Boolean { left -= line.length; return left > 0 } })
    return "Continue this conversation from my phone.\n\n" + (if (kept.size < said.size) "(The beginning is left out.)\n\n" else "") + kept.joinToString("\n\n")
}
