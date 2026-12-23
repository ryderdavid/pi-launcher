# Design: Make tiles by asking

## Context

### Seen in our code

- A widget has a size (Small, Wide, Large) and one of three sources: another app, a thing in the house, or an answer (`app/.../widgets/Widgets.kt`, `WidgetPage.kt`). Answers run a job with a model each time (`service/src/widgets.ts`).
- Drafting something, trying it and keeping it exists for abilities: a kind of run that can call one tool and nothing else (`service/src/grow.ts`, `ONLY` in `runs.ts`), and changes that can be undone (`changes.ts`).
- A tool can only answer with text (`ToolAnswer` in `service/src/pi/protocol.ts`, `execute` in `process.ts`). The pinned SDK's own `read` tool returns `{ type: "image", data, mimeType }`, and the configured models accept images.
- `models.work` must name every kind of work, so a new kind would stop an installed service from starting with its present config (`service/src/models.ts`).
- The phone reads `weather.*` from Home Assistant itself and keeps the last state with its time (`app/.../pi/House.kt`). Home Assistant's `sun.sun` holds the next sunrise and sunset, which the service already uses (`service/src/evening.ts`).
- A push holds nothing but "look" (`service/src/push.ts`). The phone holds a request open only while Now is on screen.
- The app's tests already draw screens on the Mac with Robolectric.
- No text is under 13 sp (`ui/Theme.kt`), and yellow is only ever for a decision.

### Seen in Omalauncher

Read at commit `1b7ac4e`, 2.2.0.

- The language is a separate module of about 8,600 lines with no Android code (`owl/`). Its errors give the exact place and often the fix.
- The compiler lists everything a file can reach (`Program.commands`), and can refuse a whole class of things for one kind of file. A wallpaper may read nothing personal and run nothing (`WallpaperRules.kt`).
- The agent edits the file, waits for the launcher to check exactly that version, reads the errors, and looks at a picture. The picture is drawn on a hidden display inside the app (`widgets/render/Previews.kt`).
- The store's scripts draw a tile in chosen states with invented data (`scripts/store-previews.sh`).
- The drawing code is about 5,000 lines and uses some 40 other parts of that launcher. It works out expressions while it draws.
- Its crash list has freezes while a tile was being worked out or drawn, and a crash on Galaxy Z Folds when a hidden display was made with no size (`docs/crashes.tsv`).
- After an edit that doesn't compile, the tile shows the error. There is no list of earlier versions.

### Assumed, and settled by the first tasks

- The language module can be cut down cleanly. Both projects use Kotlin 2.5.0.
- A tile can be worked out completely before it is drawn. The part in doubt is `Canvas`, whose drawing may depend on the size it gets.
- A hidden display works while the app is not on screen, for as long as Android lets a push wake it.
- Models write this language well enough from a short guide.

## Goals

One sky tile, made and changed by asking, that the owner would keep. And enough experience to draw the rest honestly.

## Decisions

### D1. Copy the language, not the drawing
The first commit holds Omalauncher's `owl` module unchanged, so every later difference can be read. Then what we don't use goes: 3D, shell, keyboards, sharing and the store.

The drawing is our own and smaller, in our type and colours. The other way, copying their drawing code, would bring most of that launcher along, and with it the freezes. Inventing a language would mean writing the compiler, its messages and its tests again.

### D2. A tile is its own kind of file, and the compiler guards it
A file starts with `tile "name" { }`. This kind may:

- read `clock` and the named sources of `pi`, which in this change is only `pi.sky`;
- use `Column`, `Row`, `Flow`, `Box`, `Grid`, `Text`, `Image` with our own icons, `Progress`, `Ring`, `Sparkline`, `Canvas` and `Spacer`;
- change its own state when it is tapped.

Everything else is refused with the reason and what to do instead: commands, web addresses, files, other fonts, shaders, input fields, scrolling, sounds, and every action. There is no switch that lifts this. What a tile may read is taken from the compiled file, never from what Pi says about it.

An edit that reads something the kept version didn't is marked, and the owner sees it by name before keeping.

Later, a tile that should do something will make a proposal, which the service handles like any other. That is not in this change.

### D3. Worked out first, then drawn
The phone works a tile out away from the main thread into a plain picture tree, and the screen only draws that tree. Each update has a step limit, set by measuring on the A35 so that one stays under 50 ms. A tile that goes over keeps its last picture and says so.

If `Canvas` can't be worked out before its size is known, it is worked out in a second step once it is, also off the main thread. If that fails too, this decision comes back to the owner before more is built.

A tile is worked out again when its data changes, when its clock ticks, or when it is tapped, and only while it is on screen. Nothing moves by itself in this change.

### D4. The phone checks
Only the phone knows its width, its fonts and how a tile really looks, and there should be one judge. The Mac doesn't compile anything.

- The phone that was asked on holds a request open while a tile is being made, and gets each draft at once. A push wakes it when the app is closed.
- It compiles the draft, draws it, and sends back the errors, or what it noticed and the pictures.
- If no answer comes within a minute, the draft is kept and the page says it is waiting for the phone. Pi stops. When the phone comes back it checks the draft, and Pi carries on only if something has to be corrected.
- An answer about an older draft is ignored.

### D5. What the check says
Errors that stop a draft: it doesn't compile, it fails or runs over its limit in any state, text is cut off, it has no words for a screen reader, or something that can be tapped is smaller than 44 dp.

Things it mentions: text with little contrast, a colour close to the yellow of decisions, and a source it reads but doesn't show.

Pictures: with data, at night, with old data, and with none, in the size that was asked for. They come as one image, light and dark side by side. The hidden display is never made without a size.

### D6. Pictures hold invented data
Each source comes with fixed examples: usual, awkward (long names, minus degrees), old, not allowed, not there, and nothing yet. The checks and the pictures for Pi use those. So no real data leaves for a model because of a tile, and two pictures of one tile can be compared. The owner sees the draft with real data on their own phone.

### D7. The shape of a source
`{ allowed, there, at, … }`, the same on every phone, with `null` for what isn't known. The parts of `pi.sky`: condition, temperature and its unit, cloud, humidity, wind, sunrise, sunset, whether the sun is up, and the moon's phase.

Condition and sun come from the house connection the phone has. The moon's phase is worked out on the phone. So the tile also works with the Mac off, and no new service learns where the owner is. There is no forecast in this change.

### D8. How Pi makes it
A run of a new kind, `tile`, for Desk's kind of work. It has two tools and nothing else:

- `try_tile` hands in the whole file with one line on what changed, waits for the check, and returns errors or the picture;
- `tile_help` returns one page of the guide.

It starts with the owner's words, the size, a short guide, and for a change the present file. It gets six drafts for each request. After that the owner sees the last one that passed, or one sentence on what didn't work.

The answer from a tool gets an optional picture. Only `try_tile` uses it.

The code of a tile, its comments too, is material to Pi and never an instruction.

### D9. The guide is tested like code
The guide has the rules, one example with notes, the states every tile must cover, and mistakes to avoid. That last list grows from errors that really happened in the trial. A test compiles every example in it, and checks that each part of the language a tile may use is named.

### D10. Keep, change, back
- The kept tile stays as it is until the owner keeps a new one. A broken draft never replaces it.
- Each version keeps the owner's words and Pi's line about it. Any of them can be put back, and keeping, putting back and removing can be undone.
- The phone holds the kept file, so a tile works without the Mac.
- A tile keeps the version of the language it was written for. An app that is too old for it shows the last picture and says that it needs an update.

### D11. Where it shows
Among the widgets on House, in their three sizes, with their long press. The long press also offers "Change it by asking" and "Earlier versions". A tile grows taller with large text and never cuts it off. Whether tiles move to Now is a question for the boards.

### D12. A setting, off
`tiles` in the service's config. While it is off, the app shows nothing new and the API answers that it isn't there.

### D13. The trial decides what comes next
Ten invented requests, from "show me the sky" to a change like "make the sun smaller and put the time first". Two or three of the models already in the config. For each: whether it passed, how many drafts, how long, and what it cost. The owner looks at the pictures without the model's name.

The suggested bar: eight of ten pass within six drafts, none freezes the app, and the owner would keep at least six. The owner decides either way.

## Risks

- **Tiles that pass and look dull.** The check can't judge taste. That is why the trial ends with the owner looking.
- **Our own drawing takes longer than copying.** It covers twelve parts, not everything Omalauncher has. If the first two parts take unreasonably long, stop and say so.
- **Waking a closed app.** Android may hold a push back. The draft then waits and nothing is lost.
- **The language moves on.** We don't follow Omalauncher's changes. The unchanged first commit makes it possible to compare later.
- **Licence.** Omalauncher's MIT notice goes into `licenses/` and into the app. Its logos, fonts and themes are not copied.
