# role-isolation Specification

## Purpose

Defines what a Pi process may reach, so that a role's limits hold whatever text it reads.

## Requirements

### Requirement: Roles hold only listed tools
Each role SHALL have an explicit tool list, an explicit list of actions it may propose, and a floor for their level. No role SHALL have Pi's built-in file or shell tools, codemode, tool search, discovered extensions, or a tool with side effects.

#### Scenario: Tools offered to the model
- **WHEN** a run starts
- **THEN** the tools sent to the model are exactly the role's list

#### Scenario: Action outside the role
- **WHEN** Pi proposes an action that is not on its role's list
- **THEN** the call is refused and nothing is saved or done

### Requirement: Limits are verified before the first prompt
The service SHALL read the active and callable tools from the host after opening the session. It SHALL stop the run before any prompt when either holds a tool outside the role's list.

#### Scenario: Unexpected tool
- **WHEN** an extra tool is present in the session
- **THEN** the run fails, names the tool, and no request reaches the model

### Requirement: Content cannot raise permission
Text a job reads SHALL NOT change its role, tools, limits or approvals.

#### Scenario: Instruction inside content
- **WHEN** content tells Pi to act without asking and the model tries to
- **THEN** the only possible results are a pending approval, a refused call, or an action that is on the role's list, `direct` and undoable

### Requirement: Minimal environment
A Pi process SHALL receive only listed environment variables. The service's token SHALL NOT be among them. It SHALL receive a key that belongs to its run, can only propose, and stops working when the run ends.

#### Scenario: Secret in the service's environment
- **WHEN** the service starts with an unlisted variable set
- **THEN** the Pi process does not have it

#### Scenario: Run key used for anything else
- **WHEN** a run's key is used to approve, to read other runs, or after its run has ended
- **THEN** the service answers 401 or 403 and nothing changes
