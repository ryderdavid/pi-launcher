# Proposal: Home app, pairing, Now and alerts

Build step 2.

## Why

The launcher has to be a home screen worth keeping before it is an assistant: instant, calm, and impossible to get stuck in. This change makes it the phone's home app, connects it to the service, and lets the owner see and answer what needs them.

## What Changes

- Add the Android app in `app/`, with the canvas design system (Onest, colours, shapes, motion) as tokens and shared components.
- Take the HOME role. Show Main, Apps and the dock, with search that finds any app at once.
- Open from a saved copy, so the screen is complete before the network answers and useful with the Mac off.
- Recover from repeated crashes into a plain app list.
- Pair with the service once, by scanning a code. Prove fingerprints with a key that never leaves the phone.
- Add the feed to the service, and Now to the app: needs you, under way, done, with approve, edit, untick, note and undo.
- Send empty Firebase pushes and show the real card in the notification.

## Capabilities

### New Capabilities

- `home-app`: Defines the Android home screen: speed, finding apps, and never leaving the owner stuck.
- `pairing`: Defines how the phone and the service trust each other.
- `now-feed`: Defines what reaches Now and how the owner answers it.
- `phone-alerts`: Defines how the phone is told, without sending content through Google.

### Modified Capabilities

None.

## Impact

**Code:** new `app/` (Kotlin, Compose), `service/` gains pairing, feed and push. **Dependencies:** AndroidX, Compose, Firebase Messaging, a QR scanner, a font under the Open Font License. **Tested on:** an emulator made for this project in the Fold 8's shape, and the A35 test phone.

**Out of scope:** Chat and blocks (step 3), open-screen layouts (step 4), installing on the Fold, a Tailscale route or LaunchAgent without the owner's approval.
