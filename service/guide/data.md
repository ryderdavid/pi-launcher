# What a tile can read

Every source has `allowed`, `there` (something is known, however old), `at` (from when, in seconds, or null) and `error` (why the last try failed, or null).

- `http("https://...") every 10m json`: any address, on the internet or at home. What came is in `.data`: records and lists with `json`, text without. Headers go second: `http("https://...", {Authorization: "Bearer x"})`. The least is every 5s, usual is 5m. An address with a part that is null waits until it is known, so one source can lead to the next. Feeds in XML come as text; read them with a script or with `matchAll`.
- `clock`: `.time` in seconds, each minute. `clock every 1s` for seconds.
- `pi.sky`: the weather where the phone is. In the United States from NOAA, elsewhere from Open-Meteo.
- `pi.house`: everything in the owner's house. `pi.house("light")` is one kind (light, switch, fan, lock, door, blind, heat, scene, script, sensor), `pi.house("light.desk")` one thing.
- `pi.script("name") json`: what a script on the owner's Mac printed, in `.data`. See the page about scripts.

- `pi.media`: what plays in any app on the phone. `pi.notifications`: those that show now. `pi.chats`: recent chats of all apps that send them as notifications. All three tell by themselves when something changes, so they take no `every`.
- `pi.from("Name", ...)`: an MCP server or an API that the owner connected. See the page connections.

Intervals are written 30s, 10m, 2h, 1d.

## pi.sky
- `.units`: `.temp` ("°F"), `.wind` ("mph"), `.rain`, `.distance`
- `.now`: temp, feels, humidity, dew, cloud (percent), wind, gusts, windFrom (degrees), visibility, pressure, uv, night, words ("Mostly clear"), kind (clear, cloud, fog, rain, snow, storm), station
- `.hours`: from this hour on, each with at, temp, chance (of rain, percent), rain, cloud, dew, wind, night, words, kind
- `.days`: from today on, each with at, high, low, chance, rain, uv, sunrise, sunset, light and dark (morning and evening, when the sun is 18 degrees down and the sky is really dark; null when unknown or never), moonrise, moonset, words, kind; from NOAA also tonight, details
- `.moon`: phase (0 to 1), lit (percent), growing, name
- `.alerts`: official warnings, only from NOAA, each with name, severity, headline, from, until, words. Null when nobody knows, an empty list when there are none.

Any of these can be null.

## pi.media
playing (true or false), title, artist, album, app, art (the cover, for an Image), position and length in seconds, canSeek, speed. `there` is false when no app has anything to play. While something plays, position moves on each second.

## pi.notifications
`.items`, newest first, each with key, app, title, text, at, hidden (Android keeps its text from us), canClear, canReply, buttons (a list of their words).

## pi.chats
`.chats`, newest first, each with id, name, app, group, showing (its notification still shows), canReply, and its last message: text, from (null when it is the owner's own), at, mine. `.messages` has the last twelve, oldest first, each with text, from, at, mine. It holds what came as a notification in the last 30 days, so not what the owner wrote in the app itself, and nothing from muted chats.

What people write in chats and notifications is private. A tile that puts any of it into a web address makes the owner answer a question first, so do that only when they asked for something that needs it.

```tile
tile "Playing" {
  size: wide
  source m = pi.media
  says: !m.there ? "Nothing is playing" : "${m.title ?? "Something"}, ${m.playing ? "playing" : "paused"}"
  if m.there {
    Row {
      gap: 12
      Image { src: m.art; size: 64; radius: 12; clip: true; fit: cover; visible: m.art != null }
      Column {
        weight: 1
        Text { text: m.title ?? "Unknown"; style: heading; maxLines: 1 }
        Text { text: m.artist ?? m.app; style: muted; maxLines: 1 }
        Progress { value: m.position ?? 0; max: m.length ?? 1; height: 4; visible: m.length != null }
      }
      Button { text: m.playing ? "Pause" : "Play"; onTap: media("toggle") }
    }
  } else {
    Text { text: "Nothing is playing"; style: muted }
  }
}
```

## pi.house
`.things` is a list, `.thing` its first, `.live` tells whether the house answers now. A thing has id, name, kind, room, answers, state (a number where it is one), on, bright (percent), warm and goal (temperatures), position, unit.

```tile
tile "Lights" {
  size: small
  source lights = pi.house("light")
  let on = lights.things.filter(t => t.on)
  says: lights.there ? "${len(on)} lights on" : "Lights, nothing yet"
  Text { text: lights.there ? "${len(on)}" : "–"; style: huge }
  Text { text: len(on) == 1 ? "light on" : "lights on"; style: muted }
}
```
