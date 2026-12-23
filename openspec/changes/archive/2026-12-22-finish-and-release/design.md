# Design: Finish and release

## Decisions

### D1. The bar
| What | Bar | Measured on |
|---|---|---|
| Main drawn after Home | under 300 ms warm, 1 s cold | A35 |
| A tap shows a reaction | under 100 ms | A35 |
| Scrolling | under 1% slow frames | A35 |
| Everyday tasks | no more taps than the list in `docs/JOURNEYS.md` | by hand |
| Crashes in a two hour automated run | none | emulator |

A missed bar is reported with its number. It is not hidden or rounded.

### D2. Delight in small places
Movement follows the finger. A completed thing settles with a light haptic. Words are short and warm. With reduced motion on, nothing moves for show.

### D3. Signing
The app gets a new key made for it, outside every repository, with its password in the Keychain. Pi Studio's committed key is public, so it is not used: anyone could sign an update with it. The owner's Hermes key is not touched.

### D4. The way back
Android always lets the owner choose another home app. The guide starts with how to do that. The service can be stopped with one command and leaves Pi Studio as it was.

### D5. What only the owner can do
Things that need the owner are listed in one place, in order, each with one action. Everything else must work without them: a new install with nothing connected is still a good home screen.
