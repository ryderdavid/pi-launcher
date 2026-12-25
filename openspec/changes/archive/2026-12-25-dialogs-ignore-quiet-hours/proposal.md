## Why

A dialog that waits on the Mac at 3 AM stops file sync, the model server and nightly jobs for hours. The owner decided that these alerts come through at night.

## What Changes

- An entry about a waiting dialog is announced at once, also during quiet hours. Everything else stays as it was.

## Impact

- `service/src/feed.ts` and its tests. No new app build.
