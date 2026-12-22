package com.ryderdavid.pilauncher.home

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.ryderdavid.pilauncher.apps.AppAction
import com.ryderdavid.pilauncher.apps.AppEntry
import com.ryderdavid.pilauncher.ui.AppIcon
import com.ryderdavid.pilauncher.ui.AppTile
import com.ryderdavid.pilauncher.ui.IconTap
import com.ryderdavid.pilauncher.ui.Ink
import com.ryderdavid.pilauncher.ui.LocalApps
import com.ryderdavid.pilauncher.ui.OnNight
import com.ryderdavid.pilauncher.ui.PageHead
import com.ryderdavid.pilauncher.ui.Paths
import com.ryderdavid.pilauncher.ui.Pi
import com.ryderdavid.pilauncher.ui.TapRow
import com.ryderdavid.pilauncher.ui.Type

@Composable
fun AppsScreen(apps: List<AppEntry>, open: (AppEntry) -> Unit, hold: (AppEntry) -> Unit, search: () -> Unit, close: () -> Unit, modifier: Modifier = Modifier, settings: () -> Unit = {}, grid: LazyGridState = rememberLazyGridState()) = OnNight {
    BackHandler(onBack = close)
    Column(modifier.fillMaxSize().background(Ink.night).windowInsetsPadding(WindowInsets.safeDrawing)) {
        PageHead("Apps", close, close = true) { IconTap(Paths.sliders, "Settings", settings); IconTap(Paths.search, "Search", search) }
        LazyVerticalGrid(
            GridCells.Adaptive(82.dp), Modifier.weight(1f), grid, PaddingValues(start = 14.dp, end = 14.dp, top = 14.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) { items(apps, key = { it.id }) { AppTile(it, { open(it) }, { hold(it) }, Modifier.animateItem()) } }
    }
}

/** Results sit just above the typing, best one nearest the thumb. */
@Composable
fun SearchScreen(typed: String, found: List<AppEntry>, type: (String) -> Unit, open: (AppEntry) -> Unit, hold: (AppEntry) -> Unit, close: () -> Unit, modifier: Modifier = Modifier) {
    BackHandler(onBack = close)
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    Column(modifier.fillMaxSize().background(Pi.colors.page).windowInsetsPadding(WindowInsets.safeDrawing).imePadding()) {
        PageHead(if (typed.isBlank()) "Usually now" else if (found.isEmpty()) "Nothing by that name" else "Found", close, close = true)
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), reverseLayout = true, contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp)) {
            items(found, key = { it.id }) { app ->
                TapRow(app.name, { open(app) }, Modifier.animateItem(), detail = if (app.work) "Work app" else null, start = { AppIcon(app, 42.dp) }, end = {
                    Text("Open", style = Type.label, color = Pi.colors.link)
                })
            }
        }
        Box(Modifier.padding(horizontal = 16.dp, vertical = 10.dp).fillMaxWidth().background(Pi.colors.tile, RoundedCornerShape(29.dp)).heightIn(min = 58.dp).padding(start = 20.dp, end = 5.dp), Alignment.CenterStart) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    if (typed.isEmpty()) Text("Open anything", style = Type.input, color = Pi.colors.soft)
                    BasicTextField(
                        typed, type, Modifier.fillMaxWidth().focusRequester(focus).semantics { contentDescription = "Open anything" },
                        textStyle = Type.input.copy(color = Pi.colors.text), cursorBrush = SolidColor(Pi.colors.text), singleLine = true,
                        keyboardOptions = KeyboardOptions(KeyboardCapitalization.None, autoCorrectEnabled = false, imeAction = ImeAction.Go),
                        keyboardActions = KeyboardActions(onGo = { found.firstOrNull()?.let(open) }),
                    )
                }
                if (typed.isNotEmpty()) IconTap(Paths.close, "Clear", { type("") }, tint = Pi.colors.text)
            }
        }
    }
}

/** What a long press on an app offers. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppSheet(app: AppEntry, inDock: Boolean, dockFull: Boolean, open: () -> Unit, run: (AppAction) -> Unit, info: () -> Unit, dock: (Boolean) -> Unit, close: () -> Unit) {
    val apps = LocalApps.current
    val actions by produceState(emptyList<AppAction>(), app) { value = apps.actions(app) }
    ModalBottomSheet(close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Pi.colors.card, contentColor = Pi.colors.text) {
        Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 20.dp)) {
            TapRow(app.name, open, start = { AppIcon(app, 48.dp) }, detail = if (app.work) "Work app" else null, end = { Text("Open", style = Type.label, color = Pi.colors.link) })
            actions.forEach { action -> TapRow(action.name, { run(action) }) }
            if (inDock) TapRow("Take out of the dock", { dock(false) }, end = null)
            else TapRow(if (dockFull) "Put in the dock, in place of the last one" else "Put in the dock", { dock(true) }, end = null)
            TapRow("App settings", info)
        }
    }
}
