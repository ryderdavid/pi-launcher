package com.ryderdavid.pilauncher.shade

import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** What plays, or is paused. Times are in seconds. */
data class Playing(val playing: Boolean, val title: String?, val artist: String?, val album: String?, val app: String, val pkg: String, /** An address for its cover, which only [Player.art] knows. */ val art: String?, val position: Double?, val length: Double?, val canSeek: Boolean, val speed: Double?)

interface Player {
    /** Null when there is nothing. While it plays, a new one comes each second. */
    val now: Flow<Playing?>
    fun art(address: String): ImageBitmap?
    /** False when there is nothing to do it to. */
    fun act(word: String, amount: Double?): Boolean
}

/** The player of whatever app plays, through Android's media sessions. What real players do wrong, and how to get along, comes from Omalauncher (MIT). */
class PhonePlayer(private val context: Context, private val shade: Shade) : Player {
    private val sessions = context.getSystemService(MediaSessionManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var cover: Pair<String, Bitmap>? = null
    private var coverOf: List<Any?>? = null
    private var covers = 0
    @Volatile private var shown: MediaSession.Token? = null

    private fun all(): List<MediaController> = runCatching { sessions.getActiveSessions(shade.component) }.getOrDefault(emptyList())
    private fun best(prefer: MediaSession.Token? = null): MediaController? = all().let { all -> prefer?.let { t -> all.firstOrNull { it.sessionToken == t } } ?: all.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING } ?: all.firstOrNull { it.metadata != null } }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    override val now: Flow<Playing?> = shade.allowed.flatMapLatest { allowed -> if (allowed) follow() else flowOf(null) }

    private fun follow(): Flow<Playing?> = callbackFlow {
        var current: MediaController? = null
        val heard = object : MediaController.Callback() {
            override fun onPlaybackStateChanged(state: PlaybackState?) { trySend(Unit) }
            override fun onMetadataChanged(metadata: MediaMetadata?) { trySend(Unit) }
            override fun onSessionDestroyed() { trySend(Unit) }
        }
        fun take(next: MediaController?) {
            if (next?.sessionToken == current?.sessionToken) return
            current?.unregisterCallback(heard); current = next; next?.registerCallback(heard, main)
        }
        val changed = MediaSessionManager.OnActiveSessionsChangedListener { take(best()); trySend(Unit) }
        val listening = runCatching { sessions.addOnActiveSessionsChangedListener(changed, shade.component, main) }.isSuccess
        take(best()); trySend(Unit)
        // The place in the track moves by itself, and a session may start to play without the list changing.
        val clock = launch { while (true) { val on = current?.playbackState?.state == PlaybackState.STATE_PLAYING; delay(if (on) 1_000 else 5_000); take(best()); trySend(Unit) } }
        awaitClose { clock.cancel(); current?.unregisterCallback(heard); if (listening) sessions.removeOnActiveSessionsChangedListener(changed) }
    }.conflate().map { read(best()) }.distinctUntilChanged()

    private fun read(c: MediaController?): Playing? {
        shown = c?.sessionToken
        val m = c?.metadata ?: return null
        val s = c.playbackState; val on = s?.state == PlaybackState.STATE_PLAYING
        fun text(vararg keys: String) = keys.firstNotNullOfOrNull { m.getString(it)?.takeIf(String::isNotBlank) }
        val picture = listOf(MediaMetadata.METADATA_KEY_ALBUM_ART, MediaMetadata.METADATA_KEY_ART, MediaMetadata.METADATA_KEY_DISPLAY_ICON).firstNotNullOfOrNull { m.getBitmap(it) }
        // Android hands out a new picture each time, also when it is the same one.
        val of = picture?.let { listOf(c.packageName, text(MediaMetadata.METADATA_KEY_MEDIA_ID), text(MediaMetadata.METADATA_KEY_TITLE), text(MediaMetadata.METADATA_KEY_ALBUM), it.width, it.height) }
        synchronized(this) { if (of != coverOf) { coverOf = of; cover = picture?.let { "media:art:${++covers}" to it } } }
        val position = s?.let { val since = if (on && it.lastPositionUpdateTime > 0) (SystemClock.elapsedRealtime() - it.lastPositionUpdateTime) * it.playbackSpeed else 0f; Math.floor(((it.position + since) / 1000.0).coerceAtLeast(0.0)) }
        val length = m.getLong(MediaMetadata.METADATA_KEY_DURATION).takeIf { it > 0 }?.let { Math.floor(it / 1000.0) }
        return Playing(on, text(MediaMetadata.METADATA_KEY_TITLE, MediaMetadata.METADATA_KEY_DISPLAY_TITLE), text(MediaMetadata.METADATA_KEY_ARTIST, MediaMetadata.METADATA_KEY_ALBUM_ARTIST), text(MediaMetadata.METADATA_KEY_ALBUM), nameOf(c.packageName), c.packageName,
            cover?.first, position?.let { if (length != null) minOf(it, length) else it }, length, s != null && s.actions and PlaybackState.ACTION_SEEK_TO != 0L, s?.playbackSpeed?.takeIf { it > 0 }?.toDouble())
    }
    private fun nameOf(pkg: String) = runCatching { context.packageManager.getApplicationLabel(context.packageManager.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg)
    override fun art(address: String): ImageBitmap? = cover?.takeIf { it.first == address }?.second?.asImageBitmap()

    override fun act(word: String, amount: Double?): Boolean {
        val c = best(shown) ?: return false
        val t = c.transportControls; val s = c.playbackState
        // One in an error state, or without a play action, doesn't play. Its app does.
        val can = s?.state != PlaybackState.STATE_ERROR && (s == null || s.actions and (PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PLAY_PAUSE) != 0L)
        when (word) {
            "play" -> if (can) play(c) else open(c)
            "pause" -> t.pause()
            "toggle" -> if (s?.state == PlaybackState.STATE_PLAYING) t.pause() else if (can) play(c) else open(c)
            "next" -> t.skipToNext(); "previous" -> t.skipToPrevious()
            "seek" -> amount?.takeIf { it.isFinite() }?.let { t.seekTo((it.coerceAtLeast(0.0) * 1000).toLong()) }
            "speed" -> amount?.takeIf { it.isFinite() && it > 0 }?.let { t.setPlaybackSpeed(it.toFloat()) }
            "open" -> open(c)
            else -> return false
        }
        return true
    }
    /** Android freezes an app that was paused for long, and then the word only arrives once the app is opened. */
    private fun play(c: MediaController) { c.transportControls.play(); main.postDelayed({ if (c.playbackState?.state !in STARTING) open(c) }, 2_500) }
    private fun open(c: MediaController) {
        @Suppress("DEPRECATION") val options = ActivityOptions.makeBasic().setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED).toBundle()
        if (runCatching { c.sessionActivity!!.send(context, 0, null, null, null, null, options) }.isFailure) context.packageManager.getLaunchIntentForPackage(c.packageName)?.let { runCatching { context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
    }
    private companion object { val STARTING = setOf(PlaybackState.STATE_PLAYING, PlaybackState.STATE_BUFFERING, PlaybackState.STATE_CONNECTING, PlaybackState.STATE_SKIPPING_TO_NEXT, PlaybackState.STATE_SKIPPING_TO_PREVIOUS) }
}
