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
`anthropic/claude-sonnet-5.6`, only on hosts with zero data retention. If there is none, Desk says so and stops; it never uses a host that keeps data. On 22 December one host, Google Vertex, offered both zero retention and structured output for this model. Amazon Bedrock offered zero retention without listing structured output. So Desk may be unavailable at times, and Brief must still show everything that needs no model.

## Risks

- **Tests use a fake mail server.** The first real message goes to the owner's own address, with the owner present.
