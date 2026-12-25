## Decisions

- **Ask the watcher, don't watch again.** `~/.local/bin/privacy-prompt-watch status` already follows the macOS log. When it isn't installed nothing happens. When it can't say, entries stay as they are.
- **A minute of patience.** The owner answers most dialogs at the Mac within seconds.
- **No older than a day.** A few dialogs never get a recorded answer, because the program that asked was closed. They would stay forever.
- **An entry without buttons.** macOS lets nobody else answer. The text says who asks, for what, since when, and to open the Mac's screen.
- **Quiet hours hold it** like everything else: a dialog at 3 AM is told at 7 AM. The owner can say otherwise later.
- **The push stays empty.** The name of the program is fetched by the phone itself.
- **Not covered:** Keychain and password dialogs, and windows that programs draw themselves.
