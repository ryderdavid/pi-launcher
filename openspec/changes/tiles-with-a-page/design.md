# Design: Tiles with a page of their own

### P1. One more size
`size: page`. The tile stays in the owner's list of widgets like any other, so holding, changing, versions, removing and undo work as they do. It is shown on its own page after House instead of on House, and its name is one of the pages in the row. `tileHeight` is the height that can be seen. It gets at least that height, and a taller one scrolls.

### P2. Standing scripts
`pi-launcher scripts add NAME FILE SECONDS "what it tells"` and `scripts remove NAME`. They are rows of `scripts` with `about`, so they run, wait and keep their last answer the same way. They stay when no tile reads them, and Pi can't replace one. Pi is told their names and sentences with every request for a tile, and a short sample on the guide's page about scripts.

They run as the owner, like Pi's own scripts, and only while a tile that reads them is looked at.

### P3. Pictures inside an answer
`Image { src: data.picture }` with a `data:image/...;base64,` address. A camera behind the Mac reaches the phone this way, and a script can make a picture of megabytes small first.

### P4. The check
A page is tried at the size it gets on this phone. Pi hears when it has to be scrolled.

## The owner's page

Claude Sonnet 5.6, low thinking, 23 December 2026, on the emulator with his real feeds. His words asked for a beautiful full page with the sky and what his telescope is doing.

| Round | Drafts | Seconds | Cost |
|---|---|---|---|
| His words | 3 | 83 | $0.25 |
| Asked for a design: one picture as the hero, the night as one drawing, one screen | 6 | 221 | $0.64 |
| What shows while the telescope works, a tap that changes the picture, softer clouds | 3 | 142 | $0.44 |
| Room for one more source | 2 | 63 | $0.24 |

The first answer had every fact right and looked like a dashboard, 1,097 dp tall on a page of 708. The design came with the second round, from clear words about what to look at first. The guide now says more about how to use a page. The page was kept, opened from the row, tapped and swiped by touch.

The owner's phone is a foldable, whose outer screen shows 495 dp of a page. A last round made a second layout for that, chosen by `tileHeight`: 2 drafts, 135 seconds, $0.37. Seen on the emulator in both shapes of that phone.

Not seen: the page while the real telescope works, only with invented data in the same form; and the source that needs the owner's key.

## Risks

- A standing script that reads a machine could also act on it. Nothing in the launcher can see that, so it is on whoever writes it. The one for the telescope only uses addresses that read.
