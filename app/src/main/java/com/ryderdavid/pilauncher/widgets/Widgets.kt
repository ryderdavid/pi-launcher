package com.ryderdavid.pilauncher.widgets

import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.map
import android.app.Activity
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Process
import android.os.UserManager
import androidx.compose.runtime.Immutable
import androidx.core.content.edit
import com.ryderdavid.pilauncher.pi.Answer
import com.ryderdavid.pilauncher.pi.Mac
import com.ryderdavid.pilauncher.pi.Notice
import com.ryderdavid.pilauncher.pi.Store
import com.ryderdavid.pilauncher.pi.wire
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.UUID

/** Small ones stand two in a row. Only a tile can have a [Page] of its own. */
@Serializable enum class Size { Small, Wide, Large, Page }
/** How a thing in the house shows itself. */
@Serializable enum class Face { Switch, Dial, Graph }

/** One place on the owner's page. It holds one of four: another app's widget, a thing in the house, an answer from Pi, or a tile. */
@Immutable @Serializable
data class Widget(val key: String, val size: Size, val app: AppPlace? = null, val thing: ThingPlace? = null, val answer: AnswerPlace? = null, val tile: TilePlace? = null)
@Immutable @Serializable data class AppPlace(val id: Int, val provider: String, val name: String, /** Whose app it is, such as the work profile's. */ val user: Long = 0)
@Immutable @Serializable data class ThingPlace(val id: String, val name: String, val face: Face = Face.Switch)
/** The tile itself is kept by Tiles, under this id. */
@Immutable @Serializable data class TilePlace(val id: String, val name: String)
/** The answer itself comes from the Mac. Until that has heard of it, this holds what to tell it. */
@Immutable @Serializable data class AnswerPlace(val question: String? = null, val chat: String? = null, val sent: Boolean = false)

/** An answer as the Mac keeps it. */
@Immutable @Serializable
data class KeptAnswer(val id: String, val title: String, val role: String = "desk", val every: Int = 60, /** When it was worked out. */ val at: Long? = null, val busy: Boolean = false, val problem: String? = null, val events: List<JsonElement> = emptyList())

/** A widget another app offers. */
@Immutable data class Offer(val key: String, val name: String, val size: Size)
@Immutable data class Offers(val app: String, val packageName: String, val list: List<Offer>)

@Serializable private data class Gone(val widget: Widget, val index: Int, val at: Long)

/** The owner's widgets. The list is kept apart from what the Mac says, so it is there without a Mac too. */
class Widgets(private val context: Context, private val scope: CoroutineScope, private val store: Store, private val mac: Mac, private val screen: () -> Activity?, private val io: CoroutineDispatcher = Dispatchers.IO, private val time: () -> Long = System::currentTimeMillis, /** Forgets a tile that was taken away for good. */ private val dropTile: (String) -> Unit = {}) {
    private val saved = context.getSharedPreferences("widgets", Context.MODE_PRIVATE)
    private val list = MutableStateFlow(read<List<Widget>>("list").orEmpty())
    val all: StateFlow<List<Widget>> = list
    /** Those with a page of their own. */
    val pages: StateFlow<List<Widget>> = list.map { all -> all.filter { it.size == Size.Page && it.tile != null } }.stateIn(scope, SharingStarted.Eagerly, list.value.filter { it.size == Size.Page && it.tile != null })
    /** Taken away a moment ago, so it can still come back. */
    private var leaving = read<List<Gone>>("gone").orEmpty()
    private val kept = MutableStateFlow(store[KEPT]?.let { runCatching { wire.decodeFromString<List<KeptAnswer>>(it) }.getOrNull() }.orEmpty().associateBy { it.id })
    val answers: StateFlow<Map<String, KeptAnswer>> = kept
    private val news = MutableStateFlow(0)
    /** Goes up when apps with widgets came or went. */
    val changes: StateFlow<Int> = news

    init {
        mac.onForget {
            kept.value = emptyMap()
            save(list.value.filter { it.answer == null }, leaving.filter { it.widget.answer == null })
        }
    }

    private inline fun <reified T> read(key: String): T? = saved.getString(key, null)?.let { runCatching { wire.decodeFromString<T>(it) }.getOrNull() }
    private fun save(next: List<Widget>, gone: List<Gone> = leaving) {
        list.value = next; leaving = gone
        saved.edit { putString("list", wire.encodeToString(next)); putString("gone", wire.encodeToString(gone)) }
    }
    private fun change(key: String, how: (Widget) -> Widget) = save(list.value.map { if (it.key == key) how(it) else it })
    private fun newKey() = "w-${UUID.randomUUID()}"

    // ---- What the owner does with them ----

    /** Puts it at the end, or in the place of [instead]. */
    private fun put(widget: Widget, instead: String? = null) {
        val at = list.value.indexOfFirst { it.key == instead }
        save(if (at < 0) list.value + widget else list.value.toMutableList().also { it[at] = widget })
        mac.notice(Notice("Added. Hold it to change or move it."))
    }
    fun add(thing: ThingPlace, size: Size, instead: String? = null) = put(Widget(newKey(), size, thing = thing), instead)
    fun add(tile: TilePlace, size: Size, instead: String? = null) = put(Widget(newKey(), size, tile = tile), instead)
    fun ask(question: String, size: Size, instead: String? = null) = tellMac(Widget(newKey(), size, answer = AnswerPlace(question = question.trim())), instead)
    /** Keeps the last answer of a conversation. */
    fun keep(chat: String) = tellMac(Widget(newKey(), Size.Large, answer = AnswerPlace(chat = chat)), null)
    private fun tellMac(widget: Widget, instead: String?) {
        put(widget, instead)
        scope.launch { line.withLock { send(widget) }; kick.trySend(Unit) }
    }

    /** A tile that was changed keeps its place. */
    fun renew(tile: TilePlace, size: Size) = save(list.value.map { if (it.tile?.id == tile.id) it.copy(tile = tile, size = size) else it })
    fun size(key: String, size: Size) = change(key) { it.copy(size = size) }
    fun move(key: String, by: Int) {
        val from = list.value.indexOfFirst { it.key == key }
        val to = from + by
        if (from < 0 || to !in list.value.indices) return
        save(list.value.toMutableList().also { it.add(to, it.removeAt(from)) })
    }
    fun remove(key: String) {
        val at = list.value.indexOfFirst { it.key == key }
        val widget = list.value.getOrNull(at) ?: return
        save(list.value - widget, leaving + Gone(widget, at, time()))
        mac.notice(Notice("Widget removed", "Undo") {
            val back = leaving.firstOrNull { it.widget.key == key } ?: return@Notice
            save(list.value.toMutableList().also { it.add(back.index.coerceAtMost(it.size), back.widget) }, leaving - back)
        })
    }

    // ---- Answers from the Mac ----

    private val line = Mutex()
    private val kick = Channel<Unit>(Channel.CONFLATED)

    /** While the page is in view. The Mac works an answer out again only when somebody looks at it. */
    suspend fun follow() {
        while (true) {
            look()
            withTimeoutOrNull(if (kept.value.values.any { it.busy }) 2_500 else 60_000) { kick.receive() }
        }
    }
    suspend fun look() = line.withLock {
        sweep()
        if (mac.paired == null) return@withLock
        for (widget in list.value) if (widget.answer?.sent == false) send(widget)
        val answer = mac.reach("GET", "/v1/widgets?look=true") as? Answer.Ok ?: return@withLock
        val got = runCatching { answer.read<List<KeptAnswer>>() }.getOrNull() ?: return@withLock
        if (mac.paired == null) return@withLock
        hold(got)
        // The Mac knows which answers there are. One that was added on another phone shows here as well.
        val there = got.map { it.id }.toSet()
        val here = list.value.filter { it.answer == null || !it.answer.sent || it.key in there }
        val known = (here + leaving.map { it.widget }).map { it.key }.toSet()
        val next = here + got.filter { it.id !in known }.map { Widget(it.id, Size.Large, answer = AnswerPlace(sent = true)) }
        if (next != list.value) save(next)
    }
    private fun hold(answers: List<KeptAnswer>) { kept.value = answers.associateBy { it.id }; store[KEPT] = wire.encodeToString(answers) }

    private suspend fun send(widget: Widget) {
        val place = widget.answer ?: return
        val body = buildJsonObject { if (place.chat != null) put("chat", place.chat) else put("question", place.question) }
        when (val answer = mac.reach("PUT", "/v1/widgets/${widget.key}", body)) {
            is Answer.Ok -> {
                change(widget.key) { it.copy(answer = place.copy(sent = true)) }
                runCatching { answer.read<KeptAnswer>() }.getOrNull()?.let { hold(kept.value.values.filter { k -> k.id != it.id } + it) }
            }
            is Answer.Refused -> if (answer.status != 401) { save(list.value.filter { it.key != widget.key }); mac.notice(Notice(answer.why.message)) }
            Answer.Unreachable, null -> {}
        }
    }
    fun again(key: String) { scope.launch { line.withLock { (mac.reach("POST", "/v1/widgets/$key/again") as? Answer.Ok)?.let { runCatching { it.read<KeptAnswer>() }.getOrNull() }?.let { hold(kept.value.values.map { k -> if (k.id == it.id) it else k }) } }; kick.trySend(Unit) } }

    /** What was taken away a while ago goes for good, here and on the Mac. */
    private suspend fun sweep() {
        for (gone in leaving.filter { it.at + TAKE_BACK < time() }) {
            val (widget) = gone
            widget.app?.let { delete(it.id) }
            widget.tile?.let {
                // The Mac lets go of its scripts too. Its versions stay there.
                if (mac.reach("DELETE", "/v1/tiles/${it.id}") is Answer.Unreachable) continue
                dropTile(it.id)
            }
            if (widget.answer?.sent == true) {
                val said = mac.reach("DELETE", "/v1/widgets/${widget.key}")
                if (said == null || said is Answer.Unreachable) continue
            }
            save(list.value, leaving - gone)
        }
    }

    // ---- Widgets of other apps ----

    private val manager = AppWidgetManager.getInstance(context)
    private val users = context.getSystemService(UserManager::class.java)
    val host = object : AppWidgetHost(context, HOST) {
        override fun onProvidersChanged() { appsChanged() }
        override fun onAppWidgetRemoved(id: Int) { appsChanged() }
    }
    private var infos = emptyMap<String, AppWidgetProviderInfo>()
    private var tidied = false

    /** Another app's widgets must never keep the home screen from opening, so nothing in here may throw. */
    fun listen() {
        runCatching { host.startListening() }
        if (!tidied) { tidied = true; runCatching { val used = (list.value + leaving.map { it.widget }).mapNotNull { it.app?.id }.toSet(); host.appWidgetIds.filter { it !in used && it != placing?.id }.forEach(::delete) } }
        appsChanged()
    }
    fun rest() { runCatching { host.stopListening() } }
    private fun delete(id: Int) { runCatching { host.deleteAppWidgetId(id) } }
    /** Null when its app is gone. */
    fun info(id: Int): AppWidgetProviderInfo? = runCatching { manager.getAppWidgetInfo(id) }.getOrNull()

    private fun appsChanged() {
        // An app that was put back gets its place back, if that needs no question.
        for (widget in list.value) {
            val app = widget.app ?: continue
            if (info(app.id) != null) continue
            val info = providers().firstOrNull { it.provider.flattenToString() == app.provider && userOf(it) == app.user } ?: continue
            if (asksFirst(info)) continue
            val id = runCatching { host.allocateAppWidgetId() }.getOrNull() ?: continue
            if (bind(id, info)) change(widget.key) { it.copy(app = app.copy(id = id)) } else delete(id)
        }
        news.update { it + 1 }
    }
    private fun userOf(info: AppWidgetProviderInfo): Long = if (info.profile == Process.myUserHandle()) 0 else users.getSerialNumberForUser(info.profile)
    private fun providers(): List<AppWidgetProviderInfo> = runCatching { users.userProfiles.flatMap { if (it == Process.myUserHandle()) manager.installedProviders else manager.getInstalledProvidersForProfile(it) } }.getOrDefault(emptyList())
        .filter { it.widgetCategory and AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN != 0 && it.widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_HIDE_FROM_PICKER == 0 }
    fun info(offer: Offer): AppWidgetProviderInfo? = infos[offer.key]

    /** Everything the phone's apps offer, app by app. */
    suspend fun offers(): List<Offers> = withContext(io) {
        val packages = context.packageManager
        val found = providers().associateBy { "${it.provider.flattenToString()}#${userOf(it)}" }
        infos = found
        found.entries.groupBy { it.value.provider.packageName to userOf(it.value) }.map { (owner, all) ->
            val name = runCatching { packages.getApplicationLabel(packages.getApplicationInfo(owner.first, 0)).toString() }.getOrDefault(owner.first)
            Offers(if (owner.second == 0L) name else "$name, work", owner.first, all.map { (key, info) -> Offer(key, nameOf(info), usual(info)) }.sortedBy { it.name.lowercase() })
        }.sortedBy { it.app.lowercase() }
    }
    private fun nameOf(info: AppWidgetProviderInfo): String = runCatching { info.loadLabel(context.packageManager) }.getOrNull() ?: @Suppress("DEPRECATION") info.label ?: info.provider.shortClassName
    /** The size its maker had in mind. */
    private fun usual(info: AppWidgetProviderInfo): Size {
        val density = context.resources.displayMetrics.density
        val across = if (info.targetCellWidth > 0) info.targetCellWidth else Math.ceil((info.minWidth / density + 16) / 88.0).toInt()
        val down = if (info.targetCellHeight > 0) info.targetCellHeight else Math.ceil((info.minHeight / density + 16) / 106.0).toInt()
        return if (down > 2) Size.Large else if (across > 2) Size.Wide else Size.Small
    }

    private class Placing(val id: Int, val info: AppWidgetProviderInfo, val size: Size, val instead: String?, val done: () -> Unit)
    private var placing: Placing? = null

    /** Android asks the owner once whether this app may show widgets. [permission] opens that question. */
    fun add(offer: Offer, size: Size, instead: String?, permission: (Intent) -> Unit, done: () -> Unit) {
        val info = infos[offer.key] ?: return
        val id = runCatching { host.allocateAppWidgetId() }.getOrNull() ?: return failed()
        placing?.let { delete(it.id) }
        placing = Placing(id, info, size, instead, done)
        if (bind(id, info)) allowed(true)
        else runCatching { permission(Intent(AppWidgetManager.ACTION_APPWIDGET_BIND).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id).putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, info.provider).putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER_PROFILE, info.profile)) }.onFailure { placed(false); failed() }
    }
    private fun bind(id: Int, info: AppWidgetProviderInfo): Boolean = runCatching {
        if (info.profile == Process.myUserHandle()) manager.bindAppWidgetIdIfAllowed(id, info.provider) else manager.bindAppWidgetIdIfAllowed(id, info.profile, info.provider, null)
    }.getOrDefault(false)
    /** The owner answered Android's question. */
    fun allowed(yes: Boolean) {
        val now = placing ?: return
        if (!yes || !asksFirst(now.info)) placed(yes) else if (!setUp(now.id)) { placed(false); failed() }
    }
    private fun setUp(id: Int): Boolean = runCatching { host.startAppWidgetConfigureActivityForResult(screen()!!, id, 0, SET_UP, null) }.isSuccess
    /** The app's own questions about its widget are done, or were left. */
    fun placed(yes: Boolean) {
        val now = placing ?: return
        placing = null
        if (!yes) return delete(now.id)
        put(Widget(newKey(), now.size, app = AppPlace(now.id, now.info.provider.flattenToString(), nameOf(now.info), userOf(now.info))), now.instead)
        now.done()
    }
    private fun failed() = mac.notice(Notice("That widget couldn't be added. Its app may not allow it."))
    private fun asksFirst(info: AppWidgetProviderInfo): Boolean {
        val free = AppWidgetProviderInfo.WIDGET_FEATURE_CONFIGURATION_OPTIONAL or AppWidgetProviderInfo.WIDGET_FEATURE_RECONFIGURABLE
        return info.configure != null && info.widgetFeatures and free != free
    }
    /** Whether its app lets the owner change its settings later. */
    fun canSetUp(widget: Widget): Boolean = widget.app?.let { info(it.id) }?.let { it.configure != null && it.widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_RECONFIGURABLE != 0 } == true
    fun setUp(widget: Widget) { widget.app?.let { if (!setUp(it.id)) mac.notice(Notice("Its app has no settings for this widget.")) } }
    fun packageOf(widget: Widget): String? = widget.app?.provider?.let(ComponentName::unflattenFromString)?.packageName

    companion object {
        /** Names this app's place at Android's widget service. It must never change. */
        private const val HOST = 4310
        const val SET_UP = 4311
        private const val KEPT = "widgets"
        const val TAKE_BACK = 15_000L
    }
}
