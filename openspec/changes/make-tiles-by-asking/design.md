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

- The language module can be cut down cleanly. Settled: from about 8,600 lines to 3,400, and the kept tests pass.
- A tile can be worked out completely before it is drawn. Settled: see D3.
- A hidden display works while the app is not on screen, for as long as Android lets a push wake it.
- Models write this language well enough from a short guide.

## Goals

One sky tile, made and changed by asking, that the owner would keep. And enough experience to draw the rest honestly.

## Decisions

### D1. Copy the language, not the drawing
The first commit holds Omalauncher's `owl` module unchanged, so every later difference can be read. Then what we don't use goes: 3D, shell, keyboards, sharing and the store.

The drawing is our own and smaller, in our type and colours. The other way, copying their drawing code, would bring most of that launcher along, and with it the freezes. Inventing a language would mean writing the compiler, its messages and its tests again.

### D2. A tile is its own kind of file
A file starts with `tile "name" { }`. It may read the web, `clock`, and the launcher's own sources, which in this change are `pi.sky`, `pi.house` and `pi.script`. It may use any address, on the internet or at home.

A tap may open an app or a link, call, switch something in the house, run one of Pi's jobs, or ask Pi. It happens at once: the tap is the owner's yes. What asks for a fingerprint elsewhere in the app asks here too, through the same code.

The language has no triggers at all, so a file that tries is refused with the place and what to do instead. A tile acts only when it is touched, never from a timer or because data changed. A mistake in a tile would otherwise repeat an action all night.

3D, shell commands and terminals are left out because nothing here runs them. Parts that are missing at first, such as scrolling, input and shaders, are missing because they aren't built yet. They are added when a tile needs them.

### D3. Worked out first, then drawn
The phone works a tile out away from the main thread into a plain picture tree, and the screen only draws that tree. A `Canvas` is worked out in a second step, once its size is known, also away from the main thread.

Measured on the A35 on 23 December 2026, with a debug build. A sky with a forecast curve, `Canvas` too, takes 18 ms the first time, 8 ms the next few and 4 ms after that. Compiling it takes 45 ms, once. Work that is heavy on purpose does 330 to 1,200 steps in a millisecond, plain sums up to 4,000.

So 50 ms is about 20,000 steps. A tile above that gets a note, for Pi to make it lighter. The hard limit is 200,000 steps, a quarter of a second: nothing freezes there, but beyond it a tile only costs battery. A tile over the hard limit keeps its last picture and says so. A picture has at most 500 parts, and one `Canvas` 4,000 strokes.

A tile is worked out again when its data changes, when its clock ticks, or when it is tapped, and only while it is on screen. Nothing moves by itself in this change.

### D4. The phone checks
Only the phone knows its width, its fonts and how a tile really looks, and there should be one judge. The Mac doesn't compile anything.

- The phone that was asked on holds a request open while a tile is being made, and gets each draft at once. A push wakes it when the app is closed.
- It compiles the draft, draws it, and sends back the errors, or what it noticed and the pictures.
- If no answer comes within a minute, the draft is kept and the page says it is waiting for the phone. Pi stops. When the phone comes back it checks the draft, and Pi carries on with what was found and the picture. The owner can already look at a draft that works.
- An answer about an older draft is ignored.
- The push for a draft says only that there is one. It starts a short job on the phone, which stays for as long as Pi is at work, so corrections need no push of their own.

Seen on an emulator with Google's services on 23 December 2026, through real pushes: a draft is tried and back in 1 to 2 seconds with the app in front, away, the screen off or the phone in deep sleep, and in 3 when the app's process was gone. With the app closed Android gives no new location, so the sky is then the one of the last place the phone was in while in use.

### D5. What the check says
Errors, because the tile doesn't work: it doesn't compile, or it fails or runs over its limit in some state.

Everything else is a note to Pi: text that is cut off, small text or targets, little contrast, no words for a screen reader, a source that is read and not shown. Pi corrects these unless the owner asked for it that way. The owner's words win over our design rules.

What the phone looks for: text that is cut off or has no room, under 13 sp, or too pale for what is behind it; things to tap that are under 48 dp; words on a `Canvas` that overlap or run over its edge; pictures that don't load; sources that can't be read, aren't allowed or are never used; more than 20,000 steps; a tile half as tall again as its size usually is. Every state is tried, and each source missing alone, before anything is drawn. Old data is today's data with a clock that is a day ahead, so hours that are over are really over.

It also returns a sample of what each source answered, so Pi can see the shape of a feed. Pictures come as one image: as it is now, with nothing yet, and with old data. The hidden display is never made without a size.

### D6. Pictures hold real data
Pi sees the tile as the owner will. A tile designed around invented data looks wrong as soon as real names and numbers arrive, and Pi already reads the owner's mail and calendar.

Fixed examples exist only for states that can't be had on demand: nothing yet, old, not there.

### D7. The shape of a source
`{ allowed, there, at, error, … }`, with `null` for what isn't known. `there` means something is known, however old, `at` is from when, and `error` is why the last try failed. When something isn't allowed or connected, the launcher itself puts the button for it under the tile.

`pi.sky` has now, by the hour, by the day, sunrise, sunset, the moon and official warnings. In the United States it comes from NOAA's National Weather Service first, as the owner decided on 23 December 2026: the nearest station for now, and NOAA's own forecast. Open-Meteo has the rest of the world, stands in when NOAA can't be reached, and fills what NOAA doesn't tell, such as the sun and moon of the week. A tile sees one shape, and `from` says whose it is. Neither needs a key. The phone asks for its own place, so it works with the Mac off.

`pi.house` is the connection the phone already has.

### D8. How Pi makes it
A run of a new kind, `tile`, for Desk's kind of work. It has two tools and nothing else:

- `try_tile` hands in the whole file with one line on what changed, waits for the check, and returns errors or the picture;
- `tile_help` returns one page of the guide.

It starts with the owner's words, the size, a short guide, and for a change the present file. Asking for something different, or letting Pi carry on, stays in the same conversation. After six drafts it stops to show the owner where it is: the last one that worked, or one sentence on what didn't, with a button to carry on.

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

### D12. No setting to turn it on
The work is on its own branch and in the test build, which installs beside the real app. That is enough. When it is good it goes into a release.

### D13. The trial
Ten things the owner really wants on their home screen, taken from how they use Omalauncher, with two or three of the models already in the config. For each: whether it worked, how many drafts, how long, and what it cost. The owner looks at the tiles and says which they would keep. The numbers go into this file. The requests and pictures don't. There is no dollar limit on the trial, as the owner decided on 23 December 2026.

First, the sky tile on the emulator, with Claude Sonnet 5.6 at low thinking, on 23 December 2026:

| What | Drafts | Seconds | Cost |
|---|---|---|---|
| Made, before the corrections below | 4 | 116 | $0.27 |
| Made again after them | 2 | 59 | $0.13 |
| Changed: another chart and a word on top | 2 | 53 | $0.13 |
| Made on the phone itself | 1 | 60 | $0.09 |
| Changed on the phone itself | 1 | 30 | $0.06 |
| A small one about the moon | 1 | 19 | $0.05 |

Then, because one subject proves little, five requests about other things, asked once each with nothing corrected in between: news with links, a currency, a calculator, the Mac's memory and disk, and a new look for that last one. All five worked. They took 1, 1, 1, 3 and 2 drafts, 11 to 191 seconds and $0.03 to $0.14.

What the mistakes led to:
- Habits from JavaScript cost drafts. `?.` is understood now, and names such as `concat` or `includes` are answered with what it is called here.
- `pi.sky` didn't say when it is really dark, so Pi worked out the latitude from the length of the day. Each day has `dark` and `light` now.
- Drafts waited minutes for a first push while the app was open. An open app hears of them on the line it holds for news.
- A run that was picked up again failed, because the time stood in Pi's fixed instructions. That was an older fault of the service and is corrected.
- Closing words were too long, and bars were filled with the colour of text. The guide and the request say so.

### D14. Scripts on the Mac, all in one place
The owner decided on 23 December 2026 that Pi may write scripts, and that everything behind the app belongs together. So it all belongs to the launcher's service, which also passes on every model call: its code in `service/`, what runs in the service's data folder, its settings in the service's config folder. No second background item, port or folder is added for tiles.

- A script comes with a draft: a name, how often, and the text. A tile reads what it prints as `pi.script("name")`.
- The service keeps it as a file in `scripts/` in its data folder and in its database with the tile's version, so going back to an earlier tile brings its script back, and the usual backup covers it.
- It runs as the owner, with the owner's files and programs, in whatever language its first line names. It has a minute, and may print 1 MB. The last good result stays, with its age.
- It runs while the tile is looked at, as often as it says, and once for each check.
- Pi gets what it printed, and what it complained about.
- `pi-launcher scripts` on the Mac lists them, with when each last ran.

A script can do anything the owner can, and Pi writes it. The owner knows and wants that. One case is different, because it isn't the owner speaking: when a run has read text from the open web, a new or changed script in that run waits for one tap that shows it. Whether it has is told by web addresses in the tile or its scripts, and a tile that read the web stays so for later changes. Otherwise a stranger's page could write a program for this Mac.

The job that keeps a model loaded in LM Studio is shared with other tools on the Mac and stays where it is.

## Risks

- **Tiles that work and look dull.** The check can't judge taste. That is why the trial ends with the owner looking.
- **A web page could hold orders for Pi.** The run can only hand in a draft, and D14 covers its scripts.
- **Our own drawing takes longer than copying.** It covers twelve parts, not everything Omalauncher has. If it does, copy theirs.
- **Waking a closed app.** Android may hold a push back. The draft then waits and nothing is lost.
- **The language moves on.** We don't follow Omalauncher's changes. The unchanged first commit makes it possible to compare later.
- **Licence.** Omalauncher's MIT notice goes into `licenses/` and into the app. Its logos, fonts and themes are not copied.
