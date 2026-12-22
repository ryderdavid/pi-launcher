# live-chat Specification

## Purpose

Defines the live conversation between the phone and Pi.

## Requirements

### Requirement: A dropped connection loses nothing
The service SHALL keep a run going when the phone disconnects and SHALL let it rejoin from where it was.

#### Scenario: Dropped mid-reply
- **WHEN** the connection drops during a reply and returns
- **THEN** the reply continues with no lost or repeated text

#### Scenario: App closed mid-reply
- **WHEN** the app is closed and opened later
- **THEN** the finished answer is there

### Requirement: Several screens can follow
More than one client SHALL be able to follow a conversation.

#### Scenario: Two screens
- **WHEN** two clients follow one conversation
- **THEN** both show the same text and state

### Requirement: The chat stream has no authority
The stream SHALL NOT approve anything or change a role's tools.

#### Scenario: Tools sent by a client
- **WHEN** a client sends its own tool list or an approval through the stream
- **THEN** it is refused and nothing changes

### Requirement: Pi can be stopped
The owner SHALL be able to stop a reply at once and keep what was said.

#### Scenario: Stop
- **WHEN** the owner taps stop
- **THEN** the reply ends within a second and stays in the conversation

### Requirement: Failure is plain and recoverable
An error SHALL be one sentence with one next step, and the owner's words SHALL never be lost.

#### Scenario: Model unavailable
- **WHEN** the model can't be reached
- **THEN** the message is kept with Try again
