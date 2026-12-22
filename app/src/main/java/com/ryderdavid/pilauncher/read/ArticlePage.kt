package com.ryderdavid.pilauncher.read

import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role as SemanticRole
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.ryderdavid.pilauncher.R
import com.ryderdavid.pilauncher.ask.SayBar
import com.ryderdavid.pilauncher.pi.Article
import com.ryderdavid.pilauncher.pi.Mark
import com.ryderdavid.pilauncher.pi.Opened
import com.ryderdavid.pilauncher.pi.Piece
import com.ryderdavid.pilauncher.pi.Saved
import com.ryderdavid.pilauncher.pi.Stop
import com.ryderdavid.pilauncher.ui.IconTap
import com.ryderdavid.pilauncher.ui.Look
import com.ryderdavid.pilauncher.ui.Paths
import com.ryderdavid.pilauncher.ui.Pi
import com.ryderdavid.pilauncher.ui.PiButton
import com.ryderdavid.pilauncher.ui.Role
import com.ryderdavid.pilauncher.ui.RoleMark
import com.ryderdavid.pilauncher.ui.Type
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext
import java.io.File

private val Literata = FontFamily(Font(R.font.literata), Font(R.font.literata_bold, FontWeight(600)))
private object Book {
    val title = TextStyle(fontFamily = Literata, fontSize = 25.sp, lineHeight = 1.18.em, fontWeight = FontWeight(600), letterSpacing = (-.01).em)
    val head = TextStyle(fontFamily = Literata, fontSize = 20.sp, lineHeight = 1.25.em, fontWeight = FontWeight(600))
    val text = TextStyle(fontFamily = Literata, fontSize = 17.sp, lineHeight = 1.5.em)
}
/** Behind what the owner kept. */
private val keptColor: Color @Composable get() = if (Pi.colors.dark) Color(0xFF1D5450) else Color(0xFFCFE6E4)
private val KEEPS = setOf("p", "q", "li")

@Immutable
class ArticleActions(
    /** Keeps a paragraph, or takes it out again. */ val tap: (Int, String) -> Unit = { _, _ -> }, val write: (String) -> Unit = {}, val undo: (Mark) -> Unit = {}, val read: (Boolean) -> Unit = {},
    val page: () -> Unit = {}, val ask: ((String) -> Unit)? = null, val margin: (() -> Unit)? = null, val stopAt: (Stop) -> Unit = {}, val again: () -> Unit = {}, val close: () -> Unit = {},
)

/** An article in plain words. It opens where the owner stopped. [notice] is what was just done, with its undo. */
@Composable
fun ArticlePage(item: Saved, opened: Opened, marks: List<Mark>, stop: Stop?, picture: (Int) -> File, drawn: Int, act: ArticleActions, modifier: Modifier = Modifier, notice: @Composable () -> Unit = {}) {
    BackHandler(onBack = act.close)
    val article = (opened as? Opened.Here)?.article
    val list = rememberLazyListState()
    val left by remember(article, item) { derivedStateOf { article?.let { minutesLeft(it.minutes, share(it, list.firstVisibleItemIndex - 1, 0f, !list.canScrollForward && list.layoutInfo.totalItemsCount > 0)) } } }
    Column(modifier.fillMaxSize().background(Pi.colors.page).windowInsetsPadding(WindowInsets.safeDrawing), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconTap(Paths.back, "Back", act.close, size = 24.dp)
            Text(left?.let { if (it == article!!.minutes) minutes(it) else "${minutes(it)} left" }.orEmpty(), style = Type.note, color = Pi.colors.soft, modifier = Modifier.weight(1f).padding(start = 4.dp))
            if (act.margin != null && article != null) IconTap(Paths.note, if (marks.isEmpty()) "In the margin" else "In the margin, ${marks.size}", act.margin, tint = if (marks.isEmpty()) Pi.colors.text else Pi.colors.link)
            IconTap(Paths.globe, "Open the page", act.page)
            IconTap(Paths.check, if (item.done) "Read. Put it back on the list" else "Mark as read", { act.read(!item.done) }, tint = if (item.done) Pi.colors.onButton else Pi.colors.text, back = if (item.done) Pi.colors.button else Color.Transparent)
        }
        when (opened) {
            is Opened.Here -> Words(item, opened.article, marks, stop, list, picture, drawn, act, Modifier.weight(1f))
            Opened.Coming -> Column(Modifier.weight(1f).widthIn(max = 640.dp).fillMaxWidth().padding(28.dp)) { Text(item.title, style = Book.title); Text("Getting it from your Mac", style = Type.body, color = Pi.colors.soft, modifier = Modifier.padding(top = 10.dp)) }
            else -> Column(Modifier.weight(1f).widthIn(max = 640.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(28.dp), Arrangement.spacedBy(12.dp)) {
                Text(item.title, style = Book.title, modifier = Modifier.semantics { heading() })
                Text((opened as? Opened.None)?.why ?: "This one isn't on your phone yet, and your Mac can't be reached.", style = Type.answer)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { PiButton("Open the page", act.page); if (item.state != "none") PiButton("Try again", act.again, look = Look.Tile) }
            }
        }
        Box(Modifier.widthIn(max = 640.dp).padding(horizontal = 14.dp, vertical = 4.dp)) { notice() }
    }
}

private fun share(article: Article, block: Int, part: Float, end: Boolean): Float {
    val all = article.before.last()
    if (end || all == 0) return 1f
    val at = block.coerceIn(0, article.blocks.size)
    val here = article.before[at] + if (block in article.blocks.indices) (article.before[at + 1] - article.before[at]) * part else 0f
    return (here / all).coerceIn(0f, 1f)
}

@Composable
private fun Words(item: Saved, article: Article, marks: List<Mark>, stop: Stop?, list: androidx.compose.foundation.lazy.LazyListState, picture: (Int) -> File, drawn: Int, act: ArticleActions, modifier: Modifier) {
    val kept = remember(marks) { marks.filter { it.kind == "keep" }.map { it.text }.toSet() }
    // Once for each opening. After a fold the list itself still knows where it was.
    var there by rememberSaveable(item.id) { mutableStateOf(false) }
    val say by rememberUpdatedState(act.stopAt)
    LaunchedEffect(article.id) {
        if (!there) {
            if (stop != null && (stop.block > 0 || stop.part > 0) && stop.share < .97f) {
                list.scrollToItem(stop.block + 1)
                val size = list.layoutInfo.visibleItemsInfo.firstOrNull { it.index == stop.block + 1 }?.size ?: 0
                if (size > 0) list.scrollToItem(stop.block + 1, (size * stop.part).toInt())
            }
            there = true
        }
        // Only what the owner did counts. Opening something is not reading it.
        var first = true
        snapshotFlow { list.firstVisibleItemIndex to list.firstVisibleItemScrollOffset }.collectLatest {
            if (first) { first = false; return@collectLatest }
            kotlinx.coroutines.delay(300)
            say(here(article, list))
        }
    }
    DisposableEffect(article.id) { onDispose { if (list.lastScrolledForward || list.lastScrolledBackward) say(here(article, list)) } }
    LazyColumn(modifier.widthIn(max = 640.dp).fillMaxWidth(), list, PaddingValues(start = 18.dp, end = 18.dp, bottom = 24.dp)) {
        item { Column(Modifier.padding(start = 8.dp, end = 8.dp, top = 6.dp, bottom = 12.dp)) {
            Text(item.title, style = Book.title, modifier = Modifier.semantics { heading() })
            listOfNotNull(item.author, item.site).distinct().joinToString(", ").takeIf { it.isNotEmpty() }?.let { Text(it, style = Type.note, color = Pi.colors.soft, modifier = Modifier.padding(top = 6.dp)) }
        } }
        itemsIndexed(article.blocks) { i, piece -> if (piece.k == "img") Picture(picture(piece.n ?: 0), piece.t, drawn) else Paragraph(piece, piece.t in kept) { act.tap(i, piece.t) } }
        item { Column(Modifier.fillMaxWidth().padding(top = 18.dp, start = 8.dp, end = 8.dp), Arrangement.spacedBy(10.dp)) {
            PiButton(if (item.done) "Read. Ticked off in Obsidian" else "Mark as read", { act.read(!item.done) }, Modifier.fillMaxWidth(), if (item.done) Look.Tile else Look.Main, icon = Paths.check)
            PiButton("Open the page", act.page, Modifier.fillMaxWidth(), Look.Tile, icon = Paths.globe)
        } }
    }
}
private fun here(article: Article, list: androidx.compose.foundation.lazy.LazyListState): Stop {
    val first = list.layoutInfo.visibleItemsInfo.firstOrNull { it.index == list.firstVisibleItemIndex }
    val part = if (first == null || first.size == 0) 0f else (list.firstVisibleItemScrollOffset.toFloat() / first.size).coerceIn(0f, 1f)
    val block = list.firstVisibleItemIndex - 1
    return Stop(block.coerceAtLeast(0), if (block < 0) 0f else part, share(article, block, part, !list.canScrollForward))
}

@Composable
private fun Paragraph(piece: Piece, kept: Boolean, tap: () -> Unit) {
    if (piece.k == "h") return Text(piece.t, style = Book.head, modifier = Modifier.padding(start = 8.dp, end = 8.dp, top = 18.dp, bottom = 4.dp).semantics { heading() })
    if (piece.k == "code") return Box(Modifier.padding(horizontal = 8.dp, vertical = 8.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Pi.colors.tile).horizontalScroll(rememberScrollState()).padding(14.dp)) { Text(piece.t, style = Type.note.copy(fontFamily = FontFamily.Monospace), softWrap = false) }
    val tapped = if (piece.k in KEEPS) Modifier.clickable(onClickLabel = if (kept) "Take it out of the margin" else "Keep it in the margin", role = SemanticRole.Button, onClick = tap).semantics { if (kept) stateDescription = "Kept" } else Modifier
    Text(
        piece.t, style = if (piece.k == "q") Book.text.copy(fontStyle = FontStyle.Italic) else Book.text,
        modifier = Modifier.padding(start = if (piece.k == "p") 0.dp else 14.dp, top = 3.dp, bottom = 3.dp).fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(if (kept) keptColor else Color.Transparent).then(tapped).heightIn(min = 48.dp).padding(horizontal = 8.dp, vertical = 5.dp),
    )
}

@Composable
private fun Picture(file: File, words: String, drawn: Int) {
    val image by produceState<ImageBitmap?>(null, file, drawn) { if (value == null) value = withContext(Dispatchers.IO) { decode(file) } }
    val shown = image ?: return
    Column(Modifier.padding(horizontal = 8.dp, vertical = 10.dp)) {
        Image(shown, words.ifEmpty { "Picture from the article" }, Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color.White), contentScale = ContentScale.FillWidth)
        if (words.isNotEmpty()) Text(words, style = Type.note, color = Pi.colors.soft, modifier = Modifier.padding(top = 6.dp).semantics { })
    }
}
/** No bigger than the screen needs, so a huge picture can't use up the memory of the home screen. */
private fun decode(file: File): ImageBitmap? = runCatching {
    val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }.also { BitmapFactory.decodeFile(file.path, it) }
    if (size.outWidth <= 0 || size.outHeight <= 0) return null
    var by = 1
    while (size.outWidth / by > 1600 || size.outHeight / by > 2400) by *= 2
    BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = by })?.asImageBitmap()
}.getOrNull()

/** What the owner kept and wrote, beside the article or on a page of its own. */
@Composable
fun MarginPage(item: Saved, marks: List<Mark>, stuck: String?, typed: MutableState<String>, act: ArticleActions, modifier: Modifier = Modifier, /** Null beside the article. */ close: (() -> Unit)? = null, notice: @Composable () -> Unit = {}) {
    if (close != null) BackHandler(onBack = close)
    var words by typed
    val waits = marks.count { it.waits }
    Column(modifier.fillMaxSize().background(if (Pi.colors.dark) Pi.colors.card else Color(0xFFF3F5F4)).windowInsetsPadding(WindowInsets.safeDrawing).imePadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(start = if (close == null) 20.dp else 8.dp, end = 20.dp, top = 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            if (close != null) IconTap(Paths.back, "Back to the article", close, size = 24.dp)
            FlowRow(Modifier.weight(1f).heightIn(min = 48.dp), Arrangement.SpaceBetween, Arrangement.Center, itemVerticalAlignment = Alignment.CenterVertically) {
                Text("In the margin", style = Type.heading, modifier = Modifier.padding(end = 12.dp).semantics { heading() })
                Text(if (waits > 0) "$waits waiting for your Mac" else if (marks.isEmpty()) "Tap a paragraph to keep it" else "${marks.size} saved to Obsidian", style = Type.note, color = Pi.colors.soft, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            }
        }
        Column(Modifier.weight(1f).widthIn(max = 640.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 10.dp), Arrangement.spacedBy(10.dp)) {
            if (waits > 0 && stuck != null) Text(stuck, style = Type.note, color = Pi.colors.soft, modifier = Modifier.padding(horizontal = 4.dp))
            marks.sortedWith(compareBy<Mark>({ it.block ?: Int.MAX_VALUE }, { it.at })).forEach { mark -> androidx.compose.runtime.key(mark.id) {
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(if (mark.kind == "keep") keptColor else Pi.colors.page).padding(start = 16.dp, end = 6.dp, top = 4.dp, bottom = 12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(if (mark.kind == "keep") "Your highlight" else "Your note", style = Type.note, color = Pi.colors.soft, modifier = Modifier.weight(1f))
                        PiButton("Undo", { act.undo(mark) }, look = Look.Quiet)
                    }
                    Text(if (mark.kind == "keep") inShort(mark.text) else mark.text, style = Type.body, modifier = Modifier.padding(end = 10.dp))
                }
            } }
            item.note?.takeIf { it.summary.isNotEmpty() }?.let { note ->
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Pi.colors.page).padding(horizontal = 16.dp, vertical = 12.dp).semantics(mergeDescendants = true) {}, Arrangement.spacedBy(6.dp)) {
                    Text("From your note ${note.name}", style = Type.note, color = Pi.colors.soft); Text(note.summary, style = Type.body)
                }
            }
            act.ask?.let { ask ->
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Role.Desk.tint).padding(14.dp), Arrangement.spacedBy(10.dp)) {
                    Row(Modifier.semantics(mergeDescendants = true) {}, Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { RoleMark(Role.Desk, 28.dp); Text("Ask Desk about it", style = Type.label) }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { ASKS.forEach { PiButton(it, { ask(it) }, look = Look.Main) } }
                }
            }
        }
        Box(Modifier.widthIn(max = 640.dp).padding(horizontal = 14.dp)) { notice() }
        SayBar(words, { words = it }, false, { act.write(words); words = "" }, {}, Modifier.widthIn(max = 640.dp).padding(horizontal = 16.dp, vertical = 10.dp), "Write in the margin", Pi.colors.page)
    }
}
private val ASKS = listOf("Sum it up", "What should I try?")
