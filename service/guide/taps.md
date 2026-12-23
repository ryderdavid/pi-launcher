# What a tap does

`onTap` goes on the tile or on any part. `onSubmit` of an Input and `onChange` of a Slider can do the same things, with `value`: `onSubmit: ask(value)`, `onChange: house("light.desk", "dim", value)`. It happens at once, so the tile should make clear what it will do. Several things go in `{ ... }`. It can set a state (`open = !open`), use `if` and `let`, and:

- `open("Spotify")`: an app on the phone, by its name
- `link("https://...")`: a web page
- `call("+1 555 0100")`: a phone number
- `house("light.desk")` turns a thing over. `house("light.desk", "on")`, and also off, toggle, `"dim", 40`, `"heat", 68`, open, close, run (a scene). Unlocking and opening doors still ask for a fingerprint.
- `job("Morning brief")`: runs one of Pi's jobs
- `ask("What's on tonight?")`: asks Pi, and opens the answer
- `refresh()`: reads everything again

```tile
tile "Desk" {
  size: small
  source desk = pi.house("light.desk")
  says: desk.thing.on == null ? "Desk light, not known" : desk.thing.on ? "Desk light is on" : "Desk light is off"
  onTap: house("light.desk")
  Text { text: "Desk"; style: heading }
  Text { text: desk.thing.on == null ? "–" : desk.thing.on ? "On" : "Off"; style: muted }
}
```
