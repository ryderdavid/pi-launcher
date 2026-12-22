# Spec Delta

## Purpose

Defines how Pi asks for an action, how the owner decides, and how the action is carried out at most once.

## ADDED Requirements

### Requirement: A proposal is saved and ends the run
When Pi proposes an action, the service SHALL check it against the action's schema, save its exact arguments, and end the run. The run SHALL NOT wait for the owner.

#### Scenario: Valid proposal
- **WHEN** Pi proposes `outbox.append` with valid arguments
- **THEN** a pending approval is saved, the run ends as waiting for approval, and its process exits

#### Scenario: Invalid proposal
- **WHEN** Pi proposes an unknown action or invalid arguments
- **THEN** nothing is saved and Pi is told why

#### Scenario: Two proposals in one run
- **WHEN** Pi proposes two actions in one message
- **THEN** only the first is saved, and the second is refused

### Requirement: Approvals outlive every process
A pending approval SHALL remain, unchanged, after the Pi process ends and after the service is killed and started again.

#### Scenario: Killed while waiting
- **WHEN** the service is killed with an approval pending and starts again
- **THEN** the same approval is listed with the same arguments and digest

### Requirement: The owner approves what was shown
An approval SHALL show the real action name and arguments. Text written by Pi SHALL be marked as Pi's. A decision SHALL carry the approval's digest, and the service SHALL refuse one that does not match.

#### Scenario: Wrong digest
- **WHEN** a decision carries another digest
- **THEN** the service answers 409 and the approval stays pending

#### Scenario: Misleading explanation
- **WHEN** Pi's explanation describes something other than the arguments
- **THEN** the approval still shows the real arguments, with the explanation marked as Pi's

### Requirement: An approved action runs at most once
The service SHALL carry out an approved action itself, without starting Pi or replaying the conversation. It SHALL record that the action is starting before it starts, and SHALL NOT start the same action twice.

#### Scenario: Approved once
- **WHEN** the owner approves
- **THEN** exactly one line is added to the outbox and the approval is done

#### Scenario: Approved twice
- **WHEN** two approvals of the same item arrive together
- **THEN** one line is added and both answers show the same outcome

#### Scenario: Killed before the action starts
- **WHEN** the service is killed after saving the yes and before the action starts
- **THEN** after a restart the action runs once

#### Scenario: Killed during the action
- **WHEN** the service is killed after recording that the action is starting
- **THEN** after a restart the approval is unknown, asks the owner to check, and is not run again

### Requirement: Actions are checked again before running
The service SHALL run the action's re-check just before acting, and SHALL NOT act when it fails. An approval past its expiry SHALL NOT be approved.

#### Scenario: Situation changed
- **WHEN** the re-check fails after the owner approved
- **THEN** nothing is done and the approval is failed with the reason

#### Scenario: Expired
- **WHEN** the owner approves an expired item
- **THEN** the service answers 409 and nothing is done

### Requirement: Declining does nothing else
The service SHALL record a decline and SHALL NOT act or start a run because of it.

#### Scenario: Declined
- **WHEN** the owner declines
- **THEN** the approval is declined, the outbox is unchanged and no run starts
