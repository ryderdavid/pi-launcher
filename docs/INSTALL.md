# Install Pi on your phone

About five minutes. The service on your Mac already runs. Everything here can be undone.

## The way back first

- **Another home screen:** Android Settings → Apps → Choose default apps → Home app → One UI Home. Pi stays installed and does nothing.
- **Remove it:** uninstall it like any app. Android goes back to One UI Home by itself.
- **On the Mac:** `scripts/install-service.sh remove` stops the service and takes it off. Your data stays in `~/.local/share/pi-launcher`. Pi Studio isn't touched either way.

## Put it on the Fold

1. On the Mac, send the file to the phone. Tailscale is on both already:

   ```bash
   tailscale file cp ~/Code/pi-launcher/dist/pi-launcher-1.2.0.apk <your phone's name in Tailscale>:
   ```

   Or plug the phone in and use `adb -s <serial> install -r` with the same file.
2. On the phone, open the file from the notification. Android asks once whether this source may install apps. Say yes, then Install. Google Play Protect may ask whether to **send the app to Google for a security check**, because it doesn't know it. That is your choice: the file holds no passwords or keys to your accounts, only this app's settings for notifications. It asked on the A35, and nothing was chosen there for you.
3. Press the Home button and choose **Pi**, then **Always**.

To be sure it is the right file, `shasum -a 256` on it must say `115340dd5c0cb776e0f86cefcd8e09d8ef7b2cd4d6e053e7810c2c2331eb70da`.

It works as a home screen from here on, with nothing connected.

## Connect it to your Mac

1. Tailscale must be on, on the phone.
2. On the Mac:

   ```bash
   pi-launcher pair
   ```

3. Point the phone's camera at the code and open the link. Tap **Connect to this Mac**.
4. Say yes to notifications. That is how Pi asks you something when you're elsewhere.

## Let Pi change things

Until you say so, Pi may look at your mail, calendar, reading list and house, and change nothing. The House page and Settings → Engine say so. When you're ready:

```bash
pi-launcher hands-off off
```

`pi-launcher hands-off on` goes back to only looking, at once.

## Try these first, in this order

Each is small, and the first four can be undone or stopped.

1. **Swipe between Reading, Now and House.** Then open the phone, and half close it on a table.
2. **Type "What's on tomorrow?"** and tap the yellow button.
3. **Read one article and hold a paragraph.** Look for it in Obsidian under `Resources/Reading Highlights`. This is the first time Pi writes there.
4. **Ask for a small calendar entry without guests**, such as "Add a coffee break tomorrow at 3". Then tap Undo.
5. **Send yourself a mail through Pi**, before you let it answer anybody else.
6. **Turn one lamp on and off from House.** After that, a door: it asks for your fingerprint.
7. **Say "telescope" once in daylight.** Android shows a white note about full screen the first time, and you want that behind you before a dark night.

## Only you can do these

| What | Why it's yours | How |
|---|---|---|
| Fingerprint | A real finger | Unlock a door once, while you're at home |
| Speaking to Pi | Nobody was here to talk | Tap Talk, allow the microphone "while using the app", say yes to a small card |
| Widgets from other apps | Android asks you | Add one, and tick "Always allow" |
| Claude's widgets | They need your sign-in | Add one and see which sizes look right |
| Room layout | Only you know the house | `homeAssistant.plan` in the same file, or tell an agent which rooms are next to each other (bead `pil-284.9`). Until then rooms are drawn as a grid |
| Telescope | Which software runs it isn't known here | Same bead. The red screen works without it |
| Switches that are lamps | Home Assistant calls some lamps "switch" | Put their ids in `homeAssistant.lights` in `~/.config/pi-launcher/connections.json`. Until then Pi asks before it switches them |
| Samsung Wallet's strip | It may sit over the bar at the bottom | Wallet → settings → Quick access → off for the home screen |
| Losing the phone | Its key to your house | `pi-launcher phones`, then `pi-launcher revoke <id>`, and delete the key named for Pi in Home Assistant |

## Commands on the Mac

| Command | What it does |
|---|---|
| `pi-launcher status` | Is it running, and what is waiting |
| `pi-launcher pair` | A code for a phone |
| `pi-launcher phones`, `pi-launcher revoke <id>` | Which phones are connected, and taking one off |
| `pi-launcher hands-off on` or `off` | Only look, or may act |
| `pi-launcher key fastmail` | Put in a new key. It is never shown |
| `scripts/install-service.sh back` | The version before this one |

## If something is wrong

- **"Your Mac can't be reached":** is Tailscale on, on the phone? Is the Mac awake? `pi-launcher status` on the Mac says more. Apps, timers and what was loaded keep working.
- **The app closes three times in a row:** a plain home screen opens instead, with your apps and "Try again".
- **An update:** install the newer file over it. Connection, settings and what you saved stay. The screen can go dark for a moment, up to about four seconds, while Android starts it again.
- **Android's own buttons lie over the row of apps, phone open:** seen on the emulator only, where its own home screen moves them. If the Fold does it too, turn on gestures (Android Settings → Display → Navigation bar) and tell an agent.
