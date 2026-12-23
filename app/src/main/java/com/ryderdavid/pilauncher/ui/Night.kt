package com.ryderdavid.pilauncher.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.CacheDrawScope
import androidx.compose.ui.draw.DrawResult
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.CompositingStrategy
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalDensity

private fun shape(path: String): Path = PathParser().parsePathString(path).toPath()

/** Drawn once and then kept by the graphics chip. Drawing many shapes again for every frame made scrolling miss frames on a small phone. */
fun CacheDrawScope.once(draw: DrawScope.() -> Unit): DrawResult {
    val picture = obtainGraphicsLayer().apply { compositingStrategy = CompositingStrategy.Offscreen; record { draw() } }
    return onDrawBehind { drawLayer(picture) }
}

/** The hills and the observatory from the canvas, behind Main. Drawn once per size, then reused. */
@Composable
fun Night(modifier: Modifier = Modifier, wide: Boolean = false, /** Off when a page covers all of it. Asked while drawing. */ on: () -> Boolean = { true }, /** Off where words are in front of the sky. */ moon: Boolean = true, content: @Composable BoxScope.() -> Unit) {
    // Large text needs the room where the moon would be.
    val moonUp = moon && !wide && LocalDensity.current.fontScale < 1.4f
    val there by androidx.compose.animation.core.animateFloatAsState(if (moon) 1f else 0f, androidx.compose.animation.core.tween(Moves.LONG), label = "moon")
    val shine by androidx.compose.animation.core.animateFloatAsState(if (moonUp) 1f else 0f, androidx.compose.animation.core.tween(Moves.LONG), label = "shine")
    // Asked through this, so a new page doesn't make the whole sky be drawn again just when it starts to move.
    val shows by androidx.compose.runtime.rememberUpdatedState(on)
    Box(modifier.drawWithCache {
        val k = size.width / if (wide) 756f else 392f
        val far = shape(if (wide) "M0 190C80 160 150 110 240 132s120 50 210 14s180-50 260-14s100 20 150 6v120H0z" else "M0 176C50 160 80 134 130 142s70 26 120 6s110-22 162-6v90H0z")
        val middle = if (wide) null else shape("M0 196c60-24 110 0 170-12s120-34 242-20v70H0z")
        val near = shape(if (wide) "M0 230c120-40 260-6 420-26s300-40 440-14v461H0z" else "M0 214c80-20 150-14 230-22s120-22 182-28v487H0z")
        val front = if (wide) shape("M0 470c160-40 320 20 480-10s260-30 380-8v199H0z") else null
        val sky = Brush.verticalGradient(0f to Color(0xFF1B4870), .75f to Color(0xFF2D6792), 1f to if (wide) Color(0xFF3F7499) else Color(0xFF8FABB8), startY = 0f, endY = if (wide) 240f else 220f)
        val ground = if (wide) Brush.verticalGradient(listOf(Color(0xFF1A3B58), Color(0xFF1A3B58))) else Brush.verticalGradient(listOf(Color(0xFF1D4263), Ink.deepNight), startY = 164f, endY = 651f)
        val shade = shape("M238 77a19 19 0 0 1 0 38a23 23 0 0 0 0-38z")
        val house = listOf(
            "M306 316h62v-22h-62z" to Color(0xFFDFE6E6), "M346 316h22v-22h-22z" to Color(0xFFA9BBC3), "M304 294a33 33 0 0 1 66 0z" to Color(0xFFF7F3EC),
            "M344 262.500a33 33 0 0 1 26 31.500h-20c0-14-2-24-6-31.500z" to Color(0xFFBCCAD0), "M322 266l9-4 8 32h-13z" to Ink.night,
            "M328 279l-17-22 5-4 18 21z" to Color(0xFFE8ECEA), "M316 302h8v14h-8z" to Ink.decide,
        ).map { (path, color) -> shape(path) to color }
        val picture = { draw: DrawScope.() -> Unit -> obtainGraphicsLayer().apply { compositingStrategy = CompositingStrategy.Offscreen; record { withTransform({ scale(k, k, Offset.Zero) }) { draw() } } } }
        val land = picture {
            drawRect(Ink.deepNight, size = size / k)
            drawRect(sky, size = Size(860f, 240f))
            if (wide) drawPath(far, Color(0xFF2F5E80))
        }
        // The moon, the hills before it and the observatory come and go with the page.
        val light = if (wide) null else picture { drawCircle(Color(0xFFF7EAD6), 19f, Offset(238f, 96f)); drawPath(shade, Color(0xFFE6D3B8)) }
        val hills = picture {
            if (!wide) { drawPath(far, Color(0xFF4B7C9B)); drawPath(middle!!, Color(0xFF2F5E80)) }
            drawPath(near, ground)
            if (front != null) drawPath(front, Ink.deepNight)
        }
        val home = if (wide) null else picture { translate(-22f, -164f) { house.forEach { (path, color) -> drawPath(path, color) } } }
        onDrawBehind {
            if (!shows()) return@onDrawBehind
            drawLayer(land)
            if (light != null && shine > 0f) { light.alpha = shine; drawLayer(light) }
            drawLayer(hills)
            if (home != null && there > 0f) { home.alpha = there; drawLayer(home) }
        }
    }, content = content)
}
