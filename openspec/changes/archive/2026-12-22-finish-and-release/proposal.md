# Proposal: Finish and release

Build step 9.

## Why

A feature list isn't a product. This change makes the whole thing feel finished, proves it, and hands the owner something to install.

## What Changes

- Walk through every everyday task from start to end and remove what isn't needed.
- Meet the bar for speed, accessibility, battery and reliability.
- Build a signed APK, and write the first-run guide and the way back.

## Capabilities

### New Capabilities

- `product-quality`: Defines when the app is finished enough to use every day.
- `release`: Defines what the owner receives.

### Modified Capabilities

None.

## Impact

**Code:** all of it. **Produces:** a signed APK, a checksum, `docs/INSTALL.md` and `docs/RELEASE-REPORT.md`.

**Out of scope:** The Play Store. Installing on the Fold, starting a LaunchAgent or opening a Tailscale route without the owner's approval.
