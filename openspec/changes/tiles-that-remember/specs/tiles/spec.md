# Spec Delta

## ADDED Requirements

### Requirement: What the owner puts into a tile can stay
A tile SHALL be able to keep what the owner puts into it, on the phone. It SHALL still be there after a restart and in every version of the tile that has a place for it. It SHALL be deleted when the tile is removed for good.

#### Scenario: A list after a restart
- **WHEN** the owner adds to a list in a tile and the launcher starts again
- **THEN** the list is as they left it

#### Scenario: A list in a changed tile
- **WHEN** the owner keeps a new version of a tile that holds a list, or goes back to an earlier one
- **THEN** the list is still there

#### Scenario: Kept values that don't fit
- **WHEN** a version expects something of another kind under the same name
- **THEN** it starts with its own first value and works

#### Scenario: A tile with a list is removed
- **WHEN** a tile is removed for good
- **THEN** what it kept is deleted from the phone

### Requirement: A draft holds what the owner puts in
A draft of a change SHALL show what the owner has in the tile. What they put into a draft SHALL stay through further drafts, and SHALL reach the tile only when they keep it.

#### Scenario: Add to a draft
- **WHEN** the owner adds to a list in a draft and keeps the draft
- **THEN** the tile has what they added

#### Scenario: Drop a draft with a list
- **WHEN** the owner adds to a list in a draft and drops the draft
- **THEN** the kept tile's list is as it was
