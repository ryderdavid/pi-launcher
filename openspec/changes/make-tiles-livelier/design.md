# Design: Livelier tiles

## Context

### Seen in our code

- A tile is worked out on a thread of its own into plain values, and the screen only draws them (`owl/.../tiles/Tile.kt`, `app/.../tiles/TileView.kt`). A `Canvas` is worked out separately, once its size is known.
- On the A35 the whole sky tile took 4 ms once warm (`design.md` of `make-tiles-by-asking`, D3).
- `NOT_HERE` in `Schema.kt` answers `Slider`, `Input`, `animate`, `time` and others with what to do instead.
- Every source has one shape, and a source that isn't allowed gets the launcher's own button under the tile (`Feeds.kt`, `TileHost.kt`).
- When a run has read the open web, a new script waits for one tap (`service/src/tiles.ts`).
- The app has no notification access. `Alerts.kt` only posts its own.

### Seen in Omalauncher (`1b7ac4e`)

- `Slider` tells its value when the finger lifts, or all the time with `live`. `Input` has `onSubmit`. Both are 296 lines in `render/Inputs.kt`.
- One notification listener serves everything. Playing media comes from Android's media sessions, which need that same access (`runtime/Media.kt`).
- It handles cases found on real phones: a player that Android has frozen, a session that ignores play, a cover that is a new picture object each time.
- Its messages tile reads SMS, which can't see RCS or chat apps.

### Seen in Message Keeper (the owner's own app)

- It takes chats out of their notifications and answers through the notification's own reply button (`capture/`, 260 lines).
- It can't see muted chats, chats open on screen, hidden text, or what is sent from the chat app itself.

### Assumed, and settled by the first tasks

- Working out one drawing 30 times a second is cheap enough on the A35.
- Android lets the owner give this access to an app that didn't come from the store, after "Allow restricted settings". Listening, answering and media control were seen on the emulator and the A35 with the access given over adb. The owner's own way through the settings is still to be seen.

## Decisions

### E1. Two ways to move
`animate opacity: x` and the same for scale, rotation, offset, colours and `value` make a part glide to its new value. The screen does that by itself, so nothing is worked out for it.

`time` is the seconds since the tile came on screen and works only inside a `Canvas`. Then only that drawing is worked out again, up to 30 times a second. A drawing that can't keep up runs slower and never queues. Everything stops when the tile is out of sight. With animations off in Android's settings or battery saver on, a tile shows one still moment.

Measured on the A35 on 23 December 2026 with a debug build, once warm: a clock face takes 0.2 ms a frame, four waves of 60 points 0.6 ms, 300 snowflakes 5 ms, and 3,600 moving dots 14 ms with 21 ms at worst. So 30 frames a second is the rate, and above 3,000 steps a frame, about 10 ms, Pi is told to make the drawing lighter.

### E2. Typing and sliding are touches
`Input` has text, placeholder, lines, `onChange` and `onSubmit`. `Slider` has value, min, max, step, `live` and `onChange`. They set states or do anything a tap can. The rule stays that a tile acts only when it is touched: sending from the keyboard and lifting the finger from a slider are touches, and a change of data is not.

`onChange` of an `Input` only sets states. Otherwise something would happen at every letter.

Every part has the same identity each time the tile is worked out, through its place in the file and the `key` of its row, so gliding and typing go on when rows come and go. What is typed stays while data comes in, and words that couldn't be sent stay in the field. The page moves so that the field is above the keyboard.

### E3. One listener for three sources
`pi.media`: playing, title, artist, album, app, art, position, length, canSeek, speed.
`pi.notifications`: those that show now, each with app, title, text, at, canReply and its buttons.
`pi.chats`: chats with name, app, group, when, whether a notification still shows, whether it can be answered, and the last messages.

All have the usual `allowed`, `there`, `at` and `error`. Position is worked out from the player's last word, so a progress bar moves without asking the player each second.

### E4. Chats are kept on the phone
A notification is gone once it is read, and a tile about chats would be empty most of the day. So messages are kept for 30 days in the app's private storage, with Message Keeper's capture code, which the owner wrote. They never go into a backup, and to the Mac only as the picture and sample of a draft. Sign-in codes are left out.

Keeping begins when a tile that reads chats is kept, and what is kept is deleted when the last such tile goes. Reading Message Keeper's own store was the other way. It would make a tile depend on a second app and its pairing.

### E5. What a touch can do
`media("toggle")`, and also play, pause, next, previous, `"seek", seconds`, `"speed", 1.5`, open.
`notification("open", key)`, and also dismiss, `"press", key, button`.
`reply(chat, text)` answers at once: the owner's tap is the yes, as everywhere in tiles. A strip then says what went to whom, because it can't be taken back. When the notification is gone, the text stays in the field and the strip offers to open the chat.

### E6. Somebody else's words
Messages and notifications are written by others, like web pages. So a new or changed script waits for the owner's tap in a run that has read them.

One more case breaks something real: a tile that puts text from chats or notifications into a web address sends them to that server each time it refreshes. The compiler can see this, through lets, loops, components and states that a tap sets (`Leaks.kt`). The phone finds it before it asks any server, and the draft doesn't count as one of the six. The owner is asked once, with the server's name, before such a draft is tried. Everything else needs no question.

### E7. The check
The phone tries drafts with these sources like any other. For pictures, movement is stopped at one moment. A note is given when a drawing moves all the time and is heavy, and when a field or slider has no words for a screen reader. Trying a draft never presses, sends or plays anything.

### E8. The guide
The pages about parts, data, drawing and taps grow, and each new part is in an example that a test compiles. The examples are about different things.

### With a real model

Claude Sonnet 5.6, low thinking, 23 December 2026, on the emulator with an invented chat and player. No request was corrected.

| Asked for | New part | Drafts | Seconds | Cost |
|---|---|---|---|---|
| Breathing exercise | movement | 1 | 8 | $0.03 |
| Packing list | typing | 1 | 15 | $0.05 |
| Paint for a room | sliders | 3 | 19 | $0.06 |
| What is playing | media | 2 | 19 | $0.06 |
| Notifications by app | notifications | 3 | 43 | $0.13 |
| Last message of each person, with an answer | chats | 2 | 23 | $0.07 |
| The same, asked on the phone's own page | chats | not noted | under 45 | $0.06 |

The last one was kept and used by touch: the chat app got the answer, and the strip said what went to whom. Not seen yet: the same on the A35, which is locked, and the owner's own way through Android's settings to the access.

What it showed:

- The packing list is empty after the launcher starts again, because states live only in memory. Omalauncher has `persist` for this. The guide now says so; keeping them needs a change of its own.
- A tap can't clear all notifications at once. Pi wrote out twenty places instead. Omalauncher has `notification("clear")`.
- `padding` of the tile itself takes one number, and Pi gave two. The guide says so now.

## Risks

- **Battery.** A drawing that always moves costs more than one that doesn't. It runs only in sight, and the cost is measured before the limit is set.
- **Access on the Fold.** Android may hide this access from an app installed by hand until the owner allows restricted settings. The button leads there and says so.
- **Android changes.** Chat apps decide what their notifications say. When text is hidden, the tile says that instead of guessing.
- **Two apps keep the same chats** while Message Keeper is still installed. That does no harm, and which one stays is the owner's choice.
