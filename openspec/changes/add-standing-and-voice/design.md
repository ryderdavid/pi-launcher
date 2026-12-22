# Design: Voice and the standing screen

## Decisions

### D1. The phone's own speech
Use Android's on-device recognition and speech where the phone offers them, so speech stays on the phone. Say so if a language pack is missing.

### D2. Listening is visible
Listen only on a tap, or while StandTalk is open. Always show it, and stop after a quiet minute.

### D3. A voice can say yes to little
Speech can answer questions and approve `ask` items after Pi has read the real action aloud. It can never approve a `fingerprint` item. Unclear speech is never a yes.

### D4. The telescope is optional
How this Mac or phone can reach the telescope's software isn't known. The screen is built against a small interface with a fake behind it. Without a connection it offers the clock, the weather, the red screen and the dew heater from Home Assistant, and says what is missing.
