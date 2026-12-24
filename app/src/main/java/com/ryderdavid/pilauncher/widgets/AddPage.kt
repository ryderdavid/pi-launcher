package com.ryderdavid.pilauncher.widgets

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.semantics.Role as SemanticRole
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ryderdavid.pilauncher.ui.PageBack
import com.ryderdavid.pilauncher.house.HouseActions
import com.ryderdavid.pilauncher.pi.HouseNow
import com.ryderdavid.pilauncher.pi.Kind
import com.ryderdavid.pilauncher.pi.Thing
import com.ryderdavid.pilauncher.tiles.KeptTile
import com.ryderdavid.pilauncher.ui.Glyph
import com.ryderdavid.pilauncher.ui.Ink
import com.ryderdavid.pilauncher.ui.Look
import com.ryderdavid.pilauncher.ui.PageHead
import com.ryderdavid.pilauncher.ui.Paths
import com.ryderdavid.pilauncher.ui.Pi
import com.ryderdavid.pilauncher.ui.PiButton
import com.ryderdavid.pilauncher.ui.Type
import com.ryderdavid.pilauncher.ui.WriteBox
import kotlinx.coroutines.launch

private enum class From(val title: String) { House("House"), Apps("Apps"), Tiles("Tiles"), Pi("Ask Pi") }

@Immutable
class AddActions(val thing: (ThingPlace, Size) -> Unit = { _, _ -> }, val app: (Offer, Size) -> Unit = { _, _ -> }, val ask: (String, Size) -> Unit = { _, _ -> }, val tile: (KeptTile, Size) -> Unit = { _, _ -> }, /** Has Pi make a tile. */ val make: (String, Size) -> Unit = { _, _ -> }, /** How a thing was over the last day. */ val widget: WidgetActions = WidgetActions())

/** What can be put on the page from the house. A group or a plain fact about the house itself is left out. */
fun choices(house: HouseNow): List<Thing> = house.things.values.filter { it.answers && !it.group }.sortedWith(compareBy({ ORDER.indexOf(it.kind) }, { it.name }))
private val ORDER = listOf(Kind.Light, Kind.Heat, Kind.Lock, Kind.Door, Kind.Blind, Kind.Switch, Kind.Fan, Kind.Sensor, Kind.Scene, Kind.Script)

/** Choosing a new widget, with a look at it above. [offers] is null while the phone's apps are being asked. */
@Composable
fun AddPage(house: HouseNow, offers: List<Offers>?, mac: Boolean, clock: (Long) -> String, act: AddActions, close: () -> Unit, /** Tiles that come with the app. */ tiles: List<KeptTile> = emptyList(), /** A tile at work, as it will look. */ tileLook: @Composable (KeptTile, Size, Modifier) -> Unit = { _, _, _ -> }, /** Another app's widget as it will look. */ look: @Composable (Offer, Modifier) -> Unit) {
    PageBack(onBack = close)
    val things = remember(house.things) { choices(house) }
    val sources = From.entries.filter { it == From.Apps || it == From.House && things.isNotEmpty() || it == From.Tiles && (tiles.isNotEmpty() || mac) || it == From.Pi && mac }
    var from by rememberSaveable { mutableStateOf(sources.first()) }
    if (from !in sources) from = sources.first()
    var size by rememberSaveable { mutableStateOf(Size.Small) }
    var thingId by rememberSaveable { mutableStateOf<String?>(null) }
    var face by rememberSaveable { mutableStateOf(Face.Switch) }
    var offerKey by rememberSaveable { mutableStateOf<String?>(null) }
    var words by rememberSaveable { mutableStateOf("") }
    var wish by rememberSaveable { mutableStateOf("") }
    var find by rememberSaveable { mutableStateOf("") }
    var opened by rememberSaveable { mutableStateOf<String?>(null) }
    var tileId by rememberSaveable { mutableStateOf<String?>(null) }
    val tile = tiles.firstOrNull { it.id == tileId } ?: tiles.singleOrNull()
    val thing = things.firstOrNull { it.id == thingId }
    val offer = offers?.firstNotNullOfOrNull { app -> app.list.firstOrNull { it.key == offerKey } }
    val ready = when (from) { From.House -> thing != null; From.Apps -> offer != null; From.Tiles -> wish.isNotBlank() || tile != null; From.Pi -> words.isNotBlank() }
    // What was picked shows at the top, with what can be set about it.
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val up = { scope.launch { list.animateScrollToItem(0) }; Unit }
    val add = { when (from) { From.House -> act.thing(ThingPlace(thing!!.id, thing.name, face), size); From.Apps -> act.app(offer!!, size); From.Tiles -> if (wish.isNotBlank()) act.make(wish.trim(), size) else act.tile(tile!!, size); From.Pi -> act.ask(words, size) } }

    Column(Modifier.fillMaxSize().background(Pi.colors.page).windowInsetsPadding(WindowInsets.safeDrawing).imePadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(Modifier.widthIn(max = 640.dp).fillMaxSize()) {
            PageHead("New widget", close) { PiButton(if (from == From.Tiles && wish.isNotBlank()) "Make it" else "Add", add, look = Look.Decide, enabled = ready) }
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), list, contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                item("look") {
                    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(32.dp)).background(Ink.night).heightIn(min = 196.dp).padding(18.dp), Alignment.Center) {
                        CompositionLocalProvider(LocalContentColor provides Color.White) {
                            val wide = if (size == Size.Small) Modifier.fillMaxWidth(.55f) else Modifier.fillMaxWidth()
                            when {
                                // It only shows how it will look. Nothing in the house moves from here.
                                from == From.House && thing != null -> Box(wide.clearAndSetSemantics { }) { ShowThing(thing, face, size, house, clock, act.widget, HouseActions()); Box(Modifier.matchParentSize().clickable(enabled = false) {}) }
                                from == From.Apps && offer != null -> look(offer, wide)
                                from == From.Tiles && wish.isNotBlank() -> Column(wide.clip(RoundedCornerShape(28.dp)).background(Pi.colors.card).padding(16.dp), Arrangement.spacedBy(6.dp)) {
                                    Text(wish, style = Type.row, color = Pi.colors.text, maxLines = 4, overflow = TextOverflow.Ellipsis)
                                    Text("Pi makes it and tries it on this phone. You see it before you keep it.", style = Type.note, color = Pi.colors.soft)
                                }
                                from == From.Tiles && tile != null -> tileLook(tile, size, wide)
                                from == From.Pi -> Column(wide.clip(RoundedCornerShape(28.dp)).background(Pi.colors.card).padding(16.dp), Arrangement.spacedBy(6.dp)) {
                                    Text(words.ifBlank { "What you'd like to keep an eye on" }, style = Type.row, color = if (words.isBlank()) Pi.colors.soft else Pi.colors.text, maxLines = 3, overflow = TextOverflow.Ellipsis)
                                    Text("Pi's answer shows here, and says how old it is.", style = Type.note, color = Pi.colors.soft)
                                }
                                else -> Text(if (from == From.House) "Choose something below" else if (offers?.isEmpty() == true) "No app on this phone has a widget." else "Choose an app's widget below", style = Type.body)
                            }
                        }
                    }
                }
                if (sources.size > 1) item("from") {
                    // An answer is a sentence or two, so it starts with room for them.
                    Picks("From", sources.map { it to it.title }, from) { if (it == From.Pi && size == Size.Small) size = Size.Wide; if (it == From.Tiles) size = Size.Large else if (size == Size.Page) size = Size.Large; from = it }
                }
                if (from == From.Pi) {
                    item("words") { WriteBox("What should it show?", words, { words = it }, hint = "Such as: how clear is it tonight?", long = true) }
                    item("how") { Text("Pi works it out again while you use it, about once an hour, or once a day when it searches the web. It can only look, never do.", style = Type.note, color = Pi.colors.soft) }
                }
                if (from != From.Apps || offer != null) item("size") { Picks("Size", if (from == From.Tiles) TILE_SIZES else SIZES, size) { size = it } }
                if (from == From.Tiles && mac) {
                    item("wish") { WriteBox("Ask Pi for a tile", wish, { wish = it }, hint = "Such as: ${com.ryderdavid.pilauncher.tiles.TILE_IDEAS[0]}", long = true) }
                    if (wish.isBlank()) item("ideas") { Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) { com.ryderdavid.pilauncher.tiles.TILE_IDEAS.drop(1).forEach { PiButton(it, { wish = it }, look = Look.Tile) } } }
                }
                if (from == From.Tiles && tiles.size > 1) items(tiles, key = { "tile:${it.id}" }) { one ->
                    val on = one.id == tile?.id
                    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(if (on) Pi.colors.button else Pi.colors.tile).selectable(on, role = SemanticRole.RadioButton) { tileId = one.id; up() }.heightIn(min = 52.dp).padding(horizontal = 16.dp, vertical = 12.dp), Alignment.CenterStart) { Text(one.name, style = Type.row, color = if (on) Pi.colors.onButton else Pi.colors.text) }
                }
                if (from == From.House) {
                    val faces = thing?.let(::facesOf).orEmpty()
                    if (faces.size > 1) item("face") { Picks("As", faces, face) { face = it; if (it != Face.Switch) size = Size.Large } }
                    things.groupBy { t -> house.rooms.firstOrNull { it.id == t.room }?.name ?: "Elsewhere" }.toSortedMap(compareBy { name -> house.rooms.indexOfFirst { it.name == name }.let { if (it < 0) Int.MAX_VALUE else it } }).forEach { (room, here) ->
                        item("room:$room") { Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp)) { com.ryderdavid.pilauncher.ui.Heading(room); here.forEach { t -> ThingChoice(t, t.id == thingId) { thingId = t.id; if (facesOf(t).none { it.first == face }) { face = Face.Switch }; up() } } } }
                    }
                }
                if (from == From.Apps) {
                    if (offers == null) item("wait") { Text("Looking through your apps…", style = Type.body, color = Pi.colors.soft) }
                    else {
                        if (offers.size > 8) item("find") { WriteBox("Find an app", find, { find = it; scope.launch { list.scrollToItem((if (sources.size > 1) 2 else 1) + (if (offer != null) 1 else 0)) } }, // What is found belongs above the keyboard.
                             hint = "Find an app", named = false) }
                        val found = offers.filter { find.isBlank() || it.app.contains(find.trim(), true) || it.list.any { o -> o.name.contains(find.trim(), true) } }
                        if (found.isEmpty()) item("nothing") { Text(if (offers.isEmpty()) "No app on this phone has a widget." else "No app with a widget is called that.", style = Type.body, color = Pi.colors.soft) }
                        items(found, key = { "app:${it.app}/${it.packageName}" }) { app ->
                            AppOffers(app, open = opened == app.app || found.size == 1, offerKey, { opened = if (opened == app.app) null else app.app; if (opened != null && app.list.size == 1) app.list[0].let { offerKey = it.key; size = it.size; up() } }) { offerKey = it.key; size = it.size; up() }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ThingChoice(thing: Thing, on: Boolean, choose: () -> Unit) {
    val ink = if (on) Pi.colors.onButton else Pi.colors.text
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(if (on) Pi.colors.button else Pi.colors.tile).selectable(on, role = SemanticRole.RadioButton, onClick = choose).heightIn(min = 52.dp).padding(horizontal = 16.dp, vertical = 10.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Glyph(iconOf(thing), 22.dp, ink); Text(thing.name, style = Type.row, color = ink, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun AppOffers(app: Offers, open: Boolean, chosen: String?, toggle: () -> Unit, choose: (Offer) -> Unit) = Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Pi.colors.tile)) {
    Row(Modifier.fillMaxWidth().clickable(role = SemanticRole.Button, onClick = toggle).heightIn(min = 60.dp).padding(horizontal = 16.dp, vertical = 10.dp).semantics { stateDescription = if (open) "Open" else "Closed" }, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        PackageIcon(app.packageName, 36.dp)
        Text(app.app, style = Type.row, modifier = Modifier.weight(1f))
        Text(if (app.list.size == 1) "1 widget" else "${app.list.size} widgets", style = Type.note, color = Pi.colors.soft)
    }
    if (open) Column(Modifier.padding(start = 10.dp, end = 10.dp, bottom = 10.dp), Arrangement.spacedBy(6.dp)) {
        app.list.forEach { offer ->
            val on = offer.key == chosen
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(if (on) Pi.colors.button else Pi.colors.card).selectable(on, role = SemanticRole.RadioButton) { choose(offer) }.heightIn(min = 48.dp).padding(horizontal = 14.dp, vertical = 12.dp), Alignment.CenterStart) {
                Text(offer.name, style = Type.label, color = if (on) Pi.colors.onButton else Pi.colors.text)
            }
        }
    }
}
