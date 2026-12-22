package com.ryderdavid.pilauncher

import android.Manifest
import android.app.NotificationManager
import android.app.TimePickerDialog
import android.app.role.RoleManager
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.Uri
import android.os.Bundle
import android.provider.AlarmClock
import android.provider.MediaStore
import android.provider.Settings as AndroidSettings
import android.text.format.DateFormat
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import com.ryderdavid.pilauncher.alerts.Alerts
import com.ryderdavid.pilauncher.alerts.Pushes
import com.ryderdavid.pilauncher.apps.AppEntry
import com.ryderdavid.pilauncher.apps.Habits
import com.ryderdavid.pilauncher.apps.Search
import com.ryderdavid.pilauncher.ask.AskActions
import com.ryderdavid.pilauncher.ask.AskScreen
import com.ryderdavid.pilauncher.ask.BarActions
import com.ryderdavid.pilauncher.ask.BarScreen
import com.ryderdavid.pilauncher.ask.BarState
import com.ryderdavid.pilauncher.ask.Command
import com.ryderdavid.pilauncher.ask.Likely
import com.ryderdavid.pilauncher.ask.likely
import com.ryderdavid.pilauncher.ask.summary
import com.ryderdavid.pilauncher.ask.wanted
import com.ryderdavid.pilauncher.home.AppSheet
import com.ryderdavid.pilauncher.home.AppsScreen
import com.ryderdavid.pilauncher.home.MainActions
import com.ryderdavid.pilauncher.home.MainScreen
import com.ryderdavid.pilauncher.home.MainState
import com.ryderdavid.pilauncher.now.BriefActions
import com.ryderdavid.pilauncher.now.BriefPage
import com.ryderdavid.pilauncher.now.ConnectPage
import com.ryderdavid.pilauncher.now.DonePage
import com.ryderdavid.pilauncher.now.EntryPage
import com.ryderdavid.pilauncher.now.NoticeStrip
import com.ryderdavid.pilauncher.now.NowActions
import com.ryderdavid.pilauncher.now.NowCards
import com.ryderdavid.pilauncher.now.SettingsActions
import com.ryderdavid.pilauncher.now.SettingsPage
import com.ryderdavid.pilauncher.pi.Contact
import com.ryderdavid.pilauncher.pi.Level
import com.ryderdavid.pilauncher.pi.Notice
import com.ryderdavid.pilauncher.pi.Now
import com.ryderdavid.pilauncher.pi.Pairing
import com.ryderdavid.pilauncher.safe.SafeActivity
import com.ryderdavid.pilauncher.ui.LocalApps
import com.ryderdavid.pilauncher.ui.PiTheme
import com.ryderdavid.pilauncher.ui.Role
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private var homePresses by mutableIntStateOf(0)
    /** A place to go that came from outside: a notification, a link or Android's own settings. */
    private var asked by mutableStateOf<String?>(null)
    private val parts by lazy { (application as PiApp).parts }
    private var ready = false
    private val network = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) { parts.scope.launch { parts.mac.hurry(); parts.chats.hurry() } }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as PiApp
        if (app.mustBeSafe()) {
            startActivity(Intent(this, SafeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            finish()
            return
        }
        ready = true
        enableEdgeToEdge()
        window.isNavigationBarContrastEnforced = false
        if (savedInstanceState == null) asked = placeIn(intent)
        Pushes.start(this, parts.mac)
        setContent { PiTheme { CompositionLocalProvider(LocalApps provides app.parts.apps) { Home(app.parts, homePresses, asked) { asked = null } } } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == Intent.ACTION_MAIN) homePresses++ else asked = placeIn(intent)
    }

    override fun onStart() {
        super.onStart()
        if (!ready) return
        parts.screen = this
        parts.alerts.watching = true
        parts.mac.follow()
        getSystemService(ConnectivityManager::class.java).registerDefaultNetworkCallback(network)
    }
    override fun onStop() {
        super.onStop()
        if (!ready) return
        if (parts.screen === this) parts.screen = null
        parts.alerts.watching = false
        parts.mac.rest()
        getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(network)
    }

    private fun placeIn(intent: Intent): String? = when (intent.action) {
        Alerts.OPEN -> intent.data?.schemeSpecificPart?.let(::placeOf)
        Intent.ACTION_VIEW -> intent.data?.takeIf { it.scheme == "pilauncher" }?.let { "$CONNECT:$it" }
        Intent.ACTION_APPLICATION_PREFERENCES -> SETTINGS
        else -> null
    }
}

// Places, as text, so they survive everything Android does to a screen.
private const val MAIN = "main"
private const val APPS = "apps"
private const val SEARCH = "search"
private const val DONE = "done"
private const val SETTINGS = "settings"
private const val CONNECT = "connect"
/** The day at a glance. */
private const val BRIEF = "brief"
private const val ENTRY = "entry:"
private const val CHAT = "chat:"

/** Where something on Now opens: an answer opens its conversation. */
private fun placeOf(subject: String) = if (subject.startsWith("talk:")) CHAT + subject.removePrefix("talk:") else ENTRY + subject

@Composable
private fun Home(parts: Parts, homePresses: Int, asked: String?, went: () -> Unit) {
    var path by rememberSaveable { mutableStateOf(listOf(MAIN)) }
    val place = path.last()
    val go = { to: String -> if (path.last() != to) path = path + to }
    val back = { if (path.size > 1) path = path.dropLast(1) }
    var typed by rememberSaveable { mutableStateOf("") }
    var held by remember { mutableStateOf<AppEntry?>(null) }
    LaunchedEffect(homePresses) { if (homePresses > 0) { path = listOf(MAIN); typed = ""; held = null } }
    LaunchedEffect(asked) { if (asked != null) { path = listOf(MAIN, asked); went() } }

    val apps by parts.apps.all.collectAsStateWithLifecycle()
    val dockIds by parts.habits.dock.collectAsStateWithLifecycle()
    val now by parts.mac.now.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val dock = remember(apps, dockIds) { dockIds?.mapNotNull { id -> apps.firstOrNull { it.id == id } } ?: firstDock(context.packageManager, apps) }
    val open = { app: AppEntry ->
        if (parts.apps.open(app)) parts.habits.opened(app.id)
        held = null; typed = ""; path = listOf(MAIN)
    }
    val minute = rememberMinute()
    val clock = remember(minute) {
        val pattern = if (DateFormat.is24HourFormat(context)) "H:mm" else "h:mm"
        SimpleDateFormat(pattern, Locale.getDefault()).format(minute) to SimpleDateFormat(DateFormat.getBestDateTimePattern(Locale.getDefault(), "EEEEdMMMM"), Locale.getDefault()).format(minute)
    }
    val mac = parts.mac
    val act = remember(parts) {
        NowActions(
            connect = { go(CONNECT) }, open = { go(if (it.brief) BRIEF else placeOf(it.subject)) },
            yes = { entry, choice -> parts.scope.launch { if (mac.approve(entry, choice) && path.last() == ENTRY + entry.subject) back() } },
            no = mac::decline, takeBack = { mac.takeBack(it.subject) }, undo = { mac.undo(it.id) }, stop = { mac.stop(it.id) },
            settle = { item, answer -> parts.scope.launch { mac.settle(item, answer) } },
            carryOn = { it.run?.let { run -> mac.carryOn(run.id) } }, stopRun = { it.run?.let { run -> mac.stopRun(run.id) } },
            allDone = { go(DONE) }, hush = { mac.notice(null) },
        )
    }
    BarIcons(light = place == MAIN || place == APPS || isSystemInDarkTheme())
    when {
        place == APPS -> AppsScreen(apps, open, { held = it }, { go(SEARCH) }, back, settings = { go(SETTINGS) })
        place == SEARCH -> Bar(parts, typed, apps, now, minute.time, { typed = it }, open, { held = it }, { chat -> typed = ""; path = listOf(MAIN, CHAT + chat) }, { typed = ""; path = listOf(MAIN) }, { typed = ""; path = listOf(MAIN, BRIEF) }, { typed = ""; back() })
        place.startsWith(CHAT) -> Ask(parts, place.removePrefix(CHAT), now, minute.time, act, { chat -> path = path.dropLast(1) + (CHAT + chat) }, { path = listOf(MAIN, SEARCH) }, back)
        place == BRIEF -> Day(parts, now, minute.time, act, { words -> path = listOf(MAIN, CHAT + parts.chats.say(words, role = Role.Desk.id)) }, { go(CONNECT) }, back)
        place == DONE -> DonePage(now, minute.time, act, back)
        place == SETTINGS -> Settings(parts, now, minute.time, { go(CONNECT) }, back)
        place.startsWith(CONNECT) -> Connect(parts, place.substringAfter("$CONNECT:", "").ifEmpty { null }, back)
        place.startsWith(ENTRY) -> {
            val entry = now.entries[place.removePrefix(ENTRY)]
            if (entry == null) LaunchedEffect(place) { back() } else if (entry.brief) LaunchedEffect(place) { path = path.dropLast(1) + BRIEF } else EntryPage(entry, now, minute.time, act, back)
        }
        else -> MainScreen(
            MainState(clock.first, clock.second, dock, apps, homePresses), MainActions(open, { held = it }, { go(APPS) }, { go(SEARCH) }, { go(SETTINGS) }, { go(BRIEF) }.takeIf { mac.paired != null }),
            strip = { modifier -> now.notice?.let { NoticeStrip(it, act.hush, modifier) } },
        ) { roomy -> NowCards(now, minute.time, act, roomy) }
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

@Composable
private fun Bar(parts: Parts, typed: String, apps: List<AppEntry>, now: Now, time: Long, type: (String) -> Unit, open: (AppEntry) -> Unit, hold: (AppEntry) -> Unit, openChat: (String) -> Unit, done: () -> Unit, day: () -> Unit, close: () -> Unit) {
    val context = LocalContext.current
    val connected = now.contact == Contact.Good || now.contact == Contact.Away
    var role by rememberSaveable { mutableStateOf(Role.Pi) }
    var keep by rememberSaveable { mutableStateOf(false) }
    val earlier by parts.chats.earlier.collectAsStateWithLifecycle()
    LaunchedEffect(connected) { if (connected) { parts.chats.warm(); parts.chats.refresh() } }
    val found = remember(typed, apps) { Search.find(apps, wanted(typed), { it.name }, { parts.habits.score(it.id) }).take(if (typed.isBlank()) 8 else 5) }
    val next = when {
        typed.isBlank() -> Likely.Nothing
        connected && (keep || role != Role.Pi) -> Likely.Ask
        else -> likely(typed, found) { it.name }.let { if (it == Likely.Ask && !connected || it == Likely.Do(Command.Day) && parts.mac.paired == null) Likely.Nothing else it }
    }
    BarScreen(
        BarState(typed, found, next, role, keep, earlier.firstOrNull()?.takeIf { time - it.updatedAt < 2 * 3_600_000 }, connected), time,
        BarActions(type, open, hold, { if (it == Command.Day) day() else if (context.run(it)) done() else parts.mac.notice(Notice("This phone has no clock app that can do that.")) }, { openChat(parts.chats.say(typed, role = role.id.takeIf { role != Role.Pi }, keep = keep)) }, { role = it }, { keep = it }, openChat, {}, close),
    )
}

/** Hands a command to the phone's own clock. */
private fun android.content.Context.run(command: Command): Boolean = runCatching {
    startActivity(when (command) {
        is Command.Timer -> Intent(AlarmClock.ACTION_SET_TIMER).putExtra(AlarmClock.EXTRA_LENGTH, command.seconds).putExtra(AlarmClock.EXTRA_SKIP_UI, true).apply { command.about?.let { putExtra(AlarmClock.EXTRA_MESSAGE, it) } }
        // The clock shows the alarm, because "at 7" may mean the morning or the evening.
        Command.Day -> return false
        is Command.Alarm -> Intent(AlarmClock.ACTION_SET_ALARM).putExtra(AlarmClock.EXTRA_HOUR, command.hour).putExtra(AlarmClock.EXTRA_MINUTES, command.minute)
    }.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}.isSuccess

@Composable
private fun Ask(parts: Parts, id: String, now: Now, time: Long, cards: NowActions, openChat: (String) -> Unit, fresh: () -> Unit, close: () -> Unit) {
    val chats = parts.chats
    val context = LocalContext.current
    LifecycleStartEffect(id) { chats.show(id); chats.follow(); onStopOrDispose { chats.rest() } }
    val talk by chats.open.collectAsStateWithLifecycle()
    val blocks by chats.blocks.collectAsStateWithLifecycle()
    val earlier by chats.earlier.collectAsStateWithLifecycle()
    // Disconnected while it was open: there is nothing left to show.
    if (now.contact == Contact.Revoked || now.contact == Contact.NotPaired) { LaunchedEffect(Unit) { close() }; return }
    val shown = talk?.takeIf { it.id == id } ?: return
    val act = remember(id) {
        AskActions(
            say = { chats.say(it, id) }, stop = chats::stop, giveTo = { chats.giveTo(it.id) }, again = chats::again, takeBack = chats::takeBack, carryOn = chats::carryOn, set = chats::put, fresh = fresh, openChat = openChat,
            studio = { chats.open.value?.let { context.shareWithStudio(summary(it)) } }, lookEarlier = chats::refresh, look = { parts.mac.look() }, text = { phone, words -> if (!context.text(phone, words)) parts.mac.notice(Notice("This phone has no app for text messages.")) },
        )
    }
    AskScreen(shown, blocks, now, earlier, time, act, cards, close, strip = { modifier -> now.notice?.let { NoticeStrip(it, cards.hush, modifier) } })
}

private const val STUDIO = "pi.mac"
/** Straight to Pi Studio when it is here, and Android's own choice of apps when it isn't. */
private fun android.content.Context.shareWithStudio(text: String) {
    val share = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    if (runCatching { startActivity(Intent(share).setPackage(STUDIO).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isFailure) startActivity(Intent.createChooser(share, "Continue in").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

/** Opens the phone's messages with the words filled in. Only the owner can send them there. */
private fun android.content.Context.text(phone: String, words: String): Boolean = runCatching {
    startActivity(Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", phone, null)).putExtra("sms_body", words).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}.isSuccess

@Composable
private fun Day(parts: Parts, now: Now, time: Long, act: NowActions, ask: (String) -> Unit, connect: () -> Unit, close: () -> Unit) {
    val mac = parts.mac
    val brief by mac.brief.collectAsStateWithLifecycle()
    var looks by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) { looks++; onPauseOrDispose {} }
    // Read again when it is opened, when the Mac is back, and when anything in it moved on.
    val news = now.entries.values.filter { it.brief }.sumOf { it.version }
    LaunchedEffect(looks, news, now.contact == Contact.Good) { mac.lookAtDay() }
    BriefPage(brief, now, time, java.time.ZoneId.systemDefault(), act, BriefActions(mac::lookThroughMail, ask, connect), close)
}

@Composable
private fun Connect(parts: Parts, link: String?, close: () -> Unit) {
    val context = LocalContext.current
    var busy by remember { mutableStateOf(false) }
    var problem by rememberSaveable { mutableStateOf<String?>(null) }
    val alerts = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { close() }
    val connect = { text: String ->
        busy = true; problem = null
        parts.scope.launch {
            when (val result = parts.mac.pair(text)) {
                // The first moment at which an alert makes sense to be asked about.
                Pairing.Done -> { parts.mac.notice(Notice("Connected to your Mac")); alerts.launch(Manifest.permission.POST_NOTIFICATIONS) }
                is Pairing.Failed -> problem = result.why
            }
            busy = false
        }
        Unit
    }
    ConnectPage(link?.let { hostOf(it) }, busy, problem, scan = {
        problem = null
        GmsBarcodeScanning.getClient(context, GmsBarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).enableAutoZoom().build()).startScan()
            .addOnSuccessListener { it.rawValue?.let(connect) }
            .addOnFailureListener { problem = "The scanner couldn't open. Use the phone's camera on the code, or paste the link." }
    }, use = { connect(it ?: link!!) }, close = close)
}

private fun hostOf(link: String) = Uri.parse(link).getQueryParameter("u")?.let { Uri.parse(it).host } ?: "an unknown address"

@Composable
private fun Settings(parts: Parts, now: Now, time: Long, connect: () -> Unit, close: () -> Unit) {
    val context = LocalContext.current
    val mac = parts.mac
    var settings by remember { mutableStateOf<com.ryderdavid.pilauncher.pi.Settings?>(null) }
    var levels by remember { mutableStateOf<List<Level>?>(null) }
    LaunchedEffect(now.contact) { if (now.contact == Contact.Good) { settings = mac.settings(); levels = mac.levels() } }
    val change = { next: com.ryderdavid.pilauncher.pi.Settings -> val before = settings; settings = next; parts.scope.launch { settings = mac.change(next) ?: before }; Unit }
    val roles = remember { context.getSystemService(RoleManager::class.java) }
    val shade = remember { context.getSystemService(NotificationManager::class.java) }
    // Both can change in Android's own screens, so they are read again on return.
    var looks by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) { looks++; onPauseOrDispose {} }
    val isHome = remember(looks) { roles.isRoleHeld(RoleManager.ROLE_HOME) }
    val alertsOn = remember(looks) { shade.areNotificationsEnabled() }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { looks++ }
    SettingsPage(
        mac.paired?.let { Uri.parse(it.url).host }, now, settings, levels, alertsOn, isHome, BuildConfig.VERSION_NAME, time,
        SettingsActions(
            connect = connect, disconnect = { mac.disconnect(); close() }, quiet = { quiet -> settings?.let { change(it.copy(quiet = quiet)) } },
            pickTime = { from, then -> TimePickerDialog(context, { _, h, m -> then("%02d:%02d".format(Locale.ROOT, h, m)) }, from.take(2).toInt(), from.takeLast(2).toInt(), DateFormat.is24HourFormat(context)).show() },
            urgent = { action, on -> settings?.let { change(it.copy(urgent = if (on) it.urgent + action else it.urgent - action)) } },
            level = { level, on -> val to = if (on) "direct" else "ask"; levels = levels?.map { if (it.action == level.action) it.copy(level = to) else it }; mac.setLevel(level.action, to) },
            alerts = { ask.launch(Intent(AndroidSettings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(AndroidSettings.EXTRA_APP_PACKAGE, context.packageName)) },
            homeApp = { ask.launch(roles.createRequestRoleIntent(RoleManager.ROLE_HOME)) },
        ),
        close,
    )
}

/** Status bar icons that can be read on what is behind them. */
@Composable
private fun BarIcons(light: Boolean) {
    val activity = LocalActivity.current ?: return
    // Android sets them back when the screen changes size, such as on unfolding.
    LaunchedEffect(light, LocalConfiguration.current) {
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
    Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://example.com")), Intent(AndroidSettings.ACTION_SETTINGS),
).mapNotNull { wanted ->
    val name = packages.resolveActivity(wanted, 0)?.activityInfo?.packageName
    apps.firstOrNull { it.packageName == name && !it.work }
}.distinct().take(Habits.DOCK_SIZE)
