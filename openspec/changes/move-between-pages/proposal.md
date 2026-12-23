# Proposal: Move between pages

## Why

Pages swap in a single frame. The build brief asks for motion that is "short and smooth", and the owner missed it on the first day.

## What Changes

- Reading, Now and House follow the finger, and slide when their name is tapped.
- What is opened slides in, and going back is the same the other way round. All apps and search come from below.
- The back gesture shows where it leads while the finger is still down.
- On the open phone only the side that changes moves.

## Capabilities

### New Capabilities

- `page-motion`: Defines how the app moves from one page to the next.

### Modified Capabilities

None.

## Impact

**Code:** the app only: `ui/Moves.kt`, `MainActivity.kt` and the pages' back handling. The service is unchanged.
