package com.ryderdavid.pilauncher.apps

import android.content.Context
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.content.pm.ShortcutInfo
import android.os.Handler
import android.os.Looper
import android.os.UserHandle
import android.os.UserManager
import android.util.LruCache
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** One thing that can be opened. [id] is the same after a restart or an update. */
@Immutable
data class AppEntry(val id: String, val name: String, val packageName: String, val work: Boolean = false)

/** An action an app offers on a long press, such as "New message". */
@Immutable
data class AppAction(val id: String, val name: String)

/** What the screens need to know about apps. Tests use a fake. */
interface Apps {
    val all: StateFlow<List<AppEntry>>
    fun cachedIcon(app: AppEntry): ImageBitmap?
    suspend fun icon(app: AppEntry): ImageBitmap?
    fun open(app: AppEntry): Boolean
    fun info(app: AppEntry)
    suspend fun actions(app: AppEntry): List<AppAction>
    fun run(app: AppEntry, action: AppAction)
}

class PhoneApps(private val context: Context, private val scope: CoroutineScope) : Apps {
    private val launcher = context.getSystemService(LauncherApps::class.java)
    private val users = context.getSystemService(UserManager::class.java)
    private val found = MutableStateFlow<List<AppEntry>>(emptyList())
    @Volatile private var byId: Map<String, LauncherActivityInfo> = emptyMap()
    private val icons = LruCache<String, ImageBitmap>(600)
    private val iconSize = (56 * context.resources.displayMetrics.density).toInt()

    override val all: StateFlow<List<AppEntry>> = found

    private val watcher = object : LauncherApps.Callback() {
        override fun onPackageAdded(name: String, user: UserHandle) = refresh(name)
        override fun onPackageRemoved(name: String, user: UserHandle) = refresh(name)
        override fun onPackageChanged(name: String, user: UserHandle) = refresh(name)
        override fun onPackagesAvailable(names: Array<out String>, user: UserHandle, replacing: Boolean) = refresh(*names)
        override fun onPackagesUnavailable(names: Array<out String>, user: UserHandle, replacing: Boolean) = refresh(*names)
        override fun onPackagesSuspended(names: Array<out String>, user: UserHandle) = refresh(*names)
        override fun onPackagesUnsuspended(names: Array<out String>, user: UserHandle) = refresh(*names)
    }

    /** Reads the list once at start, before the first frame, and then follows every change. */
    fun start() {
        launcher.registerCallback(watcher, Handler(Looper.getMainLooper()))
        load()
        scope.launch(Dispatchers.IO) { found.value.forEach { icon(it) } }
    }

    private fun refresh(vararg packages: String) {
        scope.launch(Dispatchers.IO) {
            icons.snapshot().keys.filter { id -> packages.any { id.startsWith("$it/") } }.forEach(icons::remove)
            load()
        }
    }

    @Synchronized
    private fun load() {
        val mine = android.os.Process.myUserHandle()
        val next = LinkedHashMap<String, LauncherActivityInfo>()
        for (user in launcher.profiles) {
            // A locked or paused profile can refuse. Its apps come back with the next change.
            val list = runCatching { launcher.getActivityList(null, user) }.getOrDefault(emptyList())
            for (info in list) {
                if (info.componentName.packageName == context.packageName) continue
                next["${info.componentName.flattenToShortString()}#${users.getSerialNumberForUser(user)}"] = info
            }
        }
        byId = next
        found.value = next.map { (id, info) -> AppEntry(id, info.label.toString(), info.componentName.packageName, info.user != mine) }
            .sortedWith(compareBy({ it.name.lowercase() }, { it.work }))
    }

    override fun cachedIcon(app: AppEntry): ImageBitmap? = icons[app.id]

    override suspend fun icon(app: AppEntry): ImageBitmap? = icons[app.id] ?: withContext(Dispatchers.IO) {
        runCatching { byId[app.id]?.getBadgedIcon(0)?.toBitmap(iconSize, iconSize)?.asImageBitmap() }.getOrNull()?.also { icons.put(app.id, it) }
    }

    override fun open(app: AppEntry): Boolean {
        val info = byId[app.id] ?: return false
        return runCatching { launcher.startMainActivity(info.componentName, info.user, null, null) }.isSuccess
    }

    override fun info(app: AppEntry) {
        val info = byId[app.id] ?: return
        runCatching { launcher.startAppDetailsActivity(info.componentName, info.user, null, null) }
    }

    override suspend fun actions(app: AppEntry): List<AppAction> = shortcuts(app).map { AppAction(it.id, (it.longLabel ?: it.shortLabel ?: "").toString()) }.filter { it.name.isNotBlank() }

    /** Android answers this only for the current home app. */
    private suspend fun shortcuts(app: AppEntry): List<ShortcutInfo> = withContext(Dispatchers.IO) {
        val info = byId[app.id] ?: return@withContext emptyList()
        if (!runCatching { launcher.hasShortcutHostPermission() }.getOrDefault(false)) return@withContext emptyList()
        val query = LauncherApps.ShortcutQuery().setPackage(app.packageName).setActivity(info.componentName)
            .setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC or LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST)
        runCatching { launcher.getShortcuts(query, info.user) }.getOrNull().orEmpty().filter { it.isEnabled }.sortedBy { it.rank }.take(4)
    }

    override fun run(app: AppEntry, action: AppAction) {
        val info = byId[app.id] ?: return
        runCatching { launcher.startShortcut(app.packageName, action.id, null, null, info.user) }
    }
}
