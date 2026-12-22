# Proposal: Durable jobs and approvals

## Why

Everything in the launcher rests on one promise: Pi can work while the phone is in a pocket, stop when it needs a yes, and act once when it gets one, even if the Mac restarts in between. Pi has no timer, and the Studio daemon keeps questions in memory, where an unattended one waits forever. This change proves the promise with one job and one approval before any launcher exists.

## What Changes

- Add a Node service in `service/` that stores jobs, runs, approvals and spending in SQLite.
- Run each job in its own short-lived Pi process, with an explicit tool list that is checked before the first prompt.
- Give Pi one way to ask for a side effect: a `propose_action` tool. It saves the exact arguments and ends the run.
- On approval, the service re-checks the action and carries it out itself, at most once.
- Recover after a restart: overdue jobs run once, interrupted runs are marked, and an action cut off midway is reported and never repeated by itself.
- Stop runaways with a daily spending cap and a time and turn limit per run.
- Offer a small token-protected API on loopback, enough to test everything with curl.

The only action in this change is `outbox.append`, which adds a line to a file in the service's own data folder. It is harmless and easy to check.

## Capabilities

### New Capabilities

- `launcher-service`: The process, its API, its storage, and how it stays apart from Pi Studio.
- `jobs`: Stored jobs, when they run, limits, and recovery.
- `approvals`: Proposed actions, the owner's decision, and carrying out an action at most once.
- `role-isolation`: What a Pi process may reach.

### Modified Capabilities

None. This is the first change.

## Impact

**Code home:** this repository, `service/` and `packages/pi-launcher-roles/`. Copies the SDK host from `pi-android` 74ae1f6 and the test harness from `pi-studio-extensions`, with their notices.

**Dependencies:** Pi SDK 1.10.0 pinned here, `fastify`, `zod`, `typebox`. SQLite comes with Node.

**Needs from the owner before a real model runs:** a new API key used only by this service, ideally with its own limit at the provider. All tests use a scripted model and need no key.

**Out of scope:** the Android app, Firebase, WebSockets, chat and the warm Talk process, quiet hours, event triggers, the feed, real mail, calendar or house actions, fingerprint checks, a LaunchAgent, a Tailscale route, and any change to Pi Studio, its daemon or `~/.pi/agent`.
