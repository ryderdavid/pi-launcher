# Proposal: Ask Pi: chat, blocks and the bar

Build step 3.

## Why

Asking Pi has to feel as quick as opening an app, and answers should be things to use instead of paragraphs to read.

## What Changes

- Trial AG-UI for live chat, reconnecting first, as the owner decided. Fall back to our own small format if it fails.
- Keep a warm Talk process, and let several screens follow one conversation.
- Bring in the A2UI renderer and the canvas's twelve blocks. Build Dial and Receipt, which don't exist yet.
- Add the bar: one place for apps, the house and Pi, with "Just once" or "Keep doing it".
- Choose the role for the owner, and hand work between roles as one conversation.
- Add "Continue in Pi Studio", which shares a summary.

## Capabilities

### New Capabilities

- `live-chat`: Defines the live conversation between the phone and Pi.
- `answer-blocks`: Defines the interactive parts of an answer.
- `ask-bar`: Defines the one bar for apps, the house and Pi.
- `role-routing`: Defines how work reaches the right role without the owner choosing.

### Modified Capabilities

None.

## Impact

**Code:** `service/` gains Talk, the chat stream and routing. `app/` gains chat, blocks and the bar. **Copied:** the A2UI renderer and catalog from `pi-android`, with their notices. **Dependencies:** `@ag-ui/core`, the AG-UI Kotlin client, `a2ui-compose`, all pinned.

**Out of scope:** Real mail and calendar actions (next change), voice (step 7), changes to Pi Studio.
