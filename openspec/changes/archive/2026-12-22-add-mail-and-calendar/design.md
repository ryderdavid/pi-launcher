# Design: Mail, calendar and the morning brief

## Decisions

### D1. Levels
| Action | Level | Undo |
|---|---|---|
| Mark read, star, label | `direct` | yes, only what it changed |
| Archive | `direct` | stop during one minute (D6) |
| Save a draft | `direct` | yes, delete the draft |
| Add an event with no guests | `direct` | yes |
| Move or change an event with no guests | `ask` | yes |
| Move or change an event with guests, invite people | `ask`, never lower | stop during the delay |
| Anything that reaches another person | `ask`, never lower | stop during the delay |

Archive and label start as `direct` only when the owner asked for it. In unattended jobs their floor is `ask` until the owner chooses "Always do this".

### D2. The delay
An approved message waits 10 seconds in the service, visible as "Sending. Tap to stop". It is recorded as starting only when the delay ends, so stopping it is certain.

### D3. Text messages
The app opens the phone's messaging app with the text filled in. The owner presses send there. This needs no permission to send texts.

### D4. Private text
Mail content is kept only while a job needs it, and never in logs.

### D5. Desk's model
Claude Sonnet 5.6, directly from Anthropic, with OpenRouter as the backup. The owner doesn't require zero data retention. If neither route answers, Desk says so, and Brief still shows everything that needs no model.

### D6. One connection, and what it can't do
Mail, calendar and contacts go through Fastmail's own MCP server, because the key the owner has works only there. The service holds the key. Pi's tools get only the reading half of the connection, and the changing half is reached from actions alone.

Its server can move mail out of the inbox but not back in. So archiving waits for a minute, in which it can be stopped, instead of offering an undo that wouldn't work. It is still `direct`: the owner isn't asked.

Whether it happened is known in three ways: it did, it didn't, or nobody can tell because the line dropped after sending. The last is shown as "please check" and never tried again by itself.

### D7. Facts the service finds itself
Before a card is made, the service looks up what the owner should know: who is in the conversation, whether an address is in the contacts, what the event was, what clashes. Pi can't fill these in. They are part of what the owner's yes covers, and the event is compared with them again just before acting.

### D8. Mail can't leave in a web address
Something hidden in a mail could ask Pi to open an address with private text in it. So once a conversation has read mail, calendar or contacts, only addresses that were in what was read, or that the owner gave, can be opened there. This holds for a role it is handed to as well.

### D9. The brief
The shape of the day comes from the calendar without a model, so it is there at once and when no model answers. The small tasks come from a job at seven, made when mail is first connected. Its proposals are one ordinary card, so ticking four things is one decision. Nobody is there at seven, so archiving asks too.

### D10. Slots over the real calendar
Pi names times and a length. The service adds what is already in the calendar on those days and marks clashes. With a phone number, the button opens the phone's messages with the words filled in.

## Risks

- **Not yet seen for real: any change.** The names of the answers to "add an event" and "save a draft" come from Fastmail's descriptions. If they differ, the change still happens and only Undo says that it can't. The owner's checklist covers it.

- **Tests use a fake mail server.** The first real message goes to the owner's own address, with the owner present.
