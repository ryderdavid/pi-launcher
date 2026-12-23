# Spec Delta

## Purpose

Defines what a tile is, what it may read and do, and how it behaves when data is missing.

## ADDED Requirements

### Requirement: A tile reaches only what its kind allows
The app SHALL refuse a tile that uses anything outside the listed sources and parts, and SHALL take what a tile reads from the compiled file. A tile SHALL NOT run commands, open web addresses, read files, or start any action.

#### Scenario: Something outside the list
- **WHEN** a tile holds a command, a web address, a file, or an action such as sending a message
- **THEN** it is refused, with the place in the file and what to do instead, and nothing of it runs

#### Scenario: Reads something new
- **WHEN** a changed tile reads a source that the kept one didn't
- **THEN** the owner sees that source by name before they can keep it

### Requirement: A tile lives without a model
A kept tile SHALL refresh from its data with no model call, and SHALL work while the Mac is off.

#### Scenario: Mac off
- **WHEN** the Mac is away and the house can be reached
- **THEN** the sky tile shows the present sky

#### Scenario: A day of use
- **WHEN** a kept tile is looked at many times
- **THEN** no run is started for it

### Requirement: Missing data is honest
A source SHALL tell apart not allowed, not there, nothing yet, and old. A tile SHALL never show an invented value outside a check.

#### Scenario: House away
- **WHEN** the house can't be reached
- **THEN** the tile shows the last sky it knew, with its age

#### Scenario: No house connected
- **WHEN** no house has been connected
- **THEN** the tile says so and offers to connect it

#### Scenario: One value missing
- **WHEN** the weather has no wind
- **THEN** the tile leaves it out or shows that it isn't known, and never shows zero

### Requirement: A tile can't hold up the home screen
Working a tile out SHALL happen away from the main thread and within a limit. A tile that fails SHALL NOT affect anything else on the screen.

#### Scenario: Too much work
- **WHEN** a tile goes over its limit
- **THEN** its last picture stays, it says that it stopped, and the page scrolls as before

#### Scenario: A tile fails later
- **WHEN** a kept tile meets data it can't handle
- **THEN** its last picture stays with its age, and Pi can be asked to correct it

#### Scenario: Out of sight
- **WHEN** a tile is not on screen
- **THEN** it does no work

### Requirement: Tiles can be read by everyone
A tile SHALL have words for a screen reader, text of 13 sp or more, and touch targets of 44 dp or more, and SHALL NOT use the yellow that means a decision.

#### Scenario: Large tile text
- **WHEN** the font scale is 2.0
- **THEN** the tile grows taller and no text is cut off

#### Scenario: Screen reader on a tile
- **WHEN** TalkBack reaches the tile
- **THEN** it reads one sentence that says what the tile shows now
