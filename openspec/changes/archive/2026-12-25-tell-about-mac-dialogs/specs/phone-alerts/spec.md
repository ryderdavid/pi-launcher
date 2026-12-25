## ADDED Requirements

### Requirement: A dialog waiting on the Mac reaches the phone
When a macOS permission dialog has had no answer for a minute, the service SHALL list it under "Needs you" once, naming the program, what it asks for and since when. The entry SHALL go when the dialog is answered, and SHALL NOT offer an answer the service can't give.

#### Scenario: Nobody at the Mac
- **WHEN** a dialog has waited for a minute
- **THEN** the phone is told once, however long it goes on waiting

#### Scenario: Answered at the Mac
- **WHEN** the dialog is answered
- **THEN** its entry and notification disappear

#### Scenario: Answered quickly
- **WHEN** the owner answers a dialog within a minute
- **THEN** the phone is not told

#### Scenario: The watcher can't say
- **WHEN** the watcher is not running or gives no usable answer
- **THEN** entries stay as they are and the service goes on
