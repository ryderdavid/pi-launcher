package com.ryderdavid.pilauncher.ask

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import com.ryderdavid.pilauncher.Conversing
import com.ryderdavid.pilauncher.EXAMPLES
import com.ryderdavid.pilauncher.until
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test

/** Blocks in a real conversation. How each one looks is in the other AnswerBlocksTest. */
class AnswerBlocksTest : Conversing() {
    @Test fun `Broken block`() {
        start()
        answers(more = { chat ->
            mac.blocks(chat, "s1", """{"component":"Hologram","title":"The way there","steps":[{"text":"Left at the mill"}]}""", """{"component":"Dial","title":"Oven","value":900,"min":0,"max":250}""", """{"component":"Ticks","title":"Bring","items":[{"text":"Warm gloves"}]}""")
        }) { "Here is the way." }
        ask("How do I get there?")
        see("Here is the way."); see("Left at the mill"); see("The way there"); see("Oven")
        rule.onNodeWithText("Warm gloves").assertIsDisplayed()
    }

    @Test fun `Weigh options`() {
        start()
        answers(more = { chat -> if (sent.size == 1) mac.blocks(chat, "s1", EXAMPLES[2].let { com.ryderdavid.pilauncher.pi.wire.encodeToString(JsonObject(it.props + ("component" to kotlinx.serialization.json.JsonPrimitive(it.name)))) }) }) { "By what you weigh." }
        ask("Which filter wheel should I buy?")
        see("You own six filters")
        rule.onNode(hasContentDescription("How much more slots matters")).performScrollTo().performSemanticsAction(SemanticsActions.SetProgress) { it(0f) }
        // At once, without asking anyone.
        see("Lightest and cheapest"); gone("You own six filters")
        assertEquals(1, sent.size)
        rule.onNode(hasSetTextAction()).performTextInput("So?")
        rule.onNodeWithContentDescription("Send").performClick()
        until("the second question") { sent.size == 2 }
        val told = sent[1]["context"]!!.jsonArray.single().jsonObject
        assertEquals("Filter wheels", told["description"]!!.jsonPrimitive.content)
        assertEquals("What matters, out of 100: Low price 30, Light 20, More slots 0. That puts 8 slot mini first.", told["value"]!!.jsonPrimitive.content)
    }
}
