package com.ryderdavid.pilauncher

import android.app.Application
import android.content.Context
import android.os.Process
import android.util.Log
import com.ryderdavid.pilauncher.apps.Apps
import com.ryderdavid.pilauncher.apps.Habits
import com.ryderdavid.pilauncher.apps.PhoneApps
import com.ryderdavid.pilauncher.safe.CrashGuard
import com.ryderdavid.pilauncher.safe.SafeActivity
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

class Parts(context: Context, apps: Apps? = null) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val apps: Apps = apps ?: PhoneApps(context, scope).also { it.start() }
    val habits = Habits(context.getSharedPreferences("habits", Context.MODE_PRIVATE))

    fun healthyAfter(guard: CrashGuard) = scope.launch { delay(CrashGuard.HEALTHY); guard.healthy() }
}
