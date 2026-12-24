# Spec Delta

## ADDED Requirements

### Requirement: A tile can have a page of its own
A tile of the size page SHALL fill a page of the launcher that is reached from the row of pages and by a swipe, and SHALL not also stand on another page.

#### Scenario: Open a page
- **WHEN** the owner keeps a tile of the size page
- **THEN** its name is in the row of pages, and there it fills the screen between that row and the bar

#### Scenario: More than fits on a page
- **WHEN** a page is taller than the screen
- **THEN** it scrolls

#### Scenario: Change a page
- **WHEN** the owner holds a page
- **THEN** they can change it by asking, make it a tile on House again, or remove it

#### Scenario: Remove a page
- **WHEN** the page that is open is removed
- **THEN** the launcher shows House, and undo brings the page back

### Requirement: Pictures from a script
A tile SHALL be able to show a picture that a script hands over in its answer.

#### Scenario: A picture in an answer
- **WHEN** a script prints a picture and the tile shows it
- **THEN** it is drawn without any other request
