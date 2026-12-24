# Drawing on a Canvas

A `Canvas` is as wide as it can be and 120 high, unless it gets a width or height. Inside it `width` and `height` are its size. 0, 0 is the top left corner. Later calls lie over earlier ones.

- `rect(x, y, width, height)` with radius
- `circle(x, y, r)`
- `arc(x, y, r, start, sweep)`: degrees, 0 is up, clockwise
- `line(x1, y1, x2, y2)`
- `path([[x, y], [x, y]])`: a line, or an area with fill and `closed: true`
- `text(words, x, y)`: y is the middle of the line. size (13), bold, italic, font, fontWeight, letterSpacing, align (start, center, end)
- `sprite(rows, x, y, cell)`: pixel art. Each letter is a square: `sprite([".aa.", "abba"], 0, 0, 4, palette: {a: orange, b: yellow})`. Dots are empty.
- `translate(x, y) { ... }`, `rotate(degrees, x, y) { ... }`, `scale(by) { ... }`, `clip(x, y, width, height) { ... }`

`time` is the seconds since the tile came on screen. A drawing that uses it moves, up to 30 times a second, as long as it can be seen: `circle(x + sin(time) * 10, y, 4)`, `rotate(time * 6 % 360, x, y) { ... }`. Keep such a drawing small, a few hundred strokes at most, and only move what means something. It has to look right at any moment, because the picture you get shows one. `time` isn't the time of day; that is a `clock`.

Each takes `color`, or `fill` and `stroke` with a `width` and `cap` (round, butt, square).
Give the Canvas a `says`. Keep words inside its edges and apart from each other.

```tile
tile "Temperature" {
  size: wide
  source sky = pi.sky
  let hours = sky.hours.filter(h => h.temp != null).take(24)
  let low = min(hours.map(h => h.temp))
  let high = max(hours.map(h => h.temp))
  says: len(hours) > 1 ? "From ${round(low)} to ${round(high)} degrees" : "Temperature, nothing yet"
  if len(hours) > 1 {
    Canvas {
      height: 110
      let px = i => 4 + i * (width - 8) / (len(hours) - 1)
      let py = t => 12 + (high == low ? 0.5 : (high - t) / (high - low)) * (height - 44)
      path(hours.map((h, i) => [px(i), py(h.temp)]), stroke: orange, width: 3, cap: round)
      for h, i in hours {
        if i % 6 == 0 { text(fmtTime(h.at, "HHmm"), px(i), height - 9, color: muted, align: i == 0 ? "start" : "center") }
      }
    }
  } else {
    Text { text: "Nothing yet"; style: muted }
  }
}
```

```tile
tile "Breathe" {
  size: small
  says: "A circle to breathe with"
  Canvas {
    height: 120
    let in_ = (1 - cos(time * 2 * pi / 8)) / 2
    circle(width / 2, height / 2, 22 + in_ * 30, color: alpha(cyan, 0.35))
    text(time % 8 < 4 ? "in" : "out", width / 2, height / 2, size: 15, align: "center")
  }
}
```
