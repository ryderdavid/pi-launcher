# Status

One page, replaced each time. The brief is `docs/BUILD.md`.

- **Works:** the service's core (step 1), and the home app (step 2): apps, search, safe mode, connecting by code, cards on Now with every answer, fingerprints, notifications, quiet hours. All 95 scenarios of both steps pass. 50 kills at random moments lost nothing and repeated nothing.
- **Seen working on devices:** a real, empty push through Firebase to the A35 with the app closed; approving from that notification; a fingerprint on the emulator, checked by the service.
- **Step 1 is reliable enough to build on.** The long real run passed: 74 minutes with a restart partway, then its card and follow-up.
- **Step 3, live chat:** asking, streamed answers, the twelve blocks, cards in a conversation, stopping, changing roles. All its tests pass, it was seen on the emulator, on the A35 too, and the trials with real models went well (Helium 39 of 40, checks 60 of 60).
- **Latest build:** `dist/pi-launcher-0.3.3.apk`, tag `v0.3.3`, on the emulator and the A35.
- **The service is installed on the Mac** (`scripts/install-service.sh`), from its own copy, with a private Tailscale address on port 8460. Killed, it was back within a second. A version broken on purpose put the last good one back by itself. Real questions from the emulator got a real answer, something done with Undo, and a card. `pi-launcher pair` shows the code to scan.
- **Spent on model calls:** about $2.60 of $25.
- **Known to need care:** Google models go through OpenRouter only, with no backup route. The project's drive stopped answering for two minutes on 22 December while a macOS pop-up was open; it came back by itself.
- **Next:** mail and calendar (step 3b). Before the owner starts, the service's test data gets cleared.
