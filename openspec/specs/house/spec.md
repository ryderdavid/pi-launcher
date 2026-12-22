# house Specification

## Purpose

Lights, locks, heating and scenes on the phone, straight from Home Assistant so they work with the Mac off, and what the house will do tonight.

## Requirements

### Requirement: The house works without the Mac
The phone SHALL control Home Assistant directly and follow its state live.

#### Scenario: Mac off
- **WHEN** the service can't be reached
- **THEN** lights and locks still work

#### Scenario: Light tapped
- **WHEN** the owner taps a light
- **THEN** it changes on screen at once and matches the real state within three seconds

#### Scenario: Device does not answer
- **WHEN** a device doesn't follow
- **THEN** the switch returns and says so

#### Scenario: Away from home
- **WHEN** the phone is away and Home Assistant can't be reached
- **THEN** the last state is shown with its age and switches are not offered as live

### Requirement: Opening needs a fingerprint
Unlocking a lock or opening a door or garage SHALL need a fingerprint, whoever asks. Locking SHALL NOT.

#### Scenario: Unlock
- **WHEN** the owner taps a locked door
- **THEN** it opens only after a fingerprint

#### Scenario: Pi proposes to unlock
- **WHEN** Keeper proposes it
- **THEN** the card needs a fingerprint and the level can't be lowered

#### Scenario: Lock
- **WHEN** the owner or Keeper locks a door
- **THEN** it locks without a question

### Requirement: The evening can be previewed
OpenHouse SHALL show the rooms, and SHALL preview planned changes without making them.

#### Scenario: Slide through the night
- **WHEN** the owner moves the time slider
- **THEN** rooms show what is planned and nothing real changes

### Requirement: House questions still work offline
Questions and jobs about the house SHALL use the model set for them in config, and SHALL use the local model already loaded on the Mac when no paid route answers. The service SHALL NOT make the Mac load another model.

#### Scenario: Paid routes unavailable
- **WHEN** no paid route answers and a local model is loaded
- **THEN** the local model answers and the run records that it did

#### Scenario: No model at all
- **WHEN** no paid route answers and no local model is loaded
- **THEN** Keeper says so, and the owner's own taps on the house still work
