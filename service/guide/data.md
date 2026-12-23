# What a tile can read

Every source has `allowed`, `there` (something is known, however old), `at` (from when, in seconds, or null) and `error` (why the last try failed, or null).

- `http("https://...") every 10m json`: any address, on the internet or at home. What came is in `.data`: records and lists with `json`, text without. Headers go second: `http("https://...", {Authorization: "Bearer x"})`. The least is every 5s, usual is 5m. An address with a part that is null waits until it is known, so one source can lead to the next. Feeds in XML come as text; read them with a script or with `matchAll`.
- `clock`: `.time` in seconds, each minute. `clock every 1s` for seconds.
- `pi.sky`: the weather where the phone is. In the United States from NOAA, elsewhere from Open-Meteo.
- `pi.house`: everything in the owner's house. `pi.house("light")` is one kind (light, switch, fan, lock, door, blind, heat, scene, script, sensor), `pi.house("light.desk")` one thing.
- `pi.script("name") json`: what a script on the owner's Mac printed, in `.data`. See the page about scripts.

Intervals are written 30s, 10m, 2h, 1d.

## pi.sky
- `.units`: `.temp` ("°F"), `.wind` ("mph"), `.rain`, `.distance`
- `.now`: temp, feels, humidity, dew, cloud (percent), wind, gusts, windFrom (degrees), visibility, pressure, uv, night, words ("Mostly clear"), kind (clear, cloud, fog, rain, snow, storm), station
- `.hours`: from this hour on, each with at, temp, chance (of rain, percent), rain, cloud, dew, wind, night, words, kind
- `.days`: from today on, each with at, high, low, chance, rain, uv, sunrise, sunset, light and dark (morning and evening, when the sun is 18 degrees down and the sky is really dark; null when unknown or never), moonrise, moonset, words, kind; from NOAA also tonight, details
- `.moon`: phase (0 to 1), lit (percent), growing, name
- `.alerts`: official warnings, only from NOAA, each with name, severity, headline, from, until, words. Null when nobody knows, an empty list when there are none.

Any of these can be null.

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
