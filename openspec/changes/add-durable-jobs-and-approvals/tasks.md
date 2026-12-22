# Tasks

No task here installs a LaunchAgent, opens a Tailscale route, or touches Pi Studio.

## 1. Foundations

- [ ] 1.1 Scaffold `service/` and `packages/pi-launcher-roles/` with Pi SDK 1.10.0 pinned. Copy the SDK host with its licence, notice, source commit and hash. Test: the recorded hash matches and the pinned version loads.
- [ ] 1.2 Copy and adapt the scripted-model harness, with temporary folders for every path. Test: it refuses any path inside `~/.pi`.
- [ ] 1.3 Prove the assumptions in the design: the host runs with our folders and extension, `terminate` and a stop at `turn_end` end a run, a conversation stopped that way reopens in a new process, and cost arrives with messages. Test: `host-assumptions.test.ts`. **Stop and report if one fails.**

## 2. Storage and API

- [ ] 2.1 Add storage with migrations for jobs, runs, cards, items, action levels and spending. Test: data survives a kill during writes.
- [ ] 2.2 Add config, token check and the API for jobs, runs, approvals, undo, action levels and health. Tests: Missing or wrong token, Token file open to others, Path inside the Studio agent folder, Raw host command.

## 3. Running Pi

- [ ] 3.1 Start a Pi process per run with a minimal environment, and stop it cleanly. Tests: Due job, Run now, Separate conversations, Secret in the service's environment.
- [ ] 3.2 Open sessions with a role's list and verify it. Tests: Tools offered to the model, Unexpected tool.
- [ ] 3.3 Give each run its own key that can only propose. Test: Run key used for anything else.
- [ ] 3.4 Read models and routing rules from config, and define all of them in the service's own `models.json`. Tests: Model changed in config, Alias in config, Rules are sent, Rule would be dropped, Usual route fails, Cap covers every route.
- [ ] 3.5 Check structured answers, with one retry. Tests: Second try fits, Two bad answers. Then make one small call per model through Pi and record the host that answered.

## 4. Jobs

- [ ] 4.1 Add schedules and the queue, with a controllable clock and one place kept for the owner. Tests: Due job, Two due jobs, Owner asks during a long job.
- [ ] 4.2 Add catch-up. Test: Asleep overnight.
- [ ] 4.3 Add restart recovery. Tests: Killed during a repeatable job, Killed during any other job.
- [ ] 4.4 Add the spending cap, time limit and turn limit. Tests: Cap reached, Cap crossed during a run, Stuck run, Long job.
- [ ] 4.5 Let the owner continue a stopped run. Test: Continue after the time limit.

## 5. Approvals

- [ ] 5.1 Add `propose_action` and the action table with `outbox.append`. Tests: Valid proposal, Several actions, Invalid proposal, Action outside the role, Instruction inside content.
- [ ] 5.2 Add decisions with digest and expiry. Tests: Wrong digest, Misleading explanation, Expired, Declined, Some items skipped.
- [ ] 5.3 Add re-check and at-most-once execution. Tests: Approved once, Approved twice, Situation changed, Killed before the action starts, Killed during the action, Killed while waiting, One item fails.
- [ ] 5.4 Add levels, `list.add` and undo. Tests: Direct action, Mixed levels, Role that may only propose, Too many direct actions, Fingerprint missing, Stop asking for this, Below the minimum, Undo.
- [ ] 5.5 Add edits. Tests: Edited before approval, Invalid edit, Edit needs a stricter level.
- [ ] 5.6 Add follow-up runs. Tests: Next step, Declined with a note, Nothing left to do, Killed before the follow-up, Conversation cannot be reopened.
- [ ] 5.7 Let the owner settle an unknown item. Tests: It did happen, Do it again.

## 6. Prove it

- [ ] 6.1 Run the whole path 50 times, killing the service with SIGKILL at a random moment each time. The path is a direct action, a card with three items, one of them edited, a follow-up and an undo. Pass: no lost card, no action done twice, no follow-up lost or repeated, every cut-off action reported as unknown.
- [ ] 6.2 Check logs for private text. Test: Job with a private prompt.
- [ ] 6.3 Write `service/README.md` with a curl walkthrough, and run it by hand with the scripted model.
- [ ] 6.4 Run one harmless real job for at least an hour with the real model and no client attached, such as summarising a public page. Restart the service partway. Then approve its card with curl, against a fake target, and check that it carries on. Record cost, and memory with one and two workers.
- [ ] 6.5 Count the owner's steps for three everyday cases: add to a list (0 taps), approve one message (1 tap), approve four of five replies and correct one. Report any step that is not needed.
- [ ] 6.6 Write in `docs/STATUS.md` whether step 1 is reliable enough to build on. Fix it first if it isn't, then go on.
