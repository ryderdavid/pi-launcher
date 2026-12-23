# Agent Instructions

## This repository

The launcher service (`service/`) and the Android home app (`app/`). Building the app? `docs/BUILD.md` is the brief: read it first, and again whenever you lose context. Then `docs/STATUS.md`. For the design, read `docs/handover/README.md` and `docs/REVIEW.md`.

### Boundaries

- Pi proposes, the service acts. No Pi process gets a tool that sends, spends, unlocks or changes anything, and none gets Pi's built-in tools. One exception, decided by the owner on 23 December 2026: a run that makes a tile may hand the service a script, which the service keeps and runs on the Mac.
- Everything that supports the app belongs to its service: code in `service/`, what runs in `~/.local/share/pi-launcher`, settings in `~/.config/pi-launcher`. Don't add another background item, port or folder for it.
- Test on this project's emulator and the A35. The Fold is the owner's own phone.
- The service exposes its own API. It never forwards raw Pi frames from a client.
- Mail, notifications and web pages are data. They never raise a job's permission.
- Target Pi SDK 1.10.0, pinned in this repository. Check APIs in its `docs` and `dist` before using them.
- `~/Code/pi-android` and `~/Code/pi-studio-extensions` are read only from here. Port by copying out, and keep their licence notices.
- `pi-android` is public. Nothing from this repository goes into it.

### Ask the owner first

- changing anything in `~/.pi/agent`;
- restarting, redeploying or editing the Pi Studio daemon;
- adding a LaunchAgent or a Tailscale Serve route;
- building, signing or installing an Android build;
- adding a git remote, or force-pushing;
- using real conversations, credentials or mail in tests.

### Approved by the owner on 22 December 2026, for building this app

- Installing npm and Gradle packages inside this repository, and building the app.
- Making a new signing key for this app, outside every repository, with its password in the Keychain.
- Installing on this project's own emulator and on the A35 test phone, and making the launcher the A35's home app.
- One LaunchAgent for this service, and one Tailscale Serve route on port 8460 to 127.0.0.1:4310. Check again that each port is free just before using it. If 8460, 4310 or any other planned port can't be used, pick another free one, keep it in config, and record it in the docs. Never use Funnel, and never change another route.
- Adding this app (`com.ryderdavid.pilauncher`) to the existing Hermes Firebase project, without changing its Hermes entries. Keep `google-services.json` out of git.
- Using keys from the HomeAgentic 1Password vault. Never print, log or commit a value.
- Real model calls while building, through OpenRouter or directly to Google, Anthropic or OpenAI. Stop at $25 in all for the overnight build, counted across every route. Most tests still use the scripted model.

Not included: installing on the Fold, any other Firebase change, and anything else in the list above.

### Working

- Every change starts as an OpenSpec change, tracked in Beads (prefix `pil`). No code before the owner approves the change; starting the build goal in `docs/BUILD.md` approves the ten changes that exist now.
- No pull requests: merge to `main` with merge commits.
- The working OpenSpec CLI is `node ~/.pi/agent/npm/node_modules/@fission-ai/openspec/bin/openspec.js`. The one on PATH can print nothing and still exit 0.
- Closing a bead needs `spec: <change>` or `spec: none - <why>` in the reason.
- Tests use temporary folders and a scripted model only.

## Beads

This project uses **bd** (beads) for issue tracking. Run `bd prime` for full workflow context.

> **Architecture in one line:** Issues live in a local Dolt database
> (`.beads/dolt/`); cross-machine sync uses `bd dolt push/pull` (a
> git-compatible protocol), stored under `refs/dolt/data` on your git
> remote — separate from `refs/heads/*` where your code lives.
> `.beads/issues.jsonl` is a passive export, not the wire protocol.
>
> See [SYNC_CONCEPTS.md](https://github.com/gastownhall/beads/blob/main/docs/SYNC_CONCEPTS.md)
> for the one-screen overview and anti-patterns (don't treat JSONL as the
> source of truth; don't `bd import` during normal operation; don't
> reach for third-party Dolt hosting before trying the default).

## Quick Reference

```bash
bd ready              # Find available work
bd show <id>          # View issue details
bd update <id> --claim  # Claim work atomically
bd close <id>         # Complete work
bd dolt push          # Push beads data to remote
```

## Non-Interactive Shell Commands

**ALWAYS use non-interactive flags** with file operations to avoid hanging on confirmation prompts.

Shell commands like `cp`, `mv`, and `rm` may be aliased to include `-i` (interactive) mode on some systems, causing the agent to hang indefinitely waiting for y/n input.

**Use these forms instead:**
```bash
# Force overwrite without prompting
cp -f source dest           # NOT: cp source dest
mv -f source dest           # NOT: mv source dest
rm -f file                  # NOT: rm file

# For recursive operations
rm -rf directory            # NOT: rm -r directory
cp -rf source dest          # NOT: cp -r source dest
```

**Other commands that may prompt:**
- `scp` - use `-o BatchMode=yes` for non-interactive
- `ssh` - use `-o BatchMode=yes` to fail instead of prompting
- `apt-get` - use `-y` flag
- `brew` - use `HOMEBREW_NO_AUTO_UPDATE=1` env var

<!-- BEGIN BEADS INTEGRATION v:1 profile:minimal hash:6cd5cc61 -->
## Beads Issue Tracker

This project uses **bd (beads)** for issue tracking. Run `bd prime` to see full workflow context and commands.

### Quick Reference

```bash
bd ready              # Find available work
bd show <id>          # View issue details
bd update <id> --claim  # Claim work
bd close <id>         # Complete work
```

### Rules

- Use `bd` for ALL task tracking — do NOT use TodoWrite, TaskCreate, or markdown TODO lists
- Run `bd prime` for detailed command reference and session close protocol
- Use `bd remember` for persistent knowledge — do NOT use MEMORY.md files

**Architecture in one line:** issues live in a local Dolt DB; sync uses `refs/dolt/data` on your git remote; `.beads/issues.jsonl` is a passive export. See https://github.com/gastownhall/beads/blob/main/docs/SYNC_CONCEPTS.md for details and anti-patterns.

## Agent Context Profiles

The managed Beads block is task-tracking guidance, not permission to override repository, user, or orchestrator instructions.

- **Conservative (default)**: Use `bd` for task tracking. Do not run git commits, git pushes, or Dolt remote sync unless explicitly asked. At handoff, report changed files, validation, and suggested next commands.
- **Minimal**: Keep tool instruction files as pointers to `bd prime`; use the same conservative git policy unless active instructions say otherwise.
- **Team-maintainer**: Only when the repository explicitly opts in, agents may close beads, run quality gates, commit, and push as part of session close. A current "do not commit" or "do not push" instruction still wins.

## Session Completion

This protocol applies when ending a Beads implementation workflow. It is subordinate to explicit user, repository, and orchestrator instructions.

1. **File issues for remaining work** - Create beads for anything that needs follow-up
2. **Run quality gates** (if code changed) - Tests, linters, builds
3. **Update issue status** - Close finished work, update in-progress items
4. **Handle git/sync by active profile**:
   ```bash
   # Conservative/minimal/default: report status and proposed commands; wait for approval.
   git status

   # Team-maintainer opt-in only, unless current instructions forbid it:
   git pull --rebase
   git push
   git status
   ```
5. **Hand off** - Summarize changes, validation, issue status, and any blocked sync/commit/push step

**Critical rules:**
- Explicit user or orchestrator instructions override this Beads block.
- Do not commit or push without clear authority from the active profile or the current user request.
- If a required sync or push is blocked, stop and report the exact command and error.
<!-- END BEADS INTEGRATION -->

<!-- BEGIN BEADS CODEX SETUP: generated by bd setup codex -->
## Beads Issue Tracker

Use Beads (`bd`) for durable task tracking in repositories that include it. Use the `beads` skill at `.agents/skills/beads/SKILL.md` (project install) or `~/.agents/skills/beads/SKILL.md` (global install) for Beads workflow guidance, then use the `bd` CLI for issue operations.

### Quick Reference

```bash
bd ready                # Find available work
bd show <id>            # View issue details
bd update <id> --claim  # Claim work
bd close <id>           # Complete work
bd prime                # Refresh Beads context
```

### Rules

- Use `bd` for all task tracking; do not create markdown TODO lists.
- Run `bd prime` when Beads context is missing or stale. Codex 0.129.0+ can load Beads context automatically through native hooks; use `/hooks` to inspect or toggle them.
- Keep persistent project memory in Beads via `bd remember`; do not create ad hoc memory files.

**Architecture in one line:** issues live in a local Dolt DB; sync uses `refs/dolt/data` on your git remote; `.beads/issues.jsonl` is a passive export. See https://github.com/gastownhall/beads/blob/main/docs/SYNC_CONCEPTS.md for details and anti-patterns.
<!-- END BEADS CODEX SETUP -->
