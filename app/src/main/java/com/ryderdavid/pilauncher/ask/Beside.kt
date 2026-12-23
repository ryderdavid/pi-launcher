package com.ryderdavid.pilauncher.ask

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Message
import android.view.ViewGroup
import android.webkit.GeolocationPermissions
import android.webkit.JsPromptResult
import android.webkit.JsResult
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.ryderdavid.pilauncher.ui.PageBack
import com.ryderdavid.pilauncher.pi.WebPageText
import com.ryderdavid.pilauncher.pi.wire
import com.ryderdavid.pilauncher.ui.Glyph
import com.ryderdavid.pilauncher.ui.IconTap
import com.ryderdavid.pilauncher.ui.Ink
import com.ryderdavid.pilauncher.ui.Look
import com.ryderdavid.pilauncher.ui.Paths
import com.ryderdavid.pilauncher.ui.Pi
import com.ryderdavid.pilauncher.ui.PiButton
import com.ryderdavid.pilauncher.ui.Role
import com.ryderdavid.pilauncher.ui.RoleMark
import com.ryderdavid.pilauncher.ui.Type
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull

/** An address the way a person types it. Null for anything that isn't surely one. */
fun addressIn(typed: String): String? {
    val said = typed.trim()
    if (Regex("""https?://[^\s/?#]+\S*""", RegexOption.IGNORE_CASE).matches(said)) return said
    return if (Regex("""([a-z0-9]([a-z0-9-]*[a-z0-9])?\.)+[a-z]{2,24}(:\d{2,5})?([/?#]\S*)?""", RegexOption.IGNORE_CASE).matches(said)) "https://$said" else null
}

/**
 * A web page inside the launcher. It can't reach into the app, open files or use anything of the
 * phone's. It outlives the place it is drawn in, so unfolding doesn't load it again.
 */
@Stable
class WebPage(private val context: Context, first: String, /** Hands something to another app. */ private val outside: (Uri) -> Unit, private val went: (String) -> Unit = {}) {
    var url by mutableStateOf(first)
        private set
    var title by mutableStateOf("")
        private set
    /** How much of it is here. 1 when all of it is. */
    var loaded by mutableFloatStateOf(0f)
        private set
    var problem by mutableStateOf<String?>(null)
        private set
    var canGoBack by mutableStateOf(false)
        private set
    var view by mutableStateOf<WebView?>(null)
        private set
    val site: String get() = Uri.parse(url).host?.removePrefix("www.") ?: url

    init { start(first) }

    fun again() { problem = null; if (view == null) start(url) else view?.loadUrl(url) }
    fun back() { view?.goBack() }
    fun go(to: String) { url = to; again() }
    fun close() { view?.run { (parent as? ViewGroup)?.removeView(this); stopLoading(); destroy() }; view = null }

    /** The words on the page as they are shown now. Without any when the page doesn't answer in time. */
    suspend fun read(): WebPageText {
        val got = CompletableDeferred<String>()
        view?.evaluateJavascript("(function(){try{return (document.body?document.body.innerText:'').slice(0,$MOST)}catch(e){return ''}})()") { got.complete(it ?: "") }
        val text = withTimeoutOrNull(3_000) { got.await() }?.let { runCatching { wire.decodeFromString<String>(it) }.getOrNull() }.orEmpty()
        return WebPageText(url.take(4000), title.take(500), text.take(MOST))
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun start(at: String) {
        // Android's web view can be missing for a moment while it is being updated.
        val web = runCatching { WebView(context) }.getOrNull()
        if (web == null) { problem = "Android's web view isn't available right now."; return }
        web.settings.run {
            javaScriptEnabled = true; domStorageEnabled = true
            allowFileAccess = false; allowContentAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            setSupportMultipleWindows(false); javaScriptCanOpenWindowsAutomatically = false
            useWideViewPort = true; loadWithOverviewMode = true; setSupportZoom(true); builtInZoomControls = true; displayZoomControls = false
            setGeolocationEnabled(false)
        }
        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val to = request.url
                return when (to.scheme?.lowercase()) {
                    "https" -> false
                    // Only pages that can't be changed on the way are shown here.
                    "http" -> { if (request.isForMainFrame) view.loadUrl(to.buildUpon().scheme("https").build().toString()); true }
                    // Only what the owner tapped may lead to another app, and only to these.
                    "mailto", "tel", "sms", "smsto", "geo" -> { if (request.hasGesture()) outside(to); true }
                    else -> true
                }
            }
            override fun onPageStarted(view: WebView, to: String, icon: Bitmap?) { if (to.startsWith("http")) { url = to; went(to) }; problem = null; title = ""; loaded = .1f }
            override fun onPageFinished(view: WebView, to: String) { title = view.title.orEmpty(); loaded = 1f; canGoBack = view.canGoBack() }
            override fun doUpdateVisitedHistory(view: WebView, to: String, again: Boolean) { if (to.startsWith("http")) { url = to; went(to) }; canGoBack = view.canGoBack() }
            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (request.isForMainFrame) problem = when (error.errorCode) {
                    ERROR_HOST_LOOKUP, ERROR_CONNECT, ERROR_TIMEOUT, ERROR_IO -> "This page can't be reached. Check the address and your connection."
                    else -> "This page didn't open."
                }
            }
            // The page's own process ended. Without this, Android would end the whole home screen with it.
            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean { close(); problem = "This page stopped working."; return true }
        }
        web.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, percent: Int) { loaded = percent / 100f }
            override fun onReceivedTitle(view: WebView, text: String?) { title = text.orEmpty() }
            override fun onPermissionRequest(request: PermissionRequest) = request.deny()
            override fun onGeolocationPermissionsShowPrompt(origin: String, callback: GeolocationPermissions.Callback) = callback.invoke(origin, false, false)
            override fun onCreateWindow(view: WebView, dialog: Boolean, gesture: Boolean, result: Message) = false
            // A page can't put a window over the home screen.
            override fun onJsAlert(view: WebView, url: String, message: String, result: JsResult): Boolean { result.cancel(); return true }
            override fun onJsConfirm(view: WebView, url: String, message: String, result: JsResult): Boolean { result.cancel(); return true }
            override fun onJsPrompt(view: WebView, url: String, message: String, value: String?, result: JsPromptResult): Boolean { result.cancel(); return true }
            override fun onJsBeforeUnload(view: WebView, url: String, message: String, result: JsResult): Boolean { result.confirm(); return true }
        }
        web.setDownloadListener { from, _, _, _, _ -> outside(Uri.parse(from)) }
        view = web
        web.loadUrl(if (at.startsWith("http://", ignoreCase = true)) "https://" + at.substring(7) else at)
    }
    companion object { const val MOST = 60_000 }
}

/** The page's own side. [ask] is the bar on the closed phone, where there is no room for a conversation beside it. */
@Composable
fun WebSide(web: WebPage, close: () -> Unit, browser: () -> Unit, modifier: Modifier = Modifier, ask: (@Composable () -> Unit)? = null) {
    if (web.canGoBack) BackHandler { web.back() } else PageBack(close)
    Column(modifier.fillMaxSize().background(Pi.colors.page).windowInsetsPadding(WindowInsets.safeDrawing).imePadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 6.dp, end = 6.dp, top = 6.dp, bottom = 6.dp), Arrangement.spacedBy(2.dp), Alignment.CenterVertically) {
            IconTap(Paths.close, "Close the page", close)
            Row(Modifier.weight(1f).clip(RoundedCornerShape(24.dp)).background(Pi.colors.tile).heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 8.dp).semantics(mergeDescendants = true) { contentDescription = "Page at ${web.site}" }, Arrangement.spacedBy(9.dp), Alignment.CenterVertically) {
                Glyph(Paths.lock, 17.dp, Pi.colors.soft); Text(web.site, style = Type.body, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
            }
            if (web.canGoBack) IconTap(Paths.back, "Page before", web::back)
            IconTap(Paths.globe, "Open in your browser", browser)
        }
        Box(Modifier.fillMaxWidth().height(3.dp)) { if (web.loaded < 1f && web.problem == null) Box(Modifier.fillMaxWidth(web.loaded.coerceIn(.05f, 1f)).fillMaxHeight().background(Ink.desk)) }
        Box(Modifier.weight(1f).fillMaxWidth().clipToBounds()) {
            val view = web.view
            if (view != null) AndroidView({ (view.parent as? ViewGroup)?.removeView(view); view.apply { layoutParams = ViewGroup.LayoutParams(-1, -1) } }, Modifier.fillMaxSize())
            web.problem?.let { why ->
                Column(Modifier.fillMaxSize().background(Pi.colors.page).padding(24.dp).semantics { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(12.dp)) {
                    Text(why, style = Type.answer)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { PiButton("Try again", web::again); PiButton("Open in your browser", browser, look = Look.Tile) }
                }
            }
        }
        ask?.invoke()
    }
}

/** One tap each. Nothing is asked until one is tapped. */
val ABOUT_PAGES = listOf("Sum it up", "What should I check?", "Is it worth it?")

/** Beside a page before anything was asked about it. */
@Composable
fun PageStart(typed: MutableState<String>, say: (String) -> Unit, modifier: Modifier = Modifier) {
    var words by typed
    Column(modifier.fillMaxSize().background(Role.Desk.tint).windowInsetsPadding(WindowInsets.safeDrawing).imePadding().padding(horizontal = 16.dp, vertical = 10.dp), Arrangement.spacedBy(10.dp), Alignment.CenterHorizontally) {
        Column(Modifier.weight(1f).widthIn(max = 640.dp).fillMaxWidth().verticalScroll(rememberScrollState()), Arrangement.spacedBy(10.dp)) {
            Row(Modifier.heightIn(min = 48.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { RoleMark(Role.Desk, 32.dp); Text("Ask about this page", style = Type.heading, modifier = Modifier.semantics { heading() }) }
            Text("Desk reads what is on it when you ask, and not before.", style = Type.body, color = Pi.colors.soft)
            ABOUT_PAGES.forEach { PiButton(it, { say(it) }, Modifier.fillMaxWidth(), Look.Main) }
        }
        SayBar(words, { words = it }, false, { say(words); words = "" }, {}, Modifier.widthIn(max = 640.dp), "Ask about this page", Pi.colors.card)
    }
}

/** On the closed phone, under the page. */
@Composable
fun PageBar(typed: MutableState<String>, say: (String) -> Unit, /** Goes to what was already said about it. */ talk: (() -> Unit)? = null) {
    var words by typed
    Column(Modifier.fillMaxWidth().background(Role.Desk.tint).padding(horizontal = 12.dp, vertical = 8.dp), Arrangement.spacedBy(8.dp)) {
        if (words.isEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (talk != null) PiButton("See the answer", talk, look = Look.Main)
            ABOUT_PAGES.take(if (talk == null) 2 else 1).forEach { PiButton(it, { say(it) }, look = Look.Main) }
        }
        SayBar(words, { words = it }, false, { say(words); words = "" }, {}, Modifier, "Ask about this page", Pi.colors.card)
    }
}

/** Android's own browser, or whichever app the owner uses for this. Never this app again. */
fun Context.openOutside(to: Uri): Boolean = runCatching { startActivity(Intent(Intent.ACTION_VIEW, to).addCategory(Intent.CATEGORY_BROWSABLE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
