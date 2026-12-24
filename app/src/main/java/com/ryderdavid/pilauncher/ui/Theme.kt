package com.ryderdavid.pilauncher.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.ryderdavid.pilauncher.R

/** Colours that mean the same thing in light and dark. */
object Ink {
    val ink = Color(0xFF10212E)
    val night = Color(0xFF14304A)
    val deepNight = Color(0xFF0D2235)
    /** A decision or the main action. Never decoration. */
    val decide = Color(0xFFFFCF33)
    val desk = Color(0xFF1560E8)
    val scout = Color(0xFF0B6F6A)
    val keeper = Color(0xFFBB2F28)
    val engine = Color(0xFF64479A)
    val warm = Color(0xFFF3A071)
    val clear = Color(0xFFA5DCD6)
    /** A quiet strip on the night background. */
    val strip = Color(0xFF1F4E78)
}

@Immutable
data class Palette(
    val dark: Boolean,
    /** The page behind everything. */
    val page: Color,
    val card: Color,
    /** A softer block inside a card or page. */
    val tile: Color,
    val line: Color,
    val text: Color,
    val soft: Color,
    val link: Color,
    /** The strongest button that is not a decision. */
    val button: Color,
    val onButton: Color,
    val bad: Color,
    val switchOff: Color,
)

private val Light = Palette(
    dark = false, page = Color.White, card = Color.White, tile = Color(0xFFECEFED), line = Color(0xFFE3E6E4), text = Ink.ink, soft = Color(0xFF4A5C69),
    link = Color(0xFF1F4E78), button = Ink.ink, onButton = Color.White, bad = Color(0xFF8F201B), switchOff = Color(0xFF75848D),
)
private val Dark = Palette(
    dark = true, page = Color(0xFF0B1822), card = Color(0xFF162937), tile = Color(0xFF203644), line = Color(0xFF2C4352), text = Color(0xFFF0F4F4), soft = Color(0xFFABBBC5),
    link = Color(0xFF9CCBF0), button = Color(0xFFF0F4F4), onButton = Ink.ink, bad = Color(0xFFFFB4AB), switchOff = Color(0xFF8296A2),
)

fun paletteOf(dark: Boolean): Palette = if (dark) Dark else Light
private val LocalPalette = staticCompositionLocalOf { Light }

@OptIn(ExperimentalTextApi::class)
val Onest = FontFamily(
    listOf(400, 500, 600, 700).map { Font(R.font.onest, FontWeight(it), variationSettings = FontVariation.Settings(FontVariation.weight(it))) },
)

/** Text sizes from the canvas. Nothing is under 13 sp. */
object Type {
    private fun style(size: Int, weight: Int, line: Double, spacing: Double = 0.0) =
        TextStyle(fontFamily = Onest, fontSize = size.sp, fontWeight = FontWeight(weight), lineHeight = line.em, letterSpacing = spacing.em)

    val clock = style(52, 500, 1.0, -0.05)
    val title = style(27, 700, 1.1, -0.02)
    val heading = style(21, 700, 1.18, -0.015)
    val answer = style(19, 500, 1.42)
    val input = style(18, 500, 1.3)
    val row = style(16, 600, 1.25)
    val button = style(16, 600, 1.2)
    val body = style(15, 400, 1.42)
    val label = style(15, 600, 1.3)
    val note = style(14, 400, 1.35)
    val tiny = style(13, 400, 1.25)
}

object Gap {
    /** Every touch target is at least this. */
    val touch = 48.dp
    val cardRadius = 28.dp
}

object Pi {
    val colors: Palette @Composable get() = LocalPalette.current
}

@Composable
fun PiTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val p = paletteOf(dark)
    val scheme = (if (dark) darkColorScheme() else lightColorScheme()).copy(
        primary = p.button, onPrimary = p.onButton, background = p.page, onBackground = p.text, surface = p.card, onSurface = p.text,
        surfaceVariant = p.tile, onSurfaceVariant = p.soft, outline = p.line, error = p.bad,
    )
    MaterialTheme(colorScheme = scheme) {
        CompositionLocalProvider(LocalPalette provides p, LocalContentColor provides p.text, LocalTextStyle provides Type.body, content = content)
    }
}

/** For screens that are always on the night picture, such as Main and Apps. */
@Composable
fun OnNight(content: @Composable () -> Unit) = CompositionLocalProvider(LocalContentColor provides Color.White, content = content)
