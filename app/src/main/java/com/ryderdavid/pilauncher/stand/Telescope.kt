package com.ryderdavid.pilauncher.stand

import androidx.compose.runtime.Immutable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** One night's work on one target, as the telescope's software tells it. */
@Immutable
data class Session(val target: String, val filter: String, val minutes: Int, val done: Int, val of: Int, val running: Boolean, /** How it goes, in a sentence. */ val note: String = "", val nextFilter: String? = null)

/**
 * The telescope's own software, whatever it is. What it takes to connect one: fill [session] while there is something to show, and do
 * these two things when they are tapped. Nothing here moves the mount.
 */
interface Telescope {
    val session: StateFlow<Session?>
    fun pause(on: Boolean)
    fun nextFilter()
}

/** Until the owner says how to reach it. */
object NoTelescope : Telescope {
    override val session: StateFlow<Session?> = MutableStateFlow(null)
    override fun pause(on: Boolean) = Unit
    override fun nextFilter() = Unit
}
