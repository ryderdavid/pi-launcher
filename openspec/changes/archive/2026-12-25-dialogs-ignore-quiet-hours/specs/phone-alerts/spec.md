## MODIFIED Requirements

### Requirement: Alerts respect the day
Quiet hours SHALL hold alerts until they end, except for kinds the owner marked urgent and for a permission dialog waiting on the Mac.

#### Scenario: Quiet hours
- **WHEN** a normal card arrives at night
- **THEN** it waits on Now without a sound

#### Scenario: Dialog at night
- **WHEN** a permission dialog has waited for a minute during quiet hours
- **THEN** the phone is told at once, and other alerts are still held
