package com.ryderdavid.pilauncher.ask

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle

/** A piece of an answer: a paragraph, a point in a list, a heading or some code. */
data class Piece(val kind: Kind, val text: String, val mark: String = "") { enum class Kind { Text, Point, Title, Code } }

private val POINT = Regex("""^\s*(?:[-*•]|(\d{1,3})[.)])\s+(.*)$""")
private val TITLE = Regex("""^#{1,6}\s+(.*?)#*$""")

/** The little formatting that models use. Anything else is shown as it was written. */
fun pieces(text: String): List<Piece> {
    val out = mutableListOf<Piece>()
    var code: StringBuilder? = null
    var joined = false
    for (line in text.lines()) {
        val open = code
        if (line.trimStart().startsWith("```")) { if (open == null) code = StringBuilder() else { out += Piece(Piece.Kind.Code, open.toString().trimEnd()); code = null }; joined = false; continue }
        if (open != null) { open.appendLine(line); continue }
        if (line.isBlank()) { joined = false; continue }
        val point = POINT.matchEntire(line); val title = TITLE.matchEntire(line)
        when {
            title != null -> { out += Piece(Piece.Kind.Title, title.groupValues[1].trim()); joined = false }
            point != null -> { out += Piece(Piece.Kind.Point, point.groupValues[2], point.groupValues[1].let { if (it.isEmpty()) "•" else "$it." }); joined = true }
            joined -> out[out.lastIndex] = out.last().let { it.copy(text = it.text + (if (it.kind == Piece.Kind.Point) " " else "\n") + line.trim()) }
            else -> { out += Piece(Piece.Kind.Text, line.trim()); joined = true }
        }
    }
    code?.let { if (it.isNotBlank()) out += Piece(Piece.Kind.Code, it.toString().trimEnd()) }
    return out
}

private val INLINE = Regex("""\*\*(.+?)\*\*|__(.+?)__|`([^`]+)`|\[([^\]]+)]\((https?://[^\s)]+)\)|(https?://[^\s<>()]+[^\s<>().,;:!?'"])|(?<![\w*])\*([^*\s][^*]*?)\*(?![\w*])""")

fun inline(text: String, link: Color): AnnotatedString = buildAnnotatedString {
    var at = 0
    for (found in INLINE.findAll(text)) {
        append(text.substring(at, found.range.first)); at = found.range.last + 1
        val g = found.groupValues
        when {
            g[1].isNotEmpty() || g[2].isNotEmpty() -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(g[1] + g[2]) }
            g[3].isNotEmpty() -> withStyle(SpanStyle(fontFamily = FontFamily.Monospace)) { append(g[3]) }
            // A link always shows where it goes when its words don't.
            g[5].isNotEmpty() -> withLink(web(g[5], link)) { append(g[4]) }
            g[6].isNotEmpty() -> withLink(web(g[6], link)) { append(g[6].removePrefix("https://").removePrefix("http://").removePrefix("www.").let { if (it.length > 40) it.take(39) + "…" else it }) }
            else -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(g[7]) }
        }
    }
    // While an answer is being written, a bold word may not be closed yet.
    append(text.substring(at).let { rest -> if (Regex("""\*\*""").findAll(rest).count() == 1) rest.replace("**", "") else rest })
}
private fun web(url: String, colour: Color) = LinkAnnotation.Url(url, TextLinkStyles(SpanStyle(color = colour, textDecoration = TextDecoration.Underline)))
