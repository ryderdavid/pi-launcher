# grow Specification

## Purpose

Defines how new abilities are added, tried out safely, and only then used.

## Requirements

### Requirement: Try before keeping
A new ability SHALL list everything it can touch and SHALL be tried without effects before it is kept.

#### Scenario: Try it once
- **WHEN** the owner tries a draft
- **THEN** it shows what it would do and nothing is changed or sent

#### Scenario: Access removed
- **WHEN** the owner unticks something it needs
- **THEN** it says what no longer works before it is kept

#### Scenario: Keep and drop
- **WHEN** the owner keeps an ability and later removes it
- **THEN** its job, skill and widget go with it, with undo

### Requirement: New abilities gain no power
An ability SHALL use only the tools and levels of its role.

#### Scenario: Ability asks for more
- **WHEN** a draft lists a tool outside its role
- **THEN** it can't be kept until the owner grants it in Tools
