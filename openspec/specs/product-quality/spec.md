# product-quality Specification

## Purpose

Defines when the app is finished enough to use every day.

## Requirements

### Requirement: Everyday tasks are short
Each task in `docs/JOURNEYS.md` SHALL be done from start to end in no more taps than it lists, with no dead end.

#### Scenario: Journeys
- **WHEN** each journey is run on the emulator, folded and open
- **THEN** it finishes within its taps

#### Scenario: Every button works
- **WHEN** every control on every screen is used
- **THEN** it does what it says or is not shown

### Requirement: Everyone's settings work
The app SHALL work with a screen reader, large text, reduced motion and dark theme.

#### Scenario: Screen reader
- **WHEN** the journeys are run with TalkBack's order and labels
- **THEN** every control has a name and can be reached

#### Scenario: Reduced motion
- **WHEN** animations are turned off in Android
- **THEN** nothing moves for show and nothing breaks

### Requirement: It is quick and steady
The app SHALL meet the bar in the design.

#### Scenario: Speed
- **WHEN** the benchmarks run on the A35
- **THEN** every number is recorded against its bar

#### Scenario: Long run
- **WHEN** the app is used automatically for two hours with random network loss and service kills
- **THEN** there are no crashes, lost answers or repeated actions
