# pi-launcher

An Android home app for one Galaxy Z Fold 8, with Pi as the assistant, and the small Mac service behind it.

**State:** finished, version 1.0.0. Start with [how to install it](docs/INSTALL.md). [The release report](docs/RELEASE-REPORT.md) says what works, what was tested where, and what was not.

| Read | For |
|---|---|
| [docs/handover/README.md](docs/handover/README.md) | What we are building, the design rules and the build order |
| [docs/JOURNEYS.md](docs/JOURNEYS.md) | The everyday things, and the most taps each may take |
| [docs/DECISIONS.md](docs/DECISIONS.md) | What was decided along the way, and why |
| [docs/REVIEW.md](docs/REVIEW.md) | What was checked against the real code and phone, and what was corrected |
| [Design canvas](https://claude.ai/artifact/9dMyxviDcpkCHPEb5pM5wp) | How it looks and behaves (private to the owner) |

`service/` is the Mac service, `app/` the launcher, `catalog/` the shapes both agree on, `scripts/` everything that builds, checks and installs. `scripts/goal-check.sh` proves the whole thing.

## Plan

Each step is an OpenSpec change in `openspec/changes/` and an epic on the Beads board. The board holds the order between tasks: run `bd ready`. Things only the owner can decide or provide are under `pil-284` (label `owner`).

| Step | Change | Epic | What it brings |
|---|---|---|---|
| 1 | `add-durable-jobs-and-approvals` | `pil-y8k` | Jobs and approvals that survive anything |
| 2 | `add-home-app` | `pil-3vz` | Home screen, pairing, Now, alerts |
| 3 | `add-live-chat` | `pil-iif` | Chat, blocks, the bar, roles |
| 3b | `add-mail-and-calendar` | `pil-m68` | Mail, calendar, morning brief |
| 4 | `add-open-screens` | `pil-2oe` | OpenNow, OpenWhy, OpenBeside |
| 5 | `add-reading` | `pil-ss0` | Reading and OpenBook |
| 6 | `add-house-and-widgets` | `pil-56g` | House, widgets, general actions |
| 7 | `add-standing-and-voice` | `pil-30f` | Voice, StandTalk, StandScope |
| 8 | `add-control-and-grow` | `pil-ikj` | Control screens and Grow |
| 9 | `finish-and-release` | `pil-zbf` | Quality, signed APK, install guide |
