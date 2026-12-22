# Review of the handover

Reviewed 21 December 2026 against the code on the Mac Studio, the running services, the live canvas and the phone. Everything was read-only. `docs/handover/README.md` now includes the corrections; the original is commit `c8bf3ba`.

## What was confirmed

- The live canvas and the zip are identical: all 27 screens and `canvas.json` match by SHA-256. `build.py` reproduces the screens byte for byte.
- `pi-android` is still at `74ae1f6`, clean. Every line count in the "Logic to port" table is right, and so is the count of 35 custom components.
- `pi-studio-extensions` has moved one commit past `82067e2`, to `9bec8a4`. It only adds a plan (`add-managed-delegation`), no code. It proposes managed workers inside a chat. It does not cover timed jobs, so it neither replaces nor blocks this work.
- Pi 1.10.0 is installed, the version both repos pin.
- The phone is an SM-F971U on Android 17, One UI 9.
- Neither repo uses `androidx.window` in the app code searched.

## What was wrong or missing

### 1. An unanswered approval waits forever; it is not blocked
The handover said that with no app attached the old daemon simply blocks the action. The code has that branch, but the SDK host always gives Pi a UI (`controller.mjs`, `uiContext`), so `hasUI` is true with nobody connected. `confirm()` passes no timeout and `hub.ask` then never settles. A job would hang, holding its process. The new service must not call `ui.confirm` for approvals.

### 2. The approval gate would let the front door open
`confirm-gate.ts` matches tool names against a default list. Run against likely names, it asks for `send_email` and `create_event`, and does **not** ask for `HassUnlock`, `unlock_door`, `lock.unlock`, `call_service`, `cover_open`, `share_file`, `archive_email`, `update_email`, `bash`, `write` or `edit`. Turning it "on for every role" is not enough. Deny by default instead: Pi gets no tool that acts, only one that proposes an action, and the service carries it out. Keep `confirmCard`, drop the name matching.

### 3. A role's tool list has two ways round it
- Pi keeps MCP tools reachable through `codemode` and tool search even when they are missing from the `tools` list, unless the list has an entry starting `mcp__` (documented in the SDK's `sdk.d.ts`). A role must also turn off those built-ins.
- The host accepts `catalog.setTools` and `sdk.call`, which can change the tools of a running session. The old daemon forwards client frames unchanged. The new service must expose its own small API and never forward raw frames.

### 4. Roles share one macOS user
Every Pi process runs as `ryder`. A role with `bash` or `read` could read another role's credentials. Roles are only a boundary if no role has the built-in tools, and each process gets a minimal environment.

### 5. Missing from the port table
- `docs/design/genui-library/catalog.json`: `a2ui-catalog.ts` reads it at run time.
- `idea.ts` and `location.ts` from the `pi-android-bridge` extension: `idea-extension.mjs`, which wires in the gate and search, imports them. Write a new extension instead of porting that one.
- `fastmail-connection.ts` runs a Python script from `HomeAgentic` to fetch its credential, and reads the old daemon's config folder. The new service needs its own.
- `retrieval.ts` only reads. Nothing in the table can send mail or change a calendar.
- `NOTICE`: the renderer uses `a2ui-compose`, which is Apache 2.0. Keep that notice as well as the MIT licence.
- The A2UI and generative UI code also uses `app.pi.ui.theme`, `app.pi.ui.components`, `app.pi.i18n`, `app.pi.host` and one WebView helper. It is not a module that lifts out cleanly. Budget for this in step 3.

### 6. Screen sizes are off on the real phone
At the phone's current settings (450 dpi, font scale 0.9):

| | Canvas | Phone now |
|---|---|---|
| Cover | 392 x 619 dp | 444 x 701 dp |
| Open | 756 x 571 dp | 870 x 657 dp |

Pixels are 1248 x 1972 and 2448 x 1848, so the canvas shapes are right and only the scale differs. The Display size setting changes these numbers, so layouts must flex and never assume one width. Both are before system bars. The phone also reports a TENT state separate from HALF_OPENED.

### 7. A separate agent folder has no sign-in
Model credentials live in the agent folder (`auth.json`). A new folder starts signed out. Do not copy the old file: it holds OAuth sign-ins that renew themselves, and two copies can invalidate each other. Use a separate API key.

### 8. The Pi install is shared
The Studio daemon refuses to start on any version but 1.10.0 and uses the global install. The launcher service should carry its own pinned copy, so neither forces an upgrade on the other.

### 9. Two screens contradict the rules
- **Job** offers "Buys once, under $220, on the travel card". Rule 4 says spending always asks. The rule wins until the owner says otherwise.
- **Job** shows a fare watch that can place a hold. Watching belongs to Scout, which cannot act. Scout should propose and the service should act after approval.
- **Server** asks for a fingerprint to unlock. The handover never mentioned it. It belongs in the approval design for locks and spending.
- **Engine** says questions about the house never leave home. The chosen job model is a paid key. Settled on 22 December: Haiku 5.5, and the screen text was changed.

### 10. The Mac is short of swap
Swap was 14.8 of 15.4 GB used, with 61% of memory reported free. Nine Studio daemon processes were running. The three to four Pi processes planned here are affordable, but start with one worker as the handover says. A guard on this Mac also keeps a single local model loaded, so a job asking for another local model would unload the one Hermes uses.

### 11. Ports
Studio daemons take 4173 upwards (4192 now) and one more on each rollout. Tailscale Serve is busy from 8443 to 8455. Loopback **4310** and Serve **8460** were free. The root address has Funnel on, which is public: never touch `/`.

## Also useful

- `test/harness` in `pi-studio-extensions` starts Pi with a scripted model and temporary folders. Copy it for step 1.
- A blocked tool call can return `terminate: true` to end the run, but only when every result in that batch does. The service must also stop the process itself.
- `HomeAgentic/hermes-push-relay` already sends Firebase messages from this Mac.
- `~/Code/lawnchair` is a fork of an open source Android launcher. Good for reading how a home app handles app lists, widgets and folds. Check its licence before copying anything.
- The A35 test phone has no Tailscale and no fold. Use it for the HOME role and crashes; the Fold only when the owner asks for a deploy.

## Not checked

The community projects, how a home app behaves in split screen, Claude widgets in another home app, and battery cost. The last three need a build on a phone.
