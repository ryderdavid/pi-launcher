# Design: The open screen

## Decisions

### D1. Posture is state
One source turns `FoldingFeature` into cover, open, book or standing, with the crease's bounds. TENT is treated as standing if the library reports it; unknown falls back to the window's size. Changes wait 250 ms, so a wobble doesn't flip the layout.

### D2. Dragging is a shortcut, not a requirement
Everything that can be dragged can also be tapped. The drop accepts what the card shows, at the same level: a `fingerprint` item still asks for one.

### D3. Beside is our own browser pane
Android doesn't promise that a home app can sit in split screen, and reading another app's screen would need accessibility access. The page is shown in a browser view inside the launcher, so Desk can read exactly what the owner sees. Other apps open normally. Links in answers open there too, with a button for the owner's own browser.

Tried on the emulator (Android 16, 22 December 2026): the launcher's screen started as an ordinary app sits in split screen and uses the closed layout. The same screen as the home app does not: Android offers no way to it, and forcing it crashed Android's own window system. So the browser pane stays, and nothing depends on split screen.

### D4. Evidence can be removed
Leaving a source out asks Pi again without it, and the answer says how sure it is.

### D5. One frame, two sides
`postureOf(width, height, fold)` is a pure function: cover, open, book or standing, with the crease's bounds. A new size applies at once; only a change of the hinge waits 250 ms. Without fold information, 600 dp or wider counts as open. The two sides split along the crease. Half open, at least 28 dp around it stays clear; flat, 12 dp, because the glass is even there. The main side keeps its place in the composition in every posture, so typed text and scroll position survive unfolding.

| Place | One side | Other side |
|---|---|---|
| Main | Now | Yours |
| A card, brief, done, settings, apps | Now | that page |
| Search | the bar and its results | Yours |
| A conversation | the conversation | its evidence, or earlier conversations when nothing was read |
| A web page | the page | the conversation about it |

### D6. Yours shows three days
`GET /v1/days` gives three days of events, kept on the phone. An event on a card carries a `place` (title, start, end). A drag starts sideways, floats above both sides, and dropping it across the crease is the same call as the button. Letting go early puts it back. Brief cards, cards with more than three items and items whose outcome is unclear can't be dragged. Without a calendar this side keeps the app grid.

### D7. Sources are numbered and quotes are checked
What a tool reads is kept on the Mac by number within its conversation, and Pi sees the same numbers. `show_why` takes how sure Pi is and one to five claims, each with a source and a quote. The service looks each quote up in the source's text; one it can't find is shown as not checked. The phone fetches a source's text only when it is opened. Texts are let go after 30 days, and their claims then say they can't be checked.

Leaving a source out starts a new Pi conversation in the same chat, with the question and the remaining sources only. The left-out one can't be opened again there.

### D8. Reading along
The page is a WebView with http and https only, no file access, no bridge into the app, and every permission refused. A question asked beside it carries the page's title, address and visible text. The service wraps that as information, keeps it as a source, marks the conversation private, and every action from it asks. Suggestions are one tap; nothing is asked by itself.

### D9. Web search
Searching goes through OpenRouter's web plugin with the key the service already has, at about one cent a search, counted in the day's spending. One real search on 22 December took 1.8 seconds and gave five pages with excerpts.
