# widgets Specification

## Purpose

The owner's page of widgets: from the house, from other apps, and answers that Pi keeps up to date.

## Requirements

### Requirement: Widgets are easy to add
The owner SHALL be able to add, resize, move and remove Android widgets and the launcher's own.

#### Scenario: Add a widget
- **WHEN** the owner picks one
- **THEN** it appears in place and survives a restart

#### Scenario: Widget's app removed
- **WHEN** its app is uninstalled
- **THEN** the place is offered again, without an error

### Requirement: An answer can become a widget
The owner SHALL be able to keep a live answer on the widget page.

#### Scenario: Keep as widget
- **WHEN** the owner taps it on an answer
- **THEN** it appears there, updates by a job, and shows its age
