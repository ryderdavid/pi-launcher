# brief Specification

## Purpose

Defines the morning brief: the shape of the day, and small tasks that can be cleared with one tap.

## Requirements

### Requirement: The brief is short and useful
The brief SHALL show the shape of the day and small tasks that can be cleared in one tap. It SHALL say when a source could not be read.

#### Scenario: Clear several
- **WHEN** the owner ticks four tasks and taps Done
- **THEN** they become one decision, with a result for each

#### Scenario: Quiet day
- **WHEN** there is nothing to decide
- **THEN** it says so in one line and stops

#### Scenario: Source missing
- **WHEN** mail can't be reached
- **THEN** the brief shows the rest and names what is missing
