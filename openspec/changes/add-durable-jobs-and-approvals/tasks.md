# Tasks

No task here installs a LaunchAgent, opens a Tailscale route, or touches Pi Studio.

## 1. Foundations

- [ ] 1.1 Scaffold `service/` and `packages/pi-launcher-roles/` with Pi SDK 1.10.0 pinned. Copy the SDK host with its licence, notice, source commit and hash. Test: the recorded hash matches and the pinned version loads.
- [ ] 1.2 Copy and adapt the scripted-model harness, with temporary folders for every path. Test: it refuses any path inside `~/.pi`.
- [ ] 1.3 Prove the assumptions in the design: the host runs with our folders and extension, `terminate` ends a run, and cost arrives with messages. Test: `host-assumptions.test.ts`. **Stop and report if one fails.**

## 2. Storage and API

- [ ] 2.1 Add storage with migrations for jobs, runs, approvals and spending. Test: data survives a kill during writes.
- [ ] 2.2 Add config, token check and the API for jobs, runs, approvals and health. Tests: Missing or wrong token, Token file open to others, Path inside the Studio agent folder, Raw host command.

## 3. Running Pi

- [ ] 3.1 Start a Pi process per run with a minimal environment, and stop it cleanly. Tests: Due job, Run now, Two due jobs, Secret in the service's environment.
- [ ] 3.2 Open sessions with a role's list and verify it. Tests: Tools offered to the model, Unexpected tool.

## 4. Jobs

- [ ] 4.1 Add schedules and the queue, with a controllable clock. Tests: Due job, Two due jobs.
- [ ] 4.2 Add catch-up. Test: Asleep overnight.
- [ ] 4.3 Add restart recovery. Tests: Killed during a repeatable job, Killed during any other job.
- [ ] 4.4 Add the spending cap, time limit and turn limit. Tests: Cap reached, Cap crossed during a run, Stuck run.

## 5. Approvals

- [ ] 5.1 Add `propose_action` and the action table with `outbox.append`. Tests: Valid proposal, Invalid proposal, Two proposals in one run, Instruction inside content.
- [ ] 5.2 Add decisions with digest and expiry. Tests: Wrong digest, Misleading explanation, Expired, Declined.
- [ ] 5.3 Add re-check and at-most-once execution. Tests: Approved once, Approved twice, Situation changed, Killed before the action starts, Killed during the action, Killed while waiting.

## 6. Prove it

- [ ] 6.1 Run the whole path 50 times, killing the service with SIGKILL at a random moment each time. Pass: no lost approval, no action done twice, every cut-off action reported as unknown.
- [ ] 6.2 Check logs for private text. Test: Job with a private prompt.
- [ ] 6.3 Write `service/README.md` with a curl walkthrough, and run it by hand with the scripted model.
- [ ] 6.4 With the owner's key and approval, run one real job overnight with no client attached, then approve it with curl. Record cost and memory use.
- [ ] 6.5 Report to the owner whether step 1 is reliable enough to build on.
