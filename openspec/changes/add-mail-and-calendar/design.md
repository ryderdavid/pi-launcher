# Design: Mail, calendar and the morning brief

## Decisions

### D1. Levels
| Action | Level | Undo |
|---|---|---|
| Archive, mark read, label | `direct` | yes |
| Save a draft | `direct` | yes, delete the draft |
| Add an event with no guests | `direct` | yes |
| Move or change an event with no guests | `ask` | yes |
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

## Risks

- **Tests use a fake mail server.** The first real message goes to the owner's own address, with the owner present.
