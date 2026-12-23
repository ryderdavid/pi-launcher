# Spec Delta

## Purpose

Defines what tiles can read and do with playing media, notifications and chats on the phone.

## ADDED Requirements

### Requirement: Access is asked for by the tile that needs it
The launcher SHALL ask for access to notifications only when a tile needs it, and SHALL say what to do when Android hides the switch. Without it, everything else SHALL work as before.

#### Scenario: First tile about messages
- **WHEN** a tile reads chats and the access is off
- **THEN** the tile says so, and its button leads to the switch in Android's settings

#### Scenario: Access is taken away
- **WHEN** the owner turns the access off
- **THEN** such tiles say so, and other tiles go on

### Requirement: Now playing
A tile SHALL be able to show what plays in any app and to control it.

#### Scenario: Something plays
- **WHEN** an app plays something
- **THEN** the tile shows its title and how far it is, and follows along

#### Scenario: Control the player
- **WHEN** the owner taps pause, next, or a place in the track
- **THEN** the player does it

#### Scenario: Nothing plays
- **WHEN** no app has anything to play
- **THEN** the tile can tell that from missing access

### Requirement: Notifications
A tile SHALL be able to show the notifications that show now, and to open, press or clear them on a touch.

#### Scenario: A notification comes and goes
- **WHEN** a notification comes, changes or is cleared
- **THEN** the tile follows

#### Scenario: Act on a notification
- **WHEN** the owner taps one, or a button of it, in a tile
- **THEN** the same happens as in the shade

### Requirement: Chats
A tile SHALL be able to show recent chats from every app that sends them as notifications, and to answer one. They SHALL stay on the phone, for 30 days, and only while a kept tile reads them.

#### Scenario: Read in the chat app
- **WHEN** a message was read and its notification is gone
- **THEN** the tile still shows it

#### Scenario: Answer from a tile
- **WHEN** the owner types an answer and sends it
- **THEN** it goes out in the chat's own app, and a strip says what went to whom

#### Scenario: Too late to answer
- **WHEN** the notification of a chat is gone
- **THEN** nothing is sent, the words stay, and the chat can be opened

#### Scenario: Sign-in code
- **WHEN** a message holds a sign-in code
- **THEN** it is not kept

#### Scenario: The last tile about chats goes
- **WHEN** no kept tile reads chats any more
- **THEN** what was kept of them is deleted
