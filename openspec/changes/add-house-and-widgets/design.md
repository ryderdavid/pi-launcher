# Design: House and widgets

## Context

Home Assistant answers on the home network. Its devices and rooms have not been read yet.

## Decisions

### D1. Two ways in, one set of rules
The owner's own taps go from the phone to Home Assistant. Pi's go through the service as proposals. Unlocking and opening need a fingerprint in both.

### D2. Levels for the house
Lights, scenes and switches known to be lights: `direct`, with the earlier state as undo. Heating inside the owner's limits: `direct`. Locking: `direct`, no undo needed because it is the safe direction, so the table marks it as an exception with its reason. Unlocking, opening a garage or door: `fingerprint`, never lower. Plain switches ask until classified, because one may feed a server or a freezer.

### D3. House questions stay at home by default
Keeper uses the local model already loaded on the Mac, and never makes the Mac load another. If none is loaded, it says so. The owner can allow the paid key in Engine. This keeps the promise on the canvas until the owner decides otherwise (`pil-v62`).

### D4. Tools nobody has classified
A connected MCP tool is `ask` and shows its real name and arguments. It can be `direct` only when the service knows how to undo it. Read-only tools are offered to roles only after the owner ticks them.

### D5. Tapping is immediate
A switch moves at once and returns with a reason if the device doesn't follow within three seconds.

## Risks

- **Claude's widgets in another home app are unproven.** Try it, record it, and show other widgets either way.
- **Home Assistant commands during tests could switch real things.** Automated tests use a fake server. No test may touch the real house.
