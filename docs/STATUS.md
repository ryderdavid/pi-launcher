# Status

One page, replaced each time. The brief is `docs/BUILD.md`.

- **Works:** the service's core (step 1), and the home app (step 2): apps, search, safe mode, connecting by code, cards on Now with every answer, fingerprints, notifications, quiet hours. All 95 scenarios of both steps pass. 50 kills at random moments lost nothing and repeated nothing.
- **Seen working on devices:** a real, empty push through Firebase to the A35 with the app closed; approving from that notification; a fingerprint on the emulator, checked by the service.
- **Step 1 is reliable enough to build on.** The long real run passed: 74 minutes with a restart partway, then its card and follow-up.
- **Step 3, live chat:** asking, streamed answers, the twelve blocks, cards in a conversation, stopping, changing roles. All its tests pass, it was seen on the emulator, on the A35 too, and the trials with real models went well (Helium 39 of 40, checks 60 of 60).
- **Step 3b, mail, calendar and the brief:** Pi reads through Fastmail and proposes; the service sends, archives and changes. Walked through on the A35 with an invented mailbox: the brief, one decision for several things, Stop (the words went to drafts), and picking a time that opens as a text. Reading was checked against the real account. No real mail or event was changed.
- **Step 4, the open screens:** the days next to Now with offers that can be dragged onto them, an answer next to its sources with "Don't count this", and a web page next to a conversation about it. Seen on the emulator closed, open and half open, and on the A35. Split screen was tried: Android doesn't allow it for a home app, so web pages open in the launcher's own pane.
- **Step 5, reading:** what fits the time you have, articles kept on the phone, your place remembered, and highlights and notes written into the vault, also when the Mac was away at the time. Seen on the emulator closed, open and half open, and after a cold start without the Mac. Your real list was read, never written to.
- **Step 6, the house and widgets:** lights, locks with a fingerprint, heating, scenes, rooms open, and a slider through the night. Widgets from the house, from other apps, and answers that Pi keeps up to date. Seen on the emulator closed, open and half open, and on the A35, always with an invented house. The real house was read once, and nothing in it was touched. The Mac's own model took over with the paid ones off, and still asked before unlocking.
- **The installed service is set to look only** (`pi-launcher hands-off`), so nothing real can be sent or changed while this is being built.
- **Latest build:** `dist/pi-launcher-0.6.0.apk`, tag `v0.6.0`, on the emulator and the A35.
- **The service is installed on the Mac** (`scripts/install-service.sh`), from its own copy, with a private Tailscale address on port 8460. Killed, it was back within a second. A version broken on purpose put the last good one back by itself. Real questions from the emulator got a real answer, something done with Undo, and a card. `pi-launcher pair` shows the code to scan.
- **Spent on model calls:** about $2.80 of $25, plus about $0.12 for each real morning brief.
- **Known to need care:** Google models go through OpenRouter only, with no backup route. The project's drive stopped answering for two minutes on 22 December while a macOS pop-up was open; it came back by itself.
- **Next:** standing answers and voice (step 7). Before the owner starts, the service's test data gets cleared.
