package com.ryderdavid.pilauncher.read

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.ryderdavid.pilauncher.ui.once
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role as SemanticRole
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ryderdavid.pilauncher.ask.rememberClock
import com.ryderdavid.pilauncher.pi.Contact
import com.ryderdavid.pilauncher.pi.Days
import com.ryderdavid.pilauncher.pi.Kept
import com.ryderdavid.pilauncher.pi.Now
import com.ryderdavid.pilauncher.pi.Saved
import com.ryderdavid.pilauncher.pi.Shelf
import com.ryderdavid.pilauncher.pi.Stop
import com.ryderdavid.pilauncher.ui.Glyph
import com.ryderdavid.pilauncher.ui.IconTap
import com.ryderdavid.pilauncher.ui.Look
import com.ryderdavid.pilauncher.ui.PageHead
import com.ryderdavid.pilauncher.ui.Paths
import com.ryderdavid.pilauncher.ui.Pi
import com.ryderdavid.pilauncher.ui.PiButton
import com.ryderdavid.pilauncher.ui.TapRow
import com.ryderdavid.pilauncher.ui.Type
import com.ryderdavid.pilauncher.ui.ago
import java.time.Instant
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale

@Immutable
class ReadingActions(val open: (Saved) -> Unit = {}, val read: (Saved, Boolean) -> Unit = { _, _ -> }, val connect: () -> Unit = {}, val close: () -> Unit = {})

/** What to read in the time there is. [head] is the row of launcher pages on the closed phone, and [foot] is what stays at the bottom. */
@Composable
fun ReadingPage(shelf: Shelf?, stops: Map<String, Stop>, days: Days?, now: Now, time: Long, zone: ZoneId, act: ReadingActions, modifier: Modifier = Modifier, head: (@Composable () -> Unit)? = null, foot: @Composable () -> Unit = {}) {
    BackHandler(onBack = act.close)
    var room by rememberSaveable { mutableStateOf(Room.Tonight) }
    val clock = rememberClock()
    Box(modifier.fillMaxSize().background(Pi.colors.page).windowInsetsPadding(WindowInsets.safeDrawing), Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 640.dp).fillMaxSize()) {
            if (head != null) head() else PageHead("Reading", act.close)
            val unread = shelf?.items?.count { !it.done } ?: 0
            if (shelf != null && unread > 0) Chips(room, unread) { room = it }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = if (shelf != null && unread > 0) 0.dp else 12.dp, bottom = 16.dp), Arrangement.spacedBy(10.dp)) {
                when {
                    now.contact == Contact.NotPaired || now.contact == Contact.Revoked -> Say("Your reading list lives on your Mac", "Connect this phone to it once, and what you save in Obsidian shows up here.") { PiButton("Connect", act.connect) }
                    shelf == null -> if (now.contact == Contact.Away) Say("Your Mac can't be reached", "Your list comes to this phone the first time they meet.") else Say("Getting your list from your Mac", "This takes a moment the first time.")
                    shelf.items.isEmpty() || unread == 0 -> Nothing(shelf)
                    else -> {
                        shelf.problem?.let { Text("$it This is from ${ago(shelf.at, time)}.", style = Type.note, color = Pi.colors.soft, modifier = Modifier.padding(horizontal = 4.dp)) }
                        val picks = remember(shelf, stops, days, room, time / 60_000) { picks(shelf, stops, days, room, time, zone, clock) }
                        if (picks.none != null) Say(picks.none, "Everything you saved is still there.") { PiButton("See all $unread", { room = Room.All }) }
                        picks.lead?.let { Lead(it, act) }
                        // One a day, so it is worth looking at.
                        val kept = shelf.kept.takeIf { it.isNotEmpty() }?.let { it[((time / 86_400_000) % it.size).toInt()] }
                        if (picks.carry != null || kept != null && picks.lead != null) Tiles(picks.carry, kept, zone, act)
                        picks.more.take(if (room == Room.All) Int.MAX_VALUE else 6).forEach { one -> androidx.compose.runtime.key(one.item.id) { PickRow(one, act) } }
                    }
                }
                val done = shelf?.items.orEmpty().filter { it.done }
                if (done.isNotEmpty() && (room == Room.All || unread == 0)) Done(done, act)
            }
            foot()
        }
    }
}

@Composable
private fun Chips(room: Room, all: Int, choose: (Room) -> Unit) = Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 12.dp).selectableGroup().semantics { contentDescription = "How long have you got" }, Arrangement.spacedBy(6.dp)) {
    Room.entries.forEach { one ->
        val on = one == room
        Box(Modifier.clip(RoundedCornerShape(24.dp)).background(if (on) Pi.colors.button else Pi.colors.tile).selectable(on, role = SemanticRole.RadioButton) { choose(one) }.heightIn(min = 48.dp).padding(horizontal = 15.dp, vertical = 12.dp), Alignment.Center) {
            Text(when (one) { Room.Tonight -> "Tonight"; Room.Ten -> "10 minutes"; Room.Deep -> "Deep"; Room.All -> "All $all" }, style = Type.label, color = if (on) Pi.colors.onButton else Pi.colors.text, softWrap = false)
        }
    }
}

@Composable
private fun Say(title: String, text: String, button: (@Composable () -> Unit)? = null) = Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(Pi.colors.tile).padding(18.dp), Arrangement.spacedBy(8.dp)) {
    Text(title, style = Type.heading, modifier = Modifier.semantics { heading() })
    Text(text, style = Type.body)
    button?.invoke()
}

/** How to save something, with the line to write. */
@Composable
private fun Nothing(shelf: Shelf) = Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(Pi.colors.tile).padding(18.dp), Arrangement.spacedBy(10.dp)) {
    Text(if (!shelf.connected) "There is no reading list yet" else if (shelf.items.isEmpty()) "Your reading list is empty" else "You've read everything", style = Type.heading, modifier = Modifier.semantics { heading() })
    Text(if (shelf.connected) "To save something, add a line like this to the note Reading List in Obsidian:" else "Make a note called Reading List in the Resources folder of your Obsidian vault on the Mac, with a line like this for each page:", style = Type.body)
    SelectionContainer { Text("- [ ] [Title](https://address)", style = Type.body.copy(fontFamily = FontFamily.Monospace), modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Pi.colors.page).padding(14.dp)) }
    Text("It shows up here within a few minutes, ready to read anywhere.", style = Type.body)
}

/** Four sets of colours for the picture, so two picks in a row don't look the same. */
private val ART = listOf(
    listOf(0xFF7C1F2B, 0xFFA63137, 0xFFCF5247, 0xFF2F8D92, 0xFFA5DCD6, 0xFF4E121D), listOf(0xFF14304A, 0xFF1F4E78, 0xFF2D6792, 0xFFB0641C, 0xFFF3A071, 0xFF0D2235),
    listOf(0xFF0A4B48, 0xFF0B6F6A, 0xFF2C8A80, 0xFFB08A1A, 0xFFFFCF33, 0xFF06302F), listOf(0xFF38265E, 0xFF533A86, 0xFF7A5BB5, 0xFF1F7A63, 0xFFA5DCD6, 0xFF221640),
).map { set -> set.map { Color(it) } }
private val SHAPES = listOf(
    "M0 0h380v210C330 230 300 190 250 200S170 250 110 226S40 190 0 206z", "M60 0h320v150c-40 24-70-14-116-4s-60 54-108 34S70 90 60 0z", "M130 0h210c6 50-20 92-62 98s-52 34-86 22S126 60 130 0z",
    "M176 0h118c4 34-14 60-42 66s-34 18-52 8S170 34 176 0z", "M0 206c40-16 62-4 110 20c-22-40-14-72 12-96c-6 42 10 66 34 50c-20-60-60-70-92-60S6 160 0 206z",
)
private val STARS = listOf(Offset(42f, 48f) to 2.5f, Offset(92f, 86f) to 1.5f, Offset(336f, 60f) to 3f, Offset(356f, 132f) to 1.8f, Offset(300f, 172f) to 2f, Offset(220f, 40f) to 4f, Offset(246f, 58f) to 2.5f, Offset(208f, 62f) to 2f, Offset(24f, 130f) to 1.8f)

@Composable
private fun Lead(pick: Pick, act: ReadingActions) {
    val art = ART[Math.floorMod(pick.item.id.hashCode(), ART.size)]
    val shapes = remember { SHAPES.map { PathParser().parsePathString(it).toPath() } }
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(art[0]).clickable(onClickLabel = opens(pick), role = SemanticRole.Button) { act.open(pick.item) }) {
        Box(Modifier.matchParentSize().drawWithCache { once {
            // The picture stays in the upper part, so the words below it are always on plain colour.
            scale(size.width / 380f, minOf(size.height * .62f, size.width * .6f) / 235f, Offset.Zero) {
                shapes.forEachIndexed { i, shape -> drawPath(shape, art[i + 1]) }
                STARS.forEach { (at, r) -> drawCircle(Color.White, r, at) }
            }
        } })
        Column(Modifier.fillMaxWidth().padding(top = if (LocalDensity.current.fontScale > 1.4f) 96.dp else 150.dp)) {
            Row(Modifier.fillMaxWidth().background(androidx.compose.ui.graphics.Brush.verticalGradient(0f to Color.Transparent, .22f to art[0].copy(alpha = .94f), 1f to art[0])).padding(start = 20.dp, end = 12.dp, top = 26.dp, bottom = 14.dp), Arrangement.spacedBy(8.dp), Alignment.Bottom) {
                Column(Modifier.weight(1f)) {
                    Text(pick.item.title, style = Type.title.copy(fontSize = Type.title.fontSize * .93f), color = Color.White, modifier = Modifier.semantics { heading() })
                    Text(line(pick), style = Type.body, color = Color.White, modifier = Modifier.padding(top = 6.dp))
                }
                IconTap(Paths.check, "Mark as read in Obsidian", { act.read(pick.item, true) }, size = 22.dp, tint = Color(0xFF10212E), back = Color.White)
            }
        }
    }
}
private fun length(pick: Pick) = when { pick.left != null && pick.begun -> "${minutes(pick.left)} left"; pick.left != null -> minutes(pick.left); pick.item.state == "waiting" -> "Your Mac is fetching it"; else -> "Opens the page" }
private fun line(pick: Pick) = listOf("${length(pick)}.", pick.why).filter { it.isNotBlank() }.joinToString(" ")
private fun opens(pick: Pick) = if (pick.item.state == "none") "Open the page" else if (pick.begun) "Carry on reading" else "Read"

@Composable
private fun Tiles(carry: Pick?, kept: Kept?, zone: ZoneId, act: ReadingActions) {
    val first: (@Composable (Modifier) -> Unit)? = carry?.let { { modifier ->
        Column(modifier.clip(RoundedCornerShape(28.dp)).background(Color(0xFF1F4E78)).clickable(role = SemanticRole.Button) { act.open(it.item) }.padding(16.dp), Arrangement.spacedBy(8.dp)) {
            Text("Carry on reading", style = Type.note, color = Color.White)
            Text(it.item.title, style = Type.row.copy(fontSize = Type.input.fontSize), color = Color.White)
            Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(Color(0xFF4D779B)).semantics { contentDescription = "${(it.share * 100).toInt()} percent read" }) { Box(Modifier.fillMaxWidth(it.share).fillMaxHeight().clip(RoundedCornerShape(3.dp)).background(Color.White)) }
            Text(length(it), style = Type.note, color = Color.White)
        }
    } }
    val second: (@Composable (Modifier) -> Unit)? = kept?.let { { modifier ->
        val month = Instant.ofEpochMilli(it.at).atZone(zone).month.getDisplayName(TextStyle.FULL, Locale.getDefault())
        Column(modifier.clip(RoundedCornerShape(28.dp)).background(Pi.colors.tile).padding(16.dp).semantics(mergeDescendants = true) {}, Arrangement.spacedBy(8.dp)) {
            Text("You highlighted in $month", style = Type.note, color = Pi.colors.soft)
            Text("“${inShort(it.text)}”", style = Type.row.copy(fontWeight = androidx.compose.ui.text.font.FontWeight(500), lineHeight = Type.note.lineHeight))
        }
    } }
    val tiles = listOfNotNull(first, second)
    if (tiles.size == 1 || LocalDensity.current.fontScale > 1.4f) tiles.forEach { it(Modifier.fillMaxWidth()) }
    else Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), Arrangement.spacedBy(10.dp)) { tiles.forEach { it(Modifier.weight(1f).heightIn(min = 160.dp).fillMaxHeight()) } }
}

@Composable
private fun PickRow(pick: Pick, act: ReadingActions) = TapRow(
    pick.item.title, { act.open(pick.item) }, Modifier.clip(RoundedCornerShape(18.dp)), detail = line(pick),
    start = { Box(Modifier.size(54.dp).clip(RoundedCornerShape(16.dp)).background(ART[Math.floorMod(pick.item.id.hashCode(), ART.size)][1]), Alignment.Center) { Glyph(if (pick.item.state == "none") Paths.globe else Paths.note, 26.dp, Color.White) } },
    end = { IconTap(Paths.check, "Mark ${pick.item.title} as read", { act.read(pick.item, true) }, size = 21.dp, tint = Pi.colors.soft) },
)

@Composable
private fun Done(items: List<Saved>, act: ReadingActions) {
    var open by rememberSaveable { mutableStateOf(false) }
    TapRow(if (open) "Read" else "${items.size} read", { open = !open }, end = { Text(if (open) "Hide" else "Show", style = Type.label, modifier = Modifier.padding(horizontal = 8.dp)) })
    if (open) items.forEach { item ->
        TapRow(item.title, { act.open(item) }, detail = item.site, lines = 1, end = { PiButton("Not read", { act.read(item, false) }, look = Look.Tile) })
    }
}
