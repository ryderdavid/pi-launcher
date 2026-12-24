package com.ryderdavid.pilauncher.home

import com.ryderdavid.pilauncher.ui.sideways
import com.ryderdavid.pilauncher.voice.LocalDictation
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role as SemanticRole
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ryderdavid.pilauncher.apps.AppEntry
import com.ryderdavid.pilauncher.ui.AppTile
import com.ryderdavid.pilauncher.ui.IconTap
import com.ryderdavid.pilauncher.ui.Glyph
import com.ryderdavid.pilauncher.ui.Ink
import com.ryderdavid.pilauncher.ui.OnNight
import com.ryderdavid.pilauncher.ui.Paths
import com.ryderdavid.pilauncher.ui.Type

@Immutable
data class MainState(val time: String, val date: String, val dock: List<AppEntry> = emptyList(), val apps: List<AppEntry> = emptyList())

@Immutable
class MainActions(val open: (AppEntry) -> Unit = {}, val hold: (AppEntry) -> Unit = {}, val allApps: () -> Unit = {}, val search: () -> Unit = {}, val settings: () -> Unit = {}, /** Opens the bar, listening. */ val talk: (() -> Unit)? = null, /** Opens the brief. Null when no Mac is connected. */ val day: (() -> Unit)? = null, /** Goes to one of the launcher's pages. */ val tab: ((Tab) -> Unit)? = null, /** The pages there are now. */ val tabs: List<Tab> = Tab.entries, /** What the last page is called: without a house it holds only widgets. */ val house: String = Tab.House.title, /** Tiles with a page of their own, by key and name. They come after the others. */ val pages: List<Pair<String, String>> = emptyList(), val page: (String) -> Unit = {})

/** The launcher's pages, side by side. */
enum class Tab(val title: String) { Reading("Reading"), Now("Now"), House("House") }

/** The row of pages at the top, with Settings at its end. */
@Composable
fun Tabs(at: Tab?, act: MainActions, modifier: Modifier = Modifier, /** The page of a tile that is open. */ page: String? = null) = Row(modifier.fillMaxWidth().padding(start = 22.dp, end = 12.dp, top = 6.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
    val ink = LocalContentColor.current
    // They all fit unless the text is large. Then the one that is open scrolls into view.
    Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()).selectableGroup(), Arrangement.spacedBy(22.dp)) {
        val all = act.tabs.map { Triple(it.name, if (it == Tab.House) act.house else it.title, it) } + act.pages.map { (key, name) -> Triple(key, name, null) }
        all.forEach { (key, name, tab) ->
            val on = if (tab != null) page == null && tab == at else key == page
            val view = remember { BringIntoViewRequester() }
            LaunchedEffect(on) { if (on) view.bringIntoView() }
            Box(Modifier.bringIntoViewRequester(view).selectable(on, role = SemanticRole.Tab) { if (tab != null) act.tab?.invoke(tab) else act.page(key) }.heightIn(min = 48.dp).drawBehind { if (on) drawRect(ink, Offset(0f, size.height - 6.dp.toPx()), Size(size.width, 3.dp.toPx())) }, Alignment.Center) {
                Text(name, style = Type.input.copy(fontSize = 17.sp, fontWeight = FontWeight(if (on) 700 else 500)), color = if (on) ink else ink.copy(alpha = .82f), softWrap = false)
            }
        }
    }
    IconTap(Paths.sliders, "Settings", act.settings)
}

/** What every part of Main has: the night behind it, all apps a flick away, and Settings after a long press. */
@Composable
fun OnMain(act: MainActions, modifier: Modifier = Modifier, content: @Composable () -> Unit) = OnNight {
    Box(modifier.fillMaxSize().swipeUp(act.allApps).sideways(before = act.tab?.takeIf { Tab.Reading in act.tabs }?.let { go -> { go(Tab.Reading) } }, after = act.tab?.let { go -> { go(Tab.House) } }).pointerInput(Unit) { detectTapGestures(onLongPress = { act.settings() }) }) { content() }
}

/** Main on the closed phone. */
@Composable
fun CoverMain(state: MainState, act: MainActions, modifier: Modifier = Modifier, scroll: ScrollState = rememberScrollState(), strip: @Composable (Modifier) -> Unit = {}, cards: @Composable ColumnScope.() -> Unit = {}) = OnMain(act, modifier) {
    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
        if (act.tab != null) Tabs(Tab.Now, act)
        // Cards rest just above the dock, near the thumb, and scroll once there are many.
        BoxWithConstraints(Modifier.weight(1f)) {
            val room = maxHeight
            Column(Modifier.fillMaxWidth().verticalScroll(scroll).heightIn(min = room), Arrangement.SpaceBetween) {
                Clock(state, act, small = false)
                Column(Modifier.padding(start = 14.dp, end = 14.dp, top = 18.dp, bottom = 9.dp), Arrangement.spacedBy(9.dp), content = cards)
            }
        }
        strip(Modifier.padding(horizontal = 14.dp, vertical = 4.dp))
        Dock(state.dock, act, Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
        SearchBar(act, Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 10.dp))
    }
}

/** The house and the owner's widgets, with the row of pages above and the bar below. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HouseSide(act: MainActions, strip: @Composable (Modifier) -> Unit, modifier: Modifier = Modifier, scroll: ScrollState = rememberScrollState(), content: @Composable () -> Unit) = OnNight {
    Column(modifier.fillMaxSize().sideways(before = act.tab?.let { go -> { go(Tab.Now) } }, after = act.pages.firstOrNull()?.let { { act.page(it.first) } }).windowInsetsPadding(WindowInsets.safeDrawing)) {
        Tabs(Tab.House, act)
        Column(Modifier.weight(1f).verticalScroll(scroll).padding(bottom = 12.dp)) { content() }
        strip(Modifier.padding(horizontal = 14.dp, vertical = 4.dp))
        // While something is typed into a tile, the little room above the keyboard is for that.
        if (!WindowInsets.isImeVisible) SearchBar(act, Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 10.dp))
    }
}

/** One tile that has the whole page. It gets the height there is, and scrolls when it needs more. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TileSide(key: String, act: MainActions, strip: @Composable (Modifier) -> Unit, modifier: Modifier = Modifier, /** Null next to the page that has them. */ tabs: Boolean = true, scroll: ScrollState = rememberScrollState(), content: @Composable (room: androidx.compose.ui.unit.Dp) -> Unit) = OnNight {
    val at = act.pages.indexOfFirst { it.first == key }
    val next = act.pages.getOrNull(at + 1)?.first
    Column(modifier.fillMaxSize().sideways(before = { if (at > 0) act.page(act.pages[at - 1].first) else act.tab?.invoke(Tab.House) }, after = next?.let { { act.page(it) } }).windowInsetsPadding(WindowInsets.safeDrawing)) {
        if (tabs) Tabs(null, act, page = key)
        BoxWithConstraints(Modifier.weight(1f).padding(horizontal = 10.dp, vertical = 6.dp)) {
            val room = maxHeight
            Box(Modifier.fillMaxSize().clip(RoundedCornerShape(28.dp)).verticalScroll(scroll)) { content(room) }
        }
        strip(Modifier.padding(horizontal = 14.dp, vertical = 4.dp))
        // On the open phone the other page has the bar.
        if (tabs && !WindowInsets.isImeVisible) SearchBar(act, Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 10.dp))
    }
}

/** Pi's side of the open screen: the time, what needs the owner, and the bar. */
@Composable
fun NowSide(state: MainState, act: MainActions, modifier: Modifier = Modifier, /** The page on the other side. */ tab: Tab = Tab.Now, page: String? = null, scroll: ScrollState = rememberScrollState(), strip: @Composable (Modifier) -> Unit = {}, cards: @Composable ColumnScope.() -> Unit = {}) = OnMain(act, modifier) {
    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(start = 14.dp, end = 8.dp)) {
        if (act.tab != null) Tabs(tab, act, page = page)
        Column(Modifier.weight(1f).verticalScroll(scroll)) { Clock(state, act, small = true); Column(Modifier.padding(top = 10.dp), Arrangement.spacedBy(9.dp), content = cards) }
        strip(Modifier.padding(top = 8.dp))
        SearchBar(act, Modifier.padding(vertical = 11.dp))
    }
}

@Composable
private fun Clock(state: MainState, act: MainActions, small: Boolean) = Column(Modifier.padding(start = if (small) 8.dp else 22.dp, end = 22.dp, top = if (act.tab != null) 4.dp else if (small) 12.dp else 18.dp)) {
    Text(state.time, style = if (small) Type.clock.copy(fontSize = Type.clock.fontSize * .7f) else Type.clock, modifier = Modifier.semantics { heading() })
    val day = act.day
    if (day == null) Text(state.date, style = Type.body, modifier = Modifier.padding(top = 3.dp))
    else Row(
        Modifier.offset(x = (-10).dp).clip(RoundedCornerShape(24.dp)).clickable(onClickLabel = "Open your day", role = SemanticRole.Button, onClick = day).heightIn(min = 48.dp).padding(horizontal = 10.dp),
        Arrangement.spacedBy(4.dp), Alignment.CenterVertically,
    ) { Text(state.date, style = Type.body, modifier = Modifier.weight(1f, fill = false)); Glyph(Paths.chevron, 16.dp, Color.White) }
}

@Composable
fun Dock(apps: List<AppEntry>, act: MainActions, modifier: Modifier = Modifier) =
    Row(modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        apps.forEach { app -> AppTile(app, { act.open(app) }, { act.hold(app) }, named = false) }
    }

@Composable
fun SearchBar(act: MainActions, modifier: Modifier = Modifier, back: Color = Color.White, ink: Color = Ink.ink, soft: Color = Color(0xFF4A5C69)) = Row(
    modifier.fillMaxWidth().heightIn(min = 58.dp).clip(RoundedCornerShape(29.dp)).background(back).padding(horizontal = 5.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    IconTap(Paths.grid, "All apps", act.allApps, tint = ink)
    Text(
        "Ask or open anything", style = Type.input, color = soft,
        modifier = Modifier.weight(1f).clip(RoundedCornerShape(24.dp)).clickable(role = SemanticRole.Button, onClick = act.search).padding(horizontal = 6.dp, vertical = 13.dp),
    )
    val talk = act.talk
    if (talk != null && LocalDictation.current?.possible == true) IconTap(Paths.mic, "Talk", talk, tint = ink) else IconTap(Paths.search, "Search", act.search, tint = ink)
}

/**
 * A flick up opens all apps, as on every Android phone. Where the cards scroll, the flick counts
 * only once they are at their end, so reading down the page never opens apps by surprise.
 */
@Composable
private fun Modifier.swipeUp(then: () -> Unit): Modifier {
    val far = with(LocalDensity.current) { 60.dp.toPx() }
    val open by rememberUpdatedState(then)
    val pastTheEnd = remember(far) {
        object : NestedScrollConnection {
            var left = 0f
            var scrolled = false
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput) { left += available.y; if (consumed.y != 0f) scrolled = true }
                return Offset.Zero
            }
            override suspend fun onPreFling(available: Velocity): Velocity {
                if (!scrolled && left < -far) open()
                left = 0f; scrolled = false
                return Velocity.Zero
            }
        }
    }
    return nestedScroll(pastTheEnd).pointerInput(far) {
        var moved = 0f
        detectVerticalDragGestures(onDragStart = { moved = 0f }, onDragEnd = { if (moved < -far) open() }) { _, by -> moved += by }
    }
}
