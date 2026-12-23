# page-motion Specification

## Purpose

Defines how the app moves from one page to the next: with the finger, in both directions, and only where something changes.

## Requirements

### Requirement: Pages move with the owner
Reading, Now and House SHALL follow the finger on the closed phone. Opening a page and going back SHALL be shown as movement in opposite directions, and SHALL take no longer than 300 milliseconds at Android's normal speed. The page that leaves SHALL NOT react to touch or be read aloud.

#### Scenario: Follow the finger
- **WHEN** the owner drags sideways on Now
- **THEN** the page next to it comes in with the finger, and stays when the finger lifts past the mark

#### Scenario: Let go too soon
- **WHEN** the finger lifts before the mark
- **THEN** the page goes back to where it was and nothing has changed

#### Scenario: Open and go back
- **WHEN** a page is opened, and then left
- **THEN** it slides in, and slides out the other way, and only one page can be used at any moment

#### Scenario: Look back first
- **WHEN** the back gesture begins on a page
- **THEN** the page moves aside and shows where back leads, and returns when the gesture is given up

### Requirement: Nothing moves without a reason
On the open phone only a side whose page changes SHALL move. Nothing SHALL move when animations are off in Android.

#### Scenario: Only what changes
- **WHEN** something on Now is opened on the open phone
- **THEN** Now stays still, and the other side moves

#### Scenario: Pages without animations
- **WHEN** animations are off in Android
- **THEN** pages change at once, also with a flick and with the back gesture
