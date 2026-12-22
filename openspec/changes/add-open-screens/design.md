# Design: The open screen

## Decisions

### D1. Posture is state
One source turns `FoldingFeature` into cover, open, book or standing, with the crease's bounds. TENT is treated as standing if the library reports it; unknown falls back to the window's size. Changes wait 250 ms, so a wobble doesn't flip the layout.

### D2. Dragging is a shortcut, not a requirement
Everything that can be dragged can also be tapped. The drop accepts what the card shows, at the same level: a `fingerprint` item still asks for one.

### D3. Beside is our own browser pane
Android doesn't promise that a home app can sit in split screen, and reading another app's screen would need accessibility access. The page is shown in a browser view inside the launcher, so Desk can read exactly what the owner sees. Other apps open normally. Also try real split screen with an ordinary activity and record the result.

### D4. Evidence can be removed
Leaving a source out asks Pi again without it, and the answer says how sure it is.
