# Spec Delta

## ADDED Requirements

### Requirement: Standing scripts
The owner SHALL be able to give the service scripts that any tile may read. Pi SHALL know of them, and SHALL not be able to change or replace them.

#### Scenario: A tile from a standing script
- **WHEN** the owner asks for a tile about something a standing script tells
- **THEN** Pi knows its name and what it prints, and the draft is tried with its real answer

#### Scenario: Pi hands in a script with a standing name
- **WHEN** a draft comes with a different script under the name of a standing one
- **THEN** the draft isn't tried, and Pi is told to pick another name

#### Scenario: No tile reads it any more
- **WHEN** the last tile that reads a standing script is removed
- **THEN** the script stays

### Requirement: A page is tried as a page
The phone SHALL try a page at the size it will have.

#### Scenario: A page that has to be scrolled
- **WHEN** a draft of a page is taller than the phone shows
- **THEN** Pi is told how tall it is and how much can be seen
