# Proposal: Tiles that remember, and clearing notifications at once

## Why

Two gaps showed on 23 December 2026 when a real model made tiles with the new parts of `make-tiles-livelier`. A packing list was empty after the launcher started again. And a tap could clear only notifications that were written out one by one, so Pi wrote out twenty places. Omalauncher can do both. The owner asked the same day for both to be built.

## What Changes

- A tile can keep what the owner puts into it, such as a list or a counter. It is still there after a restart, after the tile was changed by asking, and after going back to an earlier version.
- A draft of a change shows what the owner has in the tile now, and the phone tries it with that, so a change can't quietly break or empty a list.
- One tap can clear all notifications, or all of one app.

## Capabilities

### New Capabilities

None.

### Modified Capabilities

- `tiles`: Adds keeping what the owner puts in.
- `tile-making`: Adds trying a change with what is kept.
- `phone-feeds`: Adds clearing all notifications, or those of one app.

## Impact

**App:** the language, the tiles' folder, the check, the notification listener. **Service:** a draft says which tile it changes; the guide.

**What a model gets to see:** while Pi changes a tile, a short sample and the picture hold what the owner put into it.

**Out of scope:** sharing what is kept between phones or keeping a copy on the Mac, loops in taps, snoozing, an install on the Fold, and a release.
