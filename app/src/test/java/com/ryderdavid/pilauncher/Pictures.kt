package com.ryderdavid.pilauncher

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import com.ryderdavid.pilauncher.apps.Apps
import com.ryderdavid.pilauncher.ui.LocalApps
import com.ryderdavid.pilauncher.ui.PiTheme

/** The shapes, looks and text sizes that every screen is drawn in. */
data class Frame(val name: String, val width: Int, val height: Int, val dark: Boolean, val font: Float) {
    override fun toString() = "$name-${if (dark) "dark" else "light"}-$font"

    companion object {
        private val sizes = listOf(Triple("cover", 444, 657), Triple("open", 870, 613), Triple("standing", 657, 826), Triple("narrow", 360, 640))
        val all = sizes.flatMap { (name, w, h) -> listOf(false, true).flatMap { dark -> listOf(.85f, 1f, 2f).map { Frame(name, w, h, dark, it) } } }
    }
}

@Composable
fun InFrame(frame: Frame, apps: Apps = FakeApps(), content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalDensity provides Density(1.5f, frame.font), LocalApps provides apps) {
        PiTheme(frame.dark) { Box(Modifier.requiredSize(frame.width.dp, frame.height.dp)) { content() } }
    }

/** Saves the picture when asked to (-Ppictures=true), in build/pictures. */
fun ComposeContentTestRule.photograph(screen: String, frame: Frame) = onRoot().captureRoboImage("build/pictures/$screen/$frame.png")

/**
 * True when some of the text can't be seen. Compose's own hasVisualOverflow also says yes for text
 * that is narrower than the room it was offered, and centred lines are measured from the edge of that
 * room. So each line's own width is compared here.
 */
fun isCut(text: TextLayoutResult): Boolean {
    val last = text.lineCount - 1
    return (0..last).any { text.isLineEllipsized(it) || text.getLineRight(it) - text.getLineLeft(it) > text.size.width + 1 } ||
        text.getLineBottom(last) > text.size.height + 1 || text.getLineEnd(last) < text.layoutInput.text.length
}

/** Fails when text is cut off, or something that can be tapped is too small. */
fun ComposeContentTestRule.checkReadable(screen: String, frame: Frame, mayShorten: (String) -> Boolean = { false }) {
    val problems = mutableListOf<String>()
    fun look(node: SemanticsNode, inText: Boolean) {
        val text = node.config.getOrNull(SemanticsProperties.Text)?.joinToString() ?: ""
        val laidOut = mutableListOf<TextLayoutResult>()
        node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(laidOut)
        if (laidOut.any(::isCut) && !mayShorten(text)) problems += "cut off: \"$text\""
        // A link inside a sentence is as tall as its line. Everything else must be easy to hit.
        if (!inText && node.config.getOrNull(SemanticsActions.OnClick) != null) {
            val size = node.touchBoundsInRoot.size / 1.5f
            // What is scrolled partly out of view is measured by its own size.
            val own = androidx.compose.ui.geometry.Size(node.size.width / 1.5f, node.size.height / 1.5f)
            if (maxOf(size.width, own.width) < 43.5f || maxOf(size.height, own.height) < 43.5f) problems += "small target ${own.width.toInt()}x${own.height.toInt()}: \"$text${node.config.getOrNull(SemanticsProperties.ContentDescription) ?: ""}\""
        }
        val links = node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.hasLinkAnnotations(0, it.length) }
        node.children.forEach { look(it, links) }
    }
    look(onRoot(useUnmergedTree = true).fetchSemanticsNode(), false)
    check(problems.isEmpty()) { "$screen in $frame: ${problems.joinToString("; ")}" }
}
