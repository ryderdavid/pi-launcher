# Spec Delta

## Purpose

Defines what a tile is, what it may read and do, and how it behaves when data is missing.

## ADDED Requirements

### Requirement: A tile reads and does what the owner asked for
A tile SHALL be able to read the web and the launcher's own sources, and SHALL act at once when it is tapped, without a second question. What needs a fingerprint elsewhere in the app SHALL need it here. A tile SHALL NOT act without a touch.

#### Scenario: Read a feed
- **WHEN** a tile reads a web address
- **THEN** it shows what came, with nothing to approve first

#### Scenario: Tap to act
- **WHEN** the owner taps a part that opens an app or switches a light
- **THEN** it happens at once

#### Scenario: Nobody tapped
- **WHEN** a draft would act from a timer or because data changed
- **THEN** it is refused, with the place in the file and what to do instead

### Requirement: A tile lives without a model
A kept tile SHALL refresh from its data with no model call, and SHALL work while the Mac is off.

#### Scenario: Mac off
- **WHEN** the Mac is away and the phone is online
- **THEN** the sky tile shows the present sky and its forecast

#### Scenario: A day of use
- **WHEN** a kept tile is looked at many times
- **THEN** no run is started for it

### Requirement: Missing data is honest
A source SHALL tell apart not allowed, not there, nothing yet, and old. A tile SHALL never show an invented value outside a check.

#### Scenario: Source away
- **WHEN** a source can't be reached
- **THEN** the tile shows the last it knew, with its age

#### Scenario: Not connected
- **WHEN** a tile reads a source that was never connected or allowed
- **THEN** it says so and offers to connect it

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

### Requirement: Tiles are readable unless the owner wants otherwise
A tile SHALL by default follow the app's sizes for text and touch and have words for a screen reader. The owner's own wish SHALL win over these defaults.

#### Scenario: The owner wants it small
- **WHEN** the owner asks for smaller text than the app's own
- **THEN** the tile is made that way and can be kept

#### Scenario: Large tile text
- **WHEN** the font scale is 2.0
- **THEN** the tile grows taller and no text is cut off

#### Scenario: Screen reader on a tile
- **WHEN** TalkBack reaches the tile
- **THEN** it reads one sentence that says what the tile shows now

### Requirement: Scripts live with the service
A script that feeds a tile SHALL be kept and run by the launcher's service, and by nothing else on the Mac. One that fails SHALL NOT affect other tiles or the service.

#### Scenario: A script feeds a tile
- **WHEN** a tile that reads a script is looked at
- **THEN** the script runs as often as it says, and the tile shows what it printed

#### Scenario: A script fails
- **WHEN** a script fails, takes over a minute, or prints too much
- **THEN** it is ended with everything it started, and the tile keeps the last good result with its age

#### Scenario: Nobody looks
- **WHEN** no tile that reads a script is on screen
- **THEN** the script doesn't run
