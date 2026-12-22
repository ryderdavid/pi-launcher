# Design: Durable jobs and approvals

## Context

Observed in the code (paths are in `pi-android` at 74ae1f6 unless noted):

- `sdk-host/controller.mjs` always binds a UI, so `ctx.hasUI` is true with no client. `ui/context.mjs` `confirm()` calls `hub.ask` with no timeout, and `hub.mjs` then waits forever.
- `pi-remote-daemon/src/confirm-gate.ts` matches tool names. Its default list does not match `HassUnlock`, `call_service`, `bash` or `write`.
- `session.open` passes `tools`, `noTools`, `builtins` and `resources` to the SDK (`controller.mjs`). `docs/sdk-host/protocol.md` does not list `tools` or `noTools`.
- SDK 1.10.0 `dist/core/sdk.d.ts`: MCP tools stay registered for codemode and tool search unless the list has an `mcp__` entry.
- `catalog.tools` returns both `active` and `callable` tool names. `catalog.setTools` and `sdk.call` can change a live session.
- SDK `docs/extensions.md`: a tool result with `terminate: true` ends the run only when every result in the batch does. `turn_end` fires after a message's tool calls have finished.
- `sdk-host/controller.mjs` can open a saved conversation file through `SessionManager.open`. The SDK appends to that file as the conversation goes.
- The agent folder holds the credentials. A new one starts signed out.

Assumed, to be proved by the first tasks:

- The host bundle runs unchanged with a different `--pi-dir`, `--agent-dir` and an extension of ours.
- Usage and cost arrive with each assistant message for the chosen provider.
- A conversation whose process was stopped at `turn_end` reopens cleanly in a new process.

## Goals / Non-Goals

**Goals:** survive a kill at any moment without losing a question or repeating an action; ask the owner as little as is safe, and only once; make a role's limits checkable; test it all without credentials.

**Non-goals:** chat, more than two workers, a sandbox against hostile code running as the same user.

## Decisions

### D1. Pi proposes, the service acts
Pi gets `propose_action {items: [{action, args}], why, next?}` and read-only tools. The service owns a fixed table of actions, each with an argument schema, a level and a minimum level, a card, a re-check, an executor and, where possible, an undo. `next` is Pi's one-line statement of what it will do afterwards.
*Instead of:* pausing real tools with a gate. That needs the process to stay alive, relies on naming, and puts the credential inside Pi.

### D2. Direct actions carry on; a question ends the run
Direct items are done during the call, and Pi gets the results straight away. Items that need the owner are collected on one card. The tool returns `terminate: true` for them, and the service also stops the process at `turn_end`, because `terminate` alone does not end a run when another call in the message returned normally. Stopping at `turn_end` lets the other calls finish and leaves a conversation that can be reopened. One run leaves at most one card. Pi is told that items on a card must not depend on each other; something that depends on an answer belongs in `next`.

### D3. States
A card is `pending`, then `decided`, `declined` or `expired`. Each item is `pending → approved → executing → done | failed | unknown`, or `skipped`. A direct item starts at `approved`, and can go `done → undoing → undone`.
`executing` is written and flushed before the executor starts. If the service finds `executing` at start-up, it cannot know whether the action happened, so it becomes `unknown` and waits for the owner, who settles it with one tap: it happened, it didn't, or do it again. An undo cut off midway is treated the same way. This gives at most once. Exactly once is not possible for actions outside the database.

### D4. A yes is tied to what was shown
Each card carries a digest of its items, their exact arguments and their levels. A decision must send that digest back. An edit is a separate call that checks the new arguments, works out the level again and returns a new card with a new digest. The launcher can chain the two, so "edit and approve" is one tap, unless the level went up. The earlier version is kept. The re-check runs just before acting, and a failed one gives `failed` with the reason and no action. Pi's own words (`why`) are shown apart from the card, marked as Pi's, and never replace the arguments.

### D5. Role limits are set and then verified
The service, never a client, sends `session.open` with an explicit `tools` list, `builtins: {mcp:false, codemode:false, tool-search:false}`, and no discovered extensions, skills or context files. It then reads `catalog.tools`. If `active` or `callable` holds anything outside the role's list, the run fails before any prompt. The process gets a minimal environment built from a list, not a copy of the service's.

### D6. Own everything
Port 4310 on 127.0.0.1, config in `~/.config/pi-launcher/`, data in `~/.local/share/pi-launcher/`, its own agent folder, its own token, its own pinned SDK. Tests replace every path with a temporary one and refuse to start if a path is inside `~/.pi`.

### D7. SQLite through `node:sqlite`
No native module to build. It is marked experimental, so all use sits behind one small storage file. If it causes trouble, `better-sqlite3` replaces it there. Write-ahead logging, full sync for approval changes, numbered migrations.

### D8. Time
The next due time is stored. On start and every 30 seconds, due jobs are queued. Several missed times count as one, so a Mac that slept all night runs a job once. Runs started by the owner and follow-ups start at once and do not wait for the 30 second check. Two workers by default, one of them kept for the owner. The handover said to start with one; with one, a long scheduled job would block every request. The number is in config, and task 6.4 measures the memory. Schedules are "once at" or "every N minutes"; clock-time schedules and quiet hours come later.

### D9. Runaway limits
The 10 minutes and 30 turns below are defaults. A job can set its own, up to a ceiling in config (2 hours and 300 turns). A run that hits a limit can be continued with one tap, so a limit never throws work away. Direct actions stop at 20 per run; after that they ask.

The daily cap defaults to $25, as the owner asked for a cap that only catches a runaway. Spending is added up from each assistant message and checked before a run and after every message. A cap alone reacts late, so each run also has a limit of 10 minutes and 30 turns. A message with no cost data is recorded as unknown, and the time and turn limits still hold. A limit set at the provider is the backstop.

### D10. Restart
Runs marked `running` at start-up become `interrupted`. A job marked `repeatable` is queued again once; others wait for the owner. Leftover Pi processes are found by a recorded process id and start time, and stopped only when both match.

### D11. Levels
The level used is the strictest of the action's level and the floor of the run's role. The owner can lower an action's level, which is what an "always do this" button will call, but never below its fixed minimum. Scout's floor will be `ask`, so it can suggest and never act. Because `direct` needs a working undo, the worst that planted text can cause without the owner is something undoable, from the role's own list, at most 20 times in a run, all of it listed.
*Instead of:* asking for everything. An owner who is asked too often stops reading the cards.

### D12. Carrying on
After a decision the service queues one follow-up run that reopens the same conversation and gives Pi the final arguments and outcome of every item. It starts only when there is something to do: a next step after at least one item was done, a failed item, or a note. An unknown item holds the follow-up until the owner settles it. The follow-up is saved in the same transaction as the last outcome, so a kill neither loses nor repeats it. It holds no special permission. An interrupted follow-up obeys D10. If the conversation cannot be reopened, a new one starts from the original request and the recorded outcomes.

A follow-up can only come from the owner's decision, so it cannot loop by itself. The owner's note is passed on as the owner's words; results are passed on as data.

### D13. How a proposal reaches the service
The extension calls the service on loopback with a key made for that run. The key can only propose, only for its own run, and stops working when the run ends. The tool call's id is saved, so a repeated call returns the first answer and does nothing twice.

### D14. Models
The owner's choices are in the handover under Models. They live in the service's config and in a `models.json` in its own agent folder, never in code.

Observed in Pi 1.10.0:

- `openRouterRouting` (such as `require_parameters`) is sent only by the `openai-completions` format (`pi-ai/dist/api/openai-completions.js`). The `anthropic-messages` format ignores it without a warning, and Pi's own list uses that format for Haiku 5.5. So every model called through OpenRouter is defined as `openai-completions`, and the service checks this at start.
- `google/gemini-helium` and `anthropic/claude-sonnet-5.6` are not in Pi's list and need a full definition, with prices, or their cost would be unknown.

Desk goes straight to Anthropic (`claude-sonnet-5-6`), with OpenRouter as its backup. The other kinds go through OpenRouter, with Google or Anthropic direct as theirs. Direct calls have no routing rules to send. On 22 December the owner dropped an earlier rule that Desk must use zero-retention hosts. OpenAI is available for comparisons, but no kind of work uses it by default.

A direct call to each model with these rules and a small schema worked on 22 December. That did not go through Pi: task 3.5 does. A proposal is a tool call, not `response_format`, so the check on it is the action's own schema.

## Risks / Trade-offs

- **More states than one question and one yes** → the kill tests cover groups, follow-ups and undo as well, not only the simple case.
- **An action wrongly marked `direct`** → the service refuses to start if a `direct` action has no undo, and the minimum level is fixed in code.
- **Two Pi processes on a Mac short of swap** → measured in 6.4; one worker is a config change.

- **`terminate` or cost data behaves differently than documented** → tasks 1.3 and 4.4 prove it before more is built.
- **The host bundle is a copy** → record its commit and hash, and test that they match.
- **Same macOS user** → a flaw in the SDK or our extension could still read files. Accepted for now. Giving Pi no built-in tools is the main defence.
- **An `unknown` action needs a person** → right for sending and spending. Actions that are safe to repeat could opt out later.

## Rollout

None in this change. The service is started by hand in a terminal. A LaunchAgent and a Tailscale route each need the owner's approval later.

## Open Questions

None. Models were decided on 22 December 2026 (D14).
