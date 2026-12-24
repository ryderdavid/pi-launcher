package com.ryderdavid.pilauncher

import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import com.ryderdavid.pilauncher.shade.Playing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Android's own notification listener and media sessions, with the chat and the player of the test app. */
class PhoneFeedsTest {
    private val run = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(run)
    private val parts get() = (run.targetContext.applicationContext as PiApp).parts
    private fun shell(line: String) = device.executeShellCommand(line)
    private fun say(vararg extras: String) = shell("am broadcast -n $FIXTURE/.Say ${extras.joinToString(" ")}")
    private fun until(what: String, check: () -> Boolean) { val end = System.currentTimeMillis() + 15_000; while (!check()) { check(System.currentTimeMillis() < end) { "Waited too long for $what: ${parts.shade.notes.value.map { it.title to it.text }}" }; Thread.sleep(100) } }
    private fun access(on: Boolean) = shell("cmd notification ${if (on) "allow_listener" else "disallow_listener"} ${parts.shade.component.flattenToString()}")

    @Before fun ready() {
        shell("pm install -r /data/local/tmp/pi-fixture.apk"); shell("pm grant $FIXTURE android.permission.POST_NOTIFICATIONS")
        access(true); run.runOnMainSync { parts.shade.look() }; until("Android to connect us") { parts.shade.connected.value != null }
    }
    @After fun clean() { shell("am broadcast -n $FIXTURE/.Play --ez stop true"); shell("pm uninstall $FIXTURE"); access(false) }

    @Test fun `Answer from a tile`() {
        say("--es chat Mom", "--es who Mom", "--es text Dinner")
        until("the message") { parts.shade.notes.value.any { it.raw?.lines?.lastOrNull()?.text == "Dinner" } }
        val chat = parts.around.chats.list().single { it.name == "Mom" }
        assertEquals(listOf("Zebra test", "Dinner", true), listOf(chat.app, chat.messages.last().text, chat.canReply))
        assertTrue(parts.shade.connected.value!!.reply(chat.note!!, "On my way"))
        // The chat app got the words and shows them as the owner's own.
        until("the answer in the chat") { parts.around.chats.list().single { it.name == "Mom" }.messages.last().let { it.text == "heard: On my way" && it.outgoing } }
        say("--es chat Mom", "--ez clear true")
        until("it to be read") { parts.shade.notes.value.none { it.app == "Zebra test" } }
        assertFalse("and then it is too late", parts.shade.connected.value!!.reply(chat.note!!, "Too late"))
    }

    @Test fun `Clear one app`() {
        say("--es chat Mom", "--es who Mom", "--es text Dinner"); say("--es chat Sam", "--es who Sam", "--es text Ready")
        fun mine() = parts.shade.notes.value.count { it.app == "Zebra test" }
        until("both") { mine() == 2 }
        assertFalse(parts.shade.connected.value!!.clear("No such app")); assertEquals(2, mine())
        assertTrue(parts.shade.connected.value!!.clear("Zebra test")); until("both to go") { mine() == 0 }
    }

    @Test fun `Access is taken away`() {
        assertTrue(parts.shade.allowed.value); access(false)
        until("Android to let us go") { parts.shade.connected.value == null }
        run.runOnMainSync { parts.shade.look() }; assertFalse(parts.shade.allowed.value)
    }

    private fun playing(fits: (Playing) -> Boolean) = runBlocking(Dispatchers.Default) { withTimeout(15_000) { parts.around.player.now.first { it != null && fits(it) }!! } }

    @Test fun `Control the player`() {
        shell("am broadcast -n $FIXTURE/.Play")
        val first = playing { it.playing }
        assertEquals(listOf("Night Drive", "The Lanterns", "Zebra test", 200.0), listOf(first.title, first.artist, first.app, first.length))
        playing { it.position!! > first.position!! } // It moves on by itself.
        assertTrue(parts.around.player.act("toggle", null)); assertEquals(10.0, playing { !it.playing }.position!!, 0.0)
        assertTrue(parts.around.player.act("seek", 90.0)); playing { it.playing && it.position!! in 90.0..95.0 }
    }
    private companion object { const val FIXTURE = "com.ryderdavid.pilauncher.fixture" }
}
