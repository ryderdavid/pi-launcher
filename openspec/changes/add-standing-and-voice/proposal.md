# Proposal: Voice and the standing screen

Build step 7.

## Why

Stood on a table or at the telescope, the phone should be usable without hands and without ruining night vision.

## What Changes

- Add speaking and listening to the bar, chat and margin.
- Add StandTalk, a hands-free conversation.
- Add StandScope, a red night screen for an imaging session.

## Capabilities

### New Capabilities

- `voice`: Defines speaking and listening.
- `standing`: Defines the screens for a phone that stands on its own.

### Modified Capabilities

None.

## Impact

**Code:** `app/`. **Needs from the owner:** microphone permission, and a way to reach the telescope's software.

**Out of scope:** A wake word, listening with the screen off, moving the telescope's mount.
