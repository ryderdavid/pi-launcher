package com.ryderdavid.pilauncher.fixture

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Person
import android.app.RemoteInput
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState

/** A message in a chat: extras chat, who, text, and clear to read them all. */
class Say : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val chat = intent.getStringExtra("chat") ?: return
        if (intent.getBooleanExtra("clear", false)) context.getSystemService(NotificationManager::class.java).cancel(chat, 1)
        else post(context, chat, intent.getStringExtra("who"), intent.getStringExtra("text") ?: return)
    }
}
/** An answer from the notification. Like a real chat app, it shows it as the owner's own line. */
class Heard : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) { post(context, intent.getStringExtra("chat")!!, null, "heard: " + RemoteInput.getResultsFromIntent(intent)?.getCharSequence("words")) }
}
private fun post(context: Context, chat: String, who: String?, text: String) {
    val shade = context.getSystemService(NotificationManager::class.java)
    shade.createNotificationChannel(NotificationChannel("chat", "Chats", NotificationManager.IMPORTANCE_LOW))
    val style = Notification.MessagingStyle(Person.Builder().setName("Me").build())
    shade.activeNotifications.firstOrNull { it.tag == chat }?.notification?.extras?.getParcelableArray(Notification.EXTRA_MESSAGES, android.os.Parcelable::class.java)?.let { Notification.MessagingStyle.Message.getMessagesFromBundleArray(it) }?.forEach { style.addMessage(it) }
    style.addMessage(text, System.currentTimeMillis(), who?.let { Person.Builder().setName(it).build() })
    val heard = PendingIntent.getBroadcast(context, chat.hashCode(), Intent(context, Heard::class.java).putExtra("chat", chat), PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    val icon = Icon.createWithResource("android", android.R.drawable.sym_action_chat)
    shade.notify(chat, 1, Notification.Builder(context, "chat").setSmallIcon(android.R.drawable.sym_action_chat).setCategory(Notification.CATEGORY_MESSAGE).setStyle(style)
        .addAction(Notification.Action.Builder(icon, "Answer", heard).addRemoteInput(RemoteInput.Builder("words").build()).build()).build())
}

/** Plays nothing, but says so like a real player: extra stop ends it. */
class Play : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.getBooleanExtra("stop", false)) { session?.release(); session = null; return }
        session = (session ?: MediaSession(context.applicationContext, "fixture")).apply {
            setMetadata(MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, "Night Drive").putString(MediaMetadata.METADATA_KEY_ARTIST, "The Lanterns").putLong(MediaMetadata.METADATA_KEY_DURATION, 200_000).build())
            fun at(state: Int, ms: Long) = setPlaybackState(PlaybackState.Builder().setActions(PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_SEEK_TO).setState(state, ms, 1f).build())
            setCallback(object : MediaSession.Callback() {
                override fun onPause() = at(PlaybackState.STATE_PAUSED, 10_000)
                override fun onPlay() = at(PlaybackState.STATE_PLAYING, 10_000)
                override fun onSeekTo(pos: Long) = at(PlaybackState.STATE_PLAYING, pos)
            }, android.os.Handler(android.os.Looper.getMainLooper()))
            at(PlaybackState.STATE_PLAYING, 5_000); isActive = true
        }
    }
    private companion object { var session: MediaSession? = null }
}
