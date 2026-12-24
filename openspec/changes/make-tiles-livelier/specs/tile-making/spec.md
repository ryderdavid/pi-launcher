# Spec Delta

## ADDED Requirements

### Requirement: Pi knows the new parts
The guide SHALL name every new part, source and touch, with an example of each that compiles. The phone's check SHALL cover them without setting anything off.

#### Scenario: Trying sets nothing off
- **WHEN** the phone tries a draft that can answer, press or play
- **THEN** nothing is sent, pressed or played

#### Scenario: A still picture of a moving tile
- **WHEN** a draft moves
- **THEN** Pi gets a picture of one moment, and a note if it is heavy

### Requirement: Messages are somebody else's words
Text from chats and notifications SHALL count like text from the open web. A tile that would send such text to a web server SHALL be shown to the owner before it is tried.

#### Scenario: Messages, then a script
- **WHEN** a run has read chats and then hands in a new script
- **THEN** the script is shown to the owner and runs after one tap

#### Scenario: Messages into an address
- **WHEN** a draft puts text from chats or notifications into a web address
- **THEN** the owner sees which server would get it, and it is asked only after one tap
