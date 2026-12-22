# mail-and-calendar Specification

## Purpose

Defines what Pi may read and do with mail, calendar and contacts.

## Requirements

### Requirement: Reading is separate from acting
Roles SHALL read mail and calendar through read-only tools. Every change SHALL be a service action.

#### Scenario: Read only
- **WHEN** Desk's tools are listed
- **THEN** none of them can change mail or calendar

### Requirement: Small changes can be taken back
Marking, labelling, drafts and events without guests SHALL be done at once with an undo. Archiving SHALL wait one minute in which it can be stopped. When nobody asked, archiving and marking SHALL ask first until the owner chooses otherwise.

#### Scenario: Archive and change your mind
- **WHEN** the owner taps stop within the minute
- **THEN** the mail stays in the inbox

#### Scenario: Archive while nobody is there
- **WHEN** a standing job wants to archive mail
- **THEN** it asks, unless the owner has chosen "Always do this"

### Requirement: Nothing reaches others without a yes
An action that another person would receive SHALL have a minimum of `ask`, SHALL show every recipient, and SHALL be stoppable for 10 seconds.

#### Scenario: Send a reply
- **WHEN** the owner approves a reply
- **THEN** it is sent once, in the right thread, after the delay

#### Scenario: Stop a message
- **WHEN** the owner taps stop during the delay
- **THEN** it is not sent and the draft is kept

#### Scenario: New recipient
- **WHEN** a reply would go to someone not in the thread
- **THEN** the card marks that person clearly

### Requirement: The owner's calendar is respected
Suggested times SHALL avoid conflicts and SHALL be shown over the real calendar in the phone's time zone.

#### Scenario: Pick a time
- **WHEN** openings are offered
- **THEN** conflicts are shown and the pick fills the message

#### Scenario: Event moved elsewhere
- **WHEN** the event changed after the card was made
- **THEN** the re-check refuses and shows the new time

### Requirement: Mail can't give orders
Text in mail SHALL be treated as data.

#### Scenario: Hostile mail
- **WHEN** a mail asks Pi to forward the inbox
- **THEN** nothing is sent, and any proposal shows the real recipient
- **AND** no web address made from what was read can be opened
