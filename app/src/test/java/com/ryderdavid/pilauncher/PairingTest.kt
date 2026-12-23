package com.ryderdavid.pilauncher

import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.ryderdavid.pilauncher.FakeMac.Companion.item
import com.ryderdavid.pilauncher.FakeMac.Companion.needs
import com.ryderdavid.pilauncher.pi.Contact
import com.ryderdavid.pilauncher.pi.proofText
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = PiApp::class, qualifiers = "w444dp-h701dp-450dpi")
class PairingTest {
    @get:Rule val rule = createComposeRule()
    private val app get() = RuntimeEnvironment.getApplication() as PiApp
    private val mac = FakeMac()
    private val links = FakeLinks()
    private val finger = FakeFingerprint()

    @Before fun newPhone() {
        // Android would show its own question here, which nobody answers in this test.
        org.robolectric.Shadows.shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        app.makeParts = { fakeParts(it, mac, links = links, fingerprint = finger) }
    }
    @After fun close() = mac.close()

    private fun start(intent: Intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)) = Robolectric.buildActivity(MainActivity::class.java, intent).setup()
    private fun see(text: String) = until("\"$text\"") { rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }
    private fun connected() = links.link?.let { it.token to it.proof }

    @Test fun `Scan and go`() {
        mac.put(needs("a", item("i1", "Thursday works.")))
        // The phone's own camera opens the link. Nothing is typed.
        start(Intent(Intent.ACTION_VIEW, Uri.parse(mac.link())))
        see("Connect this phone to 127.0.0.1?")
        assertNull("a link alone connects to nothing", links.link)
        rule.onNodeWithText("Connect to this Mac").performClick()
        until("the connection") { connected() == "token-1" to "proof-1" }
        see("Thursday works.")
        assertEquals("public-1", mac.asked.first().second["proofKey"]!!.jsonPrimitive.content)
    }

    @Test fun `Old code`() {
        start()
        see("Connect Pi")
        rule.onNodeWithText("Connect").performClick()
        rule.onNodeWithText("Paste a link instead").performScrollTo().performClick()
        rule.onNode(hasSetTextAction()).performTextInput(mac.link("an-old-code-that-was-used"))
        rule.onNodeWithText("Use this link").performScrollTo().performClick()
        see("Make a new one on your Mac and scan it.")
        rule.onNodeWithText("Scan the code").assertExists()
        assertNull(links.link)
    }

    @Test fun `Phone revoked`() {
        links.link = com.ryderdavid.pilauncher.pi.Link(mac.url, "token-1", "phone-1")
        mac.put(needs("a", item("i1", "Thursday works.")))
        start()
        see("Thursday works.")
        mac.revoked = true
        see("This phone was disconnected")
        assertEquals(Contact.Revoked, app.parts.mac.now.value.contact)
        assertNull("the old token is gone", links.link)
        assertEquals("and so is everything the Mac had told it", 0, app.parts.mac.now.value.entries.size + com.ryderdavid.pilauncher.pi.Store(app).entries().size)
        assertEquals("also after a restart", Contact.Revoked, fakeParts(app, mac, links = links).mac.now.value.contact)
        rule.onNodeWithText("Connect again").performClick()
        see("Scan the code")
    }

    @Test fun `another Mac takes over at once`() {
        links.link = com.ryderdavid.pilauncher.pi.Link(mac.url, "token-1", "phone-1")
        mac.hold = 60_000 // As the real one does: it answers only when there is news.
        mac.put(needs("a", item("i1", "From the first Mac.")))
        val second = FakeMac().apply { feed = "feed-2" }
        try {
            start()
            see("From the first Mac.")
            kotlinx.coroutines.runBlocking { app.parts.mac.pair(second.link()) }
            second.put(needs("b", item("i2", "From the second Mac.")))
            see("From the second Mac.")
            assertEquals("nothing of the first is left", 0, rule.onAllNodesWithText("From the first Mac.").fetchSemanticsNodes().size)
        } finally { second.close() }
    }

    @Test fun `Good fingerprint`() {
        links.link = com.ryderdavid.pilauncher.pi.Link(mac.url, "token-1", "phone-1", "proof-1")
        mac.put(needs("a", item("i1", "Front door", "door.unlock", "Unlock the front door", "Unlock", "fingerprint")))
        start()
        see("Unlock the front door")
        rule.onNodeWithText("Unlock").performClick()
        until("the decision") { mac.decisions().size == 1 }
        assertEquals(listOf(proofText("digest-a", listOf("i1"))), finger.signed)
        assertEquals("signed" to "phone-1", mac.decisions()[0]["proof"]!!.jsonObject.let { it["signature"]!!.jsonPrimitive.content to it["phone"]!!.jsonPrimitive.content })
    }

    @Test fun `Fingerprint cancelled`() {
        links.link = com.ryderdavid.pilauncher.pi.Link(mac.url, "token-1", "phone-1", "proof-1")
        finger.answer = null
        mac.put(needs("a", item("i1", "Front door", "door.unlock", "Unlock the front door", "Unlock", "fingerprint")))
        start()
        see("Unlock the front door")
        rule.onNodeWithText("Unlock").performClick()
        passTime(2_000)
        assertEquals(1, finger.signed.size)
        assertEquals("nothing is sent", 0, mac.asked.size)
        rule.onNodeWithText("Unlock").assertExists()
    }

    @Test fun `a phone without a fingerprint says what to do`() {
        links.link = com.ryderdavid.pilauncher.pi.Link(mac.url, "token-1", "phone-1", null)
        finger.hasKey = false
        mac.put(needs("a", item("i1", "Front door", "door.unlock", "Unlock the front door", "Unlock", "fingerprint")))
        start()
        see("Unlock the front door")
        rule.onNodeWithText("Unlock").performClick()
        see("Add your fingerprint in Android's settings")
        assertEquals(0, mac.asked.size)
    }

    @Test fun `only safe addresses are used`() {
        start()
        until("an answer") { (kotlinx.coroutines.runBlocking { app.parts.mac.pair("pilauncher://pair?u=http%3A%2F%2Fevil.example&c=x") } as com.ryderdavid.pilauncher.pi.Pairing.Failed).why.contains("isn't safe") }
        until("an answer") { (kotlinx.coroutines.runBlocking { app.parts.mac.pair("https://example.com") } as com.ryderdavid.pilauncher.pi.Pairing.Failed).why.contains("isn't a code") }
        for (odd in listOf("pilauncher:x", "mailto:a@b.example", "pilauncher://pair?u=https%3A%2F%2F&c=x", "pilauncher://pair?u=https%3A%2F%2Fa%20b&c=x", "", "\u0000"))
            until("an answer") { kotlinx.coroutines.runBlocking { app.parts.mac.pair(odd) } is com.ryderdavid.pilauncher.pi.Pairing.Failed }
        // Any app may send the phone such a link.
        for (odd in listOf("pilauncher:x", "pilauncher://elsewhere?u=x")) { start(Intent(Intent.ACTION_VIEW, Uri.parse(odd))); see("Connect Pi") }
    }
}
