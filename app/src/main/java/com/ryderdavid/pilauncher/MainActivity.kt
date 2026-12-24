package com.ryderdavid.pilauncher

import androidx.compose.foundation.layout.Box
import com.ryderdavid.pilauncher.widgets.held
import com.ryderdavid.pilauncher.home.TileSide
import androidx.compose.runtime.rememberUpdatedState
import com.ryderdavid.pilauncher.pi.Entry
import com.ryderdavid.pilauncher.pi.Choice
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.ui.Alignment
import com.ryderdavid.pilauncher.pi.Item
import com.ryderdavid.pilauncher.ui.Shape
import com.ryderdavid.pilauncher.now.saveCleared
import com.ryderdavid.pilauncher.now.clearedOf
import com.ryderdavid.pilauncher.now.Cleared
import com.ryderdavid.pilauncher.stand.TalkScreen
import com.ryderdavid.pilauncher.stand.TalkOffer
import com.ryderdavid.pilauncher.stand.TalkActions
import com.ryderdavid.pilauncher.stand.ScopeScreen
import com.ryderdavid.pilauncher.stand.ScopeActions
import com.ryderdavid.pilauncher.voice.appSettings
import com.ryderdavid.pilauncher.voice.Ticks
import com.ryderdavid.pilauncher.voice.LocalDictation
import com.ryderdavid.pilauncher.voice.About
import android.Manifest
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import com.ryderdavid.pilauncher.ask.PageBar
import com.ryderdavid.pilauncher.ask.PageStart
import com.ryderdavid.pilauncher.ask.SourcePage
import com.ryderdavid.pilauncher.ask.WebPage
import com.ryderdavid.pilauncher.ask.WebSide
import com.ryderdavid.pilauncher.ask.WhyActions
import com.ryderdavid.pilauncher.ask.addressIn
import com.ryderdavid.pilauncher.ask.openOutside
import com.ryderdavid.pilauncher.home.Carried
import com.ryderdavid.pilauncher.home.Carry
import com.ryderdavid.pilauncher.home.CoverMain
import com.ryderdavid.pilauncher.home.LocalCarry
import com.ryderdavid.pilauncher.home.NowSide
import com.ryderdavid.pilauncher.home.YoursActions
import com.ryderdavid.pilauncher.home.YoursSide
import com.ryderdavid.pilauncher.home.plan
import com.ryderdavid.pilauncher.house.HouseActions
import com.ryderdavid.pilauncher.house.HouseList
import com.ryderdavid.pilauncher.home.HouseSide
import com.ryderdavid.pilauncher.house.RoomPage
import com.ryderdavid.pilauncher.house.Tonight
import com.ryderdavid.pilauncher.pi.Mac
import com.ryderdavid.pilauncher.pi.Reach
import com.ryderdavid.pilauncher.ui.Night
import com.ryderdavid.pilauncher.ui.Sides
import com.ryderdavid.pilauncher.ui.rememberPosture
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
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.unit.dp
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
import com.ryderdavid.pilauncher.home.MainState
import com.ryderdavid.pilauncher.home.SearchBar
import com.ryderdavid.pilauncher.home.Tab
import com.ryderdavid.pilauncher.home.Tabs
import com.ryderdavid.pilauncher.ui.LocalMoves
import com.ryderdavid.pilauncher.ui.PageBack
import com.ryderdavid.pilauncher.ui.Plays
import com.ryderdavid.pilauncher.ui.Stage
import com.ryderdavid.pilauncher.ui.rememberMoves
import com.ryderdavid.pilauncher.ui.sideways
import com.ryderdavid.pilauncher.now.BriefActions
import com.ryderdavid.pilauncher.now.BriefPage
import com.ryderdavid.pilauncher.now.ConnectPage
import com.ryderdavid.pilauncher.now.DonePage
import com.ryderdavid.pilauncher.now.EntryPage
import com.ryderdavid.pilauncher.control.ALWAYS
import com.ryderdavid.pilauncher.control.Controls
import com.ryderdavid.pilauncher.control.JOB
import com.ryderdavid.pilauncher.control.LINK
import com.ryderdavid.pilauncher.control.ROLES
import com.ryderdavid.pilauncher.control.TOOL
import com.ryderdavid.pilauncher.control.TOOLS
import com.ryderdavid.pilauncher.control.Ways
import com.ryderdavid.pilauncher.control.isControl
import com.ryderdavid.pilauncher.now.NoticeStrip
import com.ryderdavid.pilauncher.now.NowActions
import com.ryderdavid.pilauncher.now.NowCards
import com.ryderdavid.pilauncher.now.SettingsActions
import com.ryderdavid.pilauncher.now.SettingsPage
import com.ryderdavid.pilauncher.now.saveMap
import com.ryderdavid.pilauncher.pi.Contact
import com.ryderdavid.pilauncher.pi.Level
import com.ryderdavid.pilauncher.pi.Notice
import com.ryderdavid.pilauncher.pi.Now
import com.ryderdavid.pilauncher.pi.Opened
import com.ryderdavid.pilauncher.pi.Pairing
import com.ryderdavid.pilauncher.pi.Reading
import com.ryderdavid.pilauncher.pi.Shelf
import com.ryderdavid.pilauncher.pi.WebPageText
import com.ryderdavid.pilauncher.read.ArticleActions
import com.ryderdavid.pilauncher.read.ArticlePage
import com.ryderdavid.pilauncher.read.MarginPage
import com.ryderdavid.pilauncher.read.ReadingActions
import com.ryderdavid.pilauncher.read.ReadingPage
import com.ryderdavid.pilauncher.read.inShort
import com.ryderdavid.pilauncher.safe.SafeActivity
import com.ryderdavid.pilauncher.ui.LocalApps
import com.ryderdavid.pilauncher.ui.Pi
import com.ryderdavid.pilauncher.ui.PiTheme
import com.ryderdavid.pilauncher.ui.Role
import com.ryderdavid.pilauncher.widgets.AddActions
import com.ryderdavid.pilauncher.widgets.AddPage
import com.ryderdavid.pilauncher.widgets.AppWidget
import com.ryderdavid.pilauncher.widgets.ChangeActions
import com.ryderdavid.pilauncher.widgets.ChangeSheet
import com.ryderdavid.pilauncher.widgets.OfferLook
import com.ryderdavid.pilauncher.widgets.Offers
import com.ryderdavid.pilauncher.tiles.Doer
import com.ryderdavid.pilauncher.tiles.AskChangePage
import com.ryderdavid.pilauncher.tiles.KeptTile
import com.ryderdavid.pilauncher.tiles.MakeActions
import com.ryderdavid.pilauncher.tiles.MakePage
import com.ryderdavid.pilauncher.tiles.MakingRows
import com.ryderdavid.pilauncher.tiles.VersionsPage
import com.ryderdavid.pilauncher.tiles.sizeOf
import com.ryderdavid.pilauncher.tiles.TileHost
import com.ryderdavid.pilauncher.widgets.Size
import com.ryderdavid.pilauncher.widgets.TilePlace
import com.ryderdavid.pilauncher.widgets.WidgetActions
import com.ryderdavid.pilauncher.widgets.WidgetBoard
import com.ryderdavid.pilauncher.widgets.Widgets
import com.ryderdavid.pilauncher.widgets.nameOf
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
        override fun onAvailable(network: Network) { parts.scope.launch { parts.mac.hurry(); parts.chats.hurry(); parts.house.hurry() } }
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
        setContent { PiTheme { CompositionLocalProvider(LocalApps provides app.parts.apps, LocalDictation provides app.parts.dictation) { Home(app.parts, homePresses, asked) { asked = null } } } }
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
        parts.house.follow()
        parts.checks.follow()
        parts.shade.look()
        parts.widgets.listen()
        getSystemService(ConnectivityManager::class.java).registerDefaultNetworkCallback(network)
    }
    override fun onStop() {
        super.onStop()
        if (!ready) return
        if (parts.screen === this) parts.screen = null
        parts.alerts.watching = false
        parts.talking.pause()
        parts.mac.rest()
        parts.house.rest()
        parts.checks.rest()
        parts.widgets.rest()
        getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(network)
    }

    /** Android starts a widget's own questions for this screen, and answers it the old way. */
    @Deprecated("Android has no newer way for widgets")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (requestCode == Widgets.SET_UP) parts.widgets.placed(resultCode == RESULT_OK) else @Suppress("DEPRECATION") super.onActivityResult(requestCode, resultCode, data)
    }

    private fun placeIn(intent: Intent): String? = when (intent.action) {
        Alerts.OPEN -> intent.data?.schemeSpecificPart?.let(::placeOf)
        Intent.ACTION_VIEW -> intent.data?.takeIf { it.isHierarchical && it.scheme == "pilauncher" && it.host == "pair" }?.let { "$CONNECT:$it" }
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
/** Where an answer comes from, over its conversation. */
private const val SOURCE = "source:"
/** A web page, with the conversation about it: "page:<chat>|<address>". */
private const val PAGE = "page:"
private const val READING = "reading"
/** An article from the reading list. */
private const val READ = "read:"
/** What was kept from it, on the closed phone. */
private const val MARGIN = "margin:"
private const val HOUSE = "house"
/** A tile that has a page of its own, by the key of its place. */
private const val TILE = "tile:"
/** The house later tonight, on the closed phone. */
private const val TONIGHT = "tonight"
/** Everything in one room. */
private const val ROOM = "room:"
/** Choosing a widget, for a new place or for the one that is named. */
private const val ADD = "add:"
/** The red screen. */
private const val MAKE = "make:"
/** What should be different about a tile, by the key of its place. */
private const val REMAKE = "remake:"
private const val VERSIONS = "versions:"
private const val SCOPE = "scope"
// Sides that are no place of their own.
private const val NOW = "now"
private const val YOURS = "yours"
private const val START = "start"
private fun pagePlace(chat: String?, url: String) = "$PAGE${chat.orEmpty()}|$url"
private fun chatOfPage(place: String) = place.removePrefix(PAGE).substringBefore('|').ifEmpty { null }
private fun urlOfPage(place: String) = place.substringAfter('|')

/** Where something on Now opens: an answer opens its conversation. */
private fun placeOf(subject: String) = if (subject.startsWith("talk:")) CHAT + subject.removePrefix("talk:") else ENTRY + subject

@Composable
private fun Home(parts: Parts, homePresses: Int, asked: String?, went: () -> Unit) {
    var path by rememberSaveable { mutableStateOf(listOf(MAIN)) }
    /** A widget was just added on this phone. */
    var justAdded by rememberSaveable { mutableStateOf(false) }
    val place = path.last()
    val back = { if (path.size > 1) path = path.dropLast(1) }
    val opened = remember { longArrayOf(0) }
    // On the open phone what opened a page stays in sight next to it. Tapping it again closes the page, but the second half of a double tap doesn't.
    val go = { to: String -> val now = android.os.SystemClock.uptimeMillis(); if (path.last() != to) { path = path + to; opened[0] = now } else if (now - opened[0] > 600) back() }
    var typed by rememberSaveable { mutableStateOf("") }
    var held by remember { mutableStateOf<AppEntry?>(null) }
    /** The widget whose sheet is open. */
    var holding by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(homePresses) { if (homePresses > 0) { parts.talking.end(); path = listOf(MAIN); typed = ""; held = null; holding = null } }
    LaunchedEffect(asked) { if (asked != null) { parts.talking.end(); path = listOf(MAIN, asked); went() } }

    val apps by parts.apps.all.collectAsStateWithLifecycle()
    val dockIds by parts.habits.dock.collectAsStateWithLifecycle()
    val now by parts.mac.now.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val dock = remember(apps, dockIds) { dockIds?.mapNotNull { id -> apps.firstOrNull { it.id == id } } ?: firstDock(context.packageManager, apps) }
    val posture = rememberPosture()
    val kept = rememberSaveableStateHolder()
    val moves = rememberMoves()
    // What was typed belongs to its conversation, wherever that is drawn.
    var drafts by rememberSaveable(stateSaver = saveMap) { mutableStateOf(emptyMap<String, String>()) }
    val draft = { key: String -> object : MutableState<String> {
        override var value: String get() = drafts[key].orEmpty(); set(words) { drafts = if (words.isEmpty()) drafts - key else drafts + (key to words) }
        override fun component1() = value
        override fun component2(): (String) -> Unit = { value = it }
    } }
    // Places that were left start fresh the next time.
    val been = remember { mutableSetOf<String>() }
    LaunchedEffect(path) { (been - path.toSet()).forEach { kept.removeState(it); been -= it }; been += path }

    // ---- The web page, for as long as it is somewhere on the way back ----
    val pageAt = path.lastOrNull { it.startsWith(PAGE) }
    var address by rememberSaveable { mutableStateOf<String?>(null) }
    val outside = { to: Uri -> if (!context.openOutside(to)) parts.mac.notice(Notice("This phone has no app for that.")) }
    val web = remember(pageAt != null) { if (pageAt == null) null else WebPage(context, address ?: urlOfPage(pageAt), outside) { address = it } }
    DisposableEffect(web) { onDispose { web?.close() } }
    LaunchedEffect(pageAt == null) { if (pageAt == null) address = null }
    val openPage = { url: String ->
        val chat = place.takeIf { it.startsWith(CHAT) || it.startsWith(SOURCE) }?.substringAfter(':') ?: pageAt?.let(::chatOfPage)
        if (web != null) web.go(url)
        path = path.filterNot { it.startsWith(PAGE) || it.startsWith(SOURCE) } + pagePlace(chat, url)
    }
    /** Asks about the page as it is shown at this moment. */
    val askPage = { words: String ->
        val at = path.last { it.startsWith(PAGE) }
        parts.scope.launch {
            val page = web?.read()
            val chat = parts.chats.say(words, chatOfPage(at), page = page)
            // The owner may have gone on while the page was read.
            if (at in path) { path = path.map { if (it == at) pagePlace(chat, urlOfPage(at)) else it }; if (!posture.open && path.last().startsWith(PAGE)) path = path + (CHAT + chat) }
        }
        Unit
    }

    val open = { app: AppEntry ->
        if (parts.apps.open(app)) { parts.habits.opened(app.id); if (path != listOf(MAIN)) moves.stayStill() }
        held = null; typed = ""; path = listOf(MAIN)
    }
    val minute = rememberMinute()
    val clock = remember(minute) {
        val pattern = if (DateFormat.is24HourFormat(context)) "H:mm" else "h:mm"
        SimpleDateFormat(pattern, Locale.getDefault()).format(minute) to SimpleDateFormat(DateFormat.getBestDateTimePattern(Locale.getDefault(), "EEEEdMMMM"), Locale.getDefault()).format(minute)
    }
    val mac = parts.mac
    // The next card takes the place of the one just answered. The second half of a double tap must not answer that too.
    val answered = remember { arrayOf<Any>("", -10_000L) }
    val meant = { entry: Entry -> val at = android.os.SystemClock.uptimeMillis(); (entry.subject == answered[0] || at - answered[1] as Long > 600).also { if (it) { answered[0] = entry.subject; answered[1] = at } } }
    val act = remember(parts) {
        NowActions(
            job = { go(JOB + it) },
            connect = { go(CONNECT) }, open = { go(if (it.brief) BRIEF else placeOf(it.subject)) },
            yes = { entry, choice -> if (meant(entry)) parts.scope.launch { if (mac.approve(entry, choice) && path.last() == ENTRY + entry.subject) back() } },
            no = { entry, note -> if (meant(entry)) mac.decline(entry, note) }, takeBack = { mac.takeBack(it.subject) }, undo = { mac.undo(it.id) }, stop = { mac.stop(it.id) },
            settle = { item, answer -> parts.scope.launch { mac.settle(item, answer) } },
            carryOn = { it.run?.let { run -> mac.carryOn(run.id) } }, stopRun = { it.run?.let { run -> mac.stopRun(run.id) } },
            allDone = { go(DONE) }, hush = { mac.notice(null) },
        )
    }
    // ---- Talking ----
    val talking by parts.talking.now.collectAsStateWithLifecycle()
    val talkChat by parts.talking.chat.collectAsStateWithLifecycle()
    val cleared = rememberSaveable(stateSaver = saveCleared) { mutableStateOf(null) }
    val ticks = remember(parts) { BriefTicks(mac, cleared) }
    /** Started by standing the phone, or stood since. Then picking it up ends it. */
    var stood by rememberSaveable { mutableStateOf(false) }
    var talkNow by remember { mutableStateOf(false) }
    LaunchedEffect(place) { if (place != SEARCH) talkNow = false }
    val aboutNow = { at: String -> when { at == BRIEF -> About.DAY; at.startsWith(CHAT) || at.startsWith(SOURCE) -> About.chat(at.substringAfter(':')); at.startsWith(ENTRY) -> About.entry(at.removePrefix(ENTRY)); else -> null } }
    val startTalk = { about: String -> parts.dictation.stop(); parts.talking.start(about, ticks) }
    // The conversation is there when the talking ends.
    val endTalk = {
        val id = parts.talking.chat.value
        parts.talking.end(); stood = false
        if (id != null && path.none { it == CHAT + id }) path = path.filter { it != SEARCH } + (CHAT + id)
    }
    val stands by parts.habits.talksStanding.collectAsStateWithLifecycle()
    val paired = now.contact == Contact.Good || now.contact == Contact.Away
    var shapeWas by remember { mutableStateOf(posture.shape) }
    LaunchedEffect(posture.shape) {
        val before = shapeWas; shapeWas = posture.shape
        if (before == posture.shape) return@LaunchedEffect
        if (posture.shape == Shape.Standing) {
            if (parts.talking.now.value != null) stood = true
            // Not while the owner is writing: then the lower half is a desk to write on.
            else aboutNow(place)?.takeIf { stands && paired && draft(place).value.isEmpty() }?.let { startTalk(it); stood = true }
        } else if (before == Shape.Standing && stood && parts.talking.now.value != null) endTalk()
    }
    LaunchedEffect(paired) { if (!paired) parts.talking.end() }
    val microphone = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { yes ->
        if (!yes && talking?.hears == com.ryderdavid.pilauncher.voice.Hears.NotAllowed && context is android.app.Activity && !context.shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)) context.startActivity(appSettings(context))
        parts.talking.heardFrom()
    }
    val house by parts.house.now.collectAsStateWithLifecycle()
    val evening by parts.house.evening.collectAsStateWithLifecycle()
    val atHouse = place == HOUSE || place == TONIGHT
    val onTile = place.startsWith(TILE)
    val night = place == MAIN || place == APPS || atHouse || onTile
    val dark = talking != null || night || posture.open || isSystemInDarkTheme()
    // These two have a coloured top.
    BarIcons(light = dark, top = dark || place.startsWith(TOOL) || place.startsWith(JOB))
    val days by mac.days.collectAsStateWithLifecycle()
    Upcoming(mac, now, posture.open && (place == MAIN || place == SEARCH), minute.time)
    val plan = remember(days, now.entries, now.replies, minute.time) { plan(days, now, minute.time) }
    val scroll = rememberScrollState()
    LaunchedEffect(homePresses) { if (homePresses > 0) scroll.animateScrollTo(0) }
    val ownPages by parts.widgets.pages.collectAsStateWithLifecycle()
    val main = MainState(clock.first, clock.second, dock, apps)
    // Without a Mac there is nothing of Pi's to set, only the phone's own page.
    // On the open phone the button stays in sight next to what it opened. Then it closes it again.
    val settings = { if (isControl(place) || place == SETTINGS) path = listOf(MAIN) else go(if (paired) ROLES else SETTINGS) }
    val mainAct = MainActions(open, { held = it }, { go(APPS) }, { go(SEARCH) }, settings, { talkNow = true; go(SEARCH) }, { go(BRIEF) }.takeIf { mac.paired != null }, { tab: Tab -> path = when (tab) { Tab.Reading -> listOf(MAIN, READING); Tab.Now -> listOf(MAIN); Tab.House -> listOf(MAIN, HOUSE) } }, if (mac.paired != null) Tab.entries else listOf(Tab.Now, Tab.House), if (house.reach == Reach.None) "Widgets" else Tab.House.title,
        ownPages.map { it.key to it.tile!!.name }) { key -> path = listOf(MAIN, HOUSE, TILE + key) }
    val strip: @Composable (Modifier) -> Unit = { modifier -> now.notice?.let { NoticeStrip(it, act.hush, modifier) } }
    val askDesk = { words: String -> typed = ""; path = listOf(MAIN, CHAT + parts.chats.say(words, role = Role.Desk.id)) }
    var picked by rememberSaveable { mutableStateOf<String?>(null) }

    val nowSide: @Composable () -> Unit = { NowSide(main, mainAct, tab = if (place == READING) Tab.Reading else if (atHouse) Tab.House else Tab.Now, page = place.removePrefix(TILE).takeIf { onTile }, scroll = scroll, strip = strip) { NowCards(now, minute.time, act, true) } }
    val yours: @Composable () -> Unit = { YoursSide(main, mainAct, plan, now, minute.time, YoursActions(act.open, askDesk)) }
    val chat: @Composable (String, Boolean) -> Unit = { id, beside ->
        Ask(
            parts, id, now, minute.time, act, { to -> path = path.takeWhile { it != place } + (CHAT + to) }, if (beside) ({ path = path.map { if (it == pageAt) pagePlace(null, urlOfPage(it)) else it } }) else ({ path = listOf(MAIN, SEARCH) }),
            if (beside) null else back, draft(CHAT + id), pickedIn(picked, id), if (posture.open && pageAt != null) askPage else null, { justAdded = true; path = listOf(MAIN, HOUSE) }, { startTalk(About.chat(id)) },
        ) { n -> picked = "$id/$n"; if (!posture.open || pageAt != null) go(SOURCE + id) }
    }
    val source: @Composable (String, Boolean) -> Unit = { id, beside ->
        Evidence(parts, id, minute.time, pickedIn(picked, id), { picked = "$id/$it" }, openPage, { to -> path = listOf(MAIN, CHAT + to) }, if (beside) null else back)
    }

    // ---- The house ----
    val clockOf = com.ryderdavid.pilauncher.ask.rememberClock().let { clock -> { at: Long -> clock.time(java.time.Instant.ofEpochMilli(at).atZone(java.time.ZoneId.systemDefault()).toLocalDateTime()) } }
    val houseAct = remember(parts, mac.paired == null) {
        val home = parts.house
        HouseActions(home::flip, { home.flip(it) }, home::dim, home::run, home::heat, home::shut, { thing -> parts.scope.launch { home.open(thing) } }, home::blind, { go(ROOM + it.id) }, { go(TONIGHT) }, add = { go(ADD) }, connect = { go(CONNECT) }.takeIf { mac.paired == null })
    }
    LifecycleResumeEffect(atHouse) { if (atHouse) parts.scope.launch { parts.house.lookAhead() }; onPauseOrDispose {} }
    val widgets = parts.widgets
    val board by widgets.all.collectAsStateWithLifecycle()
    val answers by widgets.answers.collectAsStateWithLifecycle()
    val appsNow by widgets.changes.collectAsStateWithLifecycle()
    val widgetAct = remember(parts, posture.open) { WidgetActions({ holding = it.key }, { go(ADD + it.key) }, { widgets.remove(it.key) }, { words -> askDesk(words) }, { phone, words -> if (!context.text(phone, words)) mac.notice(Notice("This phone has no app for text messages.")) }, parts.house::lastDay) }
    LifecycleResumeEffect(atHouse) { val job = if (atHouse) parts.scope.launch { widgets.follow() } else null; onPauseOrDispose { job?.cancel() } }
    val houseScroll = rememberScrollState()
    // The home screen starts at the top, every page of it.
    LaunchedEffect(homePresses) { if (homePresses > 0) houseScroll.scrollTo(0) }
    // One that was added here goes at the end, so that is where to look. The page is there before it has slid in, and then nothing moves under a finger. One from another phone moves nothing.
    LaunchedEffect(justAdded, atHouse) { if (atHouse && justAdded) { repeat(3) { withFrameNanos {} }; houseScroll.scrollTo(houseScroll.maxValue); justAdded = false } }
    // Where the phone is, for the sky. After a no for good, only Android's own page can change it.
    val where = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { yes -> if (yes) parts.tiles.feeds.refresh() else if (context is android.app.Activity && !context.shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_COARSE_LOCATION)) context.startActivity(appSettings(context)) }
    var calling by rememberSaveable { mutableStateOf<String?>(null) }
    val dial = { number: String, may: Boolean -> outsideCall(context, number, may) || run { mac.notice(Notice("This phone can't make calls.")); false } }
    val calls = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { yes -> calling?.let { dial(it, yes) }; calling = null }
    val doer = remember(parts) {
        Doer(parts.scope, parts.apps, parts.house, parts.tiles.feeds::refresh, { if (addressIn(it) != null) openPage(it) else outside(Uri.parse(it)) },
            { number -> if (context.checkSelfPermission(Manifest.permission.CALL_PHONE) == android.content.pm.PackageManager.PERMISSION_GRANTED) dial(number, true) else { calling = number; calls.launch(Manifest.permission.CALL_PHONE) } },
            parts.control::runNamed, { askDesk(it) }, parts.around) { words, button, run -> mac.notice(Notice(words, button, run = run)) }
    }
    val allow = { kind: dev.omalauncher.widgets.lang.SourceKind -> when (kind) {
        dev.omalauncher.widgets.lang.SourceKind.SKY -> where.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
        dev.omalauncher.widgets.lang.SourceKind.MEDIA, dev.omalauncher.widgets.lang.SourceKind.NOTES, dev.omalauncher.widgets.lang.SourceKind.CHATS -> notificationAccess(context, parts.shade) { mac.notice(it) }
        dev.omalauncher.widgets.lang.SourceKind.FROM -> go(TOOLS)
        else -> go(CONNECT)
    } }
    val tiles by parts.tiles.all.collectAsStateWithLifecycle()
    val aTile: @Composable (KeptTile, Size, Modifier, (() -> Unit)?) -> Unit = { tile, size, modifier, change -> TileHost(tile.name, remember(tile) { parts.tiles.live(tile) }, size, modifier, parts.tiles.feeds::picture, clockOf, doer::perform, allow, change) }
    val makings by parts.makings.all.collectAsStateWithLifecycle()
    val known by parts.makings.versions.collectAsStateWithLifecycle()
    LifecycleResumeEffect(atHouse, now.contact == Contact.Good) {
        // While something is being made, its line on the page moves on.
        val job = if (atHouse && now.contact == Contact.Good) parts.scope.launch { do { parts.makings.look(); delay(4_000) } while (parts.makings.all.value.values.any { it.busy }) } else null
        onPauseOrDispose { job?.cancel() }
    }
    val homeList: @Composable () -> Unit = {
        HouseSide(mainAct, strip, scroll = houseScroll) {
            HouseList(house, evening, minute.time, clockOf, houseAct, empty = board.all { it.size == Size.Page } && makings.isEmpty()) {
                WidgetBoard(board.filter { it.size != Size.Page }, answers, house, minute.time, clockOf, widgetAct, houseAct, { w, modifier -> key(appsNow) { widgets.info(w.app!!.id)?.let { AppWidget(widgets, w.app.id, it, w.size, modifier) } } }, { w -> appsNow; widgets.info(w.app!!.id) == null }) { w, modifier -> tiles[w.tile!!.id]?.let { aTile(it, w.size, modifier) { holding = w.key } } }
                MakingRows(makings.values, now.contact != Contact.Good) { go(MAKE + it.id) }
            }
        }
    }
    val tileSide: @Composable (String) -> Unit = { key ->
        val widget = ownPages.firstOrNull { it.key == key }
        // It was removed, or has another size by now.
        if (widget == null) LaunchedEffect(key) { path = listOf(MAIN, HOUSE) }
        else TileSide(key, mainAct, strip, tabs = !posture.open) { room ->
            val claim = remember { com.ryderdavid.pilauncher.tiles.Claim() }
            Box(Modifier.fillMaxWidth().held(claim) { holding = key }) {
                CompositionLocalProvider(com.ryderdavid.pilauncher.tiles.LocalClaim provides claim) {
                    tiles[widget.tile!!.id]?.let { tile -> TileHost(tile.name, remember(tile) { parts.tiles.live(tile) }, Size.Page, Modifier, parts.tiles.feeds::picture, clockOf, doer::perform, allow, { holding = key }, room) }
                }
            }
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { widgets.allowed(it.resultCode == android.app.Activity.RESULT_OK) }
    val adding: @Composable (String?) -> Unit = { instead ->
        val offers by produceState<List<Offers>?>(null, appsNow) { value = widgets.offers() }
        val done = { justAdded = instead == null; path = listOf(MAIN, HOUSE) }
        AddPage(house, offers, mac.paired != null, clockOf, AddActions({ thing, size -> widgets.add(thing, size, instead); done() }, { offer, size -> widgets.add(offer, size, instead, permission::launch, done) }, { words, size -> widgets.ask(words, size, instead); done() }, { tile, size -> parts.tiles.keep(tile.name, tile.text).let { widgets.add(TilePlace(it.id, it.name), size, instead) }; done() }, { words, size -> val id = parts.makings.start(words, size); path = listOf(MAIN, HOUSE, MAKE + id) }, widgetAct), back, remember { parts.tiles.ready() }, { tile, size, modifier -> aTile(tile, size, modifier, null) }) { offer, modifier -> OfferLook(widgets, offer, modifier) }
    }
    val low: @Composable () -> Unit = { if (!posture.open) strip(Modifier) }
    val make: @Composable (String) -> Unit = { id ->
        val making = makings[id]
        LaunchedEffect(id, making?.busy != false) { if (!parts.makings.follow(id)) back() }
        if (making == null) PageBack(back) else MakePage(
            making, making.tile?.let { t -> tiles[t]?.name ?: "the tile" }, now.contact != Contact.Good,
            MakeActions({ parts.makings.tell(id, it) }, { parts.makings.keep(id) { val own = parts.widgets.pages.value.lastOrNull().takeIf { making.draft?.size == "page" }; justAdded = making.tile == null && own == null; path = listOfNotNull(MAIN, HOUSE, own?.let { TILE + it.key }) } }, { path = listOf(MAIN, HOUSE); parts.makings.drop(id) }, { parts.makings.script(id, it) }, { parts.makings.sendAgain(id) }), low, back,
        ) { draft, modifier -> TileHost(draft.name, remember(draft.id) { parts.makings.live(making, draft) }, sizeOf(draft.size), modifier, parts.tiles.feeds::picture, clockOf, doer::perform, allow) }
    }
    val remake: @Composable (String) -> Unit = { key ->
        val widget = board.firstOrNull { it.key == key }
        val tile = widget?.tile?.let { tiles[it.id] }
        if (widget == null || tile == null) LaunchedEffect(key) { back() } else {
            val trouble = remember(tile) { parts.tiles.live(tile).shown.value.problem }
            AskChangePage(tile.name, trouble, { words -> val id = parts.makings.start(words, widget.size, tile); path = listOf(MAIN, HOUSE, MAKE + id) }, low, back) { aTile(tile, widget.size, if (widget.size == Size.Small) Modifier.fillMaxWidth(.5f) else Modifier, null) }
        }
    }
    val versionsOf: @Composable (String) -> Unit = { id ->
        LaunchedEffect(id, now.contact == Contact.Good) { parts.makings.lookAt(id) }
        VersionsPage(tiles[id]?.name ?: "This tile", known[id], minute.time, now.contact != Contact.Good, { parts.makings.back(id, it) }, low, back)
    }
    val later: @Composable (Boolean) -> Unit = { beside -> Tonight(house, evening, minute.time, clockOf, houseAct, close = if (beside) null else back) { if (!beside) strip(Modifier.padding(top = 8.dp)) } }

    // ---- Reading ----
    val shelf by parts.reading.shelf.collectAsStateWithLifecycle()
    val stops by parts.reading.places.collectAsStateWithLifecycle()
    LifecycleResumeEffect(now.contact == Contact.Good, place == READING) {
        // The list and its articles come along whenever the phone is in use, so they are there without a network.
        if (now.contact == Contact.Good) parts.scope.launch { parts.reading.look(if (place == READING) 0 else 15 * 60_000L) }
        onPauseOrDispose {}
    }
    val readAt = place.takeIf { it.startsWith(READ) || it.startsWith(MARGIN) }?.substringAfter(':')
    val article = readAt?.let { rememberArticle(parts.reading, it, now.contact) }
    val readAct = readAt?.let { id -> articleActions(parts, id, shelf, article?.first, { go(MARGIN + id) }.takeIf { !posture.open }, { url -> openPage(url) }, { chat -> path = path + (CHAT + chat) }, article?.second ?: {}, back) }
    val reading: @Composable (String) -> Unit = { id ->
        val item = shelf?.items?.firstOrNull { it.id == id }
        val drawn by parts.reading.pictures.collectAsStateWithLifecycle()
        // It was taken off the list on the Mac.
        if (item == null) LaunchedEffect(id) { back() }
        else ArticlePage(item, article?.first ?: Opened.Coming, shelf?.marks?.get(id).orEmpty(), stops[id], { n -> parts.reading.picture(id, n) }, drawn, readAct!!) { strip(Modifier) }
    }
    val margin: @Composable (String, Boolean) -> Unit = { id, beside ->
        shelf?.items?.firstOrNull { it.id == id }?.let { item -> MarginPage(item, shelf?.marks?.get(id).orEmpty(), shelf?.stuck, draft(MARGIN + id), readAct!!, close = if (beside) null else back) { if (!beside) strip(Modifier) } }
    }

    // ---- What Pi does and may do ----
    LaunchedEffect(now.contact == Contact.Good, minute.time / 60_000 / 15) { if (now.contact == Contact.Good) parts.control.sayZone(java.time.ZoneId.systemDefault().id) }
    val control: @Composable (String, Boolean) -> Unit = { at, beside ->
        // Beside the one that is open, the list swaps it for another.
        val swap = { to: String -> path = path.dropLast(1) + to }
        Controls(parts, at, now, minute.time, clockOf, Ways(if (beside) swap else ({ go(it) }), swap, back, { go(SETTINGS) }, { go(ADD) }, { path = listOf(MAIN, CHAT + it) }, act.open, { outside(Uri.parse(it)) }), place.takeIf { beside }) { modifier ->
            // Next to Now, Now shows it. Two of these pages side by side have to show it themselves.
            if (!posture.open || !beside && (place.startsWith(TOOL) || place.startsWith(LINK) || place.startsWith(JOB))) strip(modifier)
        }
    }

    // The page the owner is on is always drawn from the same spot, so opening or folding the phone doesn't restart it.
    val chatAt = place.takeIf { it.startsWith(CHAT) || it.startsWith(SOURCE) }?.substringAfter(':')
    val overPage = pageAt != null && web != null
    // One conversation is followed at a time, whichever sides show it.
    val followed = talkChat.takeIf { talking != null } ?: chatAt ?: place.takeIf { it.startsWith(PAGE) && posture.open }?.let(::chatOfPage)
    LifecycleStartEffect(followed) { if (followed != null) { parts.chats.show(followed); parts.chats.follow() }; onStopOrDispose { if (followed != null) parts.chats.rest() } }
    val other: (@Composable () -> Unit)? = when {
        !posture.open -> null
        place == MAIN || place == SEARCH -> yours
        atHouse && house.reach != Reach.None -> { { later(true) } }
        place.startsWith(ROOM) || place.startsWith(ADD) || place.startsWith(MAKE) || place.startsWith(REMAKE) || place.startsWith(VERSIONS) -> homeList
        place.startsWith(PAGE) && web != null -> { { chatOfPage(place).let { id -> if (id != null) chat(id, true) else PageStart(draft(PAGE), askPage) } } }
        place.startsWith(READ) -> { { margin(readAt!!, true) } }
        place.startsWith(JOB) -> { { control(ALWAYS, true) } }
        place.startsWith(TOOL) || place.startsWith(LINK) -> { { control(TOOLS, true) } }
        place.startsWith(MARGIN) -> { { reading(readAt!!) } }
        place.startsWith(CHAT) && overPage -> { { WebSide(web, { path = path.filterNot { it.startsWith(PAGE) } }, { outside(Uri.parse(web.url)) }) } }
        place.startsWith(CHAT) -> { { source(chatAt!!, true) } }
        place.startsWith(SOURCE) -> { { chat(chatAt!!, false) } }
        else -> nowSide
    }
    val moving = rememberCoroutineScope()
    val carry = remember { Carry(moving) }
    carry.stacked = posture.stacked
    carry.line = with(LocalDensity.current) { (posture.at + posture.crease).toPx() }
    val talk = talking
    if (talk != null) {
        SideEffect { moves.forget() }
        val level = parts.talking.level
        val brief by mac.brief.collectAsStateWithLifecycle()
        LaunchedEffect(talk.about) { if (talk.about == About.DAY) mac.lookAtDay() }
        TalkScreen(talk, { level.value }, brief, minute.time, posture, TalkActions(parts.talking::yes, parts.talking::no, parts.talking::again, parts.talking::wake, { microphone.launch(Manifest.permission.RECORD_AUDIO) }, { parts.talking.end(); stood = false; path = listOf(MAIN, SCOPE) }, endTalk))
        return
    }
    // From here to the red screen and back nothing moves: eyes are used to the dark.
    if (place == SCOPE) {
        SideEffect { moves.forget() }
        val session by parts.telescope.session.collectAsStateWithLifecycle()
        var darkened by rememberSaveable { mutableStateOf(listOf<String>()) }
        val light = { if (darkened.isNotEmpty()) parts.house.lightAgain(darkened); darkened = emptyList() }
        val waiting = now.needs.filter { it.card?.status == "pending" && it.subject !in now.replies }
        LaunchedEffect(Unit) { held = null }
        // Dark until the owner leaves, whichever way that is.
        val leaving by rememberUpdatedState(light)
        val turning = LocalActivity.current
        DisposableEffect(Unit) { onDispose { if (turning?.isChangingConfigurations != true) leaving() } }
        ScopeScreen(clock.first, clock.second, session, house, darkened.isNotEmpty(), waiting.firstOrNull(), waiting.size, waiting.firstOrNull()?.subject in now.kept, now.notice, posture, ScopeActions(
            parts.telescope::pause, parts.telescope::nextFilter, { parts.house.flip(it) }, { on -> if (on) darkened = parts.house.allDark() else light() },
            { act.yes(it, Choice(it.card!!.items.map { item -> item.id })) }, { act.no(it, null) }, act.hush, { light(); path = listOf(MAIN) },
        ))
        return
    }
    // ---- Moving from one page to the next ----
    val mainFirst = place == MAIN || place == SEARCH || atHouse && house.reach != Reach.None || place.startsWith(PAGE) || place.startsWith(READ) || place.startsWith(CHAT) && !overPage
    /** What a place shows, by name. The same name is the same thing, wherever it is. */
    val nameOf = { at: String -> if (at.startsWith(PAGE)) PAGE else if (at == HOUSE || at == TONIGHT && posture.open) HOUSE else if (at == MAIN) NOW else at }
    val sidesOf = { on: List<String> ->
        val at = on.last(); val page = on.lastOrNull { it.startsWith(PAGE) }
        val beside = when {
            !posture.open -> null
            at == MAIN || at == SEARCH -> YOURS
            (at == HOUSE || at == TONIGHT) && house.reach != Reach.None -> TONIGHT
            at.startsWith(ROOM) || at.startsWith(ADD) || at.startsWith(MAKE) || at.startsWith(REMAKE) || at.startsWith(VERSIONS) -> HOUSE
            at.startsWith(PAGE) -> chatOfPage(at)?.let { CHAT + it } ?: START
            at.startsWith(READ) -> MARGIN + at.removePrefix(READ)
            at.startsWith(JOB) -> ALWAYS
            at.startsWith(TOOL) || at.startsWith(LINK) -> TOOLS
            at.startsWith(MARGIN) -> READ + at.removePrefix(MARGIN)
            at.startsWith(CHAT) && page != null -> PAGE
            at.startsWith(CHAT) -> SOURCE + at.removePrefix(CHAT)
            at.startsWith(SOURCE) -> CHAT + at.removePrefix(SOURCE)
            else -> NOW
        }
        val first = at == MAIN || at == SEARCH || (at == HOUSE || at == TONIGHT) && house.reach != Reach.None || at.startsWith(PAGE) || at.startsWith(READ) || at.startsWith(CHAT) && page == null
        if (beside == null) listOf(nameOf(at)) else if (first || posture.stacked) listOf(nameOf(at), beside) else listOf(beside, nameOf(at))
    }
    val sides: List<String?> = sidesOf(path)
    val half = if (posture.open && other != null && !(mainFirst || posture.stacked)) 1 else 0
    val row = mainAct.tabs.map { when (it) { Tab.Reading -> READING; Tab.Now -> MAIN; Tab.House -> HOUSE } } + ownPages.map { TILE + it.key }
    val turn = moves.seen(path, sides, if (path.size > 1) sidesOf(path.dropLast(1)) else null, path.indices.flatMap { sidesOf(path.take(it + 1)) }.toSet(), row, posture.shape to posture.stacked)
    moves.Plays(turn)
    CompositionLocalProvider(LocalMoves provides moves, LocalCarry provides carry.takeIf { posture.open && place == MAIN }, LocalUriHandler provides remember(openPage) { object : UriHandler { override fun openUri(uri: String) = if (addressIn(uri) != null) openPage(uri) else outside(Uri.parse(uri)) } }) {
        Night(Modifier.fillMaxSize().onGloballyPositioned { carry.frame = it }, wide = posture.open, on = { posture.open || place == MAIN || atHouse || onTile || moves.moving }, moon = !atHouse && !onTile) {
            Sides(posture, other?.let { { Stage(moves, 1 - half, "beside", listOf("beside" to sides[1 - half]!!)) { _ -> it() } } }, Modifier.fillMaxSize(), mainFirst = mainFirst) {
                Stage(moves, half, place, listOfNotNull(place, moves.next?.takeIf { it != place }).map { it to nameOf(it) }) { place -> kept.SaveableStateProvider(place) {
                    when {
                        place == APPS -> AppsScreen(apps, open, { held = it }, { go(SEARCH) }, back, settings = settings)
                        place == SEARCH -> Bar(parts, typed, apps, now, minute.time, { typed = it }, open, { held = it }, { chat -> typed = ""; path = listOf(MAIN, CHAT + chat) }, { typed = ""; path = listOf(MAIN) }, { typed = ""; path = listOf(MAIN, BRIEF) }, { url -> typed = ""; path = listOf(MAIN, pagePlace(null, url)) }, { typed = ""; back() }, talkNow, { typed = ""; path = listOf(MAIN); startTalk(About.NEEDS) }) { typed = ""; path = listOf(MAIN, SCOPE) }
                        place.startsWith(CHAT) -> chat(chatAt!!, false)
                        place.startsWith(SOURCE) -> source(chatAt!!, false)
                        place.startsWith(PAGE) && web != null -> WebSide(web, back, { outside(Uri.parse(web.url)) }, ask = if (posture.open || now.contact == Contact.NotPaired || now.contact == Contact.Revoked) null else ({ PageBar(draft(PAGE), askPage, chatOfPage(place)?.let { id -> { go(CHAT + id) } }) }))
                        place == HOUSE || place == TONIGHT && posture.open -> { PageBack(back); homeList() }
                        place == TONIGHT -> later(false)
                        place.startsWith(TILE) -> { PageBack(back); tileSide(place.removePrefix(TILE)) }
                        place.startsWith(ADD) -> adding(place.removePrefix(ADD).ifEmpty { null })
                        place.startsWith(MAKE) -> make(place.removePrefix(MAKE))
                        place.startsWith(REMAKE) -> remake(place.removePrefix(REMAKE))
                        place.startsWith(VERSIONS) -> versionsOf(place.removePrefix(VERSIONS))
                        place.startsWith(ROOM) -> {
                            val room = house.rooms.firstOrNull { it.id == place.removePrefix(ROOM) }
                            if (room == null) LaunchedEffect(place) { back() } else RoomPage(room, house, minute.time, houseAct, back) { if (!posture.open) strip(Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) }
                        }
                        place == READING -> ReadingPage(
                            shelf, stops, days, now, minute.time, java.time.ZoneId.systemDefault(),
                            ReadingActions({ if (it.state == "none") openPage(it.url) else go(READ + it.id) }, parts.reading::setRead, { go(CONNECT) }, back), Modifier.sideways(after = back),
                            head = if (posture.open) null else ({ Tabs(Tab.Reading, mainAct) }),
                        ) {
                            strip(Modifier.padding(horizontal = 14.dp, vertical = 4.dp))
                            if (!posture.open) SearchBar(mainAct, Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 10.dp), Pi.colors.tile, Pi.colors.text, Pi.colors.soft)
                        }
                        place.startsWith(READ) -> reading(readAt!!)
                        place.startsWith(MARGIN) -> margin(readAt!!, posture.open)
                        place == BRIEF -> Day(parts, now, minute.time, act, askDesk, { go(CONNECT) }, back, cleared) { startTalk(About.DAY) }
                        place == DONE -> DonePage(now, minute.time, act, back)
                        isControl(place) -> control(place, false)
                        place == SETTINGS -> Settings(parts, now, minute.time, { go(CONNECT) }, back)
                        place.startsWith(CONNECT) -> Connect(parts, place.substringAfter("$CONNECT:", "").ifEmpty { null }, back)
                        place.startsWith(ENTRY) -> {
                            val entry = now.entries[place.removePrefix(ENTRY)]
                            if (entry == null) LaunchedEffect(place) { back() } else if (entry.brief) LaunchedEffect(place) { path = path.dropLast(1) + BRIEF } else EntryPage(entry, now, minute.time, act, back)
                        }
                        posture.open -> { BackHandler {}; nowSide() }
                        // Home is where back ends. Without this, Android would close the home screen and start it again.
                        else -> { BackHandler {}; CoverMain(main, mainAct, scroll = scroll, strip = strip) { NowCards(now, minute.time, act) } }
                    }
                } }
            }
            Carried(carry)
            // The control pages have nothing to talk about, and the button would lie on their switches.
            if (posture.shape == Shape.Standing && paired && !isControl(place)) TalkOffer({ stood = true; startTalk(aboutNow(place) ?: About.NEEDS) }, Modifier.align(Alignment.BottomEnd).windowInsetsPadding(WindowInsets.safeDrawing).padding(20.dp))
        }
    }
    holding?.let { key ->
        val at = board.indexOfFirst { it.key == key }
        val widget = board.getOrNull(at)
        if (widget == null) LaunchedEffect(key) { holding = null }
        else ChangeSheet(nameOf(widget, answers[key]), widget.size, at == 0 || widget.size == Size.Page, at == board.lastIndex || widget.size == Size.Page, ChangeActions({ widgets.size(key, it) }, widget.tile != null, { widgets.move(key, it) }, { holding = null; widgets.remove(key) }, { holding = null; widgets.again(key) }.takeIf { widget.answer?.sent == true }, { holding = null; widgets.setUp(widget) }.takeIf { widgets.canSetUp(widget) }, { holding = null; go(REMAKE + key) }.takeIf { widget.tile != null && paired }, { holding = null; go(VERSIONS + widget.tile!!.id) }.takeIf { widget.tile != null && paired })) { holding = null }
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

/** The article, and a way to try again. It is asked for again when the Mac is back. */
@Composable
private fun rememberArticle(reading: Reading, id: String, contact: Contact): Pair<Opened, () -> Unit> {
    var opened by remember(id) { mutableStateOf<Opened>(Opened.Coming) }
    var tries by remember(id) { mutableIntStateOf(0) }
    LaunchedEffect(id, tries, contact) { if (opened !is Opened.Here) opened = reading.open(id) }
    return opened to { opened = Opened.Coming; tries++ }
}

private fun articleActions(parts: Parts, id: String, shelf: Shelf?, opened: Opened?, margin: (() -> Unit)?, page: (String) -> Unit, chat: (String) -> Unit, again: () -> Unit, close: () -> Unit): ArticleActions {
    val reading = parts.reading
    val item = shelf?.items?.firstOrNull { it.id == id }
    val article = (opened as? Opened.Here)?.article
    return ArticleActions(
        tap = { block, text ->
            val before = reading.shelf.value?.marks?.get(id).orEmpty().firstOrNull { it.kind == "keep" && it.text == text }
            if (before != null) reading.drop(id, before.id) else reading.keep(id, text, block).let { mark -> if (margin != null) parts.mac.notice(Notice("Kept: ${inShort(text)}", "Undo") { reading.drop(id, mark.id) }) }
        },
        write = { reading.keep(id, it, note = true) }, undo = { reading.drop(id, it.id) }, read = { read -> item?.let { reading.setRead(it, read) } }, page = { item?.let { page(it.url) } },
        ask = if (article == null || item == null || parts.mac.now.value.contact.let { it == Contact.NotPaired || it == Contact.Revoked }) null else ({ words ->
            val text = article.blocks.filter { it.k != "img" }.joinToString("\n\n") { it.t }.take(WebPage.MOST)
            chat(parts.chats.say(words, role = Role.Desk.id, page = WebPageText(item.url, item.title.take(400), text)))
        }),
        margin = margin, stopAt = { reading.stopAt(id, it) }, again = again, close = close,
    )
}

private fun pickedIn(picked: String?, chat: String) = picked?.takeIf { it.substringBeforeLast('/') == chat }?.substringAfterLast('/')?.toIntOrNull()

/** Reads the days when they come into view, now and then after that, and when something was put into them. */
@Composable
private fun Upcoming(mac: Mac, now: Now, shown: Boolean, time: Long) {
    var looks by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) { looks++; onPauseOrDispose {} }
    val changed = now.entries.values.sumOf { e -> (e.card?.items ?: listOfNotNull(e.item)).count { it.place != null && it.status in setOf("done", "undone") } }
    LaunchedEffect(shown, looks, changed, now.contact == Contact.Good, time / (5 * 60_000)) { if (shown) mac.lookAtDays() }
}

@Composable
private fun Bar(parts: Parts, typed: String, apps: List<AppEntry>, now: Now, time: Long, type: (String) -> Unit, open: (AppEntry) -> Unit, hold: (AppEntry) -> Unit, openChat: (String) -> Unit, done: () -> Unit, day: () -> Unit, page: (String) -> Unit, close: () -> Unit, listen: Boolean, talk: () -> Unit, scope: () -> Unit) {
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
        else -> likely(typed, found) { it.name }.let { if (it == Likely.Ask && !connected || it in setOf(Likely.Do(Command.Day), Likely.Do(Command.Talk)) && parts.mac.paired == null) Likely.Nothing else it }
    }
    BarScreen(
        BarState(typed, found, next, role, keep, earlier.firstOrNull()?.takeIf { time - it.updatedAt < 2 * 3_600_000 }, connected, listen), time,
        BarActions(type, open, hold, { if (it == Command.Day) day() else if (it is Command.Page) page(it.url) else if (it == Command.Talk) talk() else if (it == Command.Scope) scope() else if (context.run(it)) done() else parts.mac.notice(Notice("This phone has no clock app that can do that.")) }, { openChat(parts.chats.say(typed, role = role.id.takeIf { role != Role.Pi }, keep = keep)) }, { role = it }, { keep = it }, openChat, {}, close),
    )
}

/** Hands a command to the phone's own clock. */
private fun android.content.Context.run(command: Command): Boolean = runCatching {
    startActivity(when (command) {
        is Command.Timer -> Intent(AlarmClock.ACTION_SET_TIMER).putExtra(AlarmClock.EXTRA_LENGTH, command.seconds).putExtra(AlarmClock.EXTRA_SKIP_UI, true).apply { command.about?.let { putExtra(AlarmClock.EXTRA_MESSAGE, it) } }
        // The clock shows the alarm, because "at 7" may mean the morning or the evening.
        Command.Day, is Command.Page, Command.Talk, Command.Scope -> return false
        is Command.Alarm -> Intent(AlarmClock.ACTION_SET_ALARM).putExtra(AlarmClock.EXTRA_HOUR, command.hour).putExtra(AlarmClock.EXTRA_MINUTES, command.minute)
    }.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}.isSuccess

@Composable
private fun Ask(parts: Parts, id: String, now: Now, time: Long, cards: NowActions, openChat: (String) -> Unit, fresh: () -> Unit, close: (() -> Unit)?, draft: MutableState<String>, picked: Int?, /** Says it together with the page that is shown. */ askPage: ((String) -> Unit)?, /** The answer became a widget. */ kept: () -> Unit, aloud: () -> Unit, source: (Int) -> Unit) {
    val chats = parts.chats
    val context = LocalContext.current
    val talk by chats.open.collectAsStateWithLifecycle()
    val blocks by chats.blocks.collectAsStateWithLifecycle()
    val earlier by chats.earlier.collectAsStateWithLifecycle()
    // Disconnected while it was open: there is nothing left to show.
    if (now.contact == Contact.Revoked || now.contact == Contact.NotPaired) { LaunchedEffect(Unit) { if (close != null) close() else fresh() }; return }
    val shown = talk?.takeIf { it.id == id } ?: return
    val texts by chats.texts.collectAsStateWithLifecycle()
    val act = remember(id, askPage, source) {
        AskActions(
            say = { askPage?.invoke(it) ?: chats.say(it, id) }, source = source, stop = chats::stop, widget = { parts.widgets.keep(id); kept() }, giveTo = { chats.giveTo(it.id) }, again = chats::again, takeBack = chats::takeBack, carryOn = chats::carryOn, set = chats::put, fresh = fresh, openChat = openChat,
            studio = { chats.open.value?.let { context.shareWithStudio(summary(it)) } }, talk = aloud, lookEarlier = chats::refresh, look = { parts.mac.look() }, text = { phone, words -> if (!context.text(phone, words)) parts.mac.notice(Notice("This phone has no app for text messages.")) },
        )
    }
    AskScreen(shown, blocks, now, earlier, time, act, cards, close, draft = draft, picked = picked, texts = remember(texts, id) { texts.filterKeys { it.first == id }.mapKeys { it.key.second } }, strip = { modifier -> now.notice?.let { NoticeStrip(it, cards.hush, modifier) } })
}

/** What the answer of this conversation rests on. */
@Composable
private fun Evidence(parts: Parts, id: String, time: Long, picked: Int?, pick: (Int) -> Unit, page: (String) -> Unit, openChat: (String) -> Unit, close: (() -> Unit)?) {
    val chats = parts.chats
    LaunchedEffect(id) { chats.refresh() }
    val talk by chats.open.collectAsStateWithLifecycle()
    val texts by chats.texts.collectAsStateWithLifecycle()
    val earlier by chats.earlier.collectAsStateWithLifecycle()
    val shown = talk?.takeIf { it.id == id } ?: return
    SourcePage(shown, picked, remember(texts, id) { texts.filterKeys { it.first == id }.mapKeys { it.key.second } }, time, WhyActions({ pick(it); chats.open(id, it) }, { chats.leaveOut(it); close?.invoke() }, page, openChat), earlier = earlier, close = close)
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
private fun Day(parts: Parts, now: Now, time: Long, act: NowActions, ask: (String) -> Unit, connect: () -> Unit, close: () -> Unit, cleared: MutableState<Cleared?>, talk: () -> Unit) {
    val mac = parts.mac
    val brief by mac.brief.collectAsStateWithLifecycle()
    var looks by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) { looks++; onPauseOrDispose {} }
    // Read again when it is opened, when the Mac is back, and when anything in it moved on.
    val news = now.entries.values.filter { it.brief }.sumOf { it.version }
    LaunchedEffect(looks, news, now.contact == Contact.Good) { mac.lookAtDay() }
    BriefPage(brief, now, time, java.time.ZoneId.systemDefault(), act, BriefActions(mac::lookThroughMail, ask, connect, talk.takeIf { brief != null && (now.contact == Contact.Good || now.contact == Contact.Away) }), cleared, close)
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

private fun hostOf(link: String) = Uri.parse(link).takeIf { it.isHierarchical }?.getQueryParameter("u")?.let { Uri.parse(it).host } ?: "an unknown address"

@Composable
private fun Settings(parts: Parts, now: Now, time: Long, connect: () -> Unit, close: () -> Unit) {
    val context = LocalContext.current
    val mac = parts.mac
    var settings by remember { mutableStateOf<com.ryderdavid.pilauncher.pi.Settings?>(null) }
    var levels by remember { mutableStateOf<List<Level>?>(null) }
    LaunchedEffect(now.contact) { if (now.contact == Contact.Good) { settings = mac.settings(); levels = mac.levels() } }
    val change = { next: com.ryderdavid.pilauncher.pi.Settings -> val before = settings; settings = next; parts.scope.launch { settings = mac.change(next) ?: before }; Unit }
    val stands by parts.habits.talksStanding.collectAsStateWithLifecycle()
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
            stands = stands, setStands = parts.habits::talkStanding, connect = connect, disconnect = { mac.disconnect(); close() }, quiet = { quiet -> settings?.let { change(it.copy(quiet = quiet)) } },
            pickTime = { from, then -> TimePickerDialog(context, { _, h, m -> then("%02d:%02d".format(Locale.ROOT, h, m)) }, from.take(2).toInt(), from.takeLast(2).toInt(), DateFormat.is24HourFormat(context)).show() },
            urgent = { action, on -> settings?.let { change(it.copy(urgent = if (on) it.urgent + action else it.urgent - action)) } },
            level = { level, on -> val to = if (on) "direct" else "ask"; levels = levels?.map { if (it.action == level.action) it.copy(level = to) else it }; mac.setLevel(level.action, to) },
            alerts = { ask.launch(Intent(AndroidSettings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(AndroidSettings.EXTRA_APP_PACKAGE, context.packageName)) },
            homeApp = { ask.launch(roles.createRequestRoleIntent(RoleManager.ROLE_HOME)) },
        ),
        close,
    )
}

/** The brief's ticks, for talking it through. */
private class BriefTicks(private val mac: Mac, private val cleared: MutableState<Cleared?>) : Ticks {
    private fun of(card: String) = cleared.value?.takeIf { it.card == card }
    override fun at(card: String) = of(card)?.open
    override fun on(card: String, item: String) = of(card)?.on.orEmpty().contains(item)
    override fun byHand(card: String, item: Item) = of(card)?.typed.orEmpty().any { (key, words) -> item.fields.any { key == "${item.id}/${it.key}" && it.value != words } }
    override fun set(card: String, item: String, yes: Boolean?) {
        val was = of(card) ?: mac.brief.value?.card?.takeIf { it.id == card }?.let(::clearedOf) ?: return
        cleared.value = was.copy(open = item, on = if (yes == null) was.on else if (yes) (was.on + item).distinct() else was.on - item)
    }
}

/** Status bar icons that can be read on what is behind them. */
@Composable
private fun BarIcons(light: Boolean, top: Boolean) {
    val activity = LocalActivity.current ?: return
    // Android sets them back when the screen changes size, such as on unfolding.
    LaunchedEffect(light, top, LocalConfiguration.current) {
        WindowCompat.getInsetsController(activity.window, activity.window.decorView).run { isAppearanceLightStatusBars = !top; isAppearanceLightNavigationBars = !light }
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

/** Calls, or opens the dialler with the number when this app may not call by itself. */
private fun outsideCall(context: android.content.Context, number: String, may: Boolean): Boolean = runCatching { context.startActivity(Intent(if (may) Intent.ACTION_CALL else Intent.ACTION_DIAL, Uri.fromParts("tel", number, null)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess

/**
 * Opens Android's switch for seeing notifications. For an app that was installed by hand Android can keep that switch grey until the owner
 * allows "restricted settings" on the app's own page, and offers that only after they have tried. So the second time leads there.
 */
private fun notificationAccess(context: android.content.Context, shade: com.ryderdavid.pilauncher.shade.Shade, say: (Notice) -> Unit) {
    val ops = context.getSystemService(android.app.AppOpsManager::class.java)
    val barred = runCatching { ops.unsafeCheckOpRawNoThrow("android:access_restricted_settings", android.os.Process.myUid(), context.packageName) }.getOrDefault(android.app.AppOpsManager.MODE_ALLOWED).let { it != android.app.AppOpsManager.MODE_ALLOWED && it != android.app.AppOpsManager.MODE_DEFAULT }
    val saved = context.getSharedPreferences("shade", android.content.Context.MODE_PRIVATE)
    if (barred && saved.getBoolean("tried", false)) {
        say(Notice("Tap the three dots there, then \"Allow restricted settings\". After that the switch works.", lasts = 20_000))
        runCatching { context.startActivity(appSettings(context)) }
        saved.edit().putBoolean("tried", false).apply()
        return
    }
    saved.edit().putBoolean("tried", true).apply()
    val own = Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).putExtra(android.provider.Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, shade.component.flattenToString()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    // Some phones have only the list of all apps.
    runCatching { context.startActivity(own) }.onFailure { runCatching { context.startActivity(Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
}
