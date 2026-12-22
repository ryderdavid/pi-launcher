package com.ryderdavid.pilauncher.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** A line icon. The button or row around it says what it means to TalkBack. */
@Composable
fun Glyph(path: String, size: Dp = 24.dp, tint: Color = LocalContentColor.current, modifier: Modifier = Modifier, weight: Float = 1.8f) {
    val shape = remember(path) { PathParser().parsePathString(path).toPath() }
    Canvas(modifier.size(size)) {
        val k = this.size.width / 24f
        scale(k, k, pivot = androidx.compose.ui.geometry.Offset.Zero) { drawPath(shape, tint, style = Stroke(weight, cap = StrokeCap.Round, join = StrokeJoin.Round)) }
    }
}

enum class Role(val id: String, val title: String, val color: Color, val path: String) {
    Pi("pi", "Pi", Ink.ink, Paths.rolePi),
    Desk("desk", "Desk", Ink.desk, Paths.roleDesk),
    Scout("scout", "Scout", Ink.scout, Paths.roleScout),
    Keeper("keeper", "Keeper", Ink.keeper, Paths.roleKeeper);

    /** The page behind something of this role's. */
    val tint: Color @Composable get() = if (com.ryderdavid.pilauncher.ui.Pi.colors.dark) when (this) { Pi -> Color(0xFF162937); Desk -> Color(0xFF1B2C4A); Scout -> Color(0xFF123A3A); Keeper -> Color(0xFF43231F) }
        else when (this) { Pi -> Color(0xFFECEFED); Desk -> Color(0xFFE4ECFB); Scout -> Color(0xFFD9ECEB); Keeper -> Color(0xFFF8E6E3) }
    /** Behind the words that count. */
    val mark: Color @Composable get() = if (com.ryderdavid.pilauncher.ui.Pi.colors.dark) when (this) { Pi -> Color(0xFF35566B); Desk -> Color(0xFF2F4F8F); Scout -> Color(0xFF1D6460); Keeper -> Color(0xFF7A3932) }
        else when (this) { Pi -> Color(0xFFCBD9E2); Desk -> Color(0xFFBCD2FB); Scout -> Color(0xFFA9DBD6); Keeper -> Color(0xFFF3C6BF) }

    companion object {
        fun of(id: String?) = entries.firstOrNull { it.id == id } ?: Pi
    }
}

/** A role's round mark. */
@Composable
fun RoleMark(role: Role, size: Dp = 30.dp, modifier: Modifier = Modifier) {
    val shape = remember(role) { PathParser().parsePathString(role.path).toPath().apply { fillType = PathFillType.EvenOdd } }
    // Pi's own dark mark would vanish on a dark page.
    val back = if (role == Role.Pi && com.ryderdavid.pilauncher.ui.Pi.colors.dark) com.ryderdavid.pilauncher.ui.Pi.colors.tile else role.color
    Box(modifier.size(size).background(back, CircleShape), Alignment.Center) {
        Canvas(Modifier.size(size * .68f)) {
            val k = this.size.width / 24f
            scale(k, k, pivot = androidx.compose.ui.geometry.Offset.Zero) { drawPath(shape, Color.White, style = Fill) }
        }
    }
}
