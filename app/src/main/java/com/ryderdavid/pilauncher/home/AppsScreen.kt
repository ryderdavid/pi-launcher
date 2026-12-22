package com.ryderdavid.pilauncher.home

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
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
