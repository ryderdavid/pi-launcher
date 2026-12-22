# Status

One page, replaced each time. The brief is `docs/BUILD.md`.

- **Works:** the service's core (step 1), and the home app (step 2): apps, search, safe mode, connecting by code, cards on Now with every answer, fingerprints, notifications, quiet hours. All 95 scenarios of both steps pass. 50 kills at random moments lost nothing and repeated nothing.
- **Seen working on devices:** a real, empty push through Firebase to the A35 with the app closed; approving from that notification; a fingerprint on the emulator, checked by the service.
- **Step 3, live chat, nearly done:** asking, streamed answers, the twelve blocks, cards in a conversation, stopping, changing roles. Its app and service tests pass (1,047 and 128). Seen on the emulator with a scripted model. Open: the trials with real models (task 3.3).
- **Still running:** the one-hour real run (task 6.4).
- **Latest build:** `dist/pi-launcher-0.2.4.apk`, tag `v0.2.4`, on the emulator and the A35. The service isn't installed on the Mac yet, so there is nothing real to connect to.
- **Spent on model calls:** about $0.10 of $25.
- **Known to need care:** Google models go through OpenRouter only, with no backup route. The project's drive stopped answering for two minutes on 22 December while a macOS pop-up was open; it came back by itself.
- **Next:** the model trials, then the service gets installed on the Mac.
