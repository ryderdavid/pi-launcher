## Why

On 25 December 2026 a macOS permission dialog came up at 3:15 AM and nobody saw it for more than five hours. macOS asks one question at a time, so every program that needed a check after it stood still, including the model server and file sync. The Mac has no one in front of it. The phone has to say so.

## What Changes

- The service asks the existing Privacy Prompt Watch every half minute which dialogs have no answer. One that has waited a minute becomes an entry under "Needs you", with a notification.
- It goes away by itself, with its notification, once the dialog is answered.
- The installer keeps Studio Launcher in front of the service, which starts this Mac's background jobs.

## Impact

- `service/src/dialogs.ts`, `feed.ts`, `service.ts`, `main.ts`, `scripts/install-service.sh`. The app already shows and announces such an entry, so there is no new build.
