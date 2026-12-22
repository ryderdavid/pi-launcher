# reading Specification

## Purpose
Picks something from the owner\'s reading list that fits the time they have, keeps it readable without a network, and writes what they kept back into their vault.

## Requirements

### Requirement: Picks fit the time
Reading SHALL offer articles that fit the time the owner has, each with its length and an honest reason.

#### Scenario: Ten minutes
- **WHEN** the owner chooses 10 minutes
- **THEN** only articles or remainders that fit are offered

#### Scenario: Empty list
- **WHEN** nothing is saved
- **THEN** the screen says how to save something

### Requirement: Reading works anywhere
Tonight's picks SHALL open without a network and return to where the owner stopped.

#### Scenario: Read offline
- **WHEN** the phone is offline
- **THEN** the article opens at the last position

#### Scenario: Page can't be cleaned
- **WHEN** an article has no readable text
- **THEN** the original page is offered instead

### Requirement: Notes go back to Obsidian
Highlights, margin notes and read marks SHALL be saved to the vault without changing anything else in the file. Each SHALL have undo.

#### Scenario: Mark as read
- **WHEN** the owner ticks an article
- **THEN** only its line changes in the vault

#### Scenario: Edited meanwhile
- **WHEN** the note changes in Obsidian during a save
- **THEN** both changes are kept

#### Scenario: Written offline
- **WHEN** the owner highlights while offline
- **THEN** it is saved once when the service returns

### Requirement: Half open is a book
In book posture the article SHALL be on one side and the margin on the other.

#### Scenario: Keep a paragraph
- **WHEN** the owner taps a paragraph
- **THEN** it appears in the margin in short form with undo
