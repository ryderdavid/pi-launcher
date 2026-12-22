# Proposal: Reading

Build step 5.

## Why

The owner saves articles in Obsidian and rarely gets back to them. Reading picks something that fits the time available, and keeps what mattered.

## What Changes

- Read the reading list from the Obsidian vault.
- Add Reading: how long have you got, Tonight, Quick, Deep and All.
- Add an article view and OpenBook, with notes in the margin.
- Save highlights, notes and read marks back to the vault.

## Capabilities

### New Capabilities

- `reading`: Defines the reading list, the article view and what is saved.

### Modified Capabilities

None.

## Impact

**Code:** `service/` vault access, `app/` Reading and OpenBook. **Touches:** the owner's Obsidian vault, only by the rules below.

**Out of scope:** Podcasts and video, other read-later services, reorganising the vault.
