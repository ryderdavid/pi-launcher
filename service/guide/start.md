# Tiles in short

A tile is one file. It says what it reads and what it shows. The phone works it out again whenever its data changes, without a model.

```tile
tile "Parcels" {
  size: wide                       // small, wide, large or page
  // Sources come first. Each has: allowed, there, at (seconds, from when), error, and its own fields.
  source parcels = http("https://example.com/parcels.json") every 10m json
  source now = clock               // now.time, in seconds, every minute
  // What the tile remembers while it is on screen. Only a touch changes it.
  state all = false

  // Work things out by name. A let sees only what is above it. What isn't known is null.
  let list = parcels.data.items ?? []
  let late = list.filter(p => p.due != null && p.due < now.time)

  // One sentence for a screen reader, with what the tile says now.
  says: parcels.there ? "${len(list)} parcels, ${len(late)} late" : "Parcels, nothing yet"

  Column {
    gap: 10
    Row {
      justify: spaceBetween
      Text { text: "${len(list)}"; style: huge }
      Text { text: "${len(late)} late"; color: red; style: label; visible: len(late) > 0 }
    }
    if !parcels.there {
      Text { text: parcels.error != null ? "Can't be read now" : "Nothing yet"; style: muted }
    }
    for p in list.take(all ? 8 : 2) {
      Row {
        Text { text: p.name ?? "No name"; weight: 1; maxLines: 1 }
        Text { text: p.due == null ? "–" : fmtTime(p.due, "EEE HHmm"); style: muted }
      }
    }
    if len(list) > 2 { Button { text: all ? "Fewer" : "All"; onTap: all = !all } }
    // Old data stays on the tile, so say how old it is.
    Text { text: "From ${fmtAgo(parcels.at, now.time)} ago"; style: muted; visible: parcels.at != null && now.time - parcels.at > 3600 }
  }
}
```

## How it is written
- `name: value` sets a property. Several on one line are parted by `;`.
- Text is `"..."` with `${...}` inside, or `'...'` as it stands.
- Numbers, `true`, `false`, `null`, lists `[1, 2]`, records `{name: "x"}`, colours `#1560e8`. Sizes and distances are plain numbers, in dp.
- `+ - * / %`, `== != < <= > >=`, `&& || !`, `a ? b : c`, and `a ?? b` for when `a` is null. Dividing by zero gives 0.
- `+` also joins texts and lists: `[1, 2] + [3]`.
- `x.name`, `x[0]`, `x[-1]`. Reading a field of null gives null, so long paths are safe.
- `x => x.name` and `(a, b) => a + b`. Functions can be written `len(list)` or `list.len()`.
- `if c { ... } else { ... }` and `for item, i in list { ... }` choose and repeat parts. `let` works inside parts too.
- `component Pair(a, b = 1) { ... }` at the top makes a part of your own: `Pair { a: 2 }`.
- Choices such as `center` or `muted` stand alone after their property. Inside an expression they are quoted: `style: old ? "muted" : "body"`.

## Every tile
- covers these states: nothing yet, old, can't be read, not allowed, one value missing. The phone tries all of them.
- never shows a made-up value. What isn't known is left out or shown as a dash, never as 0.
- acts only when it is touched: a tap, words that are sent, a slider that is let go. There are no timers.
- has a `says` that tells what it shows now.
- leaves room for real data: long names, many items, an empty list. The app's own text is 13 or larger, and things to tap are at least 48 high.
- needs no button to allow or connect something: the launcher puts that under the tile itself.

What the owner asked for wins over these habits, such as smaller text.

## Good tiles
Say one thing large and the rest small. Leave out titles that the content makes obvious. Prefer numbers, a small drawing or a short list to sentences. Give charts honest scales, and label only what helps. Times look like 1330: `fmtTime(t, "HHmm")`. Fill large areas and bars with a soft colour, such as `alpha(blue, 0.4)`; the usual text colour is too heavy for that. Colours have meaning; most of a tile needs only the usual text colour and `muted`.

## Mistakes to avoid
- `style: old ? muted : body` doesn't work. Quote them: `old ? "muted" : "body"`.
- A `let` below its first use isn't known yet. Put it above.
- `weight` shares the width in a Row. In a Column it needs a tile or a Column with a height.
- An `http` answer is in `.data`: `news.data.items`, not `news.items`. A script's too.
- Times from the web are often text or milliseconds. Use `parseTime(x)`, or divide by 1000.
- A long text beside a short one needs `weight: 1` and `maxLines: 1`, or it pushes the other out.
- Values in an address go through `enc()`: `"https://example.com/?q=${enc(name)}"`.
