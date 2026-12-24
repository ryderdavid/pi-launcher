# Proposal: Make tiles by asking

A trial with one real tile, then the drawings for the rest.

## Why

The owner wants to change the home screen by asking, one sentence at a time, and to see dense, live information there. Today a widget is another app's, a thing in the house, or an answer made of fixed blocks. Pi can't design one, and an answer costs a model call each time it is refreshed.

Omalauncher, an open source launcher, shows that this can work: an agent writes a small file, the launcher checks it, draws it and hands the picture back. This change tries that way of working inside our own rules, with one tile, before anything larger is drawn or built.

## What Changes

- Add a small language for tiles, copied from Omalauncher (MIT), without the parts this launcher has no use for.
- Add the whole loop for one tile: ask, draft, check, picture, correct, then keep, change or drop. Every kept version stays, so any of them can come back.
- Give tiles live data: the web, the sky with its forecast, the house, and scripts on the Mac that Pi writes for a tile.
- Let a tile do things when it is tapped: open an app or a link, switch something in the house, ask Pi.
- Show a kept tile among the widgets on House. It refreshes from data, without a model.
- Try the loop with ten things the owner really wants and two or three models.
- Draw six boards from what the trial showed.

## Capabilities

### New Capabilities

- `tiles`: Defines what a tile is, what it may read and do, and how it behaves when data is missing.
- `tile-making`: Defines how the owner and Pi make and change a tile.

### Modified Capabilities

- `role-isolation`: A run that makes a tile may hand the service a script to run. No run gets Pi's own shell or file tools.

## Impact

**Code:** a new Kotlin module for the language; `app/` drawing, checking and the page for making a tile; `service/` one kind of run, two tools that change nothing outside the draft, pictures in tool results, tables for tiles and scripts, and the running of those scripts.

**What a model gets to see:** the owner's words, the tile's code, and the tile as it looks on the phone, with its real data.

**Approved by the owner on 23 December 2026.** What that allows: building it on this project's emulator and the A35 test phone, scripts written by Pi that run on the Mac, copying Omalauncher's language module into this repository with its licence, and using the owner's own requests and data in the trial. Model calls in the trial have no dollar limit; what they cost is written down. The owner's requests, data and pictures stay out of this public repository.

**Out of scope, because each is work of its own:** Now as a grid of tiles, arranging by hand, the open Fold's own layout, themes and wallpaper, tiles for messages, playing media and agents, tiles made by other people, and a release.
