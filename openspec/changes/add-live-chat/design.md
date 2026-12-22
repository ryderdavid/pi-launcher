# Design: Ask Pi: chat, blocks and the bar

## Context

- AG-UI 1.0 over HTTP has no resumption, and the Kotlin client 0.5.0 has no reconnect code (both read in source, 22 December).
- `Replay` in Pi Studio's `session.ts` resumes from a cursor.
- The pinned renderer reads an A2UI 1.0 draft; `A2uiWire.kt` rewrites the current spelling into it.

## Decisions

### D1. The trial decides the format, not the design
A run belongs to the service. It keeps going when the phone leaves, and its events are saved with a number. The phone rejoins with the last number it has. This holds for AG-UI and for our own format, so failing the trial costs one adapter. Pass and fail are in the handover. Record the result in this file.

### D2. A block never grants permission
A block that would do something produces a proposal, and the launcher draws the real card from the service. AG-UI's own pause and resume is not used for approvals.

### D3. Routing without a question
Things the phone can do alone (open an app, a timer, a light) are matched on the phone and never reach Pi. Everything else goes to a role picked by the service from the request; the choice is shown, and a tap changes it. A follow-up stays with its role.

### D4. Handing over
Pi asks for a handover with a role and a short request. The receiving run sees only that request, marked as coming from another role. Its floor is `ask`, because the first role may have read hostile text. The phone shows one conversation.

### D5. Feels fast
Show the owner's words and a live state at once. Stream text by word, not by letter. Start the warm process when the bar opens. A block appears whole, never half drawn.

### D6. Try the models before relying on them
The owner's choices are in the handover under Models. Two need a trial first, with results written here:

- **Helium, quick questions:** about 20 real cards through our catalog, timed. Record how many were valid the first time, and the middle and slowest times. Include cards built from text with planted instructions. If it does poorly, change config to `google/gemini-4-hydrogen` and say so.
- **Haiku 5.5, always-on checks:** about 20 real checks. Record how many were valid and correct.

"Real" means the real model and realistic content written for the test, not the owner's mail. Zero retention is Desk's rule, so no private mail goes into these trials.

## Risks

- **The renderer leans on Pi Studio's theme and host classes.** Copy the smallest set and replace the theme with ours.
- **Kotlin client against a real 1.0 server is untested.** First task.
