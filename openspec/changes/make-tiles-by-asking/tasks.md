# Tasks

Order between groups is on the Beads board. Approved by the owner on 23 December 2026.

## 1. The language

- [x] 1.1 Copy Omalauncher's `owl` module unchanged into its own Gradle module, in a commit of its own, with its MIT notice in `licenses/` and in the app. Test: its own tests pass here.
- [x] 1.2 Take out what we don't use, and add the `tile` kind with the sources of `pi` and what a tap can do. Tests: Nobody tapped, and the kept part of Omalauncher's tests.
- [x] 1.3 Prove D3 with a sky written by hand: work it out off the main thread, `Canvas` too, and measure it on the A35. Write the result and the step limit into `design.md`. Test: Too much work. If it can't be done, take Omalauncher's drawing and fix its freezes, and tell the owner.

## 2. Drawing and data

- [x] 2.1 Our own drawing of the twelve parts, in our type and colours. Tests: pictures of each part in light and dark, Large tile text, Screen reader on a tile.
- [x] 2.2 The web, `pi.sky` with its forecast, and `pi.house`. Tests: Read a feed, Mac off, Source away, Not connected, One value missing.
- [x] 2.3 Scripts in the service. Tests: A script feeds a tile, A script fails, Nobody looks.
- [x] 2.4 A tile among the widgets, with the hand-written sky. Taps act at once. Tests: Tap to act, A day of use, A tile fails later, Out of sight.

## 3. The check

- [x] 3.1 Compile, try the odd states, note what looks wrong, and draw the pictures with real data on a hidden display. Tests: each kind of error and note from D5, What the picture shows, The owner wants it small, a display without a size is never made.
- [x] 3.2 Drafts to the phone and answers back. Tests: Answer for an older draft, Phone away. See it work with the app closed. The owner decided on 23 December 2026 to skip the A35 here, so it was seen on the emulator only.

## 4. Making one

- [x] 4.1 Pictures in tool answers, the `tile` run and its two tools. Tests: Tools for a tile, A mistake in the draft, Gives up, Orders inside a tile, Text from the web then a script, Script from another run, Tools offered to the model, Action outside the role.
- [x] 4.2 The guide. Test: every example compiles and every allowed part is named.
- [x] 4.3 The page: ask, wait, look, keep, change, drop. Tests: From a sentence to a tile, Leave while Pi works, Data that doesn't exist.
- [x] 4.4 Versions. Tests: A change goes wrong, Back to an earlier version, Remove a tile.

## 5. The trial

- [x] 5.1 Make and change the sky tile by asking, on the emulator, with a real model. Correct the guide from the errors that came up. The owner decided on 23 December 2026 to skip the A35 here, so it was seen on the emulator only.
- [x] 5.2 One creative thing the owner really wants, instead of ten, as he decided on 23 December 2026: see `tiles-with-a-page`. It was made with one model. Check: a table of what worked, drafts, time and cost in `design.md`. Requests and pictures stay outside the repository.
- [x] 5.3 The owner says which they would keep. He keeps the page (23 December 2026).

## 6. The boards

- [ ] 6.1 Six boards, from what the trial showed, with nothing private in the ones that are committed: Home on the cover screen; Changing a tile by asking, with waiting, missing data, a failed draft and one that finishes later; Sky; Now playing and messages; Arranging by hand; The open Fold. In today's look and in a Solarized one with a monospaced font. Check: the owner has seen them.
- [ ] 6.2 Write down what was decided, and propose the next changes. Nothing on the boards is built from this one.
