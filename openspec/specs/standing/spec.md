# standing Specification

## Purpose

Defines the screens for a phone that stands on its own.

## Requirements

### Requirement: Standing it up starts talking
When the phone stands half open, the launcher SHALL offer hands-free talk, with large text above the crease and large buttons below.

#### Scenario: Stand it up
- **WHEN** the phone is stood on a table during a brief
- **THEN** it carries on by voice from the same place

#### Scenario: Pick it up
- **WHEN** the phone is opened or folded
- **THEN** listening stops and the conversation stays

### Requirement: Night vision is protected
StandScope SHALL use only deep red on black, hold brightness low, and leave the screen on. Nothing brighter SHALL appear over it from the launcher.

#### Scenario: Red only
- **WHEN** any StandScope state is drawn
- **THEN** no pixel has more than a trace of green or blue

#### Scenario: Alert at night
- **WHEN** a card arrives
- **THEN** it appears in red, without a flash or a sound

#### Scenario: No telescope
- **WHEN** nothing is connected
- **THEN** the screen is still useful and says what is missing
