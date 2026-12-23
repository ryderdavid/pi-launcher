package com.ryderdavid.pilauncher.safe

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import java.io.File

/**
 * Notices when the app keeps crashing. Each start looks at how the last one ended and writes down a
 * crash before doing anything else; a healthy minute wipes the list. Android stopping the app to
 * update it or to free memory doesn't count.
 *
 * The idea comes from ai-launcher-android. None of its code is used.
 */
class CrashGuard(private val folder: File, private val lastEndedBadly: () -> Boolean = { false }, private val now: () -> Long = System::currentTimeMillis) {
    private val crashes = File(folder, "crashes")
    private val marker = File(folder, "safe-mode")
    private val note = File(folder, "crashed")
    /** The last crash in full, for whoever fixes it. It stays on the phone. */
    val report = File(folder, "last-crash.txt")

    /** Call before anything else. True means: open safe mode and touch nothing more. */
    fun start(): Boolean = quietly(false) {
        if (marker.exists()) return@quietly true
        val crashed = note.delete() || lastEndedBadly()
        if (!crashed) return@quietly false
        val recent = read().filter { now() - it in 0..WINDOW } + now()
        folder.mkdirs()
        crashes.writeText(recent.joinToString("\n"))
        if (recent.size >= LIMIT) {
            marker.createNewFile()
            return@quietly true
        }
        false
    }

    /** Called as the app goes down. */
    fun crashed(why: Throwable) = quietly(Unit) {
        folder.mkdirs()
        note.createNewFile()
        report.writeText("${java.time.Instant.ofEpochMilli(now())}\n${why.stackTraceToString()}")
    }

    /** The app has run well for [HEALTHY] milliseconds. */
    fun healthy() = quietly(Unit) { crashes.delete(); Unit }

    /** The owner tapped "Try again". */
    fun reset() = quietly(Unit) { crashes.delete(); marker.delete(); Unit }

    private fun read() = if (crashes.exists()) crashes.readLines().mapNotNull(String::toLongOrNull) else emptyList()

    /** The guard must never be the thing that stops the phone from starting. */
    private fun <T> quietly(otherwise: T, work: () -> T): T = try { work() } catch (_: Exception) { otherwise }

    companion object {
        /** What Android wrote down about how this app last ended, for crashes the app could not note itself. */
        fun endedBadly(context: Context): Boolean = try {
            val last = context.getSystemService(ActivityManager::class.java).getHistoricalProcessExitReasons(null, 0, 10).firstOrNull { it.processName == context.packageName }
            last != null && last.reason in listOf(ApplicationExitInfo.REASON_CRASH, ApplicationExitInfo.REASON_CRASH_NATIVE, ApplicationExitInfo.REASON_ANR, ApplicationExitInfo.REASON_INITIALIZATION_FAILURE)
        } catch (_: Exception) { false }

        const val LIMIT = 3
        const val WINDOW = 60_000L
        /** As long as the window, so an app that crashes a little later than at once is noticed too. */
        const val HEALTHY = WINDOW
    }
}
