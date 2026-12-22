# Proposal: Durable jobs and approvals

## Why

Everything in the launcher rests on one promise: Pi can work while the phone is in a pocket, stop when it needs a yes, and act once when it gets one, even if the Mac restarts in between. Pi has no timer, and the Studio daemon keeps questions in memory, where an unattended one waits forever. This change proves the promise with one job and one approval before any launcher exists.

## What Changes

- Add a Node service in `service/` that stores jobs, runs, approvals and spending in SQLite.
- Run each job in its own short-lived Pi process, with an explicit tool list that is checked before the first prompt.
- Give Pi one way to ask for a side effect: a `propose_action` tool, which can hold several actions.
- Give each action a level. Small, undoable ones are done at once with undo. The rest ask, and the most serious need a fingerprint.
- When something needs a yes, save the exact arguments and end the run. The owner can untick items, edit them, or decline with a note.
- On approval, the service re-checks each action and carries it out itself, at most once. Then Pi carries on with the next step.
- Keep one place free so the owner never waits behind a scheduled job, and let long jobs set their own limits and be continued.
- Recover after a restart: overdue jobs run once, interrupted runs are marked, and an action cut off midway is reported and never repeated by itself.
- Stop runaways with a daily spending cap and a time and turn limit per run.
- Offer a small token-protected API on loopback, enough to test everything with curl.

There are two actions in this change, both harmless and limited to files in the service's own data folder. `outbox.append` always asks. `list.add` is done at once and can be undone. Tests add a third that needs a fingerprint, to prove that it is refused without one.

**Ease of use is a goal of this change, not a later polish.** The rule for every choice: ask only when it matters, ask once, and never make the owner start again.

## Capabilities

### New Capabilities

- `launcher-service`: The process, its API, its storage, and how it stays apart from Pi Studio.
- `jobs`: Stored jobs, when they run, limits, and recovery.
- `approvals`: Proposed actions, their levels, undo, the owner's decision, carrying out an action at most once, and carrying on afterwards.
- `role-isolation`: What a Pi process may reach.
- `models`: Which model does which work, and the rules every call keeps.

### Modified Capabilities

None. This is the first change.

## Impact

**Code home:** this repository, `service/` and `packages/pi-launcher-roles/`. Copies the SDK host from `pi-android` 74ae1f6 and the test harness from `pi-studio-extensions`, with their notices.

**Dependencies:** Pi SDK 1.10.0 pinned here, `fastify`, `zod`, `typebox`. SQLite comes with Node.

**Needs from the owner before a real model runs:** a new API key used only by this service, ideally with its own limit at the provider. All tests use a scripted model and need no key.

**Out of scope:** the Android app, Firebase, WebSockets, chat and the warm Talk process, quiet hours, event triggers, the feed, real mail, calendar or house actions, checking a real fingerprint (the phone does that from step 2; until then such actions are refused), handing work between roles, a LaunchAgent, a Tailscale route, and any change to Pi Studio, its daemon or `~/.pi/agent`.
