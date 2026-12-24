package com.ryderdavid.pilauncher.tiles

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import com.ryderdavid.pilauncher.PiApp
import com.ryderdavid.pilauncher.pi.Answer
import com.ryderdavid.pilauncher.pi.Contact
import com.ryderdavid.pilauncher.pi.Mac
import com.ryderdavid.pilauncher.pi.wire
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.encodeToJsonElement

/** Fetches Pi's drafts from the Mac, tries them on this phone and says what came of it. */
class Checks(private val scope: CoroutineScope, private val mac: Mac, private val check: suspend (Draft) -> Checked) {
    @Serializable private data class Page(val drafts: List<Draft> = emptyList(), /** Pi is at work, so another may come soon. */ val more: Boolean = false)
    private val one = Mutex()
    /** Tried, but the Mac hasn't heard of it yet. */
    private var untold: Pair<String, Checked>? = null

    /** Null when the Mac couldn't be asked, and otherwise whether another draft may come soon. */
    private suspend fun look(hold: Int): Boolean? = one.withLock {
        val page = (mac.reach("GET", "/v1/tiles/checks?wait=$hold") as? Answer.Ok)?.readOrNull<Page>() ?: return null
        for (draft in page.drafts) {
            val checked = untold?.takeIf { it.first == draft.id }?.second ?: withTimeoutOrNull(LONGEST) { check(draft) } ?: Checked(errors = listOf("It took this phone more than ${LONGEST / 1000} seconds to try it."))
            untold = draft.id to checked
            // Refused means that there is a newer one by now.
            if (mac.reach("POST", "/v1/tiles/checks/${draft.id}", wire.encodeToJsonElement(checked) as JsonObject) is Answer.Unreachable) return null
            untold = null
        }
        page.more
    }

    private var following: Job? = null
    private val kick = Channel<Unit>(Channel.CONFLATED)
    /** The owner has just asked for a tile, so drafts will come. */
    fun expect() { kick.trySend(Unit) }

    /** While the app is in front. A line stays open only while Pi is making something. */
    fun follow() {
        if (following?.isActive == true) return
        following = scope.launch {
            mac.now.map { it.contact == Contact.Good }.distinctUntilChanged().collectLatest { good ->
                var hold = 0; var failed = 0
                while (good) {
                    val more = look(hold)
                    if (more == null) { hold = 0; delay(2_000L * minOf(++failed, 15)); continue }
                    failed = 0; hold = HOLD
                    if (!more) { kick.receive(); hold = 5 }
                }
            }
        }
    }
    fun rest() { following?.cancel(); following = null }

    /** For a push with the app closed. It stays as long as Pi goes on, so that corrections need no push of their own. False to try again later. */
    suspend fun away(): Boolean {
        var hold = 0
        while (true) { if (look(hold) ?: return mac.paired == null) hold = HOLD else return true }
    }
    private companion object { const val HOLD = 45; const val LONGEST = 40_000L }
}

/** Android lets this one start at once and run for a few minutes, also when the app is closed. */
class CheckJob : JobService() {
    private var work: Job? = null
    override fun onStartJob(params: JobParameters): Boolean {
        val parts = (application as PiApp).parts
        work = parts.scope.launch { jobFinished(params, !parts.checks.away()) }
        return true
    }
    /** Each request finds its own way. */
    override fun onNetworkChanged(params: JobParameters) = Unit
    override fun onStopJob(params: JobParameters): Boolean { work?.cancel(); return true }
    companion object {
        fun plan(context: Context) {
            val jobs = context.getSystemService(JobScheduler::class.java)
            fun job(now: Boolean) = JobInfo.Builder(2, ComponentName(context, CheckJob::class.java)).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).apply { if (now) setExpedited(true) else setBackoffCriteria(30_000, JobInfo.BACKOFF_POLICY_LINEAR) }.build()
            // Android allows only so many urgent ones a day.
            if (runCatching { jobs.schedule(job(true)) }.getOrNull() != JobScheduler.RESULT_SUCCESS) jobs.schedule(job(false))
        }
    }
}
