# Tasks

Order between groups is on the Beads board.

## 1. App shell and design system

- [x] 1.1 Scaffold `app/` with build, lint, unit and screenshot tests. Create this project's own emulator in the Fold 8's shape. Test: a debug build installs on the emulator.
- [x] 1.2 Add tokens and shared components from the canvas: type, colour, shapes, cards, buttons, switches, motion, haptics, dark theme. Test: Large text.
- [x] 1.3 Add the screenshot matrix: cover, open and standing sizes, light and dark, three font scales. Compare with the canvas by eye and record differences. Test: the matrix runs for every screen.

## 2. Home, apps, safe mode

- [x] 2.1 Main, Apps and dock with the HOME role. Tests: Press Home, App installed or removed, Resized while in use.
- [x] 2.2 Search with ranking. Tests: One letter, Typing mistake.
- [x] 2.3 Local database and saved-first drawing. Tests: Cold start offline, Damaged saved content, Nothing connected.
- [x] 2.4 Safe mode. Test: Crash loop.

## 3. Pairing and the feed API

- [x] 3.1 Pairing, tokens and revoking, on both sides. Tests: Scan and go, Old code, Phone revoked.
- [x] 3.2 Fingerprint proof. Tests: Good fingerprint, Replayed signature, Fingerprint cancelled.
- [x] 3.3 Feed storage, versions and catch-up. Tests: Repeated update, Service returns.

## 4. Now

- [x] 4.1 Cards with every answer. Tests: Approve, Edit and approve, Refused by the service, Answer while offline.
- [x] 4.2 Done list, undo and "Always do this". Test: Always do this.

## 5. Alerts

- [x] 5.1 Send pushes from the service through Firebase, with a fake sender for tests. Test: Push body.
- [x] 5.2 Build notifications on the phone. Tests: Approve from the notification, Mac out of reach, Answered elsewhere, Quiet hours.
