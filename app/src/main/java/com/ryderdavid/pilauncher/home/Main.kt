package com.ryderdavid.pilauncher.home

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role as SemanticRole
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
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
class MainActions(val open: (AppEntry) -> Unit = {}, val hold: (AppEntry) -> Unit = {}, val allApps: () -> Unit = {}, val search: () -> Unit = {}, val settings: () -> Unit = {}, /** Opens the brief. Null when no Mac is connected. */ val day: (() -> Unit)? = null)

/** What every part of Main has: the night behind it, all apps a flick away, and Settings after a long press. */
@Composable
fun OnMain(act: MainActions, modifier: Modifier = Modifier, content: @Composable () -> Unit) = OnNight {
    Box(modifier.fillMaxSize().swipeUp(act.allApps).pointerInput(Unit) { detectTapGestures(onLongPress = { act.settings() }) }) { content() }
}

/** Main on the closed phone. */
@Composable
fun CoverMain(state: MainState, act: MainActions, modifier: Modifier = Modifier, scroll: ScrollState = rememberScrollState(), strip: @Composable (Modifier) -> Unit = {}, cards: @Composable ColumnScope.() -> Unit = {}) = OnMain(act, modifier) {
    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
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

/** Pi's side of the open screen: the time, what needs the owner, and the bar. */
@Composable
fun NowSide(state: MainState, act: MainActions, modifier: Modifier = Modifier, scroll: ScrollState = rememberScrollState(), strip: @Composable (Modifier) -> Unit = {}, cards: @Composable ColumnScope.() -> Unit = {}) = OnMain(act, modifier) {
    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(start = 14.dp, end = 8.dp)) {
        Column(Modifier.weight(1f).verticalScroll(scroll)) { Clock(state, act, small = true); Column(Modifier.padding(top = 10.dp), Arrangement.spacedBy(9.dp), content = cards) }
        strip(Modifier.padding(top = 8.dp))
        SearchBar(act, Modifier.padding(vertical = 11.dp))
    }
}

@Composable
private fun Clock(state: MainState, act: MainActions, small: Boolean) = Column(Modifier.padding(start = if (small) 8.dp else 22.dp, end = 22.dp, top = if (small) 12.dp else 18.dp)) {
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
private fun SearchBar(act: MainActions, modifier: Modifier = Modifier) = Row(
    modifier.fillMaxWidth().heightIn(min = 58.dp).clip(RoundedCornerShape(29.dp)).background(Color.White).padding(horizontal = 5.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    IconTap(Paths.grid, "All apps", act.allApps, tint = Ink.ink)
    Text(
        "Ask or open anything", style = Type.input, color = Color(0xFF4A5C69),
        modifier = Modifier.weight(1f).clip(RoundedCornerShape(24.dp)).clickable(role = SemanticRole.Button, onClick = act.search).padding(horizontal = 6.dp, vertical = 13.dp),
    )
    IconTap(Paths.search, "Search", act.search, tint = Ink.ink)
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
