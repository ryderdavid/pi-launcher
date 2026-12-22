package com.ryderdavid.pilauncher.widgets

import android.appwidget.AppWidgetProviderInfo
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.content.Context
import android.os.Bundle
import android.util.SizeF
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.RemoteViews
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.graphics.drawable.toBitmap
import com.ryderdavid.pilauncher.ui.Type
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A search bar or a row of buttons needs no more than this. */
private val ONE_ROW = 88.dp

/** Another app's widget. Its app draws it, and is told how much room there is. */
@Composable
fun AppWidget(widgets: Widgets, id: Int, info: AppWidgetProviderInfo, size: Size, modifier: Modifier) = BoxWithConstraints(if (size == Size.Wide && info.targetCellHeight == 1) Modifier.height(ONE_ROW).then(modifier) else modifier) {
    val room = SizeF(maxWidth.value, maxHeight.value)
    key(id) {
        AndroidView({ context -> runCatching { widgets.host.createView(context, id, info).apply { setPadding(0, 0, 0, 0) } }.getOrElse { FrameLayout(context) } }, Modifier.fillMaxSize()) { view ->
            if (view is AppWidgetHostView && view.tag != room) { view.tag = room; runCatching { view.updateAppWidgetSize(Bundle(), listOf(room)) } }
        }
    }
}

/** How a widget will look, by the best thing its app has for that. */
@Composable
fun OfferLook(widgets: Widgets, offer: Offer, modifier: Modifier) {
    val context = LocalContext.current
    val info = widgets.info(offer) ?: return
    val drawn = remember(offer.key) { drawnBy(context, info) }
    val picture by produceState<ImageBitmap?>(null, offer.key) { value = withContext(Dispatchers.IO) { runCatching { (info.loadPreviewImage(context, 0) ?: info.loadIcon(context, 0))?.toBitmap()?.asImageBitmap() }.getOrNull() } }
    Column(modifier, Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
        if (drawn != null) key(offer.key) { AndroidView({ _ -> drawn }, Modifier.heightIn(max = if (offer.size == Size.Large) 320.dp else 170.dp)) }
        else picture?.let { Image(it, null, Modifier.heightIn(max = 240.dp), contentScale = ContentScale.Fit) }
        Text(offer.name, style = Type.note, textAlign = TextAlign.Center)
    }
}

/** A preview made by the app itself. Any app's layout may be broken, so a failure only means there is none. */
private fun drawnBy(context: Context, info: AppWidgetProviderInfo): View? = runCatching {
    val home = AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN
    val views = (if (info.generatedPreviewCategories and home != 0) AppWidgetManager.getInstance(context).getWidgetPreview(info.provider, info.profile, home) else null)
        ?: if (info.previewLayout != 0) RemoteViews(info.provider.packageName, info.previewLayout) else return null
    views.apply(context, FrameLayout(context)).also { it.layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT) }
}.getOrNull()

@Composable
internal fun PackageIcon(name: String, size: Dp) {
    val context = LocalContext.current
    val icon by produceState<ImageBitmap?>(null, name) { value = withContext(Dispatchers.IO) { runCatching { context.packageManager.getApplicationIcon(name).toBitmap().asImageBitmap() }.getOrNull() } }
    Box(Modifier.size(size)) { icon?.let { Image(it, null, Modifier.fillMaxSize()) } }
}
