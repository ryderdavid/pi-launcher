# Spec Delta

## ADDED Requirements

### Requirement: A tile takes typing and sliding
A tile SHALL be able to hold a field to type in and a slider. Sending what was typed and letting go of a slider SHALL count as touches. What is typed SHALL stay until it is sent or cleared.

#### Scenario: Type and send
- **WHEN** the owner types into a tile and sends it
- **THEN** the tile does what it says with exactly those words

#### Scenario: Data arrives while typing
- **WHEN** a source changes while the owner types
- **THEN** the words and the cursor stay where they are

#### Scenario: Slide a light
- **WHEN** the owner slides a slider that dims a light and lets go
- **THEN** the light is set once, to the value it was left at

#### Scenario: Above the keyboard
- **WHEN** the keyboard opens for a field in a tile
- **THEN** the field can still be seen

### Requirement: A tile can move
Parts SHALL be able to glide to a new value, and a drawing SHALL be able to move with time. Movement SHALL never hold up the page, and SHALL stop when nobody can see it.

#### Scenario: Glide
- **WHEN** a value that a part glides to changes
- **THEN** the part moves there, and the tile is worked out only once

#### Scenario: A moving drawing
- **WHEN** a drawing uses the time
- **THEN** only that drawing is worked out again, and slower when it can't keep up

#### Scenario: Movement out of sight
- **WHEN** the tile leaves the screen
- **THEN** nothing of it is worked out until it is back

#### Scenario: Animations are off
- **WHEN** Android's animations are off or battery saver is on
- **THEN** the tile shows one still moment
