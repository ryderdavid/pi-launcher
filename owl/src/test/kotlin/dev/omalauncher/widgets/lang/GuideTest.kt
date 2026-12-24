package dev.omalauncher.widgets.lang

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Pi writes tiles from this guide, so what it says has to be true and whole. */
class GuideTest {
    private val pages = File("../service/guide").listFiles { f -> f.extension == "md" }!!.associate { it.name to it.readText() }

    @Test fun `every example compiles`() {
        val examples = pages.flatMap { (name, text) -> Regex("```tile\n([\\s\\S]*?)```").findAll(text).map { name to it.groupValues[1] } }
        assertTrue("${examples.size}", examples.size >= 6)
        for ((name, text) in examples) try { Compiler.compile(text) } catch (e: CompileError) { throw AssertionError("$name: ${Source(text).format(e)}") }
    }

    @Test fun `everything a tile may use is named`() {
        val words = pages.values.flatMap { Regex("[A-Za-z][A-Za-z0-9]*").findAll(it).map { m -> m.value } }.toSet()
        val all = KINDS.keys + KINDS.values.flatMap { it.props } + COMMON + ENUMS.values.flatten() + DRAW.keys + DRAW_NAMED + TILE_PROPS + SIZES + PLACE + PI_SOURCES + DEEDS.keys + HOUSE_WORDS + Builtins.all.keys + Builtins.theme + Builtins.constants.keys
        assertEquals(emptyList<String>(), (all - words).sorted())
    }
}
