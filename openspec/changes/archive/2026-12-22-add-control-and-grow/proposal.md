# Proposal: Control screens and Grow

Build step 8.

## Why

The owner should be able to see what Pi does, change it in plain words, and add to it, without opening the Mac.

## What Changes

- Add Always and Job: what runs, when, and what Pi may do alone.
- Add Connections, Tools, Server, Skills and Engine.
- Add Grow: Pi drafts a new ability, it is tried once, its access is listed, and it is kept or dropped.

## Capabilities

### New Capabilities

- `control`: Defines how the owner sees and changes what Pi does.
- `grow`: Defines how new abilities are added.

### Modified Capabilities

None.

## Impact

**Code:** `service/` control API; `app/` control screens.

**Out of scope:** Running code written by Pi, editing Pi Studio's settings, showing or changing saved keys.
