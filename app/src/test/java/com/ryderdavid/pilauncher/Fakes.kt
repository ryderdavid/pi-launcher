package com.ryderdavid.pilauncher

import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.geometry.Offset
import com.ryderdavid.pilauncher.apps.AppAction
import com.ryderdavid.pilauncher.apps.AppEntry
import com.ryderdavid.pilauncher.apps.Apps
import kotlinx.coroutines.flow.MutableStateFlow

/** Apps with plain round icons, and a record of what was opened. */
class FakeApps(names: List<String> = NAMES) : Apps {
    override val all = MutableStateFlow(names.map(::app))
    val opened = mutableListOf<String>()
    override fun cachedIcon(app: AppEntry) = disc(app.name)
    override suspend fun icon(app: AppEntry) = disc(app.name)
    override fun open(app: AppEntry) = opened.add(app.name)
    /** Everything else that was asked of Android. */
    val others = mutableListOf<String>()
    override fun info(app: AppEntry) { others += "info ${app.name}" }
    override suspend fun actions(app: AppEntry) = listOf(AppAction("new", "New message"))
    override fun run(app: AppEntry, action: AppAction) { others += "${action.name} ${app.name}" }

    private fun disc(name: String) = ImageBitmap(108, 108).also { Canvas(it).drawCircle(Offset(54f, 54f), 54f, Paint().apply { color = COLORS[(name.hashCode() and 0xFFFF) % COLORS.size] }) }

    companion object {
        val NAMES = listOf("Books", "Browser", "Calendar", "Camera", "Clock", "Files", "Maps", "Messages", "Music", "Notes", "Phone", "Photos", "Settings", "Slack", "Weather", "YouTube Music")
        private val COLORS = listOf(0xFF2D6792, 0xFF1F7A63, 0xFF54616B, 0xFF8F5A14, 0xFF8A4A1F, 0xFFA03360, 0xFF64479A).map(::Color)
        fun app(name: String) = AppEntry("com.example.${name.lowercase().replace(' ', '.')}/.Main#0", name, "com.example.${name.lowercase().replace(' ', '.')}")
    }
}
