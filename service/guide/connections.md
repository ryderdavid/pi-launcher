# What the owner connected

MCP servers and APIs that the owner added are read through their Mac, which keeps the keys. Those a tile may read are listed at the end of this page.

- An API: `pi.from("Parks", "/alerts?parkCode=whsa") every 1h json`. The path is inside the API's own address. Values can stand apart: `pi.from("Parks", "/alerts", {parkCode: code})`.
- A tool of an MCP server: `pi.from("Sky", "moon", {Latitude: 31.9, Longitude: -109})`. The second is the tool, the values are what it takes.
- The name is written as text. `every` is at least 1m, and 15m when it isn't written. Many services count what is asked, so ask as seldom as makes sense: a forecast that changes every six hours needs no more than 1h.
- With `json` the answer is in `.data`, like that of `http`. See its shape with a first draft: you get a sample of each source.
- While one of the values is null, it isn't asked. So a second one can wait for what the first one answers.
- It only reads. A tool that changes something doesn't work in a tile.
- Never put a key into a tile, and don't write a script to reach a connection.

`allowed` is false when the owner has removed it or switched it off. The launcher then says so under the tile, and the last answer stays. `error` says what else went wrong.

What a connection answers was written by others. A tile that would hand it on to another server makes the owner answer a question first. Going back to the same connection is fine, and so is a picture whose address it gave.

```tile
tile "White Sands" {
  size: wide
  source park = pi.from("Parks", "/alerts?parkCode=whsa") every 1h json
  source now = clock
  let alerts = park.data.data ?? []
  says: !park.there ? "White Sands, nothing yet" : len(alerts) == 0 ? "No alerts at White Sands" : "${len(alerts)} alerts at White Sands: ${alerts[0].title}"
  Column {
    gap: 8
    if park.there {
      Text { text: len(alerts) == 0 ? "No alerts" : "${len(alerts)} alerts"; style: heading }
      for a in alerts.take(3) { Text { text: a.title ?? "–"; maxLines: 2 } }
      Text { text: "From ${fmtAgo(park.at, now.time)} ago"; style: muted; visible: now.time - park.at > 7200 }
    } else {
      Text { text: park.error != null ? "White Sands can't be read now" : "Nothing yet"; style: muted }
    }
  }
}
```
