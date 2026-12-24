package com.ryderdavid.pilauncher.tiles

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.ryderdavid.pilauncher.ui.Look
import com.ryderdavid.pilauncher.ui.Pi
import com.ryderdavid.pilauncher.ui.PiButton
import com.ryderdavid.pilauncher.ui.Type
import com.ryderdavid.pilauncher.widgets.Size
import dev.omalauncher.widgets.lang.SourceKind
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** How tall a tile of this size usually is. It grows when what is in it needs more. */
fun usual(size: Size) = when (size) { Size.Small -> 118.dp; Size.Wide -> 170.dp; Size.Large -> 360.dp; Size.Page -> 640.dp }

/** A tile on a page. It is at work only while it can be seen. */
@Composable
fun TileHost(name: String, live: LiveTile, size: Size, modifier: Modifier = Modifier, picture: suspend (String) -> androidx.compose.ui.graphics.ImageBitmap?, clock: (Long) -> String, perform: suspend (List<Act>) -> Boolean, allow: (SourceKind) -> Unit, change: (() -> Unit)? = null, /** The height it can have, for one with a page of its own. */ room: androidx.compose.ui.unit.Dp? = null) {
    val tall = room ?: usual(size)
    val shown by live.shown.collectAsStateWithLifecycle()
    val density = LocalDensity.current.density
    val colors = Pi.colors.let { remember(it) { colorsOf(it) } }
    var wide by remember { mutableIntStateOf(0) }
    var seen by remember { mutableStateOf(false) }
    val owner = LocalLifecycleOwner.current
    val word = size.name.lowercase()
    val place = remember(wide, density, colors, word, tall) { if (wide == 0) null else Place((wide / density).toDouble(), tall.value.toDouble(), word, colors) }
    val now = remember { mutableStateOf(place) }.also { it.value = place }
    LaunchedEffect(live, seen) { if (seen) owner.repeatOnLifecycle(Lifecycle.State.RESUMED) { live.follow(snapshotFlow { now.value }.filterNotNull()) } }
    // One after the other: "off" must never overtake "on".
    val turn = remember(live) { Mutex() }
    val use = remember(live) { TileUse(live::strokes, { tap, given -> turn.withLock { perform(live.touch(tap, given)) } }, picture) }
    val says = shown.picture?.says ?: name
    val resumed = owner.lifecycle.currentStateAsState().value.isAtLeast(Lifecycle.State.RESUMED)
    val motion = seen && resumed && mayMove()
    CompositionLocalProvider(LocalMotion provides motion) { Column(modifier.fillMaxWidth().onGloballyPositioned { wide = it.size.width; seen = !it.boundsInWindow().isEmpty }.semantics { contentDescription = says; if (change != null) customActions = listOf(CustomAccessibilityAction("Change this tile") { change(); true }) }, Arrangement.spacedBy(6.dp)) {
        val drawn = shown.picture
        if (drawn != null) TilePicture(drawn, use, if (size == Size.Small) Modifier.weight(1f, fill = false).fillMaxHeight() else Modifier, if (size == Size.Page) tall else TILE_LEAST)
        else Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(Pi.colors.card).heightIn(min = 118.dp).padding(16.dp), Alignment.CenterStart) { if (shown.problem != null) Text("$name doesn't work", style = Type.row, color = Pi.colors.text) }
        shown.problem?.let { Text(if (drawn != null) "$name stopped. This is from ${clock(shown.at)}." else it.lineSequence().first(), style = Type.note, modifier = Modifier.padding(horizontal = 6.dp)) }
        val phone = shown.wants.firstOrNull { it == SourceKind.MEDIA || it == SourceKind.NOTES || it == SourceKind.CHATS }
        if (phone != null) PiButton("Allow notification access", { allow(phone) }, look = Look.Decide)
        for (kind in shown.wants) when (kind) {
            SourceKind.SKY -> PiButton("Allow location", { allow(kind) }, look = Look.Decide)
            SourceKind.FROM -> { Text("Something this tile reads isn't connected or is switched off.", style = Type.note, modifier = Modifier.padding(horizontal = 6.dp)); PiButton("See Tools", { allow(kind) }, look = Look.Decide) }
            SourceKind.HOUSE -> PiButton("Connect your house", { allow(kind) }, look = Look.Decide)
            else -> {}
        }
    } }
}

/** Not with Android's animations off, and not in battery saver. */
@Composable
private fun mayMove(): Boolean {
    val context = LocalContext.current
    fun now() = Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f && context.getSystemService(PowerManager::class.java)?.isPowerSaveMode != true
    var may by remember { mutableStateOf(now()) }
    LifecycleResumeEffect(Unit) {
        may = now()
        val saver = object : BroadcastReceiver() { override fun onReceive(context: Context, intent: Intent) { may = now() } }
        context.registerReceiver(saver, IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED), Context.RECEIVER_NOT_EXPORTED)
        onPauseOrDispose { context.unregisterReceiver(saver) }
    }
    return may
}
