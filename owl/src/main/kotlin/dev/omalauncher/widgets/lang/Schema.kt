package dev.omalauncher.widgets.lang

internal enum class Children { NONE, UI, DRAW }

internal class Kind(
    val props: Set<String>,
    val children: Children,
)

internal class DrawOp(
    val arity: IntRange,
    val group: Boolean = false,
)

/** The parts a tile is made of. */
internal val KINDS: Map<String, Kind> =
    mapOf(
        "Column" to Kind(setOf("gap", "align", "justify"), Children.UI),
        "Row" to Kind(setOf("gap", "align", "justify", "wrap"), Children.UI),
        "Box" to Kind(setOf("align"), Children.UI),
        "Grid" to Kind(setOf("columns", "gap"), Children.UI),
        "Text" to Kind(setOf("text", "style", "color", "fontSize", "bold", "italic", "font", "align", "maxLines", "minLines", "spans", "fontWeight", "letterSpacing"), Children.NONE),
        "Image" to Kind(setOf("src", "fit", "tint"), Children.NONE),
        "Button" to Kind(setOf("text", "color"), Children.NONE),
        "Progress" to Kind(setOf("value", "max", "color", "track"), Children.NONE),
        "Ring" to Kind(setOf("value", "max", "color", "track", "thickness", "start", "sweep"), Children.NONE),
        "Sparkline" to Kind(setOf("values", "min", "max", "color", "area", "thickness"), Children.NONE),
        "Canvas" to Kind(emptySet(), Children.DRAW),
        "Spacer" to Kind(emptySet(), Children.NONE),
        "Slider" to Kind(setOf("value", "min", "max", "step", "live", "color", "track"), Children.NONE),
        "Input" to Kind(setOf("text", "placeholder", "lines", "clear", "color", "fontSize", "font"), Children.NONE),
    )

/** What every part takes. `says` is what a screen reader says for it. */
internal val COMMON =
    setOf(
        "width", "height", "size", "fill", "weight", "padding", "background", "border", "borderColor",
        "radius", "opacity", "rotation", "scale", "offset", "clip", "visible", "says",
    )

internal val ALIGN = setOf("start", "center", "end", "top", "bottom", "topStart", "topEnd", "bottomStart", "bottomEnd")

internal val ENUMS =
    mapOf(
        "style" to setOf("huge", "title", "heading", "body", "label", "muted", "small"),
        "align" to ALIGN,
        "justify" to setOf("start", "center", "end", "spaceBetween", "spaceAround", "spaceEvenly"),
        "fit" to setOf("contain", "cover", "fill"),
        "font" to setOf("sans", "serif", "mono"),
        "fill" to setOf("width", "height"),
        "cap" to setOf("round", "butt", "square"),
    )

internal val DRAW: Map<String, DrawOp> =
    mapOf(
        "rect" to DrawOp(4..4),
        "circle" to DrawOp(3..3),
        "arc" to DrawOp(5..5),
        "line" to DrawOp(4..4),
        "path" to DrawOp(1..1),
        "text" to DrawOp(3..3),
        "sprite" to DrawOp(4..4),
        "translate" to DrawOp(2..2, group = true),
        "rotate" to DrawOp(1..3, group = true),
        "scale" to DrawOp(1..4, group = true),
        "clip" to DrawOp(4..4, group = true),
    )

internal val DRAW_NAMED = setOf("fill", "stroke", "width", "cap", "radius", "closed", "size", "color", "align", "bold", "palette", "font", "fontWeight", "italic", "letterSpacing")

internal val TILE_PROPS = setOf("size", "padding", "background", "says", "version")

internal val SIZES = setOf("small", "wide", "large", "page")

/** Set by where the tile stands. */
internal val PLACE = setOf("tileWidth", "tileHeight", "tileSize")

internal val PI_SOURCES = setOf("sky", "house", "script", "media", "notifications", "chats", "from")

internal val TAP_PARAMS = listOf("x", "y")

/** What can glide to a new value: `animate opacity: 0.3`. */
internal val GLIDES = setOf("opacity", "rotation", "scale", "offset", "width", "height", "value", "color", "background")

/** What a tap can do, with how many values each takes and how it is written. */
internal class Deed(
    val arity: IntRange,
    val usage: String,
)

internal val HOUSE_WORDS = setOf("toggle", "on", "off", "dim", "heat", "open", "close", "run")

internal val MEDIA_WORDS = setOf("toggle", "play", "pause", "next", "previous", "seek", "speed", "open")

internal val NOTE_WORDS = setOf("open", "dismiss", "press", "clear")

internal val DEEDS =
    mapOf(
        "open" to Deed(1..1, "open(\"Spotify\") opens an app, by its name or package"),
        "link" to Deed(1..1, "link(\"https://...\") opens a web page"),
        "call" to Deed(1..1, "call(\"+1 555 0100\") calls a number"),
        "house" to Deed(1..3, "house(\"light.kitchen\"), house(\"light.kitchen\", \"off\") or house(\"light.kitchen\", \"dim\", 40)"),
        "job" to Deed(1..1, "job(\"Morning brief\") runs one of Pi's jobs"),
        "ask" to Deed(1..1, "ask(\"What's on tonight?\") asks Pi"),
        "media" to Deed(1..2, "media(\"toggle\"), and also play, pause, next, previous, open, media(\"seek\", 90) or media(\"speed\", 1.5)"),
        "notification" to Deed(1..3, "notification(\"open\", n.key), notification(\"dismiss\", n.key) or notification(\"press\", n.key, 0) for its first button, notification(\"clear\") for all of them, notification(\"clear\", n.app) for those of one app"),
        "reply" to Deed(2..2, "reply(chat.id, value) sends an answer in the chat's own app"),
        "refresh" to Deed(0..0, "refresh() reads every source again"),
    )

/** Things other files of this kind can do and a tile can't, with what to do instead. */
internal val NOT_HERE =
    mapOf(
        "Flow" to "use Row { wrap: true }",
        "Popup" to "a tile has no popups; show or hide parts with a state",
        "Shader" to "a tile has no shaders; draw it on a Canvas",
        "Terminal" to "a tile has no terminal; read a script with pi.script(\"name\")",
        "Browser" to "a tile has no web view; read the data with http(\"https://...\")",
        "screen" to "a tile has one face; show another view with a state",
        "cmd" to "a tile runs no commands; hand in a script and read it with pi.script(\"name\")",
        "stream" to "a tile runs no commands; hand in a script and read it with pi.script(\"name\")",
        "file" to "a tile reads no files; hand in a script and read it with pi.script(\"name\")",
        "ws" to "a tile reads a web address every so often: http(\"https://...\") every 30s",
        "run" to "a tap runs no commands; it can ${DEEDS.keys.joinToString()}",
        "post" to "a tap sends nothing to the web; it can ${DEEDS.keys.joinToString()}",
        "url" to "it's link(\"https://...\")",
        "androidApp" to "it's open(\"Spotify\")",
        "history" to "a tile keeps no samples; let a script keep them",
        "prev" to "a tile keeps no samples; let a script keep them",
        // Habits from other languages.
        "concat" to "join two lists or texts with +",
        "slice" to "use take(list, n) and drop(list, n), or sub(text, from, to)",
        "substring" to "it's sub(text, from, to)",
        "includes" to "it's contains(list, x)",
        "some" to "it's any(list, x => ...)",
        "every" to "it's all(list, x => ...)",
        "findIndex" to "it's indexOf(list, x)",
        "forEach" to "repeat parts with for x in list { ... }",
        "toFixed" to "it's fixed(x, digits)",
        "toString" to "it's str(x)",
        "parseInt" to "it's int(x)",
        "parseFloat" to "it's num(x)",
        "toUpperCase" to "it's upper(text)",
        "toLowerCase" to "it's lower(text)",
        "flatMap" to "it's flatten(map(list, x => ...))",
    )
