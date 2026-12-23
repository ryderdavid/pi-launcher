# Journeys

The everyday things, each from the home screen, with the most taps they may take. `scripts/journeys.py` reads this table, does each one on a phone through the real screens, and counts. Typing doesn't count as taps; pressing Enter or a Send button does. A swipe or a hold is one tap. Using your finger on the sensor doesn't count.

The Mac behind it is a demo with an invented mailbox, vault and house, so nothing real is touched.

| Journey | Taps | Ends when |
|---|---|---|
| Open an app you use a lot | 1 | the app is in front |
| Find any app by typing | 2 | the app is in front |
| Say yes to a reply | 1 | it is sent |
| Correct a reply, then send it | 3 | your words are sent |
| Say no to something | 1 | the card is gone |
| Take back something Pi did | 1 | it is undone |
| Answer from a notification | 3 | it is sent, without opening the app |
| Ask a question | 2 | the answer is there |
| Clear the morning's mail | 2 | everything ticked is done |
| See your day | 1 | today's plans are on the screen |
| Read something from your list | 2 | the article is open |
| Keep a passage | 3 | it is in the vault |
| Turn a light on | 2 | the light is on |
| Lock up and turn everything off | 2 | the scene has run |
| Unlock the front door | 2 | it is open, after your finger |
| Put something from the house on the page | 4 | it is on the page |
| Open the red screen for the telescope | 2 | the screen is red |
| Set a timer | 2 | the clock app has it |
| Pause something Pi does every day | 3 | it is off |
| Change a job in your own words | 5 | the new time is there |
| Teach Pi something new | 6 | it is kept and on |
| Stop Pi from using a tool | 4 | it can't use it |
| Turn quiet hours on | 3 | they are on |
| Put a broken connection right | 3 | the page for a new key opens |
| Use the phone when the Mac is off | 2 | apps open, and Now says what it last knew |
| Get back home from anywhere | 1 | the home screen is there |

One of the three taps for the notification only unfolds it: Samsung shows them folded. The emulator can't get a push, so that journey runs on the A35, and the A35 needs a real finger for the front door, so that one runs on the emulator.

Open, the same journeys take the same taps or fewer.
