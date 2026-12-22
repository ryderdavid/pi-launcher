package com.ryderdavid.pilauncher

import android.content.Intent
import android.os.Bundle
import android.provider.MediaStore
import android.provider.Settings
import android.text.format.DateFormat
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ryderdavid.pilauncher.apps.AppEntry
import com.ryderdavid.pilauncher.apps.Habits
import com.ryderdavid.pilauncher.apps.Search
import com.ryderdavid.pilauncher.home.AppSheet
import com.ryderdavid.pilauncher.home.AppsScreen
import com.ryderdavid.pilauncher.home.MainActions
import com.ryderdavid.pilauncher.home.MainScreen
import com.ryderdavid.pilauncher.home.MainState
import com.ryderdavid.pilauncher.home.SearchScreen
import com.ryderdavid.pilauncher.safe.SafeActivity
import com.ryderdavid.pilauncher.ui.LocalApps
import com.ryderdavid.pilauncher.ui.PiTheme
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
    private var homePresses by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as PiApp
        if (app.mustBeSafe()) {
            startActivity(Intent(this, SafeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            finish()
            return
        }
        enableEdgeToEdge()
        window.isNavigationBarContrastEnforced = false
        setContent { PiTheme { CompositionLocalProvider(LocalApps provides app.parts.apps) { Home(app.parts, homePresses) } } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == Intent.ACTION_MAIN) homePresses++
    }
}

private enum class Screen { Main, Apps, Search }

@Composable
private fun Home(parts: Parts, homePresses: Int) {
    var screen by rememberSaveable { mutableStateOf(Screen.Main) }
    var typed by rememberSaveable { mutableStateOf("") }
    var held by remember { mutableStateOf<AppEntry?>(null) }
    LaunchedEffect(homePresses) { if (homePresses > 0) { screen = Screen.Main; typed = ""; held = null } }

    val apps by parts.apps.all.collectAsStateWithLifecycle()
    val dockIds by parts.habits.dock.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val dock = remember(apps, dockIds) { dockIds?.mapNotNull { id -> apps.firstOrNull { it.id == id } } ?: firstDock(context.packageManager, apps) }
    val open = { app: AppEntry ->
        if (parts.apps.open(app)) parts.habits.opened(app.id)
        held = null; typed = ""; screen = Screen.Main
    }
    val now = rememberMinute()
    val clock = remember(now) {
        val pattern = if (DateFormat.is24HourFormat(context)) "H:mm" else "h:mm"
        SimpleDateFormat(pattern, Locale.getDefault()).format(now) to SimpleDateFormat(DateFormat.getBestDateTimePattern(Locale.getDefault(), "EEEEdMMMM"), Locale.getDefault()).format(now)
    }
    BarIcons(light = screen != Screen.Search || isSystemInDarkTheme())
    when (screen) {
        Screen.Main -> MainScreen(MainState(clock.first, clock.second, dock, apps, homePresses), MainActions(open, { held = it }, { screen = Screen.Apps }, { screen = Screen.Search }))
        Screen.Apps -> AppsScreen(apps, open, { held = it }, { screen = Screen.Search }, { screen = Screen.Main })
        Screen.Search -> {
            val found = remember(typed, apps) { Search.find(apps, typed, { it.name }, { parts.habits.score(it.id) }).take(if (typed.isBlank()) 8 else 30) }
            SearchScreen(typed, found, { typed = it }, open, { held = it }, { typed = ""; screen = Screen.Main })
        }
    }
    held?.let { app ->
        val inDock = dock.any { it.id == app.id }
        AppSheet(app, inDock, dock.size >= Habits.DOCK_SIZE, { open(app) }, { parts.apps.run(app, it); held = null }, { parts.apps.info(app); held = null }, { put ->
            val ids = dock.map { it.id }
            parts.habits.setDock(if (put) ids.take(Habits.DOCK_SIZE - 1) + app.id else ids - app.id)
            held = null
        }, { held = null })
    }
}

/** Status bar icons that can be read on what is behind them. */
@Composable
private fun BarIcons(light: Boolean) {
    val activity = LocalActivity.current ?: return
    LaunchedEffect(light) {
        WindowCompat.getInsetsController(activity.window, activity.window.decorView).run { isAppearanceLightStatusBars = !light; isAppearanceLightNavigationBars = !light }
    }
}

/** The date now, renewed as each minute starts while the screen is on. */
@Composable
private fun rememberMinute(): Date {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(60_000 - System.currentTimeMillis() % 60_000 + 5); now = System.currentTimeMillis() } }
    return Date(now)
}

/** Phone, messages, camera, browser and settings, whichever apps the owner uses for them. */
private fun firstDock(packages: android.content.pm.PackageManager, apps: List<AppEntry>): List<AppEntry> = listOf(
    Intent(Intent.ACTION_DIAL), Intent(Intent.ACTION_SENDTO, android.net.Uri.parse("smsto:")), Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA),
    Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://example.com")), Intent(Settings.ACTION_SETTINGS),
).mapNotNull { wanted ->
    val name = packages.resolveActivity(wanted, 0)?.activityInfo?.packageName
    apps.firstOrNull { it.packageName == name && !it.work }
}.distinct().take(Habits.DOCK_SIZE)
