package com.ryderdavid.pilauncher

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.LinkAnnotation
import com.ryderdavid.pilauncher.apps.Search
import com.ryderdavid.pilauncher.ask.Command
import com.ryderdavid.pilauncher.ask.Compare
import com.ryderdavid.pilauncher.ask.Likely
import com.ryderdavid.pilauncher.ask.Piece
import com.ryderdavid.pilauncher.ask.amount
import com.ryderdavid.pilauncher.ask.inline
import com.ryderdavid.pilauncher.ask.likely
import com.ryderdavid.pilauncher.ask.pieces
import com.ryderdavid.pilauncher.ask.shapeOf
import com.ryderdavid.pilauncher.ask.summary
import com.ryderdavid.pilauncher.ask.wanted
import com.ryderdavid.pilauncher.pi.Part
import com.ryderdavid.pilauncher.pi.Talk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What words mean to the bar, and how an answer is taken apart. */
class WordsTest {
    private fun enter(typed: String): String {
        val found = Search.find(FakeApps.NAMES, wanted(typed), { it }, { 0.0 }).take(5)
        return when (val next = likely(typed, found) { it }) { Likely.Nothing -> "nothing"; Likely.Ask -> "ask"; is Likely.Do -> next.command.title; is Likely.Open -> "open ${next.thing}" }
    }

    @Test fun `Enter does what the words most likely mean`() {
        mapOf(
            "" to "nothing", "maps" to "open Maps", "ma" to "open Maps", "calender" to "open Calendar", "open maps" to "open Maps", "Open the camera" to "open Camera", "youtube music" to "open YouTube Music", "yt m" to "ask",
            "is tonight worth setting up for?" to "ask", "what's the weather tomorrow" to "ask", "hi" to "ask", "thanks" to "ask", "call mum" to "ask", "open the garage" to "ask",
            "timer 10 minutes" to "Start a timer for 10 minutes", "set a timer for an hour and 5 min" to "Start a timer for 1 hour and 5 minutes", "20 min timer" to "Start a timer for 20 minutes", "timer 90s" to "Start a timer for 1 minute and 30 seconds",
            "wake me at 7:15" to "Set an alarm", "alarm for 6 am" to "Set an alarm", "timer for the eggs" to "ask", "remind me in 10 minutes" to "ask", "timer 10 minutes after sunset" to "ask", "alarm 25:00" to "ask", "wake me at 7 on weekdays" to "ask",
        ).forEach { (typed, does) -> assertEquals(typed, does, enter(typed)) }
        assertEquals(Command.Timer(600, "the pasta"), Command.of("timer 10 minutes for the pasta"))
        assertEquals(Command.Alarm(0, 30), Command.of("alarm 12:30 am"))
        assertEquals(Command.Alarm(18, 0), Command.of("Wake me up at 6 pm"))
    }

    @Test fun `an answer in pieces`() {
        assertEquals(
            listOf(Piece(Piece.Kind.Text, "Yes.\nIt clears."), Piece(Piece.Kind.Title, "Plan"), Piece(Piece.Kind.Point, "Hydrogen first", "•"), Piece(Piece.Kind.Point, "Then oxygen, until two", "2."), Piece(Piece.Kind.Code, "a = 1"), Piece(Piece.Kind.Text, "Done.")),
            pieces("Yes.\nIt clears.\n\n## Plan\n- Hydrogen first\n2) Then oxygen,\n   until two\n```\na = 1\n```\nDone."),
        )
        assertEquals("It clears at 9:40, see oxygen or sky.example/x.", inline("It clears at **9:40**, see [oxygen](https://a.example) or https://sky.example/x.", Color.Red).text)
        assertEquals("a bold word that is still being written", "It clears at 9", inline("It clears at **9", Color.Red).text)
        assertEquals("2 * 3 * 4 and snake_case_name", inline("2 * 3 * 4 and snake_case_name", Color.Red).text)
        val links = inline("[here](https://a.example/b) [bad](javascript:alert)", Color.Red)
        assertEquals("only web addresses become links", listOf("https://a.example/b"), links.getLinkAnnotations(0, links.length).map { (it.item as LinkAnnotation.Url).url })
    }

    @Test fun `numbers and orders`() {
        assertEquals(listOf("$1,214.5", "68°", "20%", "3 kg", "7"), listOf(amount(1214.5, "$"), amount(68.0, "°"), amount(20.0, "%"), amount(3.0, "kg"), amount(7.0, "")))
        val wheels = shapeOf(EXAMPLES[2]) as Compare
        assertEquals("7 slot", wheels.options[wheels.order(wheels.wants.map { it.weight })[0]].name)
        assertEquals("8 slot mini", wheels.options[wheels.order(listOf(90f, 90f, 0f))[0]].name)
        assertEquals("nothing matters: Pi's own order", listOf(0, 1, 2), wheels.order(listOf(0f, 0f, 0f)))
        assertNull("a time that isn't one", shapeOf(EXAMPLES[0].copy(props = kotlinx.serialization.json.JsonObject(mapOf("items" to com.ryderdavid.pilauncher.pi.wire.parseToJsonElement("""[{"label":"x","start":"soon"}]"""))))))
    }

    @Test fun `what is shared`() {
        val text = summary(Talk("c", "scout", listOf(Part.Mine("1", "Which wheel?"), Part.Passed("2", "desk", "scout"), Part.Words("3", "The 7 slot."))))
        assertEquals("Continue this conversation from my phone.\n\nMe: Which wheel?\n\nScout: The 7 slot.", text)
        val long = summary(Talk("c", "desk", List(400) { Part.Words("$it", "Line $it " + "x".repeat(90)) }))
        assertTrue(long.length < 13_500 && "Line 399" in long && "The beginning is left out" in long)
    }
}
