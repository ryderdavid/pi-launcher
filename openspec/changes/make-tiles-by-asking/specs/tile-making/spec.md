# Spec Delta

## Purpose

Defines how the owner and Pi make and change a tile.

## ADDED Requirements

### Requirement: A tile is made by asking
The owner SHALL be able to describe a tile, see it working with their own data, and keep, change or drop it. The page SHALL say what is going on while they wait.

#### Scenario: From a sentence to a tile
- **WHEN** the owner asks for a tile and keeps the draft
- **THEN** it is on the widget page in the size they chose

#### Scenario: Leave while Pi works
- **WHEN** the owner goes elsewhere while a tile is being made
- **THEN** the work goes on, and the page is as far along when they return

#### Scenario: Data that doesn't exist
- **WHEN** the owner asks for something no source has
- **THEN** Pi says what is missing and doesn't fill it with something made up

### Requirement: Pi looks before it says it is done
Every draft SHALL be checked and drawn by the phone. Pi SHALL get the errors, or a picture, of exactly the draft it handed in. A draft that did not pass SHALL NOT be offered to keep.

#### Scenario: A mistake in the draft
- **WHEN** a draft doesn't compile or cuts off text
- **THEN** Pi gets the place and the reason, and corrects it without the owner

#### Scenario: Answer for an older draft
- **WHEN** a check of an earlier draft arrives late
- **THEN** it is ignored

#### Scenario: Phone away
- **WHEN** the phone can't be reached for a minute
- **THEN** the draft is kept, the page says what it is waiting for, and the check follows by itself when the phone is back

#### Scenario: Gives up
- **WHEN** six drafts have not led to a good one
- **THEN** the owner gets the last one that passed, or one sentence on what didn't work and the choice to say it differently

### Requirement: Nothing kept is lost
A kept tile SHALL stay in place until the owner keeps another version. Each kept version SHALL be listed with the words that led to it, and SHALL be able to come back.

#### Scenario: A change goes wrong
- **WHEN** every draft of a change fails
- **THEN** the tile on the page is untouched

#### Scenario: Back to an earlier version
- **WHEN** the owner puts back an earlier version
- **THEN** the tile is as it was then, and undo returns to the later one

#### Scenario: Remove a tile
- **WHEN** the owner removes a tile and taps Undo
- **THEN** it is back in its place with all its versions

### Requirement: Making a tile gives no power
A run that makes a tile SHALL have only the tools to hand in a draft and to read the guide. The owner's own data SHALL NOT be sent to a model because of a tile.

#### Scenario: Tools for a tile
- **WHEN** such a run starts
- **THEN** it is offered those two tools and no others

#### Scenario: What the picture shows
- **WHEN** a picture of a draft goes to a model
- **THEN** it holds only the fixed examples

#### Scenario: Orders inside a tile
- **WHEN** a comment or text in a tile's code tells Pi to do something else
- **THEN** nothing happens beyond a draft of that tile

### Requirement: Off until the owner turns it on
Until the setting is on, the app SHALL look and work as before.

#### Scenario: Setting off
- **WHEN** `tiles` is off
- **THEN** no part of this can be seen in the app, and its requests are refused
