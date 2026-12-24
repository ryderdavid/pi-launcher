# Proposal: Tiles with a page of their own

## Why

The owner's one request for the trial, on 23 December 2026, is a full page about the sky over a remote observatory, with what his telescope there is doing. He asked for it to be built, feed included. Three things a tile can't do yet stand in the way, and all three are useful for any subject: it can't fill a page, Pi can't know of something the owner's Mac already has a script for, and a script can't hand over a picture.

## What Changes

- A tile can have a page of its own. It fills the screen between the row of pages and the bar, and its name stands in that row.
- The owner can give the service standing scripts, each with a sentence about what it tells. Pi knows of them whenever it makes a tile, and sees what they print.
- A script can hand over a picture inside what it prints, and a tile can draw on it.

## Capabilities

### New Capabilities

None.

### Modified Capabilities

- `tiles`: Adds the size `page`, and pictures from scripts.
- `tile-making`: Adds standing scripts, and trying a page.

## Impact

**App:** the row of pages, a new place, the check. **Service:** one column on `scripts`, two commands, the guide.

What is private to the owner, such as addresses of his telescope, is only in his own standing scripts, on his Mac and never in this repository.

**Out of scope:** controlling the telescope, the red telescope screen, drawing over the whole screen, and an install on the owner's daily phone.
