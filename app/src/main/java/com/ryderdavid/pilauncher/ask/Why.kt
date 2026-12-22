package com.ryderdavid.pilauncher.ask

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role as SemanticRole
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.ryderdavid.pilauncher.pi.ChatLine
import com.ryderdavid.pilauncher.pi.Chats
import com.ryderdavid.pilauncher.pi.Part
import com.ryderdavid.pilauncher.pi.Reasons
import com.ryderdavid.pilauncher.pi.Source
import com.ryderdavid.pilauncher.pi.Talk
import com.ryderdavid.pilauncher.ui.Glyph
import com.ryderdavid.pilauncher.ui.IconTap
import com.ryderdavid.pilauncher.ui.Look
import com.ryderdavid.pilauncher.ui.Paths
import com.ryderdavid.pilauncher.ui.Pi
import com.ryderdavid.pilauncher.ui.PiButton
import com.ryderdavid.pilauncher.ui.Role
import com.ryderdavid.pilauncher.ui.Type
import com.ryderdavid.pilauncher.ui.ago

private fun sureness(sure: String) = when (sure) { "quite" -> "Quite sure" to .86f; "fairly" -> "Fairly sure" to .58f; else -> "Guessing" to .3f }

/** How sure Pi is, and each reason with where it comes from. A tap shows the words it rests on. */
@Composable
fun WhyPart(why: Reasons, talk: Talk, picked: Int?, texts: Map<Int, Chats.Text>, open: (Int) -> Unit) = Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
    val role = Role.of(talk.role)
    val (words, part) = sureness(why.sure)
    val full by animateFloatAsState(part, label = "sure")
    Row(Modifier.padding(horizontal = 4.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Box(Modifier.weight(1f).height(10.dp).clip(RoundedCornerShape(5.dp)).background(Pi.colors.line)) { Box(Modifier.fillMaxWidth(full).fillMaxHeight().clip(RoundedCornerShape(5.dp)).background(if (Pi.colors.dark) Pi.colors.link else role.color)) }
        Text(words, style = Type.label, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
    }
    why.claims.forEach { claim ->
        val source = talk.sources.firstOrNull { it.n == claim.source }
        val out = claim.source in talk.without
        val checked = claim.checked && texts[claim.source] !is Chats.Text.Gone
        val on = picked == claim.source
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(if (on) role.tint else Pi.colors.tile).selectable(on, role = SemanticRole.Button) { open(claim.source) }.heightIn(min = 60.dp).padding(start = 16.dp, end = 10.dp, top = 9.dp, bottom = 9.dp),
            Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(claim.claim, style = Type.row, textDecoration = if (out) TextDecoration.LineThrough else null)
                Text(if (out) "Left out by you" else source?.title ?: "Source ${claim.source}", style = Type.note, color = Pi.colors.soft, modifier = Modifier.padding(top = 2.dp))
                if (!out && !checked) Text("Not checked", style = Type.note, color = Pi.colors.bad)
            }
            Glyph(Paths.chevron, 18.dp, Pi.colors.soft)
        }
    }
}

/** The sources in the order they matter: those behind the last reasons first. */
fun inOrder(talk: Talk): List<Source> {
    val claimed = talk.parts.filterIsInstance<Part.Why>().lastOrNull()?.why?.claims.orEmpty().map { it.source }.distinct()
    return claimed.mapNotNull { n -> talk.sources.firstOrNull { it.n == n } } + talk.sources.filter { it.n !in claimed }
}

/** Where the words of a quote are in a text, however either was broken into lines. */
fun findQuote(text: String, quote: String): List<IntRange> {
    val parts = quote.split(Regex("""…|\.\.\.|\[[^\]]*]""")).map { part -> Regex("""[\p{L}\p{N}]+""").findAll(part).joinToString("""[^\p{L}\p{N}]+""") { it.value } }.filter { it.isNotEmpty() }
    var from = 0
    return parts.map { part ->
        val found = Regex("""(?<![\p{L}\p{N}])$part(?![\p{L}\p{N}])""", RegexOption.IGNORE_CASE).find(text, from)?.range ?: return emptyList()
        from = found.last + 1
        found
    }
}

/** Paragraphs short enough to draw, each with where it starts. */
private fun paragraphs(text: String): List<Pair<Int, String>> = buildList {
    var at = 0
    for (line in text.split('\n')) {
        var start = 0
        while (start < line.length) {
            val end = if (line.length - start <= 1200) line.length else line.lastIndexOf(' ', start + 1000).let { if (it <= start) start + 1000 else it }
            if (line.substring(start, end).isNotBlank()) add(at + start to line.substring(start, end))
            start = end
        }
        at += line.length + 1
    }
}

class WhyActions(val open: (Int) -> Unit = {}, val leaveOut: (List<Int>) -> Unit = {}, /** Shows the page itself. */ val page: (String) -> Unit = {}, val openChat: (String) -> Unit = {})

/** One source beside the answer: its own words, with those that count marked. [close] on the closed phone, where it covers the conversation. */
@Composable
fun SourcePage(talk: Talk, picked: Int?, texts: Map<Int, Chats.Text>, time: Long, act: WhyActions, modifier: Modifier = Modifier, earlier: List<ChatLine> = emptyList(), close: (() -> Unit)? = null) {
    if (close != null) BackHandler(onBack = close)
    val role = Role.of(talk.role)
    val order = inOrder(talk)
    val source = order.firstOrNull { it.n == picked } ?: order.firstOrNull()
    Column(modifier.fillMaxSize().background(role.tint).windowInsetsPadding(WindowInsets.safeDrawing).padding(start = 18.dp, end = 18.dp, top = 10.dp, bottom = 12.dp), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
        if (source == null) return@Column Earlier(talk, earlier, time, act, close)
        val text = texts[source.n]
        LaunchedEffect(talk.id, source.n) { act.open(source.n) }
        Row(Modifier.widthIn(max = 640.dp).fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            if (close != null) IconTap(Paths.back, "Back", close, size = 24.dp)
            Column(Modifier.weight(1f)) {
                Text(source.title, style = Type.heading, modifier = Modifier.semantics { heading() })
                Text(listOfNotNull(source.detail, "read ${ago(source.at, time)}").joinToString(" · "), style = Type.note, color = Pi.colors.soft)
            }
            if (source.url != null) IconTap(Paths.globe, "Open the page", { act.page(source.url) })
        }
        val claims = talk.parts.filterIsInstance<Part.Why>().lastOrNull()?.why?.claims.orEmpty().filter { it.source == source.n }
        val out = source.n in talk.without
        Box(Modifier.weight(1f).widthIn(max = 640.dp).fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(Pi.colors.card).alpha(if (out) .6f else 1f)) {
            when (text) {
                is Chats.Text.Here -> {
                    val marks = remember(text, claims) { claims.flatMap { findQuote(text.text, it.quote) } }
                    val pieces = remember(text) { paragraphs(text.text) }
                    val list = rememberLazyListState()
                    val first = pieces.indexOfFirst { (at, words) -> marks.any { it.first < at + words.length && it.last >= at } }
                    LaunchedEffect(source.n, first) { list.scrollToItem((first - 1).coerceAtLeast(0)) }
                    val mark = role.mark
                    SelectionContainer {
                        LazyColumn(Modifier.fillMaxSize(), list, PaddingValues(18.dp, 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            if (claims.any { !it.checked }) item { Text("Pi's words weren't found in here, so a reason that rests on them isn't checked.", style = Type.label, color = Pi.colors.bad) }
                            if (pieces.isEmpty()) item { Text("There was no text in it.", style = Type.body, color = Pi.colors.soft) }
                            itemsIndexed(pieces) { _, (at, words) ->
                                Text(buildAnnotatedString {
                                    append(words)
                                    marks.forEach { m -> val from = (m.first - at).coerceAtLeast(0); val to = (m.last + 1 - at).coerceAtMost(words.length); if (from < to) addStyle(SpanStyle(background = mark), from, to) }
                                }, style = Type.body)
                            }
                        }
                    }
                }
                is Chats.Text.Gone -> Note(text.why)
                Chats.Text.Away -> Column(Modifier.padding(18.dp), Arrangement.spacedBy(12.dp)) { Text("Your Mac can't be reached, so this can't be shown now.", style = Type.body); PiButton("Try again", { act.open(source.n) }, look = Look.Tile) }
                else -> Note("Fetching it from your Mac…")
            }
        }
        FlowRow(Modifier.widthIn(max = 640.dp).fillMaxWidth(), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
            PiButton(if (out) "Count it again" else "Don't count this", { act.leaveOut(if (out) talk.without - source.n else talk.without + source.n) }, Modifier.weight(1f), if (out) Look.Main else Look.Outline, enabled = !talk.busy)
            if (order.size > 1) PiButton("Next source", { act.open(order[(order.indexOf(source) + 1) % order.size].n) }, look = Look.Tile)
        }
    }
}
@Composable
private fun Note(text: String) = Text(text, style = Type.body, modifier = Modifier.padding(18.dp).semantics { liveRegion = LiveRegionMode.Polite })

/** Before anything was read there is something useful here too. */
@Composable
private fun Earlier(talk: Talk, earlier: List<ChatLine>, time: Long, act: WhyActions, close: (() -> Unit)?) = LazyColumn(Modifier.widthIn(max = 640.dp).fillMaxWidth()) {
    item { Row(verticalAlignment = Alignment.CenterVertically) { if (close != null) IconTap(Paths.back, "Back", close); Text("What Pi reads for an answer shows up here, so you can check it.", style = Type.body, color = Pi.colors.soft, modifier = Modifier.padding(vertical = 8.dp)) } }
    val others = earlier.filter { it.id != talk.id }.take(30)
    if (others.isNotEmpty()) item { Text("Earlier", style = Type.heading, modifier = Modifier.padding(top = 8.dp).semantics { heading() }) }
    items(others, key = { it.id }) { ChatRow(it, time) { act.openChat(it.id) } }
}
