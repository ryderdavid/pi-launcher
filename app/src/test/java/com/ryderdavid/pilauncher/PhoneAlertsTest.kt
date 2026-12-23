package com.ryderdavid.pilauncher

import android.app.Notification
import android.app.NotificationManager
import android.app.job.JobScheduler
import androidx.test.core.app.ApplicationProvider
import com.ryderdavid.pilauncher.FakeMac.Companion.item
import com.ryderdavid.pilauncher.FakeMac.Companion.needs
import com.ryderdavid.pilauncher.alerts.Alerts
import com.ryderdavid.pilauncher.alerts.AnswerReceiver
import com.ryderdavid.pilauncher.alerts.LookAgain
import com.ryderdavid.pilauncher.alerts.lookAfterPush
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

fun CoroutineScope.launchNow(work: suspend () -> Unit): Job = launch { work() }

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = PiApp::class)
class PhoneAlertsTest {
    private val app get() = RuntimeEnvironment.getApplication() as PiApp
    private val mac = FakeMac()
    private val parts get() = app.parts
    private val shade get() = app.getSystemService(NotificationManager::class.java)

    @Before fun connect() { app.makeParts = { fakeParts(it, mac) } }
    @After fun close() = mac.close()

    private fun push(loud: Boolean = true): Boolean {
        var heard: Boolean? = null
        parts.scope.launchNow { heard = lookAfterPush(parts, loud) }
        until("the push to be dealt with", 15_000) { heard != null }
        return heard!!
    }
    private fun shown(tag: String): Notification? = shade.activeNotifications.firstOrNull { it.tag == tag }?.notification
    private val Notification.title get() = extras.getCharSequence(Notification.EXTRA_TITLE).toString()
    private val Notification.text get() = extras.getCharSequence(Notification.EXTRA_TEXT).toString()
    private fun tap(action: Notification.Action) = AnswerReceiver().onReceive(app, shadowOf(action.actionIntent).savedIntent)

    @Test fun `Approve from the notification`() {
        mac.put(needs("a", item("i1", "Thursday works.")))
        push()
        val alert = shown("card:a")!!
        assertEquals("Send this reply to Priya?" to "Thursday works.", alert.title to alert.text)
        assertEquals(listOf("Send", "Not now"), alert.actions.map { it.title.toString() })
        assertTrue("not from a locked phone", alert.actions.all { it.isAuthenticationRequired })
        assertEquals("Something needs you", alert.publicVersion.title)
        tap(alert.actions[0])
        tap(alert.actions[0])
        until("the outcome") { shown("card:a")?.text == "Done" }
        assertEquals(1, mac.decisions().size)
        assertEquals("done", mac.card("card:a").items[0].status)
    }

    @Test fun `a warning is told, and is reason enough to open it first`() {
        mac.put(needs("a", item("i1", "Thursday works.").copy(warn = listOf("You have never written to this address."))))
        push()
        val alert = shown("card:a")!!
        assertTrue(alert.text.startsWith("You have never written to this address."))
        assertNull(alert.actions)
    }

    @Test fun `long and fingerprint cards are opened first`() {
        mac.put(needs("a", item("i1", "x".repeat(400))))
        mac.put(needs("b", item("i2", "Front door", level = "fingerprint")))
        push()
        assertNull(shown("card:a")!!.actions)
        assertNull(shown("card:b")!!.actions)
        assertEquals("card:b", shadowOf(shown("card:b")!!.contentIntent).savedIntent.data!!.schemeSpecificPart)
    }

    @Test fun `Mac out of reach`() {
        mac.put(needs("a", item("i1", "Thursday works.")))
        mac.offline = true
        assertTrue(!push())
        assertEquals("Something needs you", shown(Alerts.PLAIN)!!.title)
        assertNull(shown("card:a"))
        LookAgain.plan(app)
        assertEquals(1, app.getSystemService(JobScheduler::class.java).allPendingJobs.size)
        mac.offline = false
        push(loud = false)
        assertNull(shown(Alerts.PLAIN))
        assertEquals("Thursday works.", shown("card:a")!!.text)
    }

    @Test fun `Answered elsewhere`() {
        mac.put(needs("a", item("i1", "Thursday works.")))
        mac.put(needs("b", item("i2", "Lunch?", title = "Send this to Sam?")))
        push()
        assertEquals(setOf("card:a", "card:b"), shade.activeNotifications.map { it.tag }.toSet())
        // In this app:
        parts.scope.launchNow { parts.mac.approve(parts.mac.now.value.needs.first { it.subject == "card:a" }, com.ryderdavid.pilauncher.pi.Choice(listOf("i1"))) }
        until("the first to go") { shown("card:a") == null }
        // On another phone:
        mac.remove("card:b")
        push(loud = false)
        assertNull(shown("card:b"))
    }

    @Test fun `a swiped alert stays away, also after a restart`() {
        mac.put(needs("a", item("i1", "Thursday works.")))
        push()
        shade.cancel("card:a", Alerts.CARD)
        push()
        assertNull(shown("card:a"))
        val again = fakeParts(app, mac)
        again.mac.follow()
        until("the feed") { again.mac.now.value.seen != null }
        assertNull(shown("card:a"))
    }

    @Test fun `a card that comes while the owner turns away still tells them`() {
        parts.alerts.watching = true
        mac.put(needs("a", item("i1", "Thursday works.")))
        push()
        assertNull("it is on the screen", shown("card:a"))
        parts.alerts.watching = false
        assertEquals("Thursday works.", shown("card:a")!!.text)
        // One that was on the screen for a while has been seen.
        parts.alerts.watching = true
        mac.put(needs("b", item("i2", "Lunch?")))
        push()
        org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofSeconds(4))
        parts.alerts.watching = false
        assertNull(shown("card:b"))
    }

    @Test fun `Quiet hours`() {
        mac.put(needs("a", item("i1", "Thursday works."), alert = "held"))
        push()
        assertEquals("it waits on Now", listOf("card:a"), parts.mac.now.value.needs.map { it.subject })
        assertEquals("without a sound", 0, shade.activeNotifications.size)
        mac.put(needs("a", item("i1", "Thursday works.")))
        push()
        assertEquals("Thursday works.", shown("card:a")!!.text)
    }
}
