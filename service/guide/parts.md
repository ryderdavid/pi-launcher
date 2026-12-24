# The parts of a tile

At the top of a tile: `size` (small, wide, large, page), `padding` (16, here only one number), `background`, `says`, `version` (1), and `onTap` for the whole tile.
A tile grows taller with what is in it. `tileWidth` and `tileHeight` are the room inside, about 320 wide for wide and large and about 140 for small. `tileSize` is "small", "wide", "large" or "page".

A `page` has a whole page of the launcher to itself, about 350 wide and 640 high. `tileHeight` is what can be seen without scrolling. One Column at the top gets all of that height, so `weight` works in it and `justify: spaceBetween` spreads things. Use the room: one strong picture or drawing across the full width, then what matters next, then detail. Group by nearness and size rather than putting everything in boxes. Everything important is seen without scrolling. With `padding: 0` a picture can go right to the edges.

- `Column`: gap (4), align (start, center, end), justify
- `Row`: gap (8), align (center; top, bottom), justify (start, center, end, spaceBetween, spaceAround, spaceEvenly), wrap (true goes on in a new line)
- `Box`: puts parts over each other. align (topStart, top, topEnd, start, center, end, bottomStart, bottom, bottomEnd)
- `Grid`: columns (2), gap (8)
- `Text`: text; style: huge (52), title (27), heading (21), body (15), label (15, bold), muted (14, softer), small (13); color, fontSize, fontWeight (400 to 700), bold, italic, font (sans, serif, mono), letterSpacing, align, maxLines, minLines; spans for pieces with their own look: `spans: ["in ", {text: "two", color: red, bold: true}, " pieces"]`
- `Image`: src (an https address, or a picture that a script printed as `data:image/jpeg;base64,...`), fit (contain, cover, fill), tint. Give it a height or size.
- `Button`: text, color. Needs onTap. With `background` it is filled.
- `Progress`: value, max (100), color, track
- `Ring`: value, max (1), color, track, thickness (6), start and sweep in degrees
- `Sparkline`: values, min, max, color, area (true or a colour), thickness (2). A null leaves a gap.
- `Canvas`: a drawing of your own. See the page about drawing.
- `Input`: a field to type in. placeholder, text (what stands in it), lines (1), clear (true empties it once it is sent), color, font, fontSize. `onSubmit` gets the words as `value`. `onChange` runs at every letter, so it only sets a state: `onChange: words = value`.
- `Slider`: value, min (0), max (100), step, color, track. `onChange` gets `value` once, when the finger lifts. With `live: true` it runs all along the way and only sets a state.
- `Spacer`: room, with a size, width or height

## Movement
`animate opacity: 0.3` lets a part glide to its new opacity in 0.3 seconds, whenever that changes. It works for opacity, rotation, scale, offset, width, height, color, background, and the value of a Progress or Ring, next to the property itself: `width: open ? 200 : 80; animate width: 0.4`. `spring()` instead of seconds swings a little, `spring(0.4, 200)` more softly. Use it where something changes and the eye should follow, not everywhere.
A drawing that moves by itself uses `time`. See the page about drawing.

## All parts
Every part takes: width, height, size, fill (true, width, height), weight (a share of the Row), padding (one number, [sides, top and bottom], or [left, top, right, bottom]), background, border (its width, or only a colour), borderColor, radius, opacity (0 to 1), rotation, scale, offset ([x, y]), clip, visible, says, onTap.

Colours that follow light and dark: accent, background, foreground, muted, surface, border, red, green, yellow, blue, magenta, cyan, orange, purple, brown, white, black, and `transparent`. Others are written `#rrggbb`. A background can be `linear(0, 0, 1, 1, [blue, purple])` or `radial(0.5, 0.5, 0.7, [yellow, orange])`, in shares of the part.

```tile
tile "Parts" {
  size: large
  says: "Disk 70 percent full"
  Row {
    gap: 14
    Box { align: center; Ring { value: 0.7; size: 72; color: orange }; Text { text: "70%"; style: label } }
    Column {
      weight: 1
      Text { text: "Disk"; style: heading }
      Progress { value: 70 }
    }
  }
  Grid {
    columns: 3
    for name in ["Photos", "Music", "Other"] {
      Box { background: surface; radius: 14; padding: [12, 10]; Text { text: name } }
    }
  }
  Sparkline { values: [3, 4, 4, 6, 5, 8]; height: 40; area: true }
}
```

```tile
tile "Split the bill" {
  size: wide
  state bill = null
  state people = 2
  let each = bill == null ? null : bill / people
  says: each == null ? "Split the bill" : "${fixed(each, 2)} each"
  Column {
    gap: 10
    Input { placeholder: "The bill"; onSubmit: bill = num(value) }
    Row {
      Text { text: "${people} people"; style: muted; width: 80 }
      Slider { value: people; min: 1; max: 12; step: 1; live: true; says: "How many people"; weight: 1; onChange: people = value }
    }
    Text { text: each == null ? "–" : fixed(each, 2); style: title; opacity: each == null ? 0.4 : 1; animate opacity: 0.3 }
  }
}
```
