package com.ryderdavid.pilauncher

import android.Manifest
import android.content.Intent
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import com.ryderdavid.pilauncher.FakeMac.Companion.item
import com.ryderdavid.pilauncher.FakeMac.Companion.needs
import com.ryderdavid.pilauncher.ask.Command
import com.ryderdavid.pilauncher.voice.Meant
import com.ryderdavid.pilauncher.voice.Phase
import com.ryderdavid.pilauncher.voice.Talking
import com.ryderdavid.pilauncher.voice.meant
import com.ryderdavid.pilauncher.voice.ownWords
import com.ryderdavid.pilauncher.voice.sentencesOf
import com.ryderdavid.pilauncher.voice.spoken
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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

/** Speaking to Pi and hearing it, through the real screens. Only the microphone and the loudspeaker are made up. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = PiApp::class, qualifiers = "w444dp-h900dp-450dpi")
class VoiceTest {
    @get:Rule val rule = createComposeRule()
    private val app get() = RuntimeEnvironment.getApplication() as PiApp
    private val mac = FakeMac()
    private val ear = FakeEar()
    private val mouth = FakeMouth()
    private val finger = FakeFingerprint()
    private lateinit var home: MainActivity

    @Before fun connect() { app.makeParts = { fakeParts(it, mac, fingerprint = finger, ear = ear, mouth = mouth) } }
    @After fun close() = mac.close()

    private fun start(allowed: Boolean = true) {
        if (allowed) shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO)
        home = Robolectric.buildActivity(MainActivity::class.java, Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)).setup().get()
        see("Ask or open anything")
    }
    private fun shown(text: String) = rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()
    private fun see(text: String) = until("\"$text\"") { shown(text) }
    private fun gone(text: String) = until("\"$text\" to go") { !shown(text) }
    private fun tap(what: String) { rule.onAllNodesWithContentDescription(what)[0].performClick(); rule.waitForIdle() }
    private val talk get() = app.parts.talking.now.value
    private fun phase(phase: Phase) = until("$phase, but it is ${talk?.phase}: ${talk?.say}") { talk?.phase == phase }
    /** The owner waits until Pi is done. */
    private fun answer(text: String) { passTime(1_000); ear.say(text) }
    private fun aloud() = mouth.said.joinToString(" ")
    /** Opens the talking screen from the bar, on a closed phone. */
    private fun talkFromBar() { rule.onNodeWithText("Ask or open anything").performClick(); rule.waitForIdle(); rule.onNode(hasSetTextAction()).performTextInput("talk"); see("Talk with Pi, hands-free"); rule.onNodeWithText("Talk with Pi, hands-free").performClick(); rule.waitForIdle() }
    private val sent get() = mac.asked.filter { it.first == "POST /v1/chats/run" }.map { it.second }
    private fun said(body: JsonObject) = body["messages"]!!.jsonArray.last().jsonObject["content"]!!.jsonPrimitive.content
    private fun approved() = mac.decisions().map { d -> d["approve"]!!.jsonArray.map { it.jsonPrimitive.content } }

    // ---- Speech is private and plain ----

    @Test fun `Speak a question`() {
        mac.onSay = { chat, run, text, _ -> mac.started(chat, run, "desk", text); mac.words(chat, "m", "At nine."); mac.finished(chat, run); null }
        start()
        // One tap on the home screen, and it listens.
        tap("Talk")
        until("listening") { ear.on }
        assertTrue("it shows that it listens", rule.onAllNodesWithContentDescription("Stop listening").fetchSemanticsNodes().isNotEmpty())
        see("Listening")
        ear.sofar("When is"); see("When is")
        ear.sofar("When is my first meeting"); see("When is my first meeting")
        assertTrue("nothing is sent by itself", sent.isEmpty())
        ear.say("When is my first meeting on Tuesday")
        until("the end of listening") { !ear.on }
        rule.onNode(hasSetTextAction()).performTextReplacement("When is my first meeting on Thursday?")
        tap("Ask Pi")
        see("At nine.")
        assertEquals(listOf("When is my first meeting on Thursday?"), sent.map(::said))
        // In the conversation it adds to what was typed, and typing ends the listening.
        rule.onNode(hasSetTextAction()).performClick()
        tap("Talk"); until("listening") { ear.on }
        ear.sofar("and after"); see("and after")
        rule.onNode(hasSetTextAction()).performTextReplacement("and after that?")
        assertFalse("the owner took over", ear.on)
        see("and after that?")
    }

    @Test fun `No permission`() {
        mac.onSay = { chat, run, text, _ -> mac.started(chat, run, "desk", text); mac.words(chat, "m", "At nine."); mac.finished(chat, run); null }
        shadowOf(app).denyPermissions(Manifest.permission.RECORD_AUDIO)
        start(allowed = false)
        assertNull("nothing is asked before a tap", shadowOf(home).lastRequestedPermission)
        tap("Talk")
        until("Android's question") { shadowOf(home).lastRequestedPermission != null }
        val asked = shadowOf(home).lastRequestedPermission
        assertEquals(listOf(Manifest.permission.RECORD_AUDIO), asked.requestedPermissions.toList())
        home.onRequestPermissionsResult(asked.requestCode, asked.requestedPermissions, intArrayOf(android.content.pm.PackageManager.PERMISSION_DENIED))
        rule.waitForIdle()
        assertEquals("it never listened", 0, ear.starts)
        rule.onNode(hasSetTextAction()).performTextInput("When is my first meeting?")
        tap("Ask Pi")
        see("At nine.")
        // It says once how to change that, and going on doesn't bring the question back.
        see("Typing works as before")
        tap("Back"); see("Ask or open anything")
        rule.onNodeWithText("Ask or open anything").performClick(); rule.waitForIdle()
        assertTrue("not asked again", shadowOf(home).lastRequestedPermission === asked)
        assertEquals(0, ear.starts)
    }

    @Test fun `Interrupt`() {
        mac.onSay = { chat, run, text, _ -> mac.started(chat, run, "desk", text); mac.words(chat, "m_$run", if (sent.size < 2) "Your review is at nine. Lunch is at twelve. Then you are free until six." else "It is in room four."); mac.finished(chat, run); null }
        start()
        talkFromBar()
        phase(Phase.Listening)
        mouth.slow = true
        ear.say("What does my day look like")
        until("Pi to speak") { mouth.speaking == "Your review is at nine." }
        // The microphone hears Pi too, and that is no reason to stop.
        ear.sofar("Your review is"); ear.sofar("Your review is at nine")
        assertEquals("Your review is at nine.", mouth.speaking)
        mouth.finish()
        until("the next sentence") { mouth.speaking == "Lunch is at twelve." }
        ear.sofar("Lunch is at twelve where is"); rule.waitForIdle()
        assertNull("it stops in the middle of a sentence", mouth.speaking)
        until("the owner's words, but they are ${talk?.heard}") { talk?.heard == "where is" }
        assertTrue("it still listens", ear.on)
        ear.say("Lunch is at twelve where is the review")
        until("the answer to that") { mouth.speaking == "It is in room four." }
        assertEquals(listOf("What does my day look like", "where is the review"), sent.map(::said))
        assertFalse("the rest of the first answer isn't said over it", "Then you are free until six." in mouth.begun)
    }

    // ---- A spoken yes is limited ----

    @Test fun `Unclear answer`() {
        mac.put(needs("a", item("i1", "Wednesday works for me.").copy(warn = listOf("priya@example.com is new to you"))))
        start(); see("Send this reply to Priya?")
        talkFromBar()
        until("the question") { talk?.phase == Phase.Asking && "Shall I?" in mouth.said }
        assertTrue("all of the real action was read: ${aloud()}", "Wednesday works for me." in aloud() && "Careful: priya@example.com is new to you." in aloud())
        answer("hmm I guess so maybe")
        until("one more question") { mouth.said.any { "I didn't quite get that." in it } && talk?.phase == Phase.Asking }
        passTime(6_000)
        assertTrue("nothing is done", mac.decisions().isEmpty())
        answer("well it depends on the weather")
        until("it is left alone") { mouth.said.any { "It still waits for you on Now." in it } }
        passTime(6_000)
        assertTrue(mac.decisions().isEmpty())
        rule.onNodeWithContentDescription("Stop talking").performClick()
        see("Send this reply to Priya?")
        // A yes that is clear does it.
        talkFromBar()
        until("the question again") { talk?.phase == Phase.Asking }
        answer("Yes, please.")
        until("the decision") { mac.decisions().size == 1 }
        assertEquals(listOf(listOf("i1")), approved())
    }

    @Test fun `Spoken unlock`() {
        mac.put(needs("a", item("i1", "Front door, at the hall", "house.unlock", "Unlock the front door?", "Unlock", "fingerprint"), role = "keeper"))
        finger.answer = null
        start(); see("Unlock the front door?")
        talkFromBar()
        until("the question") { talk?.phase == Phase.Asking && mouth.said.any { "It needs your finger." in it } }
        assertTrue(finger.signed.isEmpty())
        answer("Yes unlock it")
        until("Android's fingerprint window") { finger.signed.size == 1 }
        until("it says so") { mouth.said.any { "Without your finger nothing happens." in it } }
        passTime(6_000)
        assertTrue("a voice alone opens nothing", mac.decisions().isEmpty())
        rule.onNodeWithContentDescription("Stop talking").performClick(); see("Unlock the front door?")
        finger.answer = "signed"
        talkFromBar()
        until("the question again") { talk?.phase == Phase.Asking }
        answer("yes")
        until("the decision") { mac.decisions().size == 1 }
        assertEquals("signed", mac.decisions()[0]["proof"]!!.jsonObject["signature"]!!.jsonPrimitive.content)
    }

    @Test fun `a yes before the end of reading counts for nothing`() {
        mac.put(needs("a", item("i1", "Wednesday works. I will bring the contract.")))
        start(); see("Send this reply to Priya?")
        mouth.slow = true
        talkFromBar()
        until("the intro") { mouth.speaking != null }
        mouth.finish()
        until("the action") { mouth.speaking == "Send this reply to Priya?" }
        ear.say("yes")
        until("it says why") { mouth.speaking == "Let me read all of it first." }
        assertTrue(mac.decisions().isEmpty())
        repeat(4) { mouth.finish(); rule.waitForIdle() }
        until("the question") { mouth.speaking == "Shall I?" }
        // Even now, the loudspeaker itself may have sounded like a yes.
        ear.say("yes")
        until("one more time") { mouth.speaking == "Say that once more?" }
        passTime(6_000)
        assertTrue("a yes over Pi's own voice does nothing", mac.decisions().isEmpty())
        mouth.finish(); passTime(1_000)
        ear.say("yes")
        until("the decision") { mac.decisions().size == 1 }
    }

    /** The height of a line of this text as it is drawn, in dp. */
    private fun lineOf(text: String): Float {
        val laidOut = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
        rule.onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult].action!!(laidOut)
        return laidOut.single().run { getLineBottom(0) - getLineTop(0) } / app.resources.displayMetrics.density
    }
    @Test fun `it can be read from across the room`() {
        mac.put(needs("a", item("i1", "Wednesday works.")))
        start(); see("Send this reply to Priya?")
        talkFromBar(); phase(Phase.Asking)
        mapOf("Yes" to 34, "No" to 20, "Say again" to 18, "Send this reply to Priya?" to 34).forEach { (text, least) -> assertTrue("$text is ${lineOf(text)} high", lineOf(text) >= least) }
    }

    @Test fun `a second tap doesn't answer the next question`() {
        mac.put(needs("a", item("i1", "One.", title = "Send the first?"))); mac.put(needs("b", item("i2", "Two.", title = "Send the second?")))
        start(); see("needs you")
        talkFromBar()
        phase(Phase.Asking); passTime(1_000)
        val first = talk!!.say
        rule.onNodeWithText("Yes").performClick()
        until("the next one") { talk?.phase == Phase.Asking && talk?.say != first }
        app.parts.talking.yes()
        passTime(6_000)
        assertEquals(1, mac.decisions().size)
        passTime(1_000)
        rule.onNodeWithText("Yes").performClick()
        until("both") { mac.decisions().size == 2 }
    }

    @Test fun `without sound the buttons still work and a voice can't say yes`() {
        mac.put(needs("a", item("i1", "Wednesday works.")))
        mouth.works = false
        start(); see("Send this reply to Priya?")
        talkFromBar()
        until("the question") { talk?.phase == Phase.Asking }
        see(Talking.SILENT)
        ear.say("yes")
        see("tap Yes")
        assertTrue(mac.decisions().isEmpty())
        passTime(1_000)
        rule.onNodeWithText("Yes").performClick()
        until("the decision") { mac.decisions().size == 1 }
    }

    @Test fun `a quiet minute ends the listening`() {
        start(); talkFromBar(); phase(Phase.Listening)
        assertTrue(ear.on)
        passTime(Talking.QUIET + 1_000)
        phase(Phase.Resting)
        assertFalse(ear.on)
        see("Not listening")
        rule.onNodeWithText("Talk").performClick()
        until("listening again") { ear.on }
    }

    @Test fun `talking to pi without the microphone`() {
        shadowOf(app).denyPermissions(Manifest.permission.RECORD_AUDIO)
        mac.put(needs("a", item("i1", "Wednesday works.")))
        start(allowed = false); see("Send this reply to Priya?")
        talkFromBar()
        until("the question") { talk?.phase == Phase.Asking }
        assertNull("it doesn't ask by itself", shadowOf(home).lastRequestedPermission)
        see("Pi can't hear you yet"); see("Let it hear me")
        passTime(1_000)
        rule.onNodeWithText("No").performClick()
        until("the no") { mac.decisions().size == 1 }
        assertEquals(listOf(emptyList<String>()), approved())
    }

    // ---- Words ----

    @Test fun `what counts as a clear yes`() {
        listOf("yes", "Yes, please.", "yeah go ahead", "Okay, do it", "sure", "Yes, thank you").forEach { assertEquals(it, Meant.Yes, meant(it)) }
        assertEquals(Meant.Yes, meant("send it", listOf("Send"))); assertEquals(Meant.Unclear, meant("send it"))
        listOf("", "okay", "maybe", "I guess", "yes but not the second one", "yes no", "I'm not sure", "yes if it's sunny", "yesterday", "the answer is yes for her").forEach { assertEquals(it, Meant.Unclear, meant(it)) }
        listOf("no", "No, thanks", "don't", "don't send it", "not now", "no make it Tuesday").forEach { assertEquals(it, Meant.No, meant(it)) }
        assertEquals(listOf(Meant.Again, Meant.Stop, Meant.Next), listOf("Say that again", "that's all, thanks", "next one").map { meant(it) })
        assertEquals("make it Tuesday", com.ryderdavid.pilauncher.voice.afterNo("No, make it Tuesday")); assertNull(com.ryderdavid.pilauncher.voice.afterNo("no thanks"))
    }
    @Test fun `it tells its own voice from the owner's`() {
        val saying = "Your review at nine is missing a plan. Shall I draft one?"
        assertEquals("", ownWords("review at nine is missing", saying)); assertEquals("", ownWords("shall", saying))
        assertEquals("yes", ownWords("Shall I draft one yes", saying)); assertEquals("yes", ownWords("yes", saying))
        assertEquals("a misheard word between its own is its own", "", ownWords("your review at mine is missing a plan", saying))
        // Heard on a real phone, which had just said "by noon".
        assertEquals("", ownWords("no.", "I'll post the rollback plan by noon.")); assertEquals("", ownWords("by no", "I'll post the rollback plan by noon."))
        assertEquals("no", ownWords("no", saying)); assertEquals("", ownWords("missin", saying)); assertEquals("", ownWords("shell I draught one", saying.replace("draft", "draught")))
        assertEquals("what is the weather", ownWords("what is the weather", saying))
    }
    @Test fun `text is spoken without its marks`() {
        assertEquals("See the notes and example.com now", spoken("See [the notes](https://x.test/a?b=1) and https://www.example.com/long/path **now**"))
        assertEquals(listOf("Two things:", "Milk", "Eggs from Dr. Hill at 9 a.m. sharp."), sentencesOf("Two things:\n- Milk\n- Eggs from Dr. Hill at 9 a.m. sharp.").first)
        assertEquals(listOf("One.") to 5, sentencesOf("One. Tw", open = true))
    }
    @Test fun `words that open the talking and the red screen`() {
        assertEquals(listOf(Command.Talk, Command.Talk, Command.Scope, Command.Scope, Command.Scope), listOf("Talk to me", "hands-free", "telescope", "night vision", "red screen").map { Command.of(it) })
        assertNull(Command.of("talk about the roof")); assertNull(Command.of("telescope reviews"))
    }
}
