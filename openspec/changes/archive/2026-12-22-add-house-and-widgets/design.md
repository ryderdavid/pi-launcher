# Design: House and widgets

## Context

Home Assistant answers on the home network and over Tailscale. Its devices and rooms were counted on 22 December, without changing anything.

## Decisions

### D1. Two ways in, one set of rules
The owner's own taps go from the phone to Home Assistant. Pi's go through the service as proposals. Unlocking and opening need a fingerprint in both.

### D2. Levels for the house
Lights, scenes and switches known to be lights: `direct`, with the earlier state as undo. Heating inside the owner's limits: `direct`. Locking: `direct`, no undo needed because it is the safe direction, so the table marks it as an exception with its reason. Unlocking, opening a garage or door: `fingerprint`, never lower. Plain switches ask until classified, because one may feed a server or a freezer.

### D3. House questions use Haiku 5.5
The owner decided this on 22 December 2026. The order is OpenRouter, then Anthropic directly, then the local model already loaded on the Mac. It never makes the Mac load another. The canvas said house questions never leave home, which is no longer true, so Engine says what really happens. Levels are unchanged: the model can only propose.

### D4. Tools nobody has classified
A connected MCP tool is `ask` and shows its real name and arguments. It can be `direct` only when the service knows how to undo it. Read-only tools are offered to roles only after the owner ticks them.

### D5. Tapping is immediate
A switch moves at once and returns with a reason if the device doesn't follow within three seconds.

### D6. The phone's own way to the house
The phone holds one websocket to Home Assistant while the home screen is in front. The service gives it the address and key (`GET /v1/house/access`), which it keeps encrypted and forgets with the pairing. The key goes out only over https, or to an address in Tailscale's own ranges while a VPN is up. One function on the phone sends commands, and it refuses while the service is set to look only. The last state is kept with its time, and when the house is away nothing in it can be tapped.

### D7. The evening is worked out, never sent
The service reads the house's own automations and Pi's jobs until morning (`GET /v1/house/evening`). The phone lays those changes over the state it has. A tap in a later moment only goes back to now.

## Risks

- **Claude's widgets in another home app are unproven.** Try it, record it, and show other widgets either way.
  - Tried on 22 December on a Galaxy A35 with Android 16. Claude offered eight widgets. "Chat" was placed and draws correctly. The four "Widget" sizes, which show something Claude made, disappeared from the list as soon as Claude's app ran: it switches them off itself, probably because nobody is signed in on that phone. So those are still unproven here. If they go while placed, the page offers the place again and takes them back when they return.
  - Other apps on the same phone: Chrome's bookmark list loads, scrolls and answers taps; a widget with its own settings page opens it first, and backing out leaves nothing behind.
- **Home Assistant commands during tests could switch real things.** Automated tests use a fake server. No test may touch the real house.
