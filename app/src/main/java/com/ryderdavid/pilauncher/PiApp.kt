package com.ryderdavid.pilauncher

import com.ryderdavid.pilauncher.stand.Telescope
import com.ryderdavid.pilauncher.stand.NoTelescope
import com.ryderdavid.pilauncher.voice.mayListen
import com.ryderdavid.pilauncher.voice.Talking
import com.ryderdavid.pilauncher.voice.PhoneMouth
import com.ryderdavid.pilauncher.voice.PhoneEar
import com.ryderdavid.pilauncher.voice.Mouth
import com.ryderdavid.pilauncher.voice.Ear
import com.ryderdavid.pilauncher.voice.Dictation
import android.app.Activity
import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Process
import android.util.Log
import com.ryderdavid.pilauncher.alerts.Alerts
import com.ryderdavid.pilauncher.apps.Apps
import com.ryderdavid.pilauncher.apps.Habits
import com.ryderdavid.pilauncher.apps.PhoneApps
import com.ryderdavid.pilauncher.pi.Chats
import com.ryderdavid.pilauncher.pi.Client
import com.ryderdavid.pilauncher.pi.Fingerprint
import com.ryderdavid.pilauncher.pi.House
import com.ryderdavid.pilauncher.pi.KeystoreLinks
import com.ryderdavid.pilauncher.pi.KeystoreSecret
import com.ryderdavid.pilauncher.pi.Links
import com.ryderdavid.pilauncher.pi.Mac
import com.ryderdavid.pilauncher.pi.PhoneFingerprint
import com.ryderdavid.pilauncher.pi.Reading
import com.ryderdavid.pilauncher.pi.SafeWay
import com.ryderdavid.pilauncher.pi.Secret
import com.ryderdavid.pilauncher.pi.Store
import com.ryderdavid.pilauncher.safe.CrashGuard
import com.ryderdavid.pilauncher.safe.SafeActivity
import com.ryderdavid.pilauncher.shade.ChatKeeper
import com.ryderdavid.pilauncher.shade.PhonePlayer
import com.ryderdavid.pilauncher.shade.Player
import com.ryderdavid.pilauncher.shade.Shade
import com.ryderdavid.pilauncher.tiles.Around
import com.ryderdavid.pilauncher.tiles.Checker
import com.ryderdavid.pilauncher.tiles.Checks
import com.ryderdavid.pilauncher.tiles.Feeds
import com.ryderdavid.pilauncher.tiles.HiddenStage
import com.ryderdavid.pilauncher.tiles.Looks
import com.ryderdavid.pilauncher.tiles.Makings
import com.ryderdavid.pilauncher.tiles.Stage
import com.ryderdavid.pilauncher.tiles.PhoneWhereabouts
import com.ryderdavid.pilauncher.tiles.Tiles
import com.ryderdavid.pilauncher.tiles.Whereabouts
import com.ryderdavid.pilauncher.widgets.Widgets
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

class PiApp : Application() {
    lateinit var guard: CrashGuard
        private set

    /** Everything the main screen uses. Made on first use, so safe mode never builds it. */
    val parts: Parts by lazy { makeParts(this) }
    internal var makeParts: (Context) -> Parts = { Parts(it) }

    override fun onCreate() {
        super.onCreate()
        guard = CrashGuard(File(noBackupFilesDir, SafeActivity.GUARD_FOLDER), { CrashGuard.endedBadly(this) })
        if (getProcessName() == packageName) endQuietly()
    }

    /**
     * When a home app crashes, Android stops treating it as the home app and asks the owner to pick
     * one. So a crash is written down here and the process ends without Android's part in it.
     * Android then starts the home app again by itself, and the guard counts what was written.
     */
    private fun endQuietly() = Thread.setDefaultUncaughtExceptionHandler { _, why ->
        Log.e("PiLauncher", "crashed", why)
        guard.crashed(why)
        Process.killProcess(Process.myPid())
    }

    private var started = false

    /** Asks the guard once for each process: Android may build the screen again many times in one. */
    fun mustBeSafe(): Boolean {
        if (started) return false
        if (guard.start()) return true
        started = true
        parts.healthyAfter(guard)
        return false
    }
}

class Parts(context: Context, apps: Apps? = null, client: Client = Client(), links: Links? = null, fingerprint: Fingerprint? = null, io: CoroutineDispatcher = Dispatchers.IO, houseKey: Secret? = null, ear: Ear? = null, mouth: Mouth? = null, val telescope: Telescope = NoTelescope, whereabouts: Whereabouts? = null, web: okhttp3.OkHttpClient = okhttp3.OkHttpClient(), stage: Stage? = null, player: Player? = null) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val apps: Apps = apps ?: PhoneApps(context, scope).also { it.start() }
    val habits = Habits(context.getSharedPreferences("habits", Context.MODE_PRIVATE))

    /** The screen in front, for Android's fingerprint window. */
    var screen: Activity? = null
    private val store = Store(context)
    private val prints = fingerprint ?: PhoneFingerprint { screen }
    private val network = context.getSystemService(ConnectivityManager::class.java)
    val mac = Mac(scope, store, links ?: KeystoreLinks(context.getSharedPreferences("link", Context.MODE_PRIVATE)), client, prints, Build.MODEL, io)
    /** The emulator has no Tailscale of its own and uses the Mac's, so only the trial app goes without. */
    private val vpn = { BuildConfig.DEBUG || network?.getNetworkCapabilities(network.activeNetwork)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true }
    val house = House(scope, store, mac, houseKey ?: KeystoreSecret(context.getSharedPreferences("link", Context.MODE_PRIVATE), "house"), prints, way = SafeWay(vpn), io = io)
    val shade = Shade(context)
    private val chatsWanted = kotlinx.coroutines.flow.MutableStateFlow<Boolean?>(null)
    /** Chats and players on this phone, for tiles. */
    val around = Around(shade, ChatKeeper(context, scope, shade, chatsWanted, io), player ?: PhonePlayer(context, shade))
    val tiles = Tiles(context, File(context.noBackupFilesDir, "tiles"), Feeds(File(context.noBackupFilesDir, "feeds"), house.now, mac, whereabouts ?: PhoneWhereabouts(context), around, web, io = io))
    // Chats are kept only while a kept tile shows them.
    init { scope.launch { tiles.all.collect { all -> chatsWanted.value = all.values.any { SHOWS_CHATS.containsMatchIn(it.text) } } } }
    /** Tries Pi's drafts of tiles on this phone. */
    val checks = Checks(scope, mac, Checker(stage ?: HiddenStage(context), tiles.feeds, held = tiles::held) {
        val now = context.resources.configuration
        // The open phone has two pages next to each other.
        Looks((if (now.screenWidthDp >= 600) now.screenWidthDp / 2 else now.screenWidthDp) - 32, now.isNightModeActive, now.fontScale, (now.screenHeightDp - AROUND_A_PAGE).coerceAtLeast(320))
    }::check)
    val widgets = Widgets(context, scope, store, mac, { screen }, io, dropTile = tiles::forget)
    init { mac.onDraft = checks::expect }
    /** Tiles that Pi is making. */
    val makings = Makings(scope, mac, tiles, widgets, checks)
    val chats = Chats(scope, store, mac, io)
    val reading = Reading(scope, store, mac, File(context.noBackupFilesDir, "reading"), io, free = { network?.isActiveNetworkMetered == false })
    /** What Pi does and may do. */
    val control = com.ryderdavid.pilauncher.pi.Control(scope, mac)
    private val listener = ear ?: PhoneEar(context)
    val dictation = Dictation(listener, mac::notice)
    /** The conversation without hands. */
    val talking = Talking(scope, mac, chats, listener, mouth ?: PhoneMouth(context)) { mayListen(context) }
    val alerts = Alerts(context, mac).also { alerts -> mac.onChange = alerts::follow }

    private companion object { /** The bars, the row of pages and the bar to ask, in dp. */ const val AROUND_A_PAGE = 206; val SHOWS_CHATS = Regex("""\bpi\s*\.\s*chats\b""") }

    fun healthyAfter(guard: CrashGuard) = scope.launch { delay(CrashGuard.HEALTHY); guard.healthy() }
}
