package com.ryderdavid.pilauncher.ui

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.sp

/**
 * Text as large as its room allows, between [least] and [most] sp, without breaking a word. Compose's own way of doing this gave the
 * smallest size for centred text on a Galaxy phone, though there was room for more. So the lines are measured here.
 */
@Composable
fun Fit(text: String, style: TextStyle, most: Int, least: Int, modifier: Modifier = Modifier, color: Color = style.color, maxLines: Int = Int.MAX_VALUE, align: Alignment = Alignment.TopStart) = BoxWithConstraints(modifier, align) {
    val measurer = rememberTextMeasurer()
    val room = constraints
    val size = remember(text, style, most, least, maxLines, room.maxWidth, room.maxHeight, measurer) {
        (most downTo least).firstOrNull { size ->
            val drawn = measurer.measure(text, style.copy(fontSize = size.sp), constraints = Constraints(maxWidth = room.maxWidth))
            drawn.lineCount <= maxLines && drawn.size.height <= room.maxHeight && drawn.multiParagraph.intrinsics.minIntrinsicWidth <= room.maxWidth
        } ?: least
    }
    BasicText(text, style = style.copy(fontSize = size.sp, color = color), maxLines = maxLines, overflow = TextOverflow.Ellipsis)
}
