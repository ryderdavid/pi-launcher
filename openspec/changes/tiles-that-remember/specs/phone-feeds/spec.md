# Spec Delta

## ADDED Requirements

### Requirement: Clearing at once
One touch SHALL be able to clear all notifications that Android lets be cleared, or all of one app. An app that isn't known SHALL clear nothing.

#### Scenario: Clear all
- **WHEN** the owner taps a tile's button that clears all notifications
- **THEN** all that can be cleared are gone, and those that can't stay

#### Scenario: Clear one app
- **WHEN** the owner taps a button that clears one app
- **THEN** only that app's notifications are gone

#### Scenario: Clear an unknown app
- **WHEN** a tile clears an app whose name it doesn't have
- **THEN** nothing is cleared
