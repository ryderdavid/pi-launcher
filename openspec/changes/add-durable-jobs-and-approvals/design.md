# Design: Durable jobs and approvals

## Context

Observed in the code (paths are in `pi-android` at 74ae1f6 unless noted):

- `sdk-host/controller.mjs` always binds a UI, so `ctx.hasUI` is true with no client. `ui/context.mjs` `confirm()` calls `hub.ask` with no timeout, and `hub.mjs` then waits forever.
- `pi-remote-daemon/src/confirm-gate.ts` matches tool names. Its default list does not match `HassUnlock`, `call_service`, `bash` or `write`.
- `session.open` passes `tools`, `noTools`, `builtins` and `resources` to the SDK (`controller.mjs`). `docs/sdk-host/protocol.md` does not list `tools` or `noTools`.
- SDK 1.10.0 `dist/core/sdk.d.ts`: MCP tools stay registered for codemode and tool search unless the list has an `mcp__` entry.
- `catalog.tools` returns both `active` and `callable` tool names. `catalog.setTools` and `sdk.call` can change a live session.
- SDK `docs/extensions.md`: a tool result with `terminate: true` ends the run only when every result in the batch does.
- The agent folder holds the credentials. A new one starts signed out.

Assumed, to be proved by the first tasks:

- The host bundle runs unchanged with a different `--pi-dir`, `--agent-dir` and an extension of ours.
- Usage and cost arrive with each assistant message for the chosen provider.

## Goals / Non-Goals

**Goals:** survive a kill at any moment without losing a question or repeating an action; make a role's limits checkable; test it all without credentials.

**Non-goals:** speed, chat, several workers at once, a sandbox against hostile code running as the same user.

## Decisions

### D1. Pi proposes, the service acts
Pi gets `propose_action {action, args, why}` and read-only tools. The service owns a fixed table of actions, each with an argument schema, a card, a re-check and an executor.
*Instead of:* pausing real tools with a gate. That needs the process to stay alive, relies on naming, and puts the credential inside Pi.

### D2. A proposal ends the run
The tool saves the approval in one transaction, then returns `terminate: true`. The service also stops the process once the approval is saved, because `terminate` alone is not certain when the model made several calls at once. One run can leave at most one approval; a second call in the same run is refused.

### D3. Approval states
`pending → approved → executing → done | failed | unknown`, or `pending → declined | expired`.
`executing` is written and flushed before the executor starts. If the service finds `executing` at start-up, it cannot know whether the action happened, so it becomes `unknown` and waits for the owner. This gives at most once. Exactly once is not possible for actions outside the database.

### D4. A yes is tied to what was shown
Each approval carries a digest of the action name and its exact arguments. A decision must send that digest back. The re-check runs just before acting, and a failed one gives `failed` with the reason and no action. Pi's own words (`why`) are shown apart from the card, marked as Pi's, and never replace the arguments.

### D5. Role limits are set and then verified
The service, never a client, sends `session.open` with an explicit `tools` list, `builtins: {mcp:false, codemode:false, tool-search:false}`, and no discovered extensions, skills or context files. It then reads `catalog.tools`. If `active` or `callable` holds anything outside the role's list, the run fails before any prompt. The process gets a minimal environment built from a list, not a copy of the service's.

### D6. Own everything
Port 4310 on 127.0.0.1, config in `~/.config/pi-launcher/`, data in `~/.local/share/pi-launcher/`, its own agent folder, its own token, its own pinned SDK. Tests replace every path with a temporary one and refuse to start if a path is inside `~/.pi`.

### D7. SQLite through `node:sqlite`
No native module to build. It is marked experimental, so all use sits behind one small storage file. If it causes trouble, `better-sqlite3` replaces it there. Write-ahead logging, full sync for approval changes, numbered migrations.

### D8. Time
The next due time is stored. On start and every 30 seconds, due jobs are queued. Several missed times count as one, so a Mac that slept all night runs a job once. One worker at a time. Schedules are "once at" or "every N minutes"; clock-time schedules and quiet hours come later.

### D9. Runaway limits
The daily cap defaults to $25, as the owner asked for a cap that only catches a runaway. Spending is added up from each assistant message and checked before a run and after every message. A cap alone reacts late, so each run also has a limit of 10 minutes and 30 turns. A message with no cost data is recorded as unknown, and the time and turn limits still hold. A limit set at the provider is the backstop.

### D10. Restart
Runs marked `running` at start-up become `interrupted`. A job marked `repeatable` is queued again once; others wait for the owner. Leftover Pi processes are found by a recorded process id and start time, and stopped only when both match.

## Risks / Trade-offs

- **`terminate` or cost data behaves differently than documented** → tasks 1.3 and 4.4 prove it before more is built.
- **The host bundle is a copy** → record its commit and hash, and test that they match.
- **Same macOS user** → a flaw in the SDK or our extension could still read files. Accepted for now. Giving Pi no built-in tools is the main defence.
- **An `unknown` action needs a person** → right for sending and spending. Actions that are safe to repeat could opt out later.

## Rollout

None in this change. The service is started by hand in a terminal. A LaunchAgent and a Tailscale route each need the owner's approval later.

## Open Questions

- Which provider and model for the paid key? Needed only for the last task.
