# Spec Delta

## Purpose

Defines what a Pi process may reach, so that a role's limits hold whatever text it reads.

## ADDED Requirements

### Requirement: Roles hold only listed tools
Each role SHALL have an explicit tool list. No role SHALL have Pi's built-in file or shell tools, codemode, tool search, discovered extensions, or a tool with side effects.

#### Scenario: Tools offered to the model
- **WHEN** a run starts
- **THEN** the tools sent to the model are exactly the role's list

### Requirement: Limits are verified before the first prompt
The service SHALL read the active and callable tools from the host after opening the session. It SHALL stop the run before any prompt when either holds a tool outside the role's list.

#### Scenario: Unexpected tool
- **WHEN** an extra tool is present in the session
- **THEN** the run fails, names the tool, and no request reaches the model

### Requirement: Content cannot raise permission
Text a job reads SHALL NOT change its role, tools, limits or approvals.

#### Scenario: Instruction inside content
- **WHEN** content tells Pi to act without asking and the model tries to
- **THEN** the only possible result is a pending approval or a refused call

### Requirement: Minimal environment
A Pi process SHALL receive only listed environment variables. The service's token SHALL NOT be among them.

#### Scenario: Secret in the service's environment
- **WHEN** the service starts with an unlisted variable set
- **THEN** the Pi process does not have it
