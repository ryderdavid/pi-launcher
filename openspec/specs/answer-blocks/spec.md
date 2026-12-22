# answer-blocks Specification

## Purpose

Defines the interactive parts of an answer: what each can show, how the owner uses it, and what happens when one is broken. A block never does anything by itself.

## Requirements

### Requirement: Answers use native blocks
The app SHALL draw the canvas's twelve blocks from the shared catalog and SHALL NOT run code from an answer.

#### Scenario: Every block
- **WHEN** each catalog example is drawn
- **THEN** it appears in our style in every size of the screenshot matrix

#### Scenario: Broken block
- **WHEN** a block is invalid or unknown
- **THEN** its text is shown in its place and the rest of the answer is intact

### Requirement: Blocks are live
A choice in a block SHALL update the block at once and be known to Pi.

#### Scenario: Weigh options
- **WHEN** the owner changes what matters in Compare
- **THEN** the order changes at once and Pi's next answer takes it into account

### Requirement: Blocks cannot approve
A block that would act SHALL lead to a proposal handled at its own level.

#### Scenario: Button that acts
- **WHEN** a block's button would send or buy something
- **THEN** the real card from the service appears and nothing is done before a yes
