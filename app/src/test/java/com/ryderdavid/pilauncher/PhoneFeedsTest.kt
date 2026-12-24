package com.ryderdavid.pilauncher

import android.content.Intent
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.ryderdavid.pilauncher.shade.ChatKeeper
import com.ryderdavid.pilauncher.shade.Codes
import com.ryderdavid.pilauncher.shade.Hands
import com.ryderdavid.pilauncher.shade.MessageStore
import com.ryderdavid.pilauncher.shade.Note
import com.ryderdavid.pilauncher.shade.Player
import com.ryderdavid.pilauncher.shade.Playing
import com.ryderdavid.pilauncher.shade.RawLine
import com.ryderdavid.pilauncher.shade.RawNotification
import com.ryderdavid.pilauncher.tiles.Checker
import com.ryderdavid.pilauncher.tiles.Draft
import com.ryderdavid.pilauncher.tiles.Looks
import com.ryderdavid.pilauncher.widgets.Size
import com.ryderdavid.pilauncher.widgets.TilePlace
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

class FakePlayer(first: Playing? = null) : Player {
    override val now = MutableStateFlow(first)
    val did = java.util.concurrent.CopyOnWriteArrayList<Pair<String, Double?>>()
    override fun art(address: String): ImageBitmap? = ImageBitmap(8, 8).takeIf { address == now.value?.art }
    override fun act(word: String, amount: Double?): Boolean { if (now.value == null) return false; did += word to amount; if (word == "toggle") now.value = now.value!!.let { it.copy(playing = !it.playing) }; return true }
}
class FakeHands : Hands {
    val did = java.util.concurrent.CopyOnWriteArrayList<String>()
    @Volatile var works = true
    override fun open(key: String) = works.also { did += "open $key" }
    override fun dismiss(key: String) = works.also { did += "dismiss $key" }
    override fun clear(app: String?) = works.also { did += "clear ${app ?: "all"}" }
    override fun press(key: String, button: Int) = works.also { did += "press $key $button" }
    override fun reply(key: String, words: String) = works.also { did += "reply $key $words" }
}

/** What tiles do with what is on the phone, through the real screens. All of it is invented. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = PiApp::class, qualifiers = "w444dp-h957dp-port-450dpi")
class PhoneFeedsTest {
    @get:Rule val rule = createComposeRule()
    private val app get() = RuntimeEnvironment.getApplication() as PiApp
    private val mac = FakeMac()
    private val player = FakePlayer()
    private val hands = FakeHands()
    private val apps = FakeApps(listOf("Messages", "Maps"))
    private val shade get() = app.parts.shade

    @Before fun connect() { app.makeParts = { fakeParts(it, mac, apps = apps, player = player) } }
    @After fun close() = mac.close()

    private fun shown(text: String) = rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()
    private fun see(text: String) = until("\"$text\"") { rule.waitForIdle(); shown(text) }
    private fun gone(text: String) = until("\"$text\" to go") { rule.waitForIdle(); !shown(text) }
    private fun tap(text: String) { rule.onAllNodes(hasText(text) and hasClickAction()).onFirst().performScrollTo().performClick(); rule.waitForIdle() }
    private fun keep(name: String, body: String) = app.parts.tiles.keep(name, "tile \"$name\" {\n$body\n}").also { app.parts.widgets.add(TilePlace(it.id, it.name), Size.Large) }
    private fun start(vararg tiles: Pair<String, String>, allowed: Boolean = true) {
        tiles.forEach { (name, body) -> keep(name, body) }
        Robolectric.buildActivity(MainActivity::class.java, Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)).setup()
        if (allowed) allow()
        see("Ask or open anything"); rule.onAllNodesWithText("Widgets").onFirst().performClick(); rule.waitForIdle()
    }
    private fun allow(vararg notes: Note) { shadowOf(app.getSystemService(android.app.NotificationManager::class.java)).setNotificationListenerAccessGranted(shade.component, true); shade.connected(hands, notes.toList()) }
    private fun chat(who: String, vararg lines: String, at: Long = System.currentTimeMillis(), canReply: Boolean = true, key: String = "k-$who") = Note(key, "com.example.messages", "Messages", who, lines.last(), at, canReply = canReply, buttons = listOf("Mark as read"),
        raw = RawNotification("com.example.messages", 0, key, "Messages", "s-$who", who, lines.last(), null, false, at, lines.mapIndexed { i, text -> RawLine(text, at - (lines.size - i) * 1000L, who, false) }, false))
    private val store get() = MessageStore(app)
    private val chats = "source c = pi.chats\nColumn { Text { text: \"\${len(c.chats)} chats\" }\nfor x in c.chats key x.id { Text { text: \"\${x.name}: \${x.text}\" } }\nInput { placeholder: \"Answer\"; clear: true; onSubmit: reply(c.chats[0].id, value) } }"

    @Test fun `First tile about messages`() {
        start("Chats" to chats, allowed = false)
        see("Allow notification access"); tap("Allow notification access")
        val to = shadowOf(app).nextStartedActivity
        assertEquals(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS, to.action)
        assertTrue(to.getStringExtra(android.provider.Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME)!!.endsWith(".shade.Listener"))
        allow(chat("Mom", "Dinner at 7?")); see("Mom: Dinner at 7?"); gone("Allow notification access")
    }

    @Test fun `Access is taken away`() {
        start("Chats" to chats, "Other" to "Text { text: \"still here\" }"); shade.posted(chat("Mom", "Dinner at 7?")); see("Mom: Dinner")
        shadowOf(app.getSystemService(android.app.NotificationManager::class.java)).setNotificationListenerAccessGranted(shade.component, false); shade.look()
        see("Allow notification access"); gone("Mom: Dinner"); see("still here")
    }

    private val playing = Playing(true, "Night Drive", "The Lanterns", "Roads", "Tunes", "com.example.tunes", null, 61.0, 200.0, true, 1.0)
    private val media = "source m = pi.media\nColumn { Text { text: !m.allowed ? \"no access\" : !m.there ? \"silence\" : \"\${m.title} at \${fmtDuration(m.position)}\" }\nButton { text: m.playing ? \"Pause\" : \"Play\"; onTap: media(\"toggle\") }\nButton { text: \"Next\"; onTap: media(\"next\") }\nButton { text: \"Middle\"; onTap: media(\"seek\", m.length / 2) } }"

    @Test fun `Something plays`() {
        player.now.value = playing; start("Tunes" to media)
        see("Night Drive at 1m 1s"); player.now.value = playing.copy(position = 62.0); see("Night Drive at 1m 2s")
        player.now.value = playing.copy(title = "Next Song", position = 0.0); see("Next Song at 0s")
    }

    @Test fun `Control the player`() {
        player.now.value = playing; start("Tunes" to media)
        see("Pause"); tap("Pause"); see("Play"); tap("Next"); tap("Middle")
        until("all three") { rule.waitForIdle(); player.did.size == 3 }
        assertEquals(listOf("toggle" to null, "next" to null, "seek" to 100.0), player.did.toList())
    }

    @Test fun `Nothing plays`() { start("Tunes" to media); see("silence"); tap("Next"); see("Nothing is playing.") }

    private val notes = "source n = pi.notifications\nColumn { Text { text: \"\${len(n.items)} waiting\" }\nfor x in n.items key x.key { Column { Button { text: \"\${x.title}: \${x.hidden ? \"hidden\" : x.text}\"; onTap: notification(\"open\", x.key) }\nButton { text: \"Clear \${x.title}\"; onTap: notification(\"dismiss\", x.key) }\nfor b, i in x.buttons { Button { text: b; onTap: notification(\"press\", x.key, i) } } } } }"

    @Test fun `A notification comes and goes`() {
        start("Shade" to notes); see("0 waiting")
        shade.posted(Note("a", "p", "Post", "Parcel", "Two stops away", 5)); see("Parcel: Two stops away")
        shade.posted(Note("a", "p", "Post", "Parcel", "At your door", 6)); see("Parcel: At your door"); see("1 waiting")
        shade.posted(Note("b", "p", "Bank", "Bank", null, 7, hidden = true)); see("Bank: hidden")
        shade.removed("a"); see("1 waiting"); gone("Parcel")
    }

    @Test fun `Act on a notification`() {
        start("Shade" to notes); shade.posted(Note("a", "p", "Post", "Parcel", "Two stops away", 5, buttons = listOf("Track", "Later")))
        see("Track"); tap("Later"); tap("Clear Parcel"); tap("Parcel: Two stops away")
        until("all three") { rule.waitForIdle(); hands.did.size == 3 }
        assertEquals(listOf("press a 1", "dismiss a", "open a"), hands.did.toList())
        hands.works = false; tap("Track"); see("This notification is gone.")
    }

    private val clearing = "source n = pi.notifications\nColumn { Button { text: \"Clear all\"; onTap: notification(\"clear\") }\nButton { text: \"Clear first\"; onTap: notification(\"clear\", n.items[0].app) }\nText { text: \"\${len(n.items)} waiting\" } }"
    @Test fun `Clear all`() {
        start("Shade" to clearing); see("0 waiting"); tap("Clear all"); until("it") { rule.waitForIdle(); hands.did.toList() == listOf("clear all") }
        hands.works = false; tap("Clear all"); see("There is nothing to clear.")
    }
    @Test fun `Clear one app`() { start("Shade" to clearing); shade.posted(Note("a", "p", "Post", "Parcel", "Two stops away", 5)); see("1 waiting"); tap("Clear first"); until("it") { rule.waitForIdle(); hands.did.toList() == listOf("clear Post") } }
    @Test fun `Clear an unknown app`() { start("Shade" to clearing); see("0 waiting"); tap("Clear first"); see("Nothing was cleared"); assertTrue(hands.did.isEmpty()) }

    @Test fun `Read in the chat app`() {
        start("Chats" to chats); shade.posted(chat("Mom", "Hi", "Dinner at 7?")); see("Mom: Dinner at 7?")
        until("it to be written down") { store.count() == 2 }
        shade.removed("k-Mom"); passTime(1_000); see("Mom: Dinner at 7?")
        shade.posted(chat("Sam", "Ready?", at = System.currentTimeMillis() + 5_000)); see("Sam: Ready?"); see("2 chats")
    }

    private fun answer(words: String) { rule.onAllNodes(hasSetTextAction()).onFirst().performScrollTo().performTextInput(words); rule.waitForIdle(); rule.onAllNodes(hasContentDescription("Send")).onFirst().performClick(); rule.waitForIdle() }

    @Test fun `Answer from a tile`() {
        start("Chats" to chats); shade.posted(chat("Mom", "Dinner at 7?")); see("Mom: Dinner")
        answer("On my way")
        until("the answer in the chat's own app") { rule.waitForIdle(); hands.did.toList() == listOf("reply k-Mom On my way") }
        see("Sent to Mom: \"On my way\""); see("Mom: On my way")
        assertEquals("", rule.onAllNodes(hasSetTextAction()).onFirst().fetchSemanticsNode().config[SemanticsProperties.EditableText].text)
    }

    @Test fun `Too late to answer`() {
        start("Chats" to chats); shade.posted(chat("Mom", "Dinner at 7?")); see("Mom: Dinner"); until("kept") { store.count() == 1 }
        shade.removed("k-Mom"); passTime(500); answer("On my way")
        see("Nothing was sent: Mom can only be answered while its notification shows."); assertTrue(hands.did.isEmpty())
        assertEquals("the words stay", "On my way", rule.onAllNodes(hasSetTextAction()).onFirst().fetchSemanticsNode().config[SemanticsProperties.EditableText].text)
        rule.onAllNodesWithText("Open Messages").onFirst().performClick(); until("the app") { apps.opened == listOf("Messages") }
    }

    @Test fun `Sign-in code`() {
        assertTrue(Codes.isCode("Your verification code is 482913")); assertFalse(Codes.isCode("The gate code changed, ask Sam. See you at 1930"))
        start("Chats" to chats); shade.posted(chat("Bank", "Your verification code is 482913")); shade.posted(chat("Mom", "Dinner at 7?"))
        see("Mom: Dinner"); see("1 chats"); assertFalse(shown("482913"))
        until("kept") { store.count() >= 1 }; assertEquals(1, store.count())
    }

    @Test fun `The last tile about chats goes`() {
        start("Chats" to chats, "More" to chats); shade.posted(chat("Mom", "Dinner at 7?")); until("kept") { store.count() == 1 }
        val (one, two) = app.parts.widgets.all.value.map { it.key }
        app.parts.widgets.remove(one); until("one to go for good", 60_000) { passTime(5_000); app.parts.tiles.all.value.size == 1 }; passTime(1_000)
        assertEquals("the other still shows them", 1, store.count())
        app.parts.widgets.remove(two); until("nothing to be kept", 60_000) { passTime(5_000); store.count() == 0 }
        // And without such a tile nothing is written down in the first place.
        shade.posted(chat("Sam", "Ready?")); passTime(1_000); assertEquals(0, store.count())
    }

    private fun check(body: String, servers: List<String> = emptyList()) = finish("the check") { Checker(TestStage(), app.parts.tiles.feeds) { Looks(352, false, 1f) }.check(Draft("d", "large", "tile \"t\" {\nsays: \"x\"\n$body\n}", servers = servers)) }

    @Test fun `nobody plays, and that is known at once`() {
        app.parts; allow()
        val from = System.currentTimeMillis(); val seen = check("source m = pi.media\nText { text: m.there ? m.title : \"silence\" }")
        assertTrue("${System.currentTimeMillis() - from}", System.currentTimeMillis() - from < 12_000); assertEquals(emptyList<String>(), seen.errors)
    }

    @Test fun `a server that would get messages isn't asked`() {
        val web = FakeWeb(); web.pages["https://a.test/"] = { "bonjour" }; app.makeParts = { fakeParts(it, mac, player = player, web = web.client) }
        app.parts; allow(chat("Mom", "Dinner at 7?"))
        val body = "source c = pi.chats\nsource t = http(\"https://a.test/?q=\${enc(c.chats[0].text)}\")\nText { text: t.data }"
        assertEquals(listOf("a.test"), check(body).servers); assertTrue(web.asked.isEmpty())
        val seen = check(body, servers = listOf("a.test")); assertTrue(seen.servers.isEmpty() && "bonjour" in seen.samples.getValue("t") && web.asked.isNotEmpty())
    }
}
