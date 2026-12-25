# Release report: Pi launcher 1.0.2

One signed Android app and one Mac service. How to install: [INSTALL.md](INSTALL.md). Proof: `scripts/goal-check.sh`.

## What works

| Part | Change | State |
|---|---|---|
| Jobs, cards and approvals that survive a crash | `add-durable-jobs-and-approvals` | done |
| Home screen, apps, search, safe mode, connecting, notifications | `add-home-app` | done |
| Conversations, answers with charts and controls, roles | `add-live-chat` | done |
| Mail, calendar, the morning brief | `add-mail-and-calendar` | done, nothing real was sent or changed |
| The open phone: days, sources and web pages next to each other | `add-open-screens` | done |
| Reading list, articles without a network, highlights into Obsidian | `add-reading` | done, nothing was written into the real vault |
| House, rooms, tonight, widgets | `add-house-and-widgets` | done, nothing real was switched |
| Talking, the standing phone, the red screen | `add-standing-and-voice` | done, except a telescope to connect to |
| Always on, Tools, Skills, Engine, teaching new abilities | `add-control-and-grow` | done |
| Journeys, speed, the long run, this release | `finish-and-release` | done |
| Pages that move, and follow the finger (1.0.2) | `move-between-pages` | done |
| The phone hears about a dialog waiting on the Mac | `tell-about-mac-dialogs` | done |
| Those alerts come through quiet hours | `dialogs-ignore-quiet-hours` | done |

## What was tested where

- **On this Mac:** the service's whole test suite, and the app's, with invented mail, notes and house. A robot also used every control on 24 pages, closed and open, and looked for ones that do nothing. Two separate reviews read the finished code, and each of their 24 findings was fixed with a test. The service was killed 50 times at random moments.
- **On the emulator in the Fold's shape, closed and open:** every journey in [JOURNEYS.md](JOURNEYS.md) but one, with the signed app. Fresh install, update from 1.0.0, and the way back. Two hours of use while the service was killed 69 times and the connection dropped 67 times: 185 of 185 questions answered, 226 approved things done once each, 108 refused things not done, no crash. Those two hours, and the speed below, were measured on 1.0.0. 1.0.1 only changes House: how much space things take, and what its title says while it connects.
- **On a real phone (Galaxy A35):** the same journeys but one, the install tests, real pushes through Firebase, the phone's own speech engine, and speed.
- **Against your real accounts, only looking:** mail, calendar, reading list and Home Assistant. The morning brief has run with your real mailbox, and only proposed. Of your 33 scripts in Home Assistant, Pi can read all. One opens or unlocks something, so it needs your fingerprint.

### Speed, on the A35

| What | Usual | Worst | Bar | Met |
|---|---|---|---|---|
| Main drawn after a cold start | 411.5 ms | 662 ms | 1000 ms | yes |
| Main drawn after Home | 53 ms | 77 ms | 300 ms | yes |
| A tap shows a reaction | 30.87 ms | 65.15 ms | 100 ms | yes |
| Scrolling | 0.84 % slow frames | 1.73 % slow frames | 1 % slow frames | yes |

The A35 is a slower phone than the Fold. These numbers are with the app compiled, which Android does by itself the first night on the charger. Right after installing, everything also meets its bar except scrolling, which has 1.2 to 1.3 % slow frames. That is one frame per swipe, 1 to 3 ms late, at the moment the screen switches from 60 to 120 pictures a second. Pi's own part of that frame takes about 2 ms.

**Moving between pages (1.0.2):** 69 of 1375 frames were slow on the A35, 5.0 %. Nearly all of them are the first frame of a move, about 20 ms late, while the new page is made. The other numbers above are from 1.0.0. A cold start of 1.0.2 took 501.5 ms right after installing, before Android had compiled it.

## What was not tested

- **The Fold 8 itself.** Nobody touched it. Its real hinge, crease, taskbar and fingerprint reader are first tried by you.
- **A person speaking.** The phone heard a loudspeaker, not you.
- **Real changes:** no real mail was sent or archived, no real event changed, no real lamp or door switched, nothing written into your vault. The first of each is on your list below.
- **TalkBack by ear.** Names, order and headings of every control were checked by program. Nobody listened to it.
- **A fingerprint on the A35**, which needs a finger. The emulator's pretend one was used, and the service checked it.
- **Claude's own widgets** in every size.

## Not finished, or simpler than planned

- **No telescope software is connected**, because which one you use isn't known here. The red screen says so, and still shows time, weather, dew point and the house buttons.
- **Rooms are drawn as a grid** until the layout is filled in.
- **Archived mail can't be put back by Pi.** Fastmail doesn't let this app do that, so archiving waits a minute with a Stop button instead.
- **Web pages open in Pi's own pane, not in Android's split screen**, which Android doesn't allow for a home app.
- **A job that was cut off waits quietly.** If the Mac restarts in the middle of one, it stands on Now with "Carry on", without a notification. Jobs marked as repeatable, such as the morning brief, start again by themselves.
- **If a job is removed while you have its page open**, that page closes and the reason is only shown on Now.
- **Google models have one route** (OpenRouter). If it is down, the next model in line answers.

## What needs you

The list, in order, is in [INSTALL.md](INSTALL.md). In short: install it, connect it, run `pi-launcher hands-off off` when you want Pi to change things, and do the first real one of each kind yourself.
