# Proposal: The open screen

Build step 4.

## Why

Opening the phone should reveal more of what the owner was already doing, with Pi's side and the owner's side in view together.

## What Changes

- Add a posture model that every screen uses.
- Add OpenNow, with offers that can be dragged across the crease to accept.
- Add OpenWhy: the answer beside its evidence.
- Add OpenBeside: a web page with Desk reading along.

## Capabilities

### New Capabilities

- `open-screens`: Defines how the launcher uses the open and folded screen.

### Modified Capabilities

None.

## Impact

**Code:** `app/`. **Dependencies:** `androidx.window`.

**Out of scope:** Reading and house layouts (steps 5 and 6), standing layouts (step 7).
