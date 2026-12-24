# Proposal: Livelier tiles, and tiles about what is on the phone

## Why

Pi can make a tile from one sentence and change it by asking. But a tile can't take typing, has no slider and nothing in it moves. It also can't show what Omalauncher's tiles can: what is playing, the notifications, the messages. The owner asked on 23 December 2026 for these gaps to be closed. They are also likely to be among the ten things of the trial, so they come before it.

## What Changes

- Tiles get a field to type in, a slider, and movement: things that glide when they change, and drawings that move by themselves.
- Tiles can read what is playing, the notifications that show now, and the owner's chats from every app that sends them as notifications.
- A tap can control the player, open, press or clear a notification, and answer a chat.
- Pi learns all of it from the same tested guide, and the phone's check covers it.

## Capabilities

### New Capabilities

- `phone-feeds`: Defines what tiles can read and do with playing media, notifications and chats on the phone.

### Modified Capabilities

- `tiles`: Adds typing, sliders and movement.
- `tile-making`: Adds what the phone checks about these, and what counts as somebody else's words.

## Impact

**App:** the language module, the drawing, one notification listener, a small store for chats, the check. A new access the owner turns on in Android's settings, asked for only by a tile that needs it.

**Service:** the guide, and which sources count as somebody else's words. No new table, port or background item.

**What a model gets to see:** while Pi makes or changes a tile about chats or notifications, the picture and a short sample hold real ones. A kept tile sends nothing to a model.

**Out of scope:** SMS and call history read directly, chats from before the access was given, scrolling lists, sound, vibration, shaders, 3D, terminals and web views, the calendar, sensors, tiles on Now, an install on the Fold, and a release. Message Keeper is not changed and can go on beside it.
