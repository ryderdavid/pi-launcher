package com.ryderdavid.pilauncher.shade

import android.app.ActivityOptions
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Resources
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import androidx.compose.runtime.Immutable
import androidx.core.app.NotificationCompat
import com.ryderdavid.pilauncher.PiApp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/** One notification that shows now. */
@Immutable
data class Note(
    val key: String, val pkg: String, val app: String, val title: String? = null, val text: String? = null, /** Milliseconds. */ val at: Long = 0, /** Android keeps its text from us. */ val hidden: Boolean = false, val canClear: Boolean = true,
    /** Its buttons. One that takes an answer is not among them. */ val buttons: List<String> = emptyList(), val canReply: Boolean = false, /** What a chat app put into it. */ val raw: RawNotification? = null,
)

/** What can be done to notifications. Each is false when it is gone by now. */
interface Hands {
    fun open(key: String): Boolean
    fun dismiss(key: String): Boolean
    fun press(key: String, button: Int): Boolean
    /** Those that can be cleared, or only those of [app]. */
    fun clear(app: String?): Boolean
    /** True when the app was handed the words. It says nothing about whether it then sent them. */
    fun reply(key: String, words: String): Boolean
}

/** The notifications, once the owner lets this app see them. Nothing of them is kept here. */
class Shade(private val context: Context) {
    val component = ComponentName(context, Listener::class.java)
    private val manager = context.getSystemService(NotificationManager::class.java)
    private fun granted() = runCatching { manager.isNotificationListenerAccessGranted(component) }.getOrDefault(false)

    private val access = MutableStateFlow(granted())
    val allowed: StateFlow<Boolean> = access
    private val showing = MutableStateFlow(emptyList<Note>())
    /** Newest first. */
    val notes: StateFlow<List<Note>> = showing
    /** Null while Android hasn't connected us. */
    private val held = MutableStateFlow<Hands?>(null)
    val connected: StateFlow<Hands?> = held
    /** Told of each one as it comes, also of one that is gone again at once. */
    var onPosted: (Note) -> Unit = {}

    /** The owner may have been in Android's settings. */
    fun look() {
        access.value = granted()
        if (!access.value) disconnected() else if (held.value == null) runCatching { NotificationListenerService.requestRebind(component) }
    }
    fun connected(hands: Hands, now: List<Note>) { held.value = hands; access.value = true; showing.value = now.sortedByDescending { it.at }; now.sortedBy { it.at }.forEach { onPosted(it) } }
    fun disconnected() { held.value = null; showing.value = emptyList(); access.value = granted() }
    fun posted(note: Note) { showing.update { all -> (all.filter { it.key != note.key } + note).sortedByDescending { it.at } }; onPosted(note) }
    fun removed(key: String) = showing.update { all -> all.filter { it.key != key } }
}

/** Android keeps this one connected while the owner allows it. Nothing in it may throw: the home screen lives in the same process. */
class Listener : NotificationListenerService(), Hands {
    private val shade get() = (application as PiApp).parts.shade
    private val names = HashMap<String, String>()

    override fun onListenerConnected() = quietly { shade.connected(this, activeNotifications.orEmpty().mapNotNull(::read)) }
    override fun onListenerDisconnected() = quietly { shade.disconnected() }
    override fun onNotificationPosted(sbn: StatusBarNotification?) = quietly { if (sbn != null) read(sbn)?.let(shade::posted) ?: shade.removed(sbn.key) }
    override fun onNotificationRemoved(sbn: StatusBarNotification?) = quietly { if (sbn != null) shade.removed(sbn.key) }
    private fun quietly(work: () -> Unit) { try { work() } catch (e: Exception) { Log.w("PiLauncher", "a notification couldn't be read", e) } }

    private fun nameOf(pkg: String) = names.getOrPut(pkg) { runCatching { packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg) }
    private fun takesWords(a: Notification.Action) = a.remoteInputs.orEmpty().any(RemoteInput::getAllowFreeFormInput)
    private fun actions(n: Notification) = n.actions.orEmpty().toList()
    /** Some apps offer the answer only to a watch. */
    private fun answer(n: Notification): Notification.Action? = (actions(n) + runCatching { Notification.WearableExtender(n).actions }.getOrNull().orEmpty()).firstOrNull { takesWords(it) && it.actionIntent != null }

    /** Null for those the shade doesn't treat as news: this app's own, a summary of others, and what goes on, such as a player. Another app's extras can fail to open; that one is skipped. */
    private fun read(sbn: StatusBarNotification): Note? = try {
        val n = sbn.notification
        if (sbn.packageName == packageName || n.flags and (Notification.FLAG_GROUP_SUMMARY or Notification.FLAG_ONGOING_EVENT or Notification.FLAG_FOREGROUND_SERVICE) != 0) null
        else {
            fun extra(name: String) = n.extras.getCharSequence(name)?.toString()?.takeIf { it.isNotBlank() }
            val title = extra(Notification.EXTRA_TITLE); val text = extra(Notification.EXTRA_BIG_TEXT) ?: extra(Notification.EXTRA_TEXT)
            val style = NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(n)
            val lines = style?.let { it.historicMessages + it.messages }.orEmpty().map { m ->
                val person = m.person
                RawLine(m.text?.toString() ?: if (m.dataUri != null) "[${m.dataMimeType?.substringBefore('/') ?: "attachment"}]" else "", m.timestamp, person?.name?.toString(), person == null || style?.user?.key != null && person.key == style.user.key)
            }
            val hidden = text == hiddenText && text != null || lines.isNotEmpty() && lines.all { it.text == hiddenText }
            if (title == null && text == null) null else Note(
                sbn.key, sbn.packageName, nameOf(sbn.packageName), title, text.takeIf { !hidden }, sbn.postTime, hidden, sbn.isClearable, actions(n).filterNot(::takesWords).map { it.title?.toString().orEmpty() }, answer(n) != null,
                RawNotification(sbn.packageName, sbn.user.hashCode(), sbn.key, nameOf(sbn.packageName), n.shortcutId, title, text, style?.conversationTitle?.toString(), style?.isGroupConversation == true, n.`when`.takeIf { it > 0 } ?: sbn.postTime,
                    lines.filterNot { it.text == hiddenText }, chatLike = style == null && !hidden && n.category == Notification.CATEGORY_MESSAGE).takeIf { it.lines.isNotEmpty() || it.chatLike },
            )
        }
    } catch (e: RuntimeException) { null }

    /** Android 15 and later put this in place of the text when it holds a sign-in code. */
    private val hiddenText: String? by lazy { Resources.getSystem().run { getIdentifier("redacted_notification_message", "string", "android").takeIf { it != 0 }?.let { runCatching { getString(it) }.getOrNull() } } }

    // ---- What the owner's touch does ----

    private fun find(key: String): StatusBarNotification? = runCatching { getActiveNotifications(arrayOf(key)) }.getOrNull()?.firstOrNull()
    private fun send(intent: PendingIntent?, fill: Intent? = null): Boolean {
        intent ?: return false
        // The sender has to say that the app may start.
        @Suppress("DEPRECATION") val options = ActivityOptions.makeBasic().setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED).toBundle()
        return runCatching { intent.send(this, 0, fill, null, null, null, options) }.isSuccess
    }
    override fun open(key: String): Boolean {
        val sbn = find(key) ?: return false
        return send(sbn.notification.contentIntent).also { if (it && sbn.notification.flags and Notification.FLAG_AUTO_CANCEL != 0) cancelNotification(key) }
    }
    override fun dismiss(key: String): Boolean = (find(key) != null).also { if (it) cancelNotification(key) }
    override fun clear(app: String?): Boolean {
        val all = runCatching { activeNotifications }.getOrNull().orEmpty().filter { it.isClearable && it.packageName != packageName && (app == null || it.packageName == app || nameOf(it.packageName).equals(app, true)) }
        if (all.isNotEmpty()) cancelNotifications(all.map { it.key }.toTypedArray())
        return all.isNotEmpty()
    }
    override fun press(key: String, button: Int): Boolean = find(key)?.let { sbn -> actions(sbn.notification).filterNot(::takesWords).getOrNull(button) }?.let { send(it.actionIntent) } ?: false
    override fun reply(key: String, words: String): Boolean {
        val action = find(key)?.let { answer(it.notification) } ?: return false
        val inputs = action.remoteInputs.filter(RemoteInput::getAllowFreeFormInput).toTypedArray()
        val fill = Intent().addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
        RemoteInput.addResultsToIntent(inputs, fill, Bundle().apply { inputs.forEach { putCharSequence(it.resultKey, words) } })
        RemoteInput.setResultsSource(fill, RemoteInput.SOURCE_FREE_FORM_INPUT)
        return send(action.actionIntent, fill)
    }
}
