# general-actions Specification

## Purpose

What Pi may do beyond mail and files: things in the house, and tools of other servers that the owner has looked at and ticked.

## Requirements

### Requirement: Unknown means ask
An unclassified device or tool SHALL be `ask`, with its real name and arguments on the card.

#### Scenario: New tool
- **WHEN** a connected server gains a tool that changes something
- **THEN** it asks, and is not offered to Pi until the owner ticks it

#### Scenario: Tool changes shape
- **WHEN** a tool's description or inputs change after it was ticked
- **THEN** it is held back until the owner looks again
