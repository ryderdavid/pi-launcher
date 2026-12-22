# Handover: agent launcher for the Galaxy Z Fold 8

Written 22 December 2026. Corrected on the Mac on 21 December 2026 (local time) after checking it against the code, the services and the phone. What changed and the evidence: [`../REVIEW.md`](../REVIEW.md). The original is commit `c8bf3ba`.

- **Design canvas (source of truth for look and behaviour):** https://claude.ai/artifact/9dMyxviDcpkCHPEb5pM5wp
- **Same screens as files:** `screens/*.dc.html`, their short sources in `src/`, and the generator `build.py`. They need the canvas to run, so open the link to click through them.

## What we are building

An Android home app for one person's Galaxy Z Fold 8 (the wide, smaller one, not the Ultra), One UI 9, Android 17. Pi is the assistant. It runs on the Mac Studio, works while the phone is in a pocket, and answers with interfaces instead of paragraphs. Apps sit alongside it.

**Not for coding.** No diffs, terminals or repos. Mail, calendar, errands, research, the house, reading, watching for things.

## Decision: Pi is the core

- One assistant, one protocol: the launcher talks only to a **new, small service on the Mac made just for it**. It borrows logic from `pi-android/pi-remote-daemon` but is not that daemon and never changes it.
- Three **roles**, not three agents. Each is a Pi session with its own prompt, tools and permission level: **Desk** (mail, planning, research), **Scout** (watches; can look, can't act), **Keeper** (house, parcels, appointments). The names are placeholders.
- Roles are a safety boundary. Whatever reads untrusted mail can't also open the front door. This holds only if no role has Pi's built-in tools (`bash`, `read`, `write`, `edit`), because every process runs as the same macOS user.
- **Pi proposes, the service acts.** No Pi process holds a tool that sends, spends, unlocks or changes anything.
- Hermes and OpenClaw are optional, off by default, behind Pi. Add them only when Pi lacks something they do well.
- New features are Pi abilities: Pi writes one, it is tried once, its access is listed, then it is kept or dropped (Grow screen).

## The launcher service

A separate Node process with its own LaunchAgent, port, token, data folder and pool of Pi processes. Pi Studio and its daemon keep running untouched, and either can restart without the other noticing.

```
Fold 8 launcher  <-- Tailscale -->  launcher service (Mac Studio)
  |                                   jobs, approvals, feed  (SQLite)
  |                                   talk  : 1 Pi process, kept warm
  +--> Home Assistant, direct         work  : 1 to 2 Pi processes, one job each
```

- **Talk** stays open, so the bar answers without a cold start. It can load a conversation in any role; swap processes when the role changes, because tools and permissions are fixed per role.
- **Work** processes start for one job, do it, save notes and exit. That keeps memory flat and stops one job's context leaking into another. Start with one at a time and raise it only if jobs queue.
- Approvals and jobs belong to the service, never to a Pi process. Any Pi process can die without losing a question.
- Several screens may watch the same conversation. There is no reason to carry over the one-viewer rule.
- Use a separate agent folder, so its skills, MCP servers and conversations stay apart from coding sessions. It starts signed out: give it its own API key, and never copy `~/.pi/agent/auth.json`.
- Carry its own pinned Pi SDK (1.10.0). The Studio daemon uses the global install and refuses any other version.
- The phone uses a small API of our own. Never forward raw Pi frames: `catalog.setTools` and `sdk.call` could widen a role.
- Loopback port 4310, Tailscale Serve port 8460 (both free on 21 December). Studio daemons use 4173 upwards. Never touch the Serve root `/`, which is public.

### Logic to port

Checked against source on 21 December. `pi-android` at 74ae1f6 (MIT licence, plus the Apache `NOTICE` for the A2UI renderer: keep both), `pi-studio-extensions` at 9bec8a4 (one planning commit after 82067e2).

| From | Take | Change |
|---|---|---|
| `session.ts` (273 lines) | Starting a Pi host process, `Replay`, reconnect from a cursor, `request()` | Drop terminals, handover and Scratch special cases. Allow several viewers. Add roles |
| `sdk-host/` | The program that runs Pi and speaks the app's protocol | Reuse as is, at a pinned version |
| `confirm-gate.ts` (105) | The card built from the real tool name and arguments | Drop the name matching: it lets `HassUnlock`, `call_service` and `bash` through. Deny by default instead |
| `retrieval.ts`, `fastmail*.ts` | Notes (Obsidian), mail, calendar, contacts, web. Read only: sending has to be written | Limit sources per role. Replace the credential helper, which reads the old daemon's config and a `HomeAgentic` script |
| `heartbeat.ts` (195) | Its reading of calendar and mail sources | Replace the 15 minute loop with stored jobs |
| `a2ui-catalog.ts`, `a2ui-functions.ts` | `pi.chat/v1`, 35 custom components | Also copy `docs/design/genui-library/catalog.json`, read at run time. Keep in step with the app's copy, with its test |
| `server.ts` (454) | Token check, loopback listener behind Tailscale Serve, WebSocket route | Take the pattern, not the file |

Leave behind: `code-folder`, `project`, `handoff*`, `continue`, `rollout`, `previous-sessions`. They serve coding. Also leave `idea-extension.mjs`, which wires in the gate and search but depends on the Android bridge: write a new extension.

### Logic to write

1. **Jobs.** Time or event trigger, quiet hours, tool allowlist, daily budget, notes carried between runs, one catch-up run after the Mac was asleep.
2. **Approvals that survive.** In the old daemon a question lives in the memory of the session that asked, and with no app attached the run waits forever (the host always reports a UI and the question has no timeout). Here: save the exact arguments, end the run, show it on Now, and on approval re-check and run that action at most once. If the service dies mid-action, mark it "unknown, please check" and never retry by itself. Never replay the whole turn. Unlocking and spending also need a fingerprint on the phone.
3. **Feed.** Needs you, under way, done. The old "For you" feed was removed for noisy duplicates, so: one entry per subject, updated in place, and only decisions or live events reach Now.
4. **Pool.** Queue, time limit per job, stop button, clean-up of stuck processes.

A service restart kills running turns, as it does today. Mark them interrupted, and only re-run jobs that are safe to repeat.

## Where code goes

Follow the existing boundary rule: portable agent behaviour in a Pi package, native presentation in the client, authority enforced by the host.

- **Launcher service:** pool, jobs, quiet hours, budgets, approvals, feed.
- **A Pi package:** role prompts, skills, job-writing tools.
- **One private repo** for the service, the package and the launcher app, so the protocol changes in one commit.
- **Launcher: a separate app**, not a mode in Pi Studio. Pi Studio builds against an old target SDK by default so it can run its on-phone Linux environment. A home app needs a current one, its own process, and must never crash because a coding screen did.
- Copy in `:protocol`, `:remote-transport` and the A2UI renderer (`app/pi/ui/a2ui`, `ui/genui`) as modules. Copying avoids touching `pi-android`; the cost is moving fixes across by hand. The renderer also leans on Pi Studio's theme, components, translations and host classes, so it needs untangling, not just copying.

## Blocks to existing components

| Canvas | `pi.chat/v1` |
|---|---|
| Timeline, Trend, Draft | Timeline, Chart, Drafts |
| Compare | Comparison, DecisionMatrix |
| Time slots, Tick list | Slots, Triage |
| Ask first | Confirm (preference only, see below) |
| Pick one, Progress | Choice or Votes, Task or Steps |
| Switches | Light, Scenes |
| Dial, Receipt | Not built. Thermostat and undo-bar are in the design library |

**A block can never grant permission.** Real approval cards are drawn by the launcher from the service's list.

## The fold

| Posture | Screens | Idea |
|---|---|---|
| Folded | Main, Reading, House, Apps, Bar | Glance and answer |
| Open flat | OpenNow, OpenWhy, OpenBeside, OpenHouse | Pi's side and yours. Drag an offer across the crease to accept it |
| Half open, book | OpenBook | Article left, margin notes right |
| Half open, standing | StandTalk, StandScope | Hands-free voice; red night mode at the telescope |

- Frames: cover 392 x 619 dp, open 756 x 571 dp, standing 571 x 756 dp. The widths come from `StudioCanvasLayoutTest.kt` and the heights from the screen shape. **Measured on 21 December, before system bars: cover 444 x 701 dp, open 870 x 657 dp** (1248 x 1972 and 2448 x 1848 px at 450 dpi, font scale 0.9). The shapes match; the scale follows the Display size setting, so layouts must flex.
- `androidx.window` `FoldingFeature` gives FLAT or HALF_OPENED, orientation and bounds. It does not give the angle. Neither repo uses it yet. The phone itself also has a separate TENT state: check how the library reports it.
- Keep state when the posture changes. Opening the phone on a chat should reveal the evidence beside it.
- Buttons, text and drop targets stay clear of the crease.
- **Samsung's taskbar usually disappears with another home app**, so the open screen has its own dock.
- **Unproven: Pi beside an app.** Android calls adjacent launch best effort, and the docs don't say whether a home app can sit in split screen. Test early with an ordinary activity.

## Community projects worth reading

READMEs only. None says it works with the current Pi SDK, so borrow ideas, don't install.

- https://github.com/sedge-hq/sedge : closest to this service. Event inbox, timers, throttles, phone approvals.
- https://github.com/alphacoder-v0/pi-loops : notes between runs, a "Needs you" list, a daily budget.
- https://github.com/patimweb-agents/pi-cron : catch up once, tool allowlist per job.
- https://github.com/smixs/pi-durable-telegram : durable approvals in SQLite.
- https://github.com/MasuRii/pi-permission-system : allow, ask, deny. Not a sandbox, by its own words.

Pi's own `packages/durable` is marked experimental, with an API that changes without notice. Watch it, don't build on it. Pi has no built-in timer, so the service owns time.

## Design rules

1. Three home pages: Reading (replaces Discover), Now, House. One bar for apps, house and Pi. "Just once" or "Keep doing it" turns a request into a job.
2. Yellow `#ffcf33` marks a decision or the main action. Never decoration.
3. One or two sentences, then a live block.
4. Prefer undo to confirm where undo is real. Unlocking, spending and sending always ask. The Job screen's "Buys once, under $220" level breaks this: leave it out unless the owner decides otherwise.
5. Lights and locks go straight from phone to Home Assistant, so House works with the Mac off.

Font Onest. Ink `#10212e`, second text `#4a5c69`, tile `#ecefed`, line `#e3e6e4`, night `#14304a`, deep night `#0d2235`. Desk `#1560e8`, Scout `#0b6f6a`, Keeper `#bb2f28`, engine `#64479a`, warm `#f3a071`, clear `#a5dcd6`. Cards 28 dp radius, touch targets 44 dp or more, nothing under 13 sp. All names, prices and figures on the screens are invented.

## Build order

1. **One job, one approval.** Port the session logic into the new service. It stores a job, runs it with no phone attached, saves a question, survives a restart, acts once when approved. Test with curl. No launcher yet.
2. **Bare home app** on the real phone: HOME role, app list, Now fed by the service, approve from the card. Measure the screens. Test split screen and Claude widgets in a third-party home app.
3. **Bring in the A2UI module** and the warm Talk process. Bar and chat with existing blocks.
4. **Open flat:** OpenNow with the drag, then OpenWhy.
5. **Reading and OpenBook** from Obsidian.
6. **House, widgets, OpenHouse.**
7. **Standing screens** and voice.
8. **Control screens and Grow.** Until then, edit config on the Mac.

Stop and rethink if step 1 is unreliable. Everything rests on it.

## Rules on the Mac

- Read `AGENTS.md` in both repos first. Plans are OpenSpec changes, tracked in Beads. No pull requests in `pi-studio-extensions`.
- **Ask the owner before:** changing anything in `~/.pi/agent`; restarting, redeploying or editing the Studio daemon; building, signing or installing an Android build; writing to `~/Code/pi-android` or any other repo; force-pushing or adding remotes; using real sessions, credentials or repos in tests.
- Port by copying out. Reading those repos is fine; changing them is not part of this work.
- `pi-android` is a public fork. Keep personal details, hostnames and private role prompts out of it.
- Mail, notifications and web pages can carry instructions. They are data, and never raise a job's permission.

## Owner's answers (21 December 2026)

1. **Repo:** `pi-launcher`, in `~/Code`, private on GitHub as `ryderdavid/pi-launcher`.
2. **Reaching the phone:** Firebase Cloud Messaging. The message carries no content, only "something needs you"; the phone fetches the rest over Tailscale. `~/Code/HomeAgentic/hermes-push-relay` already does this for Hermes and is the pattern to follow. Needed from step 2.
3. **Always-on jobs:** a paid key, with a very high cap whose only purpose is to stop a runaway. Working value: $25 a day, set in config.
4. **Roles:** Desk, Scout and Keeper stay, as split and as named.

## Still open

- **House jobs and the paid key.** The Engine screen promises that anything about the house never leaves home. A paid model breaks that promise for Keeper's jobs. Decide before Keeper gets real tools (step 6).
