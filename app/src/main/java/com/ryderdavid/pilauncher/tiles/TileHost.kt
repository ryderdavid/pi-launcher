package com.ryderdavid.pilauncher.tiles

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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.ryderdavid.pilauncher.ui.Look
import com.ryderdavid.pilauncher.ui.Pi
import com.ryderdavid.pilauncher.ui.PiButton
import com.ryderdavid.pilauncher.ui.Type
import com.ryderdavid.pilauncher.widgets.Size
import dev.omalauncher.widgets.lang.SourceKind
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch

/** How tall a tile of this size usually is. It grows when what is in it needs more. */
fun usual(size: Size) = when (size) { Size.Small -> 118.dp; Size.Wide -> 170.dp; Size.Large -> 360.dp }

/** A tile on a page. It is at work only while it can be seen. */
@Composable
fun TileHost(name: String, live: LiveTile, size: Size, modifier: Modifier = Modifier, picture: suspend (String) -> androidx.compose.ui.graphics.ImageBitmap?, clock: (Long) -> String, perform: (List<Act>) -> Unit, allow: (SourceKind) -> Unit, change: (() -> Unit)? = null) {
    val shown by live.shown.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current.density
    val colors = Pi.colors.let { remember(it) { colorsOf(it) } }
    var wide by remember { mutableIntStateOf(0) }
    var seen by remember { mutableStateOf(false) }
    val owner = LocalLifecycleOwner.current
    val word = size.name.lowercase()
    val place = remember(wide, density, colors, word) { if (wide == 0) null else Place((wide / density).toDouble(), usual(size).value.toDouble(), word, colors) }
    val now = remember { mutableStateOf(place) }.also { it.value = place }
    LaunchedEffect(live, seen) { if (seen) owner.repeatOnLifecycle(Lifecycle.State.RESUMED) { live.follow(snapshotFlow { now.value }.filterNotNull()) } }
    val use = remember(live) { TileUse(live::strokes, { tap, x, y -> scope.launch { perform(live.touch(tap, x, y)) } }, picture) }
    val says = shown.picture?.says ?: name
    Column(modifier.fillMaxWidth().onGloballyPositioned { wide = it.size.width; seen = !it.boundsInWindow().isEmpty }.semantics { contentDescription = says; if (change != null) customActions = listOf(CustomAccessibilityAction("Change this tile") { change(); true }) }, Arrangement.spacedBy(6.dp)) {
        val drawn = shown.picture
        if (drawn != null) TilePicture(drawn, use, if (size == Size.Small) Modifier.weight(1f, fill = false).fillMaxHeight() else Modifier)
        else Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(Pi.colors.card).heightIn(min = 118.dp).padding(16.dp), Alignment.CenterStart) { if (shown.problem != null) Text("$name doesn't work", style = Type.row, color = Pi.colors.text) }
        shown.problem?.let { Text(if (drawn != null) "$name stopped. This is from ${clock(shown.at)}." else it.lineSequence().first(), style = Type.note, modifier = Modifier.padding(horizontal = 6.dp)) }
        for (kind in shown.wants) when (kind) {
            SourceKind.SKY -> PiButton("Allow location", { allow(kind) }, look = Look.Decide)
            SourceKind.HOUSE -> PiButton("Connect your house", { allow(kind) }, look = Look.Decide)
            else -> {}
        }
    }
}
