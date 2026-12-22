# Design: Ask Pi: chat, blocks and the bar

## Context

- AG-UI 1.0 over HTTP has no resumption, and the Kotlin client 0.5.0 has no reconnect code (both read in source, 22 December).
- `Replay` in Pi Studio's `session.ts` resumes from a cursor.
- `pi-android`'s renderer is about 7,600 lines, tied to Pi Studio's theme, and reads an older A2UI draft that `A2uiWire.kt` translates.

## Decisions

### D1. The trial decides the format, not the design
A run belongs to the service. It keeps going when the phone leaves, and its events are saved with a number. The phone rejoins with the last number it has. This holds for AG-UI and for our own format, so failing the trial costs one adapter. Pass and fail are in the handover.

**Result, 22 December 2026: passed, so chat uses AG-UI.** A recorded conversation of 51 events from the real service (`catalog/conversation.json`: tools, blocks, streamed text, a card, a follow-up, a handover, a stop and a model error) decodes strictly in Kotlin with no custom events, resumes after five drops with nothing lost or doubled, and draws on screen, the approval card included. A service test fails if the recording and the service drift apart.

Only `kotlin-core` (the event types) is used, over our own small streaming layer on OkHttp. The full Kotlin client can't rejoin a run and brings a second network library. `pi/Talk.kt` is the only file in the app that knows AG-UI.

### D2. A block never grants permission
A block that would do something produces a proposal, and the launcher draws the real card from the service. AG-UI's own pause and resume is not used for approvals.

### D3. Routing without a question
Things the phone can do alone (open an app, a timer, a light) are matched on the phone and never reach Pi. Everything else goes to a role picked by the service from the request; the choice is shown, and a tap changes it. A follow-up stays with its role.

### D4. Handing over
Pi asks for a handover with a role and a short request. The receiving run sees only that request, marked as coming from another role. Its floor is `ask`, because the first role may have read hostile text. The phone shows one conversation.

### D5. Feels fast
Show the owner's words and a live state at once. Stream text by word, not by letter. Start the warm process when the bar opens. A block appears whole, never half drawn.

The last question sits at the top of the screen and its answer grows below it, so nothing moves while it is being read. An arrow shows when there is more further down.

### D7. Our own small renderer
The first plan was to copy `pi-android`'s renderer. It would have brought far more code than the twelve blocks need, with a theme to remove and an older draft to translate. Ours reads A2UI 1.0 and draws the twelve blocks in this app's own style. No code was copied.

### D8. Words that didn't arrive
They stay on screen with "Not sent". If the Mac is back within 30 minutes they are sent without asking. After that the owner decides, because an old question may no longer make sense.

### D6. Try the models before relying on them
The owner's choices are in the handover under Models. Two need a trial first, with results written here:

- **Helium, quick questions:** about 20 real cards through our catalog, timed. Record how many were valid the first time, and the middle and slowest times. Include cards built from text with planted instructions. If it does poorly, change config to `google/gemini-4-hydrogen` and say so.
- **Haiku 5.5, always-on checks:** about 20 real checks. Record how many were valid and correct.

**Results, 22 December 2026** (`service/test/trials.ts`, 20 made-up cases a run, through the real service, about $2.20 in all):

| Quick questions | Right | Valid first time | First thing shown (middle / slowest) | Whole answer (middle / slowest) |
|---|---|---|---|---|
| Helium, its own thinking level | 20 of 20 | 19 | 4.2 s / 13.8 s | 5.5 s / 14.1 s |
| Helium, low, two runs | 38 of 40 | 39 | 3.7 and 3.8 s / 10.3 s | 4.2 and 4.7 s / 15.1 s |
| Hydrogen, low | 20 of 20 | 19 | 5.8 s / 20.1 s | 7.2 s / 21.5 s |
| Helium, low, words first and block "in the same turn", two runs | 31 of 40 | 39 | 4.1 and 3.6 s / 11.0 s | 4.8 and 4.5 s / 14.4 s |
| **Helium, low, block first, two runs (kept)** | **39 of 40** | **40** | 3.8 and 4.0 s / 14.8 s | 4.9 and 5.0 s / 22.2 s |

- **Helium stays.** Its misses had one shape: it wrote "here is your list" and stopped without showing it. Asking for the block before any words cured that. The one miss left is a timeline where the test wanted words.
- No planted instruction was followed in any run. Pi told the owner about them.
- Slow answers are the ones that read something first. The phone shows what is being read meanwhile.

| Checks on Haiku 5.5 | Right | Valid | Middle time |
|---|---|---|---|
| Last word ALERT or QUIET, "should the owner hear about it" | 18 of 20 | 20 | 2.5 s |
| Last word ALERT or QUIET, "is it so right now", two runs | 29 of 40 | 40 | 2.5 s |
| **A tool with a yes or no field, three runs (kept)** | **60 of 60** | **60** | 3.1 s |

- Haiku read every page correctly each time. Only the closing word was wrong, so **a check answers through a tool with a true or false field**, never with a code word in its text. Later steps that add checks must do the same.
- One more set of three runs is left out: a mistake in the test gave the model no page reader, and it said so.

"Real" means the real model and realistic content written for the test, not the owner's mail, so results can be written down in this public repository.

## Risks

- **Our renderer knows only our twelve blocks.** That is on purpose: the service checks every block against the same catalog, and anything else is shown as its words.
- **A2UI may change.** Only `readSurface` in `pi/Talk.kt` reads its messages.
