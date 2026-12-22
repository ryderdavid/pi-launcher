# Design: Home app, pairing, Now and alerts

## Context

- Measured on the Fold 8: cover 444 x 701 dp, open 870 x 657 dp, before system bars.
- The emulators on this Mac (`Hermes_Fold`, `Nacre_Fold`) belong to other projects, run Android 16 and have another shape. An Android 37.0 system image is installed.
- Pi Studio's committed key signs `pi.mac`. The release signer on this Mac allows only the Hermes packages.
- `hermes-push-relay` sends Firebase messages for Hermes from this Mac.

## Decisions

### D1. One app, one screen model
Package `com.ryderdavid.pilauncher`, one activity, Compose, `minSdk` 36 because it is for one phone and one test phone. Screens are plain state plus a stateless view, so every screen can be previewed and photographed in tests in all sizes.

### D2. Saved first, network second
The app draws from a local database. The service sends changes with a version number, and the app catches up from the last one it has. Nothing on Main waits for the network. Old content says how old it is; it never shows a spinner over something already known.

### D3. No invented content
Canvas text is sample data for previews and tests only. A screen whose source isn't connected says what it needs and offers one button to connect it. It never shows a made-up mail, price or reading.

### D4. Safe mode
A crash counter is written before start-up and cleared after ten healthy seconds. Three crashes in a minute open a separate, plain activity with the app list, Settings and "Try again". It shares no code with the main screen. The pattern comes from `ai-launcher-android`; none of its code is used.

Found while building: when a home app crashes, Android takes away its place as the home app and asks the owner to pick one. So the app catches its own crash, notes it and ends the process quietly; Android then starts it again, still as the home app. Only crashes count, not Android stopping the app to update it or free memory.

### D5. Pairing and fingerprints
The service prints a code that works once, for five minutes. The phone sends a public key and receives its own token, kept encrypted by the Android Keystore. A second Keystore key needs a fingerprint for every use and signs a card's digest. That signature is the proof that step 1 refuses to act without.

### D6. Alerts
The push holds no content. On arrival the app fetches the card and builds the notification itself. Long cards and `fingerprint` items open the app. On the lock screen the text follows the phone's own setting for sensitive content.

### D7. Optimistic, never dishonest
A tap changes the card at once and shows Undo or progress. If the service refuses, the card returns with the reason in one sentence.

### D8. How the phone follows the service
Each change to an entry gets the next version number. The phone asks for everything after the last number it has; the service answers at once, or holds the line for up to 50 seconds until there is something. A phone that knew another database starts again from nothing. An answer is saved on the phone before it is sent, so it survives a lost connection or a restart.

### D9. A phone that is disconnected forgets
When the service refuses a phone's token, the phone drops the token, everything it was told and any answer still waiting. It keeps only the fact that it was disconnected.

## Risks

- **Samsung may treat a third-party home app differently** (gestures, recents, taskbar). Only the Fold can show this, so it is on the owner's morning checklist.
- **Two emulators plus Gradle on a Mac short of swap.** Run one emulator at a time and stop it after use.
