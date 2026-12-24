# Design: Tiles that remember

## Context

`Tile` holds states in memory, and `Tiles.live` starts a new one when the text changes or the process does. So a list is lost with each restart and each change. Omalauncher (`1b7ac4e`) has `state x = [] persist`, written to a file by name (`PersistedValues.kt`), and `notification("clear")`.

## Decisions

### R1. Asked for by the tile, with Omalauncher's word
`state items = [] persist`. Not every state: what was tapped open should be closed again after a restart, and Pi has to decide which is which anyway. The guide says when.

### R2. By name, next to the tile
Values are in `<id>.held` beside the tile's own file, as JSON by the state's name. So a new version of the tile finds them again. Names that a version doesn't have are left in the file, so going back brings them back too. A value of another kind than the state's first one, such as a text for a list, isn't used. A state that is still at its first value isn't written, so a later version can bring a better one.

Each touch that changes one writes the file at once, on the tile's own thread. Waiting would lose the last item when Android stops the process. The file goes when the tile is removed for good.

### R3. A draft starts from what is kept
The draft of a change opens with the owner's values. What they put into a draft stays with the work through further drafts and becomes the tile's when they keep it. When they drop it, the kept tile has not changed.

### R4. The check tries both
With the kept values, which is also what the picture shows, and with none. Pi gets a short sample of the kept ones, so it knows their shape. The phone has them, so the service only says which tile a draft changes.

### R5. Clearing
`notification("clear")` clears what Android lets be cleared, and `notification("clear", n.app)` that of one app. An app that isn't known clears nothing: it must never turn into clearing everything.

## Tried with a real model

Claude Sonnet 5.6, low thinking, 23 December 2026, on the emulator with an invented chat. No request was corrected.

| Asked for | Drafts | Seconds | Cost |
|---|---|---|---|
| Packing list | 1 | 13 | $0.04 |
| Notifications by app, with clearing | 2 | 25 | $0.08 |
| Coffees today | 1 | 8 | $0.03 |
| Newest chat message in French, through a web service | see below | not noted | $0.04 up to the question |

Pi used `persist` and `notification("clear")` by itself, also for the coffees, where nobody asked for something to stay. By touch: what was put into the draft was there after leaving the page, keeping it, stopping the app and installing a newer one over it. Asked for a count of each item, Pi's version showed the old items with a count of 1. Going back to the first version and forward again lost nothing, not even the counts. One tap cleared all notifications. The owner's way through Android's settings to the access works on the emulator.

The French one stopped at the question whether message text may go to that server, before anything was sent. After the yes it worked.

Two faults showed and are corrected: the guide said `1d` and the language refused it, and a border given only as a colour wasn't drawn, so Pi's tick boxes couldn't be seen.

## Risks

- What is kept is only on this phone. It goes with the app's data, and two phones each have their own.
- Pi may forget `persist`. The guide's example has it, and the trial shows whether that is enough.
