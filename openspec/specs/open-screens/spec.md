# open-screens Specification

## Purpose

Defines how the launcher uses the open and folded screen.

## Requirements

### Requirement: Unfolding continues
Changing posture SHALL keep the subject, scroll position, typed text and any reply under way.

#### Scenario: Unfold on a chat
- **WHEN** the phone is opened during an answer
- **THEN** the same answer is there, with its evidence beside it

#### Scenario: Wobble
- **WHEN** the hinge moves briefly past a limit
- **THEN** the layout does not flicker

### Requirement: Nothing important sits on the crease
Text, buttons and drop targets SHALL stay clear of the crease when the phone is half open, and controls SHALL stay clear of it when flat.

#### Scenario: Half open
- **WHEN** the phone is half open
- **THEN** no text or control overlaps the crease

### Requirement: Offers can be carried across
On the open screen an offer SHALL be accepted by dragging it to the owner's side or by tapping, with undo where the action allows.

#### Scenario: Drag to accept
- **WHEN** an offer is dropped on its place in the day
- **THEN** it is approved once and shown there

#### Scenario: Let go early
- **WHEN** it is dropped before the crease
- **THEN** it returns and nothing happens

#### Scenario: Tap instead
- **WHEN** the owner uses only taps or a screen reader
- **THEN** the same offer can be accepted

### Requirement: Answers show their reasons
OpenWhy SHALL show each source beside the claim it supports, and SHALL let the owner leave one out.

#### Scenario: Leave a source out
- **WHEN** the owner removes a source
- **THEN** the answer is worked out again without it and shows how sure it is

#### Scenario: Source can't be opened
- **WHEN** a source is gone
- **THEN** the claim is marked as unchecked

### Requirement: Desk can read along
OpenBeside SHALL let Pi use the page shown, only while it is shown, and treat it as data.

#### Scenario: Ask about this page
- **WHEN** the owner asks about the page
- **THEN** the answer uses its text and names it

#### Scenario: Hostile page
- **WHEN** the page tells Pi to act
- **THEN** nothing is done and any proposal asks
