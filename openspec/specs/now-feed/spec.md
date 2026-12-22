# now-feed Specification

## Purpose

Defines what reaches Now and how the owner answers it.

## Requirements

### Requirement: One entry for each subject
The feed SHALL hold one entry per subject, updated in place, in three groups: needs you, under way, done. Only decisions and live events SHALL reach Now.

#### Scenario: Repeated update
- **WHEN** a job reports on the same subject again
- **THEN** the entry changes in place and none is added

### Requirement: Answering is one tap
The owner SHALL be able to approve, decline, untick, edit, add a note, undo, and settle an unknown item from the card. The card SHALL react at once.

#### Scenario: Approve
- **WHEN** the owner taps the main button
- **THEN** the card moves to under way at once and then shows the outcome

#### Scenario: Edit and approve
- **WHEN** the owner corrects a draft and taps Send
- **THEN** the corrected text is sent with no second question

#### Scenario: Refused by the service
- **WHEN** the service refuses because the card changed
- **THEN** the new card is shown with what changed

#### Scenario: Answer while offline
- **WHEN** the owner answers with no connection
- **THEN** the card says it isn't sent yet, keeps the answer, and asks again if the card changed meanwhile

### Requirement: Nothing done alone is hidden
Every direct action SHALL be listed with undo, and a card's kind of action SHALL offer to stop asking where its minimum allows.

#### Scenario: Always do this
- **WHEN** the owner chooses it on a card
- **THEN** the next one of that kind is done and listed with undo
