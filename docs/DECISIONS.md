# Decisions made for the owner

One line each: what, why, how to change it.

- **Private role prompts** live in `~/.config/pi-launcher/roles/`, with neutral examples here, because this repository is public.
- **Room list** starts from Home Assistant's areas. Rename or reorder rooms in the app.
- **Telescope screen** starts simple, until its software is named.
- **Own small Pi runner** instead of a copy of Pi Studio's SDK host. It has only the tools it is given, and can read only its own code and conversations. Pi stays pinned at 1.10.0.
- **Read-only tools run in the service**, not in Pi, so a Pi process never holds a mail, house or web credential.
- **Private network addresses can't be opened** by the web reader, because a web page could otherwise point Pi at devices at home.
- **Google models go through OpenRouter only** (your decision, 22 December). The direct Google key had no quota for Neon and Helium was busy, so quick questions and research have no backup route. To add one, put a `google` model definition and route back in `config.json`.
- **The app restarts itself quietly after a crash.** Otherwise Android asks "Select a Home app" every time. After three crashes in a minute it opens safe mode, a plain app list.
- **The dock starts with your phone, messages, camera, browser and settings apps.** Long-press any app to put it in the dock or take it out.
- **Search forgives one wrong letter from three letters typed, and two from seven.** It learns what you open; half of that fades each week.
- **Test builds install as "Pi dev"** beside the real app, so tests never touch your data. Gradle's own install tasks are switched off, because they would run on every connected phone.
- **A plain "Not now" leaves nothing on Now.** Pi only hears about it if you add a note. You can take it back for five seconds.
- **Quiet hours start at 22:30 and end at 07:00.** What arrives in between waits on Now without a sound, and makes one sound in the morning. Change it in Settings.
- **Pi may put a live line on Now** ("Your parcel is two stops away"). It can't ask for anything or do anything that way.
- **Phones ask for "everything after number N"** and hold the line open while Now is on screen. No separate live connection is needed for it.
- **Known advisory:** `npm audit` reports `minimatch` and `semver` inside Pi's SDK 1.10.0, which stays pinned. The service never hands them outside input. A newer SDK (1.11.0) fixes it; update when you choose to.
- **Main shows one decision at a time on the cover**, with "One more needs you" below it, and all of them on the open screen.
- **Settings open with a long press on the background**, as on other home screens, and from the button in Apps.
- **A disconnected phone wipes what Pi told it.** Your apps and dock stay.
- **Approving from a notification needs an unlocked phone.** Long cards and fingerprint cards open the app instead.
