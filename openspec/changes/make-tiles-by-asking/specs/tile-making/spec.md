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
Every draft SHALL be checked and drawn by the phone. Pi SHALL get the errors, or a picture, of exactly the draft it handed in. A draft that doesn't run SHALL NOT be offered to keep.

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
- **THEN** the owner sees the last one that worked, or one sentence on what didn't, and can let Pi carry on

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

### Requirement: A run that makes a tile only makes a tile
Such a run SHALL have only the tools to hand in a draft and to read the guide.

#### Scenario: Tools for a tile
- **WHEN** such a run starts
- **THEN** it is offered those two tools and no others

#### Scenario: What the picture shows
- **WHEN** a draft has been drawn
- **THEN** Pi gets a picture with the tile's real data, and a sample of what each source answered

#### Scenario: Orders inside a tile
- **WHEN** text in a tile's code or in a feed tells Pi to do something else
- **THEN** nothing happens beyond a draft of that tile

#### Scenario: Text from the web, then a script
- **WHEN** a run has read text from the open web and then hands in a new or changed script
- **THEN** the script is shown to the owner and runs after one tap
