# phone-alerts Specification

## Purpose

Defines how the phone is told, without sending content through Google.

## Requirements

### Requirement: Pushes carry no content
A push SHALL hold no title, text, name or argument. The phone SHALL fetch the card itself.

#### Scenario: Push body
- **WHEN** a card needs the owner
- **THEN** the push holds only a wake-up and an opaque id

### Requirement: The alert is useful
The notification SHALL show the real title and, for short `ask` items, approve and decline. Each card SHALL have one notification, removed when it is answered anywhere.

#### Scenario: Approve from the notification
- **WHEN** the owner taps approve on a short card
- **THEN** it is approved once and the notification shows the outcome

#### Scenario: Mac out of reach
- **WHEN** the card can't be fetched within a few seconds
- **THEN** a plain "Something needs you" is shown and replaced when the card arrives

#### Scenario: Answered elsewhere
- **WHEN** the card was answered in the app
- **THEN** its notification disappears

### Requirement: Alerts respect the day
Quiet hours SHALL hold alerts until they end, except for kinds the owner marked urgent.

#### Scenario: Quiet hours
- **WHEN** a normal card arrives at night
- **THEN** it waits on Now without a sound
