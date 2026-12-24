# What a tap does

`onTap` goes on the tile or on any part. `onSubmit` of an Input and `onChange` of a Slider can do the same things, with `value`: `onSubmit: ask(value)`, `onChange: house("light.desk", "dim", value)`. It happens at once, so the tile should make clear what it will do. Several things go in `{ ... }`. It can set a state (`open = !open`), use `if` and `let`, but not `for`. What a state holds is forgotten when the launcher starts again or the tile is changed, so say that in one sentence when the owner asks for something to keep, like a list. It can also:

- `open("Spotify")`: an app on the phone, by its name
- `link("https://...")`: a web page
- `call("+1 555 0100")`: a phone number
- `house("light.desk")` turns a thing over. `house("light.desk", "on")`, and also off, toggle, `"dim", 40`, `"heat", 68`, open, close, run (a scene). Unlocking and opening doors still ask for a fingerprint.
- `job("Morning brief")`: runs one of Pi's jobs
- `ask("What's on tonight?")`: asks Pi, and opens the answer
- `media("toggle")`, and also play, pause, next, previous, open (its app), `media("seek", seconds)`, `media("speed", 1.5)`
- `notification("open", n.key)`, `notification("dismiss", n.key)`, `notification("press", n.key, 0)` for its first button
- `reply(chat.id, value)`: sends an answer in the chat's own app, at once. It only works while canReply is true; otherwise nothing is sent, the words stay in the field, and the owner is offered the app. With a notification it is `reply(n.key, value)`. Always make clear who gets it.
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

```tile
tile "Latest chat" {
  size: wide
  source c = pi.chats
  source now = clock
  let chat = c.chats[0]
  says: chat == null ? "No chats yet" : "${chat.name}: ${chat.text}"
  if chat == null {
    Text { text: "No chats yet"; style: muted }
  } else {
    Column {
      gap: 8
      Row { Text { text: chat.name; style: label; weight: 1; maxLines: 1 }; Text { text: fmtAgo(chat.at, now.time); style: muted } }
      Text { text: chat.mine ? "You: ${chat.text}" : chat.text; maxLines: 3 }
      if chat.canReply { Input { placeholder: "Answer ${chat.name}"; clear: true; onSubmit: reply(chat.id, value) } }
    }
  }
}
```
