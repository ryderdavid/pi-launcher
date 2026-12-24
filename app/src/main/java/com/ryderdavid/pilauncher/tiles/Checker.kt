package com.ryderdavid.pilauncher.tiles

import android.graphics.Bitmap
import android.util.Base64
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.ryderdavid.pilauncher.ui.Ink
import com.ryderdavid.pilauncher.ui.PiTheme
import com.ryderdavid.pilauncher.ui.Type
import com.ryderdavid.pilauncher.ui.paletteOf
import com.ryderdavid.pilauncher.widgets.Size
import dev.omalauncher.widgets.lang.FALSE
import dev.omalauncher.widgets.lang.Global
import dev.omalauncher.widgets.lang.Null
import dev.omalauncher.widgets.lang.Obj
import dev.omalauncher.widgets.lang.Program
import dev.omalauncher.widgets.lang.SourceKind
import dev.omalauncher.widgets.lang.TRUE
import dev.omalauncher.widgets.lang.Value
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import java.io.ByteArrayOutputStream
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.roundToInt

/** A tile that Pi wrote and nobody has seen yet. */
@Serializable data class Draft(val id: String, val size: String = "wide", val text: String, /** What its scripts printed when the Mac tried them. */ val scripts: Map<String, ScriptSaid> = emptyMap(), /** Servers the owner has said yes to. */ val servers: List<String> = emptyList(), /** The one it changes. */ val tile: String? = null)
/** What came of trying one. With [servers] it wasn't tried: they would get text from the owner's chats or notifications, and the owner is asked first. With errors it doesn't work. Notes are for Pi to weigh against what the owner asked for. */
@Serializable data class Checked(val errors: List<String> = emptyList(), val notes: List<String> = emptyList(), val samples: Map<String, String> = emptyMap(), /** A PNG, in base64. */ val picture: String? = null, /** In dp. */ val height: Int? = null, val servers: List<String> = emptyList())

/** How tiles look on this phone now. */
class Looks(val wide: Int, val dark: Boolean, val fontScale: Float, /** What a page can show of a tile, in dp. */ val tall: Int = 640)

/** Tries a draft the way the owner would see it, with their own data. */
class Checker(private val stage: Stage, private val feeds: Feeds, private val pool: CoroutineDispatcher = Dispatchers.Default, /** Finding out where the phone is can take 12 seconds alone. */ private val patience: Long = 16_000, /** What the owner has put into a tile. */ private val held: (String) -> Map<String, Value> = { emptyMap() }, private val looks: () -> Looks) {
    suspend fun check(draft: Draft): Checked {
        val saved = draft.tile?.let(held).orEmpty()
        val trial = withContext(pool) { Trial(draft.text, saved) }
        val program = trial.program ?: return Checked(trial.errors)
        val asks = program.leaks.filter { it !in draft.servers }
        if (asks.isNotEmpty()) return Checked(servers = asks)
        val looks = looks()
        val size = Size.entries.firstOrNull { it.name.equals(draft.size, true) } ?: Size.Wide
        val wide = if (size == Size.Small) (looks.wide - 10) / 2 else looks.wide
        val place = Place(wide.toDouble(), (if (size == Size.Page) looks.tall else usual(size).value.toInt()).toDouble(), size.name.lowercase(), colorsOf(paletteOf(looks.dark)))
        val values = if (program.sources.isEmpty()) emptyMap() else gather(draft, program, place, saved)
        withContext(pool) { trial.run(values, place) }
        if (trial.errors.isEmpty()) draw(trial, values, place, looks, size, only = program.sources.all { it.kind == SourceKind.CLOCK }).let { (picture, height) -> return Checked(trial.errors, trial.notes.distinct().take(NOTES), trial.samples(values).toMap(), picture, height) }
        return Checked(trial.errors, trial.notes.distinct().take(NOTES), trial.samples(values).toMap())
    }

    /** What every source says now. One that takes too long counts as nothing yet. */
    private suspend fun gather(draft: Draft, program: Program, place: Place, saved: Map<String, Value>): Map<Global.Source, Value> = coroutineScope {
        val live = LiveTile(draft.text, { source, asks, headers -> if (source.kind == SourceKind.SCRIPT && asks in draft.scripts) flowOf(feeds.said(draft.scripts.getValue(asks!!), source.json)) else feeds.follow(source, asks, headers) }, pool, program = program, saved = saved)
        val work = launch { live.follow(flowOf(place)) }
        fun settled(v: Value?) = (v as? Obj)?.fields?.let { it["time"] != null || it["there"] == TRUE || it["allowed"] == FALSE || (it["error"] ?: Null) != Null } == true
        withTimeoutOrNull(patience) { live.heard.first { heard -> heard.size == program.sources.size && heard.all { (source, v) -> source.kind in AT_ONCE || settled(v) } } }
        work.cancel()
        live.heard.value
    }

    /** Draws it now, with nothing yet and with old data, side by side, and looks at what came of it. */
    private suspend fun draw(trial: Trial, values: Map<Global.Source, Value>, place: Place, looks: Looks, size: Size, only: Boolean): Pair<String?, Int?> {
        @OptIn(ExperimentalCoroutinesApi::class) val line = pool.limitedParallelism(1)
        val states = if (only) listOf(State.Now) else listOf(State.Now, State.Nothing, State.Old)
        // What the picture has to wait for: every drawing worked out and then painted, and every picture there or given up.
        val drawn = Collections.synchronizedSet(HashSet<Pair<State, Any>>())
        val loaded = AtomicInteger()
        val lost = Collections.synchronizedSet(LinkedHashSet<String>())
        val written = Collections.synchronizedMap(HashMap<Pair<State, Any>, Wrote>())
        val shown = states.map { state ->
            val tile = trial.tile(values, state)
            val picture = try { withContext(line) { tile.work(place) } } catch (e: TileFault) { trial.fail(state.says, e); return null to null }
            Triple(state, picture, TileUse(
                strokes = { canvas, w, h, time -> withContext(line) { try { canvas.work(w, h, time) } catch (e: TileFault) { trial.fail(state.says, e); null } }.also { written.remove(state to canvas); drawn += state to canvas; if (it.isNullOrEmpty()) written[state to canvas] = Wrote(0f, 0f) } },
                image = { url -> feeds.picture(url).also { if (it == null) lost += url; loaded.incrementAndGet() } },
                wrote = { canvas, all -> if (state to canvas in drawn) written[state to canvas] = all },
            ))
        }
        val spots = HashMap<State, Rect>()
        fun count(parts: List<Part>, which: (Part) -> Boolean): Int = parts.sumOf { (if (which(it)) 1 else 0) + count(it.parts, which) }
        val drawings = shown.sumOf { count(it.second.parts) { part -> part.canvas != null } }
        val images = shown.sumOf { count(it.second.parts) { part -> part.kind == "Image" && (part.props["src"] ?: Null) != Null } }
        val density = Density(SCALE, looks.fontScale)
        val across = states.size * (place.width.toInt() + GAP) + GAP
        val result = stage.show((across * SCALE).roundToInt(), ((if (size == Size.Page) 2 * looks.tall else TALLEST) * SCALE).roundToInt(), {
            CompositionLocalProvider(LocalDensity provides density) {
                PiTheme(looks.dark) {
                    Row(Modifier.fillMaxSize().background(Ink.night).padding(GAP.dp), Arrangement.spacedBy(GAP.dp)) {
                        for ((state, picture, use) in shown) Column(Modifier.width(place.width.dp).wrapContentSize(Alignment.TopStart, unbounded = true).width(place.width.dp), Arrangement.spacedBy(6.dp)) {
                            Text(state.title, style = Type.note, color = Color.White)
                            Box(Modifier.onGloballyPositioned { spots[state] = Rect(it.positionInRoot(), androidx.compose.ui.geometry.Size(it.size.width.toFloat(), it.size.height.toFloat())) }) { TilePicture(picture, use, least = if (size == Size.Page) looks.tall.dp else TILE_LEAST) }
                        }
                    }
                }
            }
        }) { view, shoot ->
            // One without any room is never painted, so this ends by itself too.
            val end = System.nanoTime() + 8_000_000_000
            while ((spots.size < states.size || written.size < drawings || loaded.get() < images) && System.nanoTime() < end) delay(30)
            // And then the frame has to get to the display.
            delay(250)
            val bitmap = shoot()
            val root = (view.getChildAt(0) as? RootForTest)?.semanticsOwner?.unmergedRootSemanticsNode
            withContext(pool) {
                // The present tells the most. The others only add what is wrong with them alone.
                for (state in states) spots[state]?.let { spot -> trial.notes += Look(root, bitmap, spot, written.filterKeys { it.first == state }.values).notes().filter { it !in trial.notes }.map { if (state == State.Now) it else "${it.removeSuffix(".")}, ${state.says}." } }
                val tall = spots.values.maxOfOrNull { it.bottom } ?: 0f
                bitmap?.let { whole ->
                    val cut = Bitmap.createBitmap(whole, 0, 0, whole.width, (tall + GAP * SCALE).roundToInt().coerceIn(1, whole.height))
                    ByteArrayOutputStream().also { cut.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray().let { Base64.encodeToString(it, Base64.NO_WRAP) }
                } to spots[State.Now]?.let { (it.height / SCALE).roundToInt() }
            }
        }
        for (url in lost) trial.notes += "The picture at ${url.take(120)} didn't load."
        val height = result?.second
        if (height != null && size == Size.Page) { if (height > looks.tall + 1) trial.notes += "It is $height dp tall, and ${looks.tall} can be seen without scrolling." }
        else if (height != null && height > usual(size).value * 1.5) trial.notes += "It is $height dp tall, and a ${size.name.lowercase()} one is usually ${usual(size).value.toInt()}."
        if (result?.first == null) trial.notes += "It couldn't be drawn this time, so nobody has looked at it."
        return result?.first to height
    }

    /** What is on the phone itself answers at once, also when there is nothing. */
    private val AT_ONCE = setOf(SourceKind.MEDIA, SourceKind.NOTES, SourceKind.CHATS)

    private companion object { const val SCALE = 1.5f; const val GAP = 12; const val TALLEST = 1000; const val NOTES = 14 }
}

/** Reads what is on the drawn tile. */
private class Look(private val root: SemanticsNode?, private val picture: Bitmap?, private val spot: Rect, private val written: Collection<Wrote>) {
    private val notes = LinkedHashSet<String>()
    fun notes(): Set<String> {
        fun each(node: SemanticsNode) { if (node.positionInRoot.x >= spot.left - 1 && node.positionInRoot.x < spot.right && node.positionInRoot.y >= spot.top - 1) at(node); node.children.forEach(::each) }
        root?.let(::each)
        for (all in written) onCanvas(all)
        return notes
    }
    private fun name(text: String) = "\"${text.replace('\n', ' ').take(40)}\""

    private fun at(node: SemanticsNode) {
        val laid = ArrayList<TextLayoutResult>().also { node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(it) }.firstOrNull()
        val density = node.layoutInfo.density.density
        if (laid != null && laid.layoutInput.text.isNotBlank()) {
            val text = laid.layoutInput.text.text
            val box = Rect(node.positionInRoot, androidx.compose.ui.geometry.Size(node.size.width.toFloat(), node.size.height.toFloat()))
            if (isCut(laid) || box.width < 1 || box.right > spot.right + 1) notes += "${name(text)} is cut off or has no room."
            val sizes = laid.layoutInput.text.spanStyles.map { it.item.fontSize } + laid.layoutInput.style.fontSize
            sizes.filter { it.isSp }.minOfOrNull { it.value }?.let { if (it < 12.9f) notes += "${name(text)} is ${number(it)} sp. The app's smallest text is 13." }
            contrast(box, laid.layoutInput.style.color)?.let { found ->
                val large = laid.layoutInput.style.fontSize.value.let { it >= 24 || it >= 18.6f && (laid.layoutInput.style.fontWeight?.weight ?: 400) >= 700 }
                if (found < if (large) 3f else 4.5f) notes += "${name(text)} is hard to read on what is behind it: contrast ${number(found)}, and it should be ${if (large) "3" else "4.5"}."
            }
        }
        val typed = node.config.getOrNull(SemanticsActions.SetText) != null
        if ((typed || node.config.getOrNull(SemanticsActions.SetProgress) != null) && node.config.getOrNull(SemanticsProperties.ContentDescription) == null)
            notes += if (typed) "A field to type in has no placeholder, so nobody knows what goes there." else "A Slider has no says:, so a screen reader can't tell what it is for."
        if (!typed && node.config.getOrNull(SemanticsActions.OnClick) != null) {
            val (w, h) = (node.size.width / density).roundToInt() to (node.size.height / density).roundToInt()
            fun said(n: SemanticsNode): String? = n.config.getOrNull(SemanticsProperties.Text)?.joinToString() ?: n.children.firstNotNullOfOrNull(::said)
            if (w < 47 || h < 47) notes += "${said(node)?.let(::name) ?: "Something"} that can be tapped is $w by $h dp. A finger needs 48."
        }
    }
    private fun number(n: Float) = ((n * 10).roundToInt() / 10.0).toString().removeSuffix(".0")

    /** Between the text's own colour and the one that is most around it. */
    private fun contrast(box: Rect, ink: Color): Float? {
        val whole = picture ?: return null
        val solid = ink.takeOrElse { return null }
        if (solid.alpha < .99f) return null
        val (l, t, r, b) = listOf(box.left.toInt().coerceAtLeast(0), box.top.toInt().coerceAtLeast(0), box.right.toInt().coerceAtMost(whole.width), box.bottom.toInt().coerceAtMost(whole.height))
        if (r - l < 2 || b - t < 2) return null
        val seen = HashMap<Int, Int>()
        for (y in t until b step maxOf(1, (b - t) / 24)) for (x in l until r step maxOf(1, (r - l) / 60)) seen.merge(whole.getPixel(x, y), 1, Int::plus)
        val behind = Color(seen.maxByOrNull { it.value }?.key ?: return null)
        val (light, dark) = listOf(solid.luminance(), behind.luminance()).sortedDescending()
        return (light + .05f) / (dark + .05f)
    }

    private fun onCanvas(all: Wrote) {
        for (word in all.words) {
            if (word.size < 12.9f) notes += "${name(word.text)} on a Canvas is ${number(word.size)} sp. The app's smallest text is 13."
            // A line is taller than its letters, so a little of it may stand out above and below.
            val spare = word.box.height / 4
            if (word.box.left < -1 || word.box.top < -spare || word.box.right > all.width + 1 || word.box.bottom > all.height + spare) notes += "${name(word.text)} runs over the edge of its Canvas."
        }
        all.words.forEachIndexed { i, a -> all.words.drop(i + 1).firstOrNull { b -> a.box.deflate(1f).overlaps(b.box.deflate(1f)) }?.let { b -> notes += "${name(a.text)} and ${name(b.text)} lie over each other on a Canvas." } }
    }
}

/**
 * True when some of the text can't be seen. Compose's own hasVisualOverflow also says yes for text that is narrower than the room it was
 * offered, and centred lines are measured from the edge of that room. So each line's own width is compared here.
 */
internal fun isCut(text: TextLayoutResult): Boolean {
    val last = text.lineCount - 1
    return (0..last).any { text.isLineEllipsized(it) || text.getLineRight(it) - text.getLineLeft(it) > text.size.width + 1 } ||
        text.getLineBottom(last) > text.size.height + 1 || text.getLineEnd(last) < text.layoutInput.text.length
}
