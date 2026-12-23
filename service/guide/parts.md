# The parts of a tile

At the top of a tile: `size` (small, wide, large), `padding` (16), `background`, `says`, `version` (1), and `onTap` for the whole tile.
A tile grows taller with what is in it. `tileWidth` and `tileHeight` are the room inside, about 320 wide for wide and large and about 140 for small. `tileSize` is "small", "wide" or "large".

- `Column`: gap (4), align (start, center, end), justify
- `Row`: gap (8), align (center; top, bottom), justify (start, center, end, spaceBetween, spaceAround, spaceEvenly), wrap (true goes on in a new line)
- `Box`: puts parts over each other. align (topStart, top, topEnd, start, center, end, bottomStart, bottom, bottomEnd)
- `Grid`: columns (2), gap (8)
- `Text`: text; style: huge (52), title (27), heading (21), body (15), label (15, bold), muted (14, softer), small (13); color, fontSize, fontWeight (400 to 700), bold, italic, font (sans, serif, mono), letterSpacing, align, maxLines, minLines; spans for pieces with their own look: `spans: ["in ", {text: "two", color: red, bold: true}, " pieces"]`
- `Image`: src (an https address), fit (contain, cover, fill), tint. Give it a height or size.
- `Button`: text, color. Needs onTap. With `background` it is filled.
- `Progress`: value, max (100), color, track
- `Ring`: value, max (1), color, track, thickness (6), start and sweep in degrees
- `Sparkline`: values, min, max, color, area (true or a colour), thickness (2). A null leaves a gap.
- `Canvas`: a drawing of your own. See the page about drawing.
- `Spacer`: room, with a size, width or height

Every part takes: width, height, size, fill (true, width, height), weight (a share of the Row), padding (one number, [sides, top and bottom], or [left, top, right, bottom]), background, border, borderColor, radius, opacity (0 to 1), rotation, scale, offset ([x, y]), clip, visible, says, onTap.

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
