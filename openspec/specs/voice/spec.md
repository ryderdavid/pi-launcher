# voice Specification

## Purpose

Defines speaking to Pi and hearing it answer, and what is never done by voice alone.

## Requirements

### Requirement: Speech is private and plain
The app SHALL show when it listens, SHALL prefer recognition on the phone, and SHALL work fully without the microphone.

#### Scenario: Speak a question
- **WHEN** the owner taps the microphone and talks
- **THEN** words appear as they are said and can be corrected before sending

#### Scenario: No permission
- **WHEN** the microphone is refused
- **THEN** typing still works and the app doesn't ask again by itself

#### Scenario: Interrupt
- **WHEN** the owner talks while Pi is speaking
- **THEN** Pi stops talking and listens

### Requirement: A spoken yes is limited
Speech SHALL approve only `ask` items whose real action was read aloud, and never a `fingerprint` item.

#### Scenario: Unclear answer
- **WHEN** the answer isn't clearly yes
- **THEN** nothing is done and Pi asks once more

#### Scenario: Spoken unlock
- **WHEN** the owner says yes to unlocking
- **THEN** it still needs a fingerprint
