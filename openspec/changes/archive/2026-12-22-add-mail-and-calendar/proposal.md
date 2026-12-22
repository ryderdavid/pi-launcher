# Proposal: Mail, calendar and the morning brief

Build step 3b.

## Why

The canvas is built around mail, meetings and errands, but the handover never gave them a build step, and nothing that can be ported is able to send. This change adds the real sources and the first real actions.

## What Changes

- Read mail, calendar and contacts through the service.
- After private reading, open only web addresses that were already there.
- Add actions: send, archive, draft, add or move an event, each with its level and undo.
- Give a sent message a short delay in which it can be stopped.
- Add Brief and Slots, and prefilled text messages.

## Capabilities

### New Capabilities

- `mail-and-calendar`: Defines what Pi may read and do with mail, calendar and contacts.
- `brief`: Defines the morning brief.

### Modified Capabilities

None.

## Impact

**Code:** `service/` sources and actions; `app/` Brief, Slots and drafts. **Needs from the owner:** a Fastmail token limited to mail, calendar and contacts. **Ported:** reading code from Pi Studio's `retrieval.ts` and `fastmail*.ts`.

**Out of scope:** Sending text messages without the owner, other mail providers, deleting mail for good.
