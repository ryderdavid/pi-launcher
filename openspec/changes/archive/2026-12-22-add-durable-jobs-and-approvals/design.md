# Design: Durable jobs and approvals

## Context

Observed in Pi SDK 1.10.0 (`node_modules/@earendil-works/pi-coding-agent`), and proved in `service/test/host-assumptions.test.ts`:

- `createAgentSession` takes a list of tool names, our own tools and a resource loader. A loader that returns nothing switches off every discovered extension, skill, prompt and context file. MCP, codemode and tool search are off by default in SDK sessions.
- `getActiveToolNames()` and `getCallableToolNames()` report what the model can reach.
- A tool result with `terminate: true` ends the run only when every result in the message has it. `turn_end` fires after a message's tool calls have finished.
- `SessionManager.open` reopens a saved conversation in a new process. The file is first written when the first answer arrives, then after every message. So a message can be lost in a kill, and the service checks the file before it tells Pi to carry on.
- Cost arrives with each assistant message. OpenRouter's own figure replaces the listed price when it is sent.

Pi Studio's SDK host was the first plan. It always binds a UI whose questions wait forever, and it offers `sdk.call`, which can change a live session. Both would have to be fenced off.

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
Each run is one small process of our own (`service/src/pi/process.ts`) that uses the SDK directly, with an explicit tool list and nothing discovered. It reports its active and callable tools, and if either holds anything outside the role's list, the service ends the run before any prompt. Every tool, read-only ones included, is carried out by the service, so the process holds no credentials but its model key. It gets a minimal environment built from a list, and Node's permission flags let it read only its own code and conversations.
*Instead of:* a copy of Pi Studio's SDK host. It does much more than a run needs, and all of that would have to be switched off and kept off.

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
The process calls the service on loopback with a key made for that run. The key can only propose, only for its own run, and stops working when the run ends. The tool call's id is saved, so a repeated call returns the first answer and does nothing twice.

A request that starts something carries an id made for that tap. If the answer is lost and the phone asks again, the first answer comes back.

### D14. Models
The owner's choices are in the handover under Models. They live in the service's config, which holds a full definition of each model, and never in code. Keys are in a separate private file and reach a Pi process through its input, not its environment.

Observed in Pi 1.10.0:

- `openRouterRouting` (such as `require_parameters`) is sent only by the `openai-completions` format (`pi-ai/dist/api/openai-completions.js`). The `anthropic-messages` format ignores it without a warning, and Pi's own list uses that format for Haiku 5.5. So every model called through OpenRouter is defined as `openai-completions`, and the service checks this at start.
- `google/gemini-helium` and `anthropic/claude-sonnet-5.6` are not in Pi's list and need a full definition, with prices, or their cost would be unknown.

Desk goes straight to Anthropic (`claude-sonnet-5-6`), with OpenRouter as its backup. The other kinds go through OpenRouter, with Anthropic direct as the backup for Haiku. Direct calls have no routing rules to send. On 22 December the owner dropped an earlier rule that Desk must use zero-retention hosts. OpenAI is available for comparisons, but no kind of work uses it by default.

Checked through Pi on 22 December, one small proposal per route, under 2 cents in all:

| Route | Answered by | Time | Result |
|---|---|---|---|
| OpenRouter Helium | Google | 3.4 s | proposed correctly |
| OpenRouter Hydrogen | Google | 3.9 s | proposed correctly |
| Anthropic Sonnet 5.6 | Anthropic | 2.1 s | proposed correctly. Its thinking can't be switched off, so the lowest level is used |
| OpenRouter Sonnet 5.6 | Claude Platform on AWS | 2.3 s | proposed correctly |
| OpenRouter Neon | Google | 4.1 s | proposed correctly |
| OpenRouter Haiku 5.5 | Claude Platform on AWS | 2.4 s | proposed correctly |
| Anthropic Haiku 5.5 | Anthropic | 2.0 s | proposed correctly |
| Google direct Helium | none | | 503, too busy, twice |
| Google direct Neon | none | | 429, the key has no quota for this model |

The owner then decided (22 December) that Google models go through OpenRouter only. Quick questions and long research have no backup route for now. A proposal is a tool call, not `response_format`, so the check on it is the action's own schema.

## Risks / Trade-offs

- **More states than one question and one yes** → the kill tests cover groups, follow-ups and undo as well, not only the simple case.
- **An action wrongly marked `direct`** → the service refuses to start if a `direct` action has no undo, and the minimum level is fixed in code.
- **Two Pi processes on a Mac short of swap** → measured in 6.4; one worker is a config change.

- **`terminate` or cost data behaves differently than documented** → task 1.3 proves it before more is built.
- **An SDK update changes behaviour** → the version is pinned, and `host-assumptions.test.ts` fails first.
- **Same macOS user** → giving Pi no built-in tools is the main defence, and Node's permission flags are the second. They are not a sandbox against hostile code.
- **An `unknown` action needs a person** → right for sending and spending. Actions that are safe to repeat could opt out later.

## Owner's steps, counted

| Case | Taps |
|---|---|
| Add to a list | 0. It is done at once, with undo |
| Approve one message | 1 |
| Approve four of five replies and correct one | 3 and the typing: untick one, open one to correct it, approve. The launcher sends the edit and the yes together |

No step is left over.

## Rollout

None in this change. The service is started by hand in a terminal. A LaunchAgent and a Tailscale route each need the owner's approval later.

## Open Questions

None. Models were decided on 22 December 2026 (D14).

## The long real run, 22 December 2026

One job read 20 public pages for 73.9 minutes with nobody connected, on Haiku 5.5. The service was restarted after 25 minutes; the run showed as interrupted, was continued, and finished in 26 turns for $0.07. Its card was approved over the API against a harmless outbox, and the follow-up carried on and answered. With a second job, $0.15 in all. An earlier try of 57.7 minutes also passed.

Memory: with two workers the service used 146 MB and the Pi processes 162 and 166 MB. With one, 91 and 98 MB.
