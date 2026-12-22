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
