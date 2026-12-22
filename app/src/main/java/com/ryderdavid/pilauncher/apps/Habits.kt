package com.ryderdavid.pilauncher.apps

import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.pow

/** What the owner opens, and what is in the dock. Stays on the phone. */
class Habits(private val saved: SharedPreferences, private val now: () -> Long = System::currentTimeMillis) {
    private data class Use(val weight: Double, val at: Long)

    private val uses = HashMap<String, Use>()
    private val dockIds = MutableStateFlow(saved.getString(DOCK, null)?.split('\n')?.filter(String::isNotEmpty))

    /** Null until the first dock was chosen. */
    val dock: StateFlow<List<String>?> = dockIds

    init {
        for ((key, value) in saved.all) {
            if (!key.startsWith(USE) || value !is String) continue
            val (weight, at) = value.split(' ').takeIf { it.size == 2 } ?: continue
            uses[key.removePrefix(USE)] = Use(weight.toDoubleOrNull() ?: continue, at.toLongOrNull() ?: continue)
        }
    }

    private val stands = MutableStateFlow(saved.getBoolean("talk-when-standing", true))
    /** Pi carries on aloud when the phone is stood on a table. */
    val talksStanding: StateFlow<Boolean> = stands
    fun talkStanding(on: Boolean) { stands.value = on; saved.edit { putBoolean("talk-when-standing", on) } }

    fun opened(id: String) {
        val use = Use(current(id) + 1, now())
        uses[id] = use
        saved.edit { putString(USE + id, "${use.weight} ${use.at}") }
    }

    /** From 0 to nearly 1. Half of it fades in a week, so old habits make room. */
    fun score(id: String): Double = current(id).let { it / (it + 4) }

    private fun current(id: String): Double {
        val use = uses[id] ?: return 0.0
        return use.weight * 0.5.pow((now() - use.at).coerceAtLeast(0) / WEEK)
    }

    fun setDock(ids: List<String>) {
        val next = ids.distinct().take(DOCK_SIZE)
        dockIds.value = next
        saved.edit { putString(DOCK, next.joinToString("\n")) }
    }

    companion object {
        const val DOCK_SIZE = 5
        private const val DOCK = "dock"
        private const val USE = "use:"
        private const val WEEK = 7 * 24 * 3600 * 1000.0
    }
}
