package com.ryderdavid.pilauncher.voice

import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ryderdavid.pilauncher.pi.Notice
import com.ryderdavid.pilauncher.ui.IconTap
import com.ryderdavid.pilauncher.ui.Ink
import com.ryderdavid.pilauncher.ui.Paths
import com.ryderdavid.pilauncher.ui.Pi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Talking instead of typing. It only fills in the words. Sending them stays the owner's tap. */
class Dictation(private val ear: Ear, private val notice: (Notice) -> Unit) {
    /** The field that is being filled, and how loud it is there. */
    data class On(val field: Any, val level: Float = 0f)
    private val state = MutableStateFlow<On?>(null)
    val now: StateFlow<On?> = state
    val possible get() = ear.way != Ear.Way.None

    fun start(field: Any, before: String, write: (String) -> Unit) {
        val head = if (before.isBlank()) "" else before.trimEnd() + " "
        state.value = On(field)
        ear.start(false) { heard ->
            if (state.value?.field !== field) return@start
            when (heard) {
                is Heard.Level -> state.value = On(field, heard.now)
                is Heard.Sofar -> write(head + heard.text)
                is Heard.Said -> write(head + heard.text)
                is Heard.Over -> { state.value = null; heard.why?.let { notice(Notice(it)) } }
            }
        }
    }
    fun stop() { if (state.value != null) { state.value = null; ear.stop() } }
    fun refused(settings: () -> Unit) = notice(Notice("Typing works as before. To talk instead, allow the microphone in Android's settings.", "Settings", run = settings))
}
val LocalDictation = staticCompositionLocalOf<Dictation?> { null }

fun mayListen(context: Context) = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
fun appSettings(context: Context) = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

/** Is this field being talked into? Any other way of changing it stops that. */
class Talked(val on: Boolean, val stop: () -> Unit)

/** The microphone at the end of a field, or nothing where the phone can't listen. Android asks for permission at the first tap and never by itself. */
@Composable
fun MicTap(field: Any, typed: String, write: (String) -> Unit, tint: Color = Pi.colors.text) {
    val dictation = LocalDictation.current ?: return
    if (!dictation.possible) return
    val now by dictation.now.collectAsStateWithLifecycle()
    val listen = listener(dictation, field, typed, write)
    val on = now?.takeIf { it.field === field }
    // The ring grows with the voice, so it is plain that something is heard.
    Box(if (on != null) Modifier.border((2 + 4 * on.level).dp, Ink.keeper, CircleShape) else Modifier, Alignment.Center) {
        if (on != null) IconTap(Paths.stop, "Stop listening", dictation::stop, tint = Color.White, back = Ink.keeper)
        else IconTap(Paths.mic, "Talk", listen, tint = tint)
    }
}

@Composable
private fun listener(dictation: Dictation, field: Any, typed: String, write: (String) -> Unit): () -> Unit {
    val context = LocalContext.current
    val words by rememberUpdatedState(typed)
    val put by rememberUpdatedState(write)
    val listen = { dictation.start(field, words) { put(it) } }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { yes -> if (yes) listen() else dictation.refused { context.startActivity(appSettings(context)) } }
    return { if (mayListen(context)) listen() else ask.launch(Manifest.permission.RECORD_AUDIO) }
}
/** The microphone was tapped on the page before this one. */
@Composable
fun TalkAtOnce(field: Any, typed: String, write: (String) -> Unit) {
    val dictation = LocalDictation.current ?: return
    val listen = listener(dictation, field, typed, write)
    var done by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) { if (!done) { done = true; listen() } }
}

/** Listening for a field ends when it leaves the screen. */
@Composable
fun rememberTalked(field: Any): Talked {
    val dictation = LocalDictation.current ?: return remember { Talked(false) {} }
    val now by dictation.now.collectAsStateWithLifecycle()
    val stop = { if (dictation.now.value?.field === field) dictation.stop() }
    LifecycleStartEffect(field) { onStopOrDispose { stop() } }
    DisposableEffect(field) { onDispose { stop() } }
    return Talked(now?.field === field, stop)
}
