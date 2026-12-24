# Spec Delta

## ADDED Requirements

### Requirement: A change is tried with what is kept
The phone SHALL try a changed tile with what the owner has put into it, and also with nothing.

#### Scenario: A change that breaks a list
- **WHEN** a changed tile fails with what the owner has in it
- **THEN** Pi gets the error and corrects it before the owner sees the tile
