package com.ryderdavid.pilauncher.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role as SemanticRole
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.ryderdavid.pilauncher.apps.AppEntry
import com.ryderdavid.pilauncher.apps.Apps

val LocalApps = staticCompositionLocalOf<Apps> { error("no apps given") }

@Composable
fun AppIcon(app: AppEntry, size: Dp = 54.dp, modifier: Modifier = Modifier) {
    val apps = LocalApps.current
    val icon by produceState(apps.cachedIcon(app), app) { value = apps.icon(app) }
    val picture = icon
    if (picture != null) Image(picture, null, modifier.size(size))
    else Box(modifier.size(size).background(Pi.colors.tile.copy(alpha = .25f), CircleShape))
}

/** An app with its name under it. Without a name it is only the icon, as in the dock. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AppTile(app: AppEntry, onOpen: () -> Unit, onHold: () -> Unit, modifier: Modifier = Modifier, named: Boolean = true) {
    Column(
        modifier.clip(RoundedCornerShape(18.dp))
            .combinedClickable(role = SemanticRole.Button, onClickLabel = "Open", onLongClickLabel = "More", onLongClick = onHold, onClick = onOpen)
            .then(if (named) Modifier.fillMaxWidth() else Modifier.semantics { contentDescription = app.name })
            .heightIn(min = Gap.touch).padding(vertical = 5.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        AppIcon(app)
        if (named) Text(app.name, style = Type.tiny, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
    }
}
