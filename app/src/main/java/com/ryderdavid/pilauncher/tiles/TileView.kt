package com.ryderdavid.pilauncher.tiles

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import com.ryderdavid.pilauncher.ui.IconTap
import com.ryderdavid.pilauncher.ui.Paths
import dev.omalauncher.widgets.lang.Num
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToLong
import androidx.compose.foundation.Image
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.DrawStyle
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke as Line
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ryderdavid.pilauncher.ui.Onest
import com.ryderdavid.pilauncher.ui.Palette
import com.ryderdavid.pilauncher.ui.Pi
import com.ryderdavid.pilauncher.ui.Type
import dev.omalauncher.widgets.lang.Builtins
import dev.omalauncher.widgets.lang.Col
import dev.omalauncher.widgets.lang.Gradient
import dev.omalauncher.widgets.lang.Lst
import dev.omalauncher.widgets.lang.Null
import dev.omalauncher.widgets.lang.Obj
import dev.omalauncher.widgets.lang.Sprite
import dev.omalauncher.widgets.lang.Str
import dev.omalauncher.widgets.lang.Value
import dev.omalauncher.widgets.lang.num
import dev.omalauncher.widgets.lang.parseHex
import dev.omalauncher.widgets.lang.text
import dev.omalauncher.widgets.lang.textOrNull

/** What a drawn tile needs from the one at work behind it. */
@Immutable
class TileUse(
    /** For a width, a height and a moment. Null when it couldn't be worked out. What was drawn before then stays. */ val strokes: suspend (Tile.Canvas, Double, Double, Double) -> List<Stroke>? = { _, _, _, _ -> null },
    /** Where it was touched, or what was typed or set. False when what was typed couldn't be sent, so it has to stay. */ val touch: suspend (Tap, List<Value>) -> Boolean = { _, _ -> true },
    val image: suspend (String) -> ImageBitmap? = { null },
    /** Told which words are on a Canvas and where, when somebody wants to know. */ val wrote: ((Any, Wrote) -> Unit)? = null,
)

/** The words on one Canvas, in dp. Those inside something turned or moved are left out. */
class Wrote(val width: Float, val height: Float) { val words = ArrayList<Word>() }
class Word(val text: String, val size: Float, val box: androidx.compose.ui.geometry.Rect)

/** The names a tile may use for colours, as they are in this palette. All of them can be read on a card. */
fun colorsOf(p: Palette): Map<String, Int> = (mapOf("background" to p.page, "foreground" to p.text, "muted" to p.soft, "surface" to p.tile, "border" to p.line, "white" to Color.White, "black" to Color.Black) +
    (if (p.dark) DARK else LIGHT).mapValues { Color(it.value) }).mapValues { it.value.toArgb() }
private val LIGHT = mapOf("accent" to 0xFF1560E8, "red" to 0xFFB32D2A, "green" to 0xFF1F7A3D, "yellow" to 0xFF806000, "blue" to 0xFF1560E8, "magenta" to 0xFFA03380, "cyan" to 0xFF0B6F7A, "orange" to 0xFFB04E0C, "purple" to 0xFF64479A, "brown" to 0xFF7A4B2A)
private val DARK = mapOf("accent" to 0xFF8AB8FF, "red" to 0xFFFF9A90, "green" to 0xFF8BD6A0, "yellow" to 0xFFF2CF63, "blue" to 0xFF8AB8FF, "magenta" to 0xFFF0A0D0, "cyan" to 0xFF8ADCE0, "orange" to 0xFFF3A071, "purple" to 0xFFC3A9F0, "brown" to 0xFFD9B090)

private class Paints(val colors: Map<String, Int>) {
    fun color(v: Value?): Color? = when (v) {
        is Col -> Builtins.withAlpha(v.theme?.let(colors::get) ?: v.argb, v.alpha)
        is Str -> if (v.v.startsWith("#")) parseHex(v.v) else colors[v.v]
        else -> null
    }?.let(::Color)
    fun brush(v: Value?, size: Size): Brush? {
        if (v !is Gradient) return color(v)?.let(::SolidColor)
        val all = v.colors.map { color(it) ?: Color.Transparent }
        if (all.size < 2) return all.firstOrNull()?.let(::SolidColor)
        val c = v.coords
        return if (v.radial) Brush.radialGradient(all, Offset(c[0] * size.width, c[1] * size.height), (c[2] * maxOf(size.width, size.height)).coerceAtLeast(.01f))
        else Brush.linearGradient(all, Offset(c[0] * size.width, c[1] * size.height), Offset(c[2] * size.width, c[3] * size.height))
    }
}
/** Whether things may move here now. Without it a tile shows one still moment. */
val LocalMotion = staticCompositionLocalOf { false }
/** Set by a part that needs a resting finger for itself, such as a field with words in it. Then holding doesn't open the launcher's menu. */
class Claim { var taken = false }
val LocalClaim = staticCompositionLocalOf { Claim() }

private val LocalPaints = staticCompositionLocalOf { Paints(emptyMap()) }
private val LocalUse = staticCompositionLocalOf { TileUse() }
/** Brings the whole tile into sight. */
private val LocalWhole = staticCompositionLocalOf { BringIntoViewRequester() }
/** For the whole tile. A button may be gone a moment after its tap, and what it asked for has to happen all the same. */
private val LocalWork = staticCompositionLocalOf<CoroutineScope> { error("only inside a tile") }
/** Set when the tile has one sentence for all of it, so a screen reader doesn't read every piece as well. */
private val LocalQuiet = staticCompositionLocalOf { false }

/** Draws what was worked out. Nothing in here evaluates a tile's code. */
@Composable
fun TilePicture(picture: Picture, use: TileUse, modifier: Modifier = Modifier, least: Dp = TILE_LEAST) {
    val palette = Pi.colors
    val paints = remember(palette) { Paints(colorsOf(palette)) }
    val work = rememberCoroutineScope()
    val whole = remember { BringIntoViewRequester() }
    val inner = (least - (picture.padding * 2).dp).coerceAtLeast(0.dp)
    androidx.compose.runtime.CompositionLocalProvider(LocalPaints provides paints, LocalUse provides use, LocalWork provides work, LocalWhole provides whole, LocalQuiet provides (picture.says != null), androidx.compose.material3.LocalContentColor provides palette.text) {
        Column(modifier.bringIntoViewRequester(whole).fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(palette.card).fill(picture.background, 0f, paints).touched(picture.tap, use, work).padding(room(picture.padding)).heightIn(min = inner), Arrangement.spacedBy(4.dp)) {
            // One part at the top has the whole tile, so it can put its own at the top and the bottom.
            if (picture.parts.size == 1) Box(Modifier.fillMaxWidth().heightIn(min = inner), propagateMinConstraints = true) { PartView(picture.parts[0], null, tall = true) }
            else picture.parts.forEach { key(it.key) { PartView(it, this, tall = true) } }
        }
    }
}
val TILE_LEAST = 118.dp

private fun Part.n(name: String): Double? = props[name]?.num()?.takeIf { it.isFinite() }
private fun Part.f(name: String, usual: Double): Float = (n(name) ?: usual).toFloat()
private fun Part.word(name: String): String? = props[name].textOrNull()
private fun Part.yes(name: String): Boolean = props[name]?.truthy == true
/** Compose throws on a negative or endless size. */
private fun room(n: Double): Dp = n.coerceIn(0.0, 4000.0).dp

@Composable
private fun PartView(part: Part, scope: Any?, /** Whether the height is known, so that parts can share it. */ tall: Boolean) {
    val paints = LocalPaints.current
    val m = modifierOf(part, scope, tall)
    val sized = SIZING.any { part.props[it]?.truthy == true }
    val high = part.n("height") != null || part.n("size") != null
    when (part.kind) {
        "Column" -> Column(m, up(part.word("justify"), room(part.n("gap") ?: 4.0)), when (part.word("align")) { "center" -> Alignment.CenterHorizontally; "end" -> Alignment.End; else -> Alignment.Start }) { part.parts.forEach { key(it.key) { PartView(it, this, high || tall && scope == null) } } }
        "Row" -> {
            val across = along(part.word("justify"), room(part.n("gap") ?: 8.0))
            val stand = when (part.word("align")) { "top", "start" -> Alignment.Top; "bottom", "end" -> Alignment.Bottom; else -> Alignment.CenterVertically }
            // Asked to spread its parts, a row needs the room to do it in.
            val wide = if (part.word("justify") != null && !sized && scope !is RowScope) m.fillMaxWidth() else m
            if (part.yes("wrap")) FlowRow(m, across, Arrangement.spacedBy(room(part.n("gap") ?: 8.0)), itemVerticalAlignment = stand) { part.parts.forEach { key(it.key) { PartView(it, null, high) } } }
            else Row(wide, across, stand) { part.parts.forEach { key(it.key) { PartView(it, this, high) } } }
        }
        "Box" -> Box(m, spot(part.word("align")), propagateMinConstraints = scope == null && tall) { part.parts.forEach { key(it.key) { PartView(it, null, high) } } }
        "Grid" -> GridView(m, (part.n("columns") ?: 2.0).toInt().coerceIn(1, 12), room(part.n("gap") ?: 8.0)) { part.parts.forEach { key(it.key) { Box { PartView(it, null, false) } } } }
        "Text" -> TextView(part, m, paints)
        "Button" -> {
            val ink = paints.color(part.props["color"]) ?: Pi.colors.text
            Box(m.heightIn(min = 48.dp).then(if ("background" in part.props || "border" in part.props) Modifier else Modifier.border(1.5.dp, ink, RoundedCornerShape(24.dp))).padding(horizontal = 18.dp, vertical = 10.dp), Alignment.Center) { Text(part.props["text"]?.text().orEmpty(), style = Type.button, color = ink, textAlign = TextAlign.Center) }
        }
        "Progress" -> {
            val color = paints.color(part.props["color"]) ?: accent(paints); val track = paints.color(part.props["track"]) ?: Pi.colors.tile
            val share by glide(part, "value", share(part, 100.0))
            Spacer((if (sized) m else m.fillMaxWidth().height(8.dp)).drawBehind { val r = CornerRadius(minOf(size.height, size.width) / 2); drawRoundRect(track, cornerRadius = r); if (share > 0f) drawRoundRect(color, size = Size(size.width * share, size.height), cornerRadius = r) })
        }
        "Ring" -> {
            val color = paints.color(part.props["color"]) ?: accent(paints); val track = paints.color(part.props["track"]) ?: Pi.colors.tile
            val share by glide(part, "value", share(part, 1.0)); val from = part.f("start", 0.0) - 90f; val sweep = part.f("sweep", 360.0)
            Spacer((if (sized) m else m.size(64.dp)).drawBehind {
                val t = part.f("thickness", 6.0).dp.toPx(); val d = minOf(size.width, size.height) - t
                if (d <= 0f) return@drawBehind
                val at = Offset((size.width - d) / 2, (size.height - d) / 2); val line = Line(t, cap = StrokeCap.Round)
                drawArc(track, from, sweep, false, at, Size(d, d), style = line)
                if (share > 0f) drawArc(color, from, sweep * share, false, at, Size(d, d), style = line)
            })
        }
        "Sparkline" -> {
            val color = paints.color(part.props["color"]) ?: accent(paints)
            val area = part.props["area"]?.takeIf { it.truthy }?.let { paints.color(it) ?: color.copy(alpha = .2f) }
            // A gap in the values stays a gap in the line.
            val values = remember(part) { Builtins.iterable(part.props["values"] ?: Null).map { v -> v.num()?.takeIf { it.isFinite() } } }
            Spacer((if (sized) m else m.fillMaxWidth().height(48.dp)).drawBehind { spark(values, part.n("min"), part.n("max"), color, area, part.f("thickness", 2.0).dp.toPx()) })
        }
        "Image" -> {
            val address = part.word("src")
            val load = LocalUse.current.image
            val picture by produceState<ImageBitmap?>(null, address) { value = address?.let { load(it) } }
            val shown = picture
            if (shown == null) Spacer(if (sized) m else m.size(48.dp))
            else Image(shown, null, m, contentScale = when (part.word("fit")) { "cover" -> ContentScale.Crop; "fill" -> ContentScale.FillBounds; else -> ContentScale.Fit }, colorFilter = paints.color(part.props["tint"])?.let { ColorFilter.tint(it) })
        }
        "Canvas" -> CanvasView(part, if (high || part.word("fill") == "height") (if (part.n("width") != null || part.n("size") != null || part.n("weight") != null) m else m.fillMaxWidth()) else m.fillMaxWidth().height(120.dp), paints)
        "Spacer" -> Spacer(m)
        "Slider" -> SliderView(part, if (sized) m else m.fillMaxWidth(), paints)
        "Input" -> InputView(part, if (sized) m else m.fillMaxWidth(), paints)
    }
}
@Composable private fun accent(paints: Paints) = paints.color(Str("accent")) ?: Pi.colors.link
private fun share(part: Part, usual: Double) = ((part.n("value") ?: 0.0) / (part.n("max") ?: usual).coerceAtLeast(1e-6)).coerceIn(0.0, 1.0).toFloat()
private val SIZING = setOf("width", "height", "size", "fill", "weight")

/** Spreads parts over the room there is, and keeps at least [spacing] between them. Without that they touch when there is little room. */
private class Spread(override val spacing: Dp, private val how: Arrangement.HorizontalOrVertical) : Arrangement.HorizontalOrVertical {
    private fun Density.fits(total: Int, sizes: IntArray) = if (total - sizes.sum() >= spacing.roundToPx() * (sizes.size - 1)) how else Arrangement.spacedBy(spacing)
    override fun Density.arrange(totalSize: Int, sizes: IntArray, layoutDirection: LayoutDirection, outPositions: IntArray) = with(fits(totalSize, sizes)) { arrange(totalSize, sizes, layoutDirection, outPositions) }
    override fun Density.arrange(totalSize: Int, sizes: IntArray, outPositions: IntArray) = with(fits(totalSize, sizes)) { arrange(totalSize, sizes, outPositions) }
}
private fun up(justify: String?, gap: Dp): Arrangement.Vertical = when (justify) {
    "center" -> Arrangement.spacedBy(gap, Alignment.CenterVertically); "end" -> Arrangement.spacedBy(gap, Alignment.Bottom)
    "spaceBetween" -> Spread(gap, Arrangement.SpaceBetween); "spaceAround" -> Spread(gap, Arrangement.SpaceAround); "spaceEvenly" -> Spread(gap, Arrangement.SpaceEvenly); else -> Arrangement.spacedBy(gap)
}
private fun along(justify: String?, gap: Dp): Arrangement.Horizontal = when (justify) {
    "center" -> Arrangement.spacedBy(gap, Alignment.CenterHorizontally); "end" -> Arrangement.spacedBy(gap, Alignment.End)
    "spaceBetween" -> Spread(gap, Arrangement.SpaceBetween); "spaceAround" -> Spread(gap, Arrangement.SpaceAround); "spaceEvenly" -> Spread(gap, Arrangement.SpaceEvenly); else -> Arrangement.spacedBy(gap)
}
private fun spot(align: String?): Alignment = when (align) {
    "center" -> Alignment.Center; "top" -> Alignment.TopCenter; "bottom" -> Alignment.BottomCenter; "start" -> Alignment.CenterStart; "end" -> Alignment.CenterEnd
    "topEnd" -> Alignment.TopEnd; "bottomStart" -> Alignment.BottomStart; "bottomEnd" -> Alignment.BottomEnd; else -> Alignment.TopStart
}

private fun Modifier.fill(background: Value?, radius: Float, paints: Paints): Modifier = if (background == null || background == Null) this else drawBehind { paints.brush(background, size)?.let { drawRoundRect(it, cornerRadius = CornerRadius(radius.dp.toPx())) } }

/** A touch knows where it was, in dp from the part's own corner. */
@Composable
private fun Modifier.touched(tap: Tap?, use: TileUse, work: CoroutineScope): Modifier {
    if (tap == null) return this
    val at = remember { floatArrayOf(0f, 0f) }
    return pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull()?.let { at[0] = it.position.x / density; at[1] = it.position.y / density } } }
        .clickable(role = Role.Button) { work.launch { use.touch(tap, listOf(Num(at[0].toDouble()), Num(at[1].toDouble()))) } }
}

@Composable
private fun modifierOf(part: Part, scope: Any?, tall: Boolean): Modifier {
    val p = part.props
    if (p.isEmpty() && part.tap == null) return Modifier
    val paints = LocalPaints.current
    var m: Modifier = Modifier
    part.n("weight")?.toFloat()?.takeIf { it > 0f }?.let { w ->
        // In a column whose height nobody knows, a share of the height would be nothing at all.
        if (scope is RowScope) m = with(scope) { m.weight(w) } else if (scope is ColumnScope && tall) m = with(scope) { m.weight(w) }
    }
    when (val fill = p["fill"]) { null, Null -> {}; is Str -> m = if (fill.v == "height") m.fillMaxHeight() else m.fillMaxWidth(); else -> if (fill.truthy) m = m.fillMaxSize() }
    part.n("size")?.let { m = m.size(room(it)) }
    part.n("width")?.let { val wide by glide(part, "width", it.toFloat()); m = m.width(room(wide.toDouble())) }
    part.n("height")?.let { val high by glide(part, "height", it.toFloat()); m = m.height(room(high.toDouble())) }
    (p["offset"] as? Lst)?.items?.mapNotNull { it.num()?.toFloat() }?.takeIf { it.size == 2 }?.let { (toX, toY) -> val x = glide(part, "offset", toX); val y = glide(part, "offset", toY); m = m.absoluteOffset { IntOffset((x.value * density).toInt(), (y.value * density).toInt()) } }
    val radius = part.n("radius")?.coerceIn(0.0, 4000.0)?.toFloat() ?: if ("border" in p) 12f else 0f
    if (listOf("opacity", "rotation", "scale").any { it in p }) {
        val opacity = glide(part, "opacity", part.f("opacity", 1.0)); val turn = glide(part, "rotation", part.f("rotation", 0.0)); val scale = glide(part, "scale", part.f("scale", 1.0))
        m = m.graphicsLayer { alpha = opacity.value.coerceIn(0f, 1f); rotationZ = turn.value; scaleX = scale.value; scaleY = scale.value }
    }
    if (part.yes("clip") || part.tap != null && radius > 0f) m = m.clip(RoundedCornerShape(radius.dp))
    val behind = paints.color(p["background"])
    if (behind != null && "background" in part.glides) { val color = glide(part, "background", behind); m = m.drawBehind { drawRoundRect(color.value, cornerRadius = CornerRadius(radius.dp.toPx())) } } else m = m.fill(p["background"], radius, paints)
    // A width, or just a colour.
    val edge = if (p["border"].let { it != null && it !is Num }) paints.color(p["border"]) else null
    (if (edge != null) 1.5 else part.n("border"))?.takeIf { it > 0 }?.let { m = m.border(room(it), paints.color(p["borderColor"]) ?: edge ?: Pi.colors.line, RoundedCornerShape(radius.dp)) }
    val says = p["says"]?.takeIf { it != Null }?.text()
    if (says != null) m = m.semantics(mergeDescendants = part.tap != null) { contentDescription = says }
    if (part.tap != null) m = m.touched(part.tap, LocalUse.current, LocalWork.current)
    when (val inset = p["padding"]) {
        is Lst -> inset.items.map { room(it.num() ?: 0.0) }.let { l -> if (l.size == 2) m = m.padding(PaddingValues(l[0], l[1])) else if (l.size == 4) m = m.padding(PaddingValues(l[0], l[1], l[2], l[3])) }
        else -> part.n("padding")?.let { m = m.padding(room(it)) }
    }
    return m
}

// ---- Text ----

private fun fontOf(v: Value?): FontFamily? = when (v.textOrNull()) { "serif" -> FontFamily.Serif; "mono" -> FontFamily.Monospace; "sans" -> Onest; else -> null }
private fun weightOf(weight: Value?, bold: Value?): FontWeight? = weight?.num()?.takeIf { it.isFinite() }?.let { FontWeight(it.toInt().coerceIn(1, 1000)) } ?: if (bold?.truthy == true) FontWeight.Bold else null
/** Compose throws on a size that is no number. */
private fun sizeOf(v: Value?): TextUnit? = v?.num()?.takeIf { it.isFinite() }?.coerceIn(-1000.0, 1000.0)?.sp
private fun styled(base: TextStyle, get: (String) -> Value?, size: String): TextStyle = base.copy(
    fontFamily = fontOf(get("font")) ?: base.fontFamily, fontSize = sizeOf(get(size))?.takeIf { it.value > 0 } ?: base.fontSize, fontWeight = weightOf(get("fontWeight"), get("bold")) ?: base.fontWeight,
    fontStyle = if (get("italic")?.truthy == true) FontStyle.Italic else base.fontStyle, letterSpacing = sizeOf(get("letterSpacing")) ?: base.letterSpacing,
)

@Composable
private fun TextView(part: Part, m: Modifier, paints: Paints) {
    val named = part.word("style")
    val base = when (named) { "huge" -> Type.clock; "title" -> Type.title; "heading" -> Type.heading; "label" -> Type.label; "muted" -> Type.note; "small" -> Type.tiny; else -> Type.body }
    val align = when (part.word("align")) { "center" -> TextAlign.Center; "end" -> TextAlign.End; else -> TextAlign.Start }
    val lines = part.n("maxLines")?.toInt()?.coerceAtLeast(1) ?: Int.MAX_VALUE
    val spans = part.props["spans"]?.takeIf { it != Null }
    val said = if (spans == null) AnnotatedString(part.props["text"]?.text().orEmpty()) else buildAnnotatedString {
        for (piece in Builtins.iterable(spans)) {
            val f = (piece as? Obj)?.fields
            if (f == null) append(piece.spoken()) else withStyle(styled(TextStyle(), f::get, "fontSize").copy(color = paints.color(f["color"]) ?: Color.Unspecified).toSpanStyle()) { append(f["text"]?.spoken().orEmpty()) }
        }
    }
    // Text that has a side to go to needs the room to go there.
    val wide = if (align != TextAlign.Start && SIZING.none { it in part.props }) m.fillMaxWidth() else m
    val given = paints.color(part.props["color"])
    val ink = if (given != null && "color" in part.glides) glide(part, "color", given).value else given ?: if (named == "muted") Pi.colors.soft else Color.Unspecified
    Text(said, if (LocalQuiet.current && part.tap == null) wide.semantics { hideFromAccessibility() } else wide, ink, style = styled(base, part.props::get, "fontSize"),
        textAlign = align, maxLines = lines, minLines = part.n("minLines")?.toInt()?.coerceIn(1, lines) ?: 1, overflow = TextOverflow.Ellipsis)
}
/** In a piece of a line the spaces around it count. */
private fun Value.spoken() = if (this is Str) v else text()

// ---- Gliding ----

/** `animate x: 0.3` takes that long, `animate x: spring()` swings. Where things may not move it is there at once. */
@Composable
private fun <T> howTo(part: Part, name: String): FiniteAnimationSpec<T> {
    val how = part.glides[name]
    val spring = (how as? Obj)?.fields
    return if (!LocalMotion.current) snap() else if (spring != null) spring((spring["damping"]?.num() ?: .6).coerceIn(.1, 2.0).toFloat(), (spring["stiffness"]?.num() ?: 300.0).coerceIn(10.0, 10_000.0).toFloat())
        else tween(((how?.num()?.takeIf { it.isFinite() } ?: .3).coerceIn(0.0, 30.0) * 1000).toInt())
}
@Composable private fun glide(part: Part, name: String, to: Float): State<Float> = if (name in part.glides) animateFloatAsState(to, howTo(part, name), label = name) else rememberUpdatedState(to)
@Composable private fun glide(part: Part, name: String, to: Color): State<Color> = if (name in part.glides) animateColorAsState(to, howTo(part, name), label = name) else rememberUpdatedState(to)

// ---- Sliding and typing ----

@Composable
private fun SliderView(part: Part, m: Modifier, paints: Paints) {
    val use = LocalUse.current; val claim = LocalClaim.current
    val work = LocalWork.current
    val low = part.f("min", 0.0); val high = part.f("max", 100.0).let { if (it > low) it else low + 1 }
    val step = part.n("step")?.toFloat()?.takeIf { it > 0f }
    val given = part.n("value")?.toFloat()
    /** Where the finger is or was. The tile's own value counts again once it has caught up. */
    var held by remember { mutableStateOf<Float?>(null) }
    var sliding by remember { mutableStateOf(false) }
    LaunchedEffect(given) { if (!sliding) held = null }
    LaunchedEffect(sliding, held) { if (!sliding && held != null) { delay(3_000); held = null } }
    fun at(v: Float) = (if (step == null) v else low + Math.round((v - low) / step) * step).coerceIn(low, high)
    fun tell(v: Float) { part.change?.let { work.launch { use.touch(it, listOf(Num((v * 1000.0).roundToLong() / 1000.0))) } } }
    val color = paints.color(part.props["color"]) ?: accent(paints); val track = paints.color(part.props["track"]) ?: Pi.colors.tile
    val state = SliderDefaults.colors(thumbColor = color, activeTrackColor = color, inactiveTrackColor = track)
    Slider(
        (held ?: given ?: low).coerceIn(low, high),
        { v -> val to = at(v); sliding = true; if (to != held) { held = to; if (part.yes("live")) tell(to) } },
        m.heightIn(min = 48.dp).pointerInput(claim) { awaitPointerEventScope { while (true) claim.taken = awaitPointerEvent(PointerEventPass.Initial).changes.any { it.pressed } } },
        valueRange = low..high, colors = state, onValueChangeFinished = { sliding = false; if (!part.yes("live")) held?.let(::tell) },
    )
}

@Composable
private fun InputView(part: Part, m: Modifier, paints: Paints) {
    val use = LocalUse.current; val claim = LocalClaim.current; val focus = LocalFocusManager.current; val whole = LocalWhole.current
    val work = LocalWork.current
    val given = part.word("text")
    var field by remember { mutableStateOf(TextFieldValue(given.orEmpty(), TextRange(given.orEmpty().length))) }
    /** Told to the tile, which says it back a moment later. By then the owner has typed on, so that mustn't count as news. */
    val told = remember { ArrayList<String>() }
    LaunchedEffect(given) { if (given != null) { val back = told.indexOf(given); if (back >= 0) repeat(back + 1) { told.removeAt(0) } else if (given != field.text) field = TextFieldValue(given, TextRange(given.length)) } }
    val lines = part.n("lines")?.toInt()?.coerceIn(1, 12) ?: 1
    val hint = part.word("placeholder").orEmpty()
    val ink = paints.color(part.props["color"]) ?: Pi.colors.text
    val style = styled(Type.row.copy(fontWeight = FontWeight(400)), part.props::get, "fontSize").copy(color = ink)
    fun send() {
        val words = field.text
        val submit = part.submit ?: return
        if (words.isBlank()) return
        focus.clearFocus()
        work.launch {
            if (use.touch(submit, listOf(Str(words)))) { if (part.yes("clear")) { field = TextFieldValue(""); told.clear() } }
            // It couldn't be sent, so the words stay, whatever the tile does with its own copy.
            else { told += ""; field = TextFieldValue(words, TextRange(words.length)) }
            // What the tile makes of it may be below the field. The keyboard goes first.
            delay(400); whole.bringIntoView()
        }
    }
    DisposableEffect(claim) { onDispose { claim.taken = false } }
    Row(m.then(if ("background" in part.props) Modifier else Modifier.clip(RoundedCornerShape(18.dp)).background(Pi.colors.tile)), verticalAlignment = Alignment.CenterVertically) {
        BasicTextField(
            field, { v -> val news = v.text != field.text; field = v; if (news) part.change?.let { told += v.text; work.launch { use.touch(it, listOf(Str(v.text))) } } },
            Modifier.weight(1f).onFocusChanged { claim.taken = it.isFocused }.then(if (part.props["says"].textOrNull() == null && hint.isNotEmpty()) Modifier.semantics { contentDescription = hint } else Modifier),
            textStyle = style, cursorBrush = SolidColor(ink), singleLine = lines == 1, maxLines = lines, minLines = 1,
            keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = if (part.submit != null && lines == 1) ImeAction.Send else ImeAction.Default), keyboardActions = KeyboardActions(onSend = { send() }),
        ) { inner -> Box(Modifier.heightIn(min = 48.dp).padding(horizontal = 14.dp, vertical = 12.dp), Alignment.CenterStart) { if (field.text.isEmpty()) Text(hint, style = style, color = Pi.colors.soft); inner() } }
        if (part.submit != null && field.text.isNotBlank()) IconTap(Paths.up, "Send", { send() })
    }
}

// ---- Grid, line and canvas ----

@Composable
private fun GridView(m: Modifier, columns: Int, gap: Dp, content: @Composable () -> Unit) = Layout(content, m.fillMaxWidth()) { all, room ->
    val g = gap.roundToPx()
    val cell = ((room.maxWidth - g * (columns - 1)) / columns).coerceAtLeast(0)
    val rows = all.map { it.measure(Constraints.fixedWidth(cell)) }.chunked(columns)
    val heights = rows.map { row -> row.maxOf { it.height } }
    layout(room.maxWidth, (heights.sum() + g * (rows.size - 1).coerceAtLeast(0)).coerceAtLeast(room.minHeight)) {
        var y = 0
        rows.forEachIndexed { i, row -> row.forEachIndexed { at, one -> one.placeRelative(at * (cell + g), y) }; y += heights[i] + g }
    }
}

private fun DrawScope.spark(values: List<Double?>, min: Double?, max: Double?, color: Color, area: Color?, thick: Float) {
    val known = values.filterNotNull()
    if (known.size < 2) return
    // Its own lowest is the bottom. A line that starts at zero hides what a temperature or a price does.
    val low = min ?: known.min(); val high = (max ?: known.max()).let { if (it > low) it else low + 1 }
    val half = thick / 2
    fun x(i: Int) = half + (size.width - thick) * i / (values.size - 1)
    fun y(v: Double) = half + (size.height - thick) * (1 - ((v - low) / (high - low)).coerceIn(0.0, 1.0).toFloat())
    var i = 0
    while (i < values.size) {
        if (values[i] == null) { i++; continue }
        val from = i
        val line = Path().apply { moveTo(x(i), y(values[i]!!)); i++; while (i < values.size && values[i] != null) { lineTo(x(i), y(values[i]!!)); i++ } }
        if (area != null) drawPath(Path().apply { addPath(line); lineTo(x(i - 1), size.height); lineTo(x(from), size.height); close() }, area)
        drawPath(line, color, style = Line(thick, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

/** Thirty a second, and a little early rather than one screen frame late. */
private const val FRAME = 30_000_000L

@Composable
private fun CanvasView(part: Part, m: Modifier, paints: Paints) {
    val use = LocalUse.current
    val texts = rememberTextMeasurer(64)
    var room by remember { mutableStateOf(IntSize.Zero) }
    var drawn by remember { mutableStateOf(emptyList<Stroke>()) }
    val density = androidx.compose.ui.platform.LocalDensity.current
    val canvas = part.canvas
    val motion = LocalMotion.current && canvas?.moves == true
    /** Seconds it has been moving. It goes on from there after a pause and with new data. */
    val moved = remember { doubleArrayOf(0.0) }
    // Worked out again for a new size or new data. Until that is done the last drawing stays.
    LaunchedEffect(canvas, room, motion) {
        if (canvas == null || room.width <= 0 || room.height <= 0) return@LaunchedEffect
        val wide = (room.width / density.density).toDouble(); val high = (room.height / density.density).toDouble()
        use.strokes(canvas, wide, high, if (motion || moved[0] > 0) moved[0] else Tile.STILL)?.let { drawn = it }
        if (!motion) return@LaunchedEffect
        // One at a time: a drawing that takes long is drawn less often, and nothing waits in line.
        var last = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            if (now - last < FRAME) continue
            moved[0] += (now - last).coerceAtMost(200_000_000L) / 1e9; last = now
            drawn = use.strokes(canvas, wide, high, moved[0]) ?: return@LaunchedEffect
        }
    }
    val ink = Pi.colors.text
    Spacer(m.onSizeChanged { room = it }.drawBehind { scale(density.density, density.density, Offset.Zero) { Wrote(size.width / density.density, size.height / density.density).let { wrote -> with(Painter(paints, texts, ink, this@drawBehind, wrote)) { paint(drawn) }; if (canvas != null) use.wrote?.invoke(canvas, wrote) } } })
}

/** Draws strokes in dp, on a scope that was scaled to that. */
private class Painter(private val paints: Paints, private val texts: TextMeasurer, private val ink: Color, private val outer: DrawScope, private val wrote: Wrote) {
    private var deep = 0
    private fun DrawScope.within(all: List<Stroke>) { deep++; paint(all); deep-- }
    private fun Stroke.at(i: Int): Float = args.getOrNull(i)?.num()?.takeIf { it.isFinite() }?.toFloat() ?: 0f
    private fun Stroke.told(name: String): Float? = named[name]?.num()?.takeIf { it.isFinite() }?.toFloat()
    private val whole = Size(1f, 1f)

    fun DrawScope.paint(all: List<Stroke>) { for (one in all) stroke(one) }

    private fun DrawScope.stroke(s: Stroke) {
        when (s.op) {
            "translate" -> return translate(s.at(0), s.at(1)) { within(s.inside) }
            "rotate" -> return rotate(s.at(0), Offset(s.at(1), s.at(2))) { within(s.inside) }
            "scale" -> return scale(s.at(0), if (s.args.size > 1) s.at(1) else s.at(0), Offset(s.at(2), s.at(3))) { within(s.inside) }
            "clip" -> return clipRect(s.at(0), s.at(1), s.at(0) + s.at(2), s.at(1) + s.at(3)) { within(s.inside) }
            "text" -> return words(s)
        }
        val line = paints.brush(s.named["stroke"], whole)
        val plain = if (line == null && "fill" !in s.named) paints.brush(s.named["color"], whole) ?: SolidColor(ink) else null
        val fill = paints.brush(s.named["fill"], whole) ?: plain
        val width = s.told("width") ?: 1f
        val cap = when (s.named["cap"].textOrNull()) { "round" -> StrokeCap.Round; "square" -> StrokeCap.Square; else -> StrokeCap.Butt }
        val ways: List<Pair<Brush, DrawStyle>> = listOfNotNull(fill?.let { it to Fill }, line?.let { it to Line(width, cap = cap, join = StrokeJoin.Round) })
        when (s.op) {
            "rect" -> for ((b, how) in ways) drawRoundRect(b, Offset(s.at(0), s.at(1)), Size(s.at(2).coerceAtLeast(0f), s.at(3).coerceAtLeast(0f)), CornerRadius(s.told("radius") ?: 0f), style = how)
            "circle" -> for ((b, how) in ways) drawCircle(b, s.at(2).coerceAtLeast(0f), Offset(s.at(0), s.at(1)), style = how)
            "arc" -> s.at(2).coerceAtLeast(0f).let { r -> for ((b, how) in ways) drawArc(b, s.at(3) - 90f, s.at(4), how is Fill, Offset(s.at(0) - r, s.at(1) - r), Size(2 * r, 2 * r), style = how) }
            "line" -> drawLine(line ?: fill!!, Offset(s.at(0), s.at(1)), Offset(s.at(2), s.at(3)), width, cap)
            "path" -> {
                val points = Builtins.iterable(s.args[0]).mapNotNull { p -> (if (p is Obj) listOf(p.fields["x"], p.fields["y"]) else (p as? Lst)?.items)?.takeIf { it.size >= 2 }?.let { (x, y) -> x?.num()?.let { a -> y?.num()?.let { b -> Offset(a.toFloat(), b.toFloat()) } } } }.filter { it.x.isFinite() && it.y.isFinite() }
                if (points.size < 2) return
                val path = Path().apply { moveTo(points[0].x, points[0].y); points.drop(1).forEach { lineTo(it.x, it.y) }; if (s.named["closed"]?.truthy == true) close() }
                // A path that was only given a colour is a line. It is filled when that is asked for.
                if (plain != null) drawPath(path, plain, style = Line(width, cap = cap, join = StrokeJoin.Round)) else for ((b, how) in ways) drawPath(path, b, style = how)
            }
            "sprite" -> {
                val art = Sprite.parse(s.args[0]); val palette = (s.named["palette"] as? Obj)?.fields; val cell = s.at(3)
                // On whole pixels, so there are no seams between the squares.
                fun snap(v: Float) = Math.round(v * outer.density) / outer.density
                for (i in 0 until art.size) {
                    val b = if (palette == null) fill else paints.brush(palette[art.letters[i].toString()], whole)
                    val col = art.runs[3 * i]; val row = art.runs[3 * i + 1]
                    val left = snap(s.at(1) + col * cell); val top = snap(s.at(2) + row * cell)
                    if (b != null) drawRect(b, Offset(left, top), Size(snap(s.at(1) + (col + art.runs[3 * i + 2]) * cell) - left, snap(s.at(2) + (row + 1) * cell) - top))
                }
            }
        }
    }

    /** [Stroke.at] 1 and 2 are where the text stands: its side or middle across, and its middle down. */
    private fun DrawScope.words(s: Stroke) {
        val color = paints.color(s.named["color"]) ?: paints.color(s.named["fill"]) ?: ink
        val laid = texts.measure(AnnotatedString(s.args[0].text()), styled(Type.tiny, s.named::get, "size"), density = Density(outer.density, outer.fontScale), layoutDirection = outer.layoutDirection)
        val wide = laid.size.width / outer.density
        val x = when (s.named["align"].textOrNull()) { "center" -> s.at(1) - wide / 2; "end" -> s.at(1) - wide; else -> s.at(1) }
        val y = s.at(2) - laid.size.height / outer.density / 2
        if (deep == 0 && laid.layoutInput.text.isNotBlank()) wrote.words += Word(laid.layoutInput.text.text, laid.layoutInput.style.fontSize.value, androidx.compose.ui.geometry.Rect(x, y, x + wide, y + laid.size.height / outer.density))
        scale(1 / outer.density, 1 / outer.density, Offset.Zero) { drawText(laid, color, Offset(x * outer.density, y * outer.density)) }
    }
}
