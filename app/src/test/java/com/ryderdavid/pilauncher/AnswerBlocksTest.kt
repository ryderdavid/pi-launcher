package com.ryderdavid.pilauncher

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.dp
import com.ryderdavid.pilauncher.ask.AnswerBlock
import com.ryderdavid.pilauncher.ask.BlockActions
import com.ryderdavid.pilauncher.ask.Slots
import com.ryderdavid.pilauncher.ask.shapeOf
import com.ryderdavid.pilauncher.pi.Block
import com.ryderdavid.pilauncher.pi.BlockState
import com.ryderdavid.pilauncher.pi.wire
import com.ryderdavid.pilauncher.ui.Pi
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** The examples in the catalog, which the service's tests check against the same schemas. */
val EXAMPLES: List<Block> = wire.parseToJsonElement(File("../catalog/blocks.json").readText()).jsonObject["examples"]!!.jsonArray
    .map { it.jsonObject }.map { Block(it["component"]!!.jsonPrimitive.content, JsonObject(it - "component")) }

/** Every block, in every shape. Pictures: -Ppictures=true */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w1000dp-h1000dp-240dpi")
class AnswerBlocksTest(private val index: Int, private val name: String, private val frame: Frame) {
    @get:Rule val rule = createComposeRule()

    @Test fun `Every block`() {
        val block = EXAMPLES[index]
        assertNotNull("${block.name} is drawn, not written out", shapeOf(block))
        rule.setContent {
            InFrame(frame) {
                Column(Modifier.fillMaxSize().background(Pi.colors.page).verticalScroll(rememberScrollState()).padding(16.dp), Arrangement.spacedBy(12.dp)) { AnswerBlock(block, BlockState(), BlockActions(undo = { {} })) }
            }
        }
        rule.waitForIdle()
        rule.photograph("block-$index-$name", frame)
        // What is already in the calendar may be shortened in its box. TalkBack reads it whole.
        val busy = (shapeOf(block) as? Slots)?.days.orEmpty().flatMap { it.busy }.map { it.title }
        rule.checkReadable(name, frame, mayShorten = { it in busy })
    }

    companion object {
        @JvmStatic @ParameterizedRobolectricTestRunner.Parameters(name = "{1} {0} {2}")
        fun all() = EXAMPLES.flatMapIndexed { i, block -> Frame.all.map { arrayOf(i, block.name, it) } }
    }
}
