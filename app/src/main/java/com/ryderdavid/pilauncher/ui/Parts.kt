package com.ryderdavid.pilauncher.ui

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.Role as SemanticRole
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

@Composable
fun Card(modifier: Modifier = Modifier, color: Color = Pi.colors.card, padding: PaddingValues = PaddingValues(16.dp), radius: Dp = Gap.cardRadius, content: @Composable ColumnScope.() -> Unit) {
    val ink = if (color == Ink.decide) Ink.ink else if (color == Ink.night || color == Ink.strip) Color.White else Pi.colors.text
    CompositionLocalProvider(LocalContentColor provides ink) {
        Column(modifier.fillMaxWidth().clip(RoundedCornerShape(radius)).background(color).padding(padding), content = content)
    }
}

enum class Look { Main, Decide, Outline, Quiet, Tile }

/** One button for every place. It grows with large text and never cuts its label. */
@Composable
fun PiButton(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, look: Look = Look.Main, enabled: Boolean = true, icon: String? = null) {
    val c = Pi.colors
    val onYellow = LocalContentColor.current == Ink.ink
    val (back, ink) = when (look) {
        Look.Main -> if (onYellow) Ink.ink to Color.White else c.button to c.onButton
        Look.Decide -> Ink.decide to Ink.ink
        Look.Outline, Look.Quiet -> Color.Transparent to LocalContentColor.current
        Look.Tile -> c.tile to c.text
    }
    Row(
        modifier
            .defaultMinSize(minWidth = 64.dp, minHeight = Gap.touch)
            .clip(RoundedCornerShape(26.dp))
            .background(if (enabled) back else back.copy(alpha = .4f))
            .then(if (look == Look.Outline) Modifier.border(BorderStroke(1.5.dp, ink), RoundedCornerShape(26.dp)) else Modifier)
            .clickable(enabled = enabled, role = SemanticRole.Button, onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) Glyph(icon, 19.dp, ink)
        Text(label, style = Type.button, color = ink, textAlign = TextAlign.Center)
    }
}

@Composable
fun IconTap(path: String, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, size: Dp = 23.dp, tint: Color = LocalContentColor.current, back: Color = Color.Transparent) {
    Box(
        modifier.size(Gap.touch).clip(CircleShape).background(back).clickable(role = SemanticRole.Button, onClick = onClick).semantics { contentDescription = label },
        Alignment.Center,
    ) { Glyph(path, size, tint) }
}

/** A row that opens or does something. */
@Composable
fun TapRow(title: String, onClick: () -> Unit, modifier: Modifier = Modifier, detail: String? = null, start: (@Composable () -> Unit)? = null, lines: Int = Int.MAX_VALUE, end: (@Composable RowScope.() -> Unit)? = { Glyph(Paths.chevron, 18.dp, Pi.colors.soft) }) {
    Row(
        modifier.fillMaxWidth().heightIn(min = 60.dp).clickable(role = SemanticRole.Button, onClick = onClick).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        start?.invoke()
        Column(Modifier.weight(1f)) {
            Text(title, style = Type.row)
            if (detail != null) Text(detail, style = Type.note, color = Pi.colors.soft, maxLines = lines, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 1.dp))
        }
        end?.invoke(this)
    }
}

@Composable
fun SwitchRow(title: String, on: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier, detail: String? = null, start: (@Composable () -> Unit)? = null, accent: Color = Pi.colors.button, enabled: Boolean = true) {
    val haptics = LocalHapticFeedback.current
    Row(
        modifier.fillMaxWidth().heightIn(min = 60.dp).toggleable(on, enabled = enabled, role = SemanticRole.Switch) {
            haptics.performHapticFeedback(if (it) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff)
            onChange(it)
        }.padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        start?.invoke()
        Column(Modifier.weight(1f)) {
            Text(title, style = Type.row)
            if (detail != null) Text(detail, style = Type.note, color = Pi.colors.soft)
        }
        SwitchMark(on, accent)
    }
}

/** Only the picture. The row around it is what is tapped. */
@Composable
fun SwitchMark(on: Boolean, accent: Color = Pi.colors.button) {
    val x by animateDpAsState(if (on) 22.dp else 0.dp, label = "switch")
    val back by animateColorAsState(if (on) accent else Pi.colors.switchOff, label = "switch colour")
    Box(Modifier.size(52.dp, 30.dp).clip(CircleShape).background(back).padding(3.dp)) {
        Box(Modifier.offset(x = x).size(24.dp).background(if (Pi.colors.dark && on && accent == Pi.colors.button) Ink.ink else Color.White, CircleShape))
    }
}

/** The title of a page with a way back. */
@Composable
fun PageHead(title: String, onBack: () -> Unit, modifier: Modifier = Modifier, close: Boolean = false, end: @Composable RowScope.() -> Unit = {}) {
    Row(modifier.fillMaxWidth().padding(start = if (close) 20.dp else 8.dp, end = 10.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (!close) IconTap(Paths.back, "Back", onBack, size = 24.dp)
        Text(title, style = Type.title, modifier = Modifier.weight(1f).semantics { heading() })
        end()
        if (close) IconTap(Paths.close, "Close", onBack, size = 24.dp)
    }
}

@Composable
fun Heading(text: String, modifier: Modifier = Modifier) = Text(text, style = Type.label, modifier = modifier.semantics { heading() })

@Composable
fun Space(width: Dp) = Box(Modifier.width(width))

/** Enter on a real keyboard does what the key on the screen's keyboard does. With Shift it starts a new line. */
fun Modifier.onEnter(act: () -> Unit) = onPreviewKeyEvent { key ->
    val enter = (key.key == Key.Enter || key.key == Key.NumPadEnter) && !key.isShiftPressed
    if (enter && key.type == KeyEventType.KeyDown) act()
    enter
}

/** A place to write, with its name above it. */
@Composable
fun WriteBox(label: String, value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier, hint: String = "", long: Boolean = false, named: Boolean = true, color: Color = Pi.colors.tile, keyboard: KeyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences), /** Shows dots. */ secret: Boolean = false, enabled: Boolean = true) {
    Column(modifier.fillMaxWidth()) {
        if (named) Text(label, style = Type.note, color = Pi.colors.soft, modifier = Modifier.padding(start = 4.dp, bottom = 4.dp))
        BasicTextField(
            value, onChange, Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(color).semantics { contentDescription = label }, textStyle = Type.row.copy(color = Pi.colors.text, fontWeight = FontWeight(400), lineHeight = Type.body.lineHeight),
            cursorBrush = SolidColor(Pi.colors.text), singleLine = !long, keyboardOptions = keyboard, enabled = enabled, visualTransformation = if (secret) androidx.compose.ui.text.input.PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
        ) { field ->
            // All of the box can be tapped, not only the line of text in it.
            Box(Modifier.heightIn(min = 52.dp).padding(horizontal = 14.dp, vertical = 14.dp)) {
                if (value.isEmpty()) Text(hint, style = Type.row.copy(fontWeight = FontWeight(400)), color = Pi.colors.soft)
                field()
            }
        }
    }
}

/** How long ago, the way a person says it. */
fun ago(at: Long, now: Long): String {
    val minutes = ((now - at) / 60_000).coerceAtLeast(0)
    return when {
        minutes < 1 -> "just now"
        minutes == 1L -> "a minute ago"
        minutes < 60 -> "$minutes minutes ago"
        minutes < 120 -> "an hour ago"
        minutes < 24 * 60 -> "${minutes / 60} hours ago"
        minutes < 48 * 60 -> "yesterday"
        else -> "${minutes / (24 * 60)} days ago"
    }
}
