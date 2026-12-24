package com.ryderdavid.pilauncher.alerts

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.SystemClock
import androidx.core.content.edit
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.ryderdavid.pilauncher.MainActivity
import com.ryderdavid.pilauncher.Parts
import com.ryderdavid.pilauncher.PiApp
import com.ryderdavid.pilauncher.R
import com.ryderdavid.pilauncher.now.verbFor
import com.ryderdavid.pilauncher.pi.Choice
import com.ryderdavid.pilauncher.pi.Entry
import com.ryderdavid.pilauncher.pi.Mac
import com.ryderdavid.pilauncher.pi.Now
import com.ryderdavid.pilauncher.tiles.CheckJob
import com.ryderdavid.pilauncher.ui.Role
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

/**
 * One notification for each card that needs the owner, built here from the card itself. It goes as
 * soon as the card is answered anywhere, and comes only once, also when it was swiped away.
 */
class Alerts(private val context: Context, private val mac: Mac) {
    private val shade = context.getSystemService(NotificationManager::class.java)
    private val saved = context.getSharedPreferences("alerts", Context.MODE_PRIVATE)
    /** True while Now is on screen: the card is already in front of the owner. */
    var watching = false
        set(value) {
            field = value
            // What came in the moment the owner turned away was on screen, but not seen.
            if (!value) { val now = SystemClock.elapsedRealtime(); mac.now.value.needs.filter { now - (skipped[it.subject] ?: return@filter false) < BLINK }.forEach { shade.notify(it.subject, CARD, card(it)) } }
            skipped.clear()
        }
    /** Cards that got no notification because Now was on screen, and when. */
    private val skipped = java.util.concurrent.ConcurrentHashMap<String, Long>()

    init {
        shade.createNotificationChannel(NotificationChannel(NEEDS, "Needs you", NotificationManager.IMPORTANCE_HIGH).apply { description = "Something Pi can't do without your yes" })
        shade.createNotificationChannel(NotificationChannel(OUTCOME, "What became of it", NotificationManager.IMPORTANCE_LOW))
    }

    /** Subjects the owner was told about. Kept, so a restart doesn't tell them again. */
    private var told: Set<String>
        get() = saved.getStringSet("told", emptySet())!!.toSet()
        set(value) = saved.edit { putStringSet("told", value) }

    fun follow(now: Now) {
        val open = now.needs.filter { it.alert == "sent" }
        val before = told
        val current = open.mapTo(HashSet()) { it.subject }
        for (subject in before - current) shade.cancel(subject, CARD)
        for (entry in open) {
            val shown = shade.activeNotifications.firstOrNull { it.tag == entry.subject && it.id == CARD }
            // Told before: only change what is still showing, without a sound.
            if (entry.subject !in before && watching) skipped[entry.subject] = SystemClock.elapsedRealtime()
            else if (entry.subject !in before) shade.notify(entry.subject, CARD, card(entry))
            else if (shown != null && shown.notification.extras.getLong(VERSION) != entry.version) shade.notify(entry.subject, CARD, card(entry, again = true))
        }
        if (before != current) told = current
    }

    /** The Mac said "look", and can't be asked what it is about. */
    fun plain() = shade.notify(PLAIN, CARD, base(NEEDS).setContentTitle("Something needs you").setContentText("Your Mac can't be reached right now. This fills in when it can.").setContentIntent(open(null)).build())
    fun plainIsOver() = shade.cancel(PLAIN, CARD)

    private fun base(channel: String) = Notification.Builder(context, channel).setSmallIcon(R.drawable.ic_pi).setAutoCancel(true).setCategory(Notification.CATEGORY_RECOMMENDATION).setColor(0xFF14304A.toInt())

    private fun card(entry: Entry, again: Boolean = false): Notification {
        val items = entry.card?.items ?: listOfNotNull(entry.item)
        val text = (items.flatMap { it.warn }.distinct() + if (items.size == 1) items[0].lines else items.map { listOf(it.title, *it.lines.toTypedArray()).joinToString(": ") }).joinToString("\n").ifEmpty { entry.detail ?: "" }
        // What can be read in full here can be answered here. The rest is opened first.
        val short = entry.card != null && items.all { it.level == "ask" && it.status == "pending" } && items.size <= 3 && text.length <= 240 && text.count { it == '\n' } < 7 && items.all { it.warn.isEmpty() } && entry.subject !in mac.now.value.kept
        val hidden = base(NEEDS).setContentTitle("Something needs you").build()
        return base(NEEDS).setContentTitle(entry.title).setContentText(text).setSubText(Role.of(entry.role).title).setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(open(entry.subject)).setOnlyAlertOnce(true).setSilent(again).setVisibility(Notification.VISIBILITY_PRIVATE).setPublicVersion(hidden)
            .addExtras(android.os.Bundle().apply { putLong(VERSION, entry.version) })
            .apply { if (short) { addAction(button(entry, YES, verbFor(items))); addAction(button(entry, NO, "Not now")) } }.build()
    }
    private fun Notification.Builder.setSilent(quiet: Boolean) = apply { if (quiet) setGroupAlertBehavior(Notification.GROUP_ALERT_SUMMARY).setGroup("quiet") }

    private fun button(entry: Entry, what: String, label: String): Notification.Action {
        val intent = Intent(context, AnswerReceiver::class.java).setAction(what).setData(Uri.fromParts("card", entry.subject, null)).putExtra(DIGEST, entry.card!!.digest)
        return Notification.Action.Builder(null as Icon?, label, PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)).setAuthenticationRequired(true).build()
    }
    private fun open(subject: String?) = PendingIntent.getActivity(
        context, 0, Intent(context, MainActivity::class.java).setAction(OPEN).setData(subject?.let { Uri.fromParts("card", it, null) }).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /** Answered from the notification itself. It turns into the outcome, and leaves by itself. */
    suspend fun answer(subject: String, digest: String?, yes: Boolean) {
        // A second tap while the first is on its way changes nothing.
        if (mac.now.value.replies[subject]?.late == false) return
        val entry = mac.now.value.needs.firstOrNull { it.subject == subject }
        val card = entry?.card
        if (card == null) return say(subject, "This was already answered", null)
        // What was on the notification is what counts. If the card is another one by now, show that first.
        if (card.digest != digest) { shade.notify(subject, CARD, card(entry)); return }
        if (!yes) { mac.decline(entry); return }
        mac.approve(entry, Choice(card.items.map { it.id }))
        val settled = withTimeoutOrNull(9_000) { mac.now.first { now -> now.replies[subject].let { it == null || it.late } } }
        val after = settled?.entries?.get(subject)
        when {
            settled == null || settled.replies[subject] != null -> say(subject, entry.title, "Not sent yet. It goes out when your Mac is back.")
            settled.hints[subject] != null -> { shade.notify(subject, CARD, card(after ?: entry)) }
            else -> say(subject, entry.title, after?.card?.items?.firstNotNullOfOrNull { it.reason } ?: "Done")
        }
    }
    private fun say(subject: String, title: String, text: String?) = shade.notify(subject, CARD, base(OUTCOME).setContentTitle(title).setContentText(text).setContentIntent(open(subject)).setTimeoutAfter(8_000).build())

    companion object {
        const val NEEDS = "needs"; const val OUTCOME = "outcome"; const val CARD = 1; const val PLAIN = "plain"; const val VERSION = "version"
        /** Shorter than it takes to notice a new card. */
        private const val BLINK = 2_500L
        const val YES = "yes"; const val NO = "no"; const val DIGEST = "digest"; const val OPEN = "com.ryderdavid.pilauncher.OPEN"
    }
}

/** Asks the Mac what is new after a push. Tries again when there is a network, if it couldn't be asked. */
suspend fun lookAfterPush(parts: Parts, loud: Boolean, wait: Long = 8_000): Boolean {
    val heard = withTimeoutOrNull(wait) { parts.mac.look() } == true
    if (heard) parts.alerts.plainIsOver() else if (loud && parts.mac.paired != null) parts.alerts.plain()
    return heard || parts.mac.paired == null
}

class Pushes : FirebaseMessagingService() {
    private val parts get() = (application as PiApp).parts
    override fun onNewToken(token: String) { parts.scope.launch { parts.mac.pushAddress = token } }
    // The message holds nothing but "look". Android gives this about ten seconds.
    override fun onMessageReceived(message: RemoteMessage) {
        // Pi has a draft of a tile to try. That is between the Mac and this phone, and nothing the owner is told about.
        if ("draft" in message.data) return CheckJob.plan(this)
        if (!runBlocking { lookAfterPush(parts, message.originalPriority == RemoteMessage.PRIORITY_HIGH) }) LookAgain.plan(this)
    }
    companion object {
        fun start(context: Context, mac: Mac) {
            if (FirebaseApp.getApps(context).isEmpty()) return
            FirebaseMessaging.getInstance().token.addOnSuccessListener { mac.pushAddress = it }
        }
    }
}

class LookAgain : JobService() {
    private var work: Job? = null
    override fun onStartJob(params: JobParameters): Boolean {
        val parts = (application as PiApp).parts
        work = parts.scope.launch { jobFinished(params, !lookAfterPush(parts, loud = false, wait = 20_000)) }
        return true
    }
    override fun onStopJob(params: JobParameters): Boolean { work?.cancel(); return true }
    companion object {
        fun plan(context: Context) {
            context.getSystemService(JobScheduler::class.java).schedule(
                JobInfo.Builder(1, ComponentName(context, LookAgain::class.java)).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setMinimumLatency(15_000).setBackoffCriteria(30_000, JobInfo.BACKOFF_POLICY_LINEAR).build(),
            )
        }
    }
}

class AnswerReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val subject = intent.data?.schemeSpecificPart ?: return
        val parts = (context.applicationContext as PiApp).parts
        val pending = goAsync()
        parts.scope.launch { try { parts.alerts.answer(subject, intent.getStringExtra(Alerts.DIGEST), intent.action == Alerts.YES) } finally { pending?.finish() } }
    }
}
