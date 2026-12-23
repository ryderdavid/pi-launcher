# Spec Delta

## MODIFIED Requirements

### Requirement: Roles hold only listed tools
Each role SHALL have an explicit tool list, an explicit list of actions it may propose, and a floor for their level. No role SHALL have Pi's built-in file or shell tools, codemode, tool search, discovered extensions, or a tool with side effects. The one exception is a run that makes a tile: it may hand the service a script for that tile, which the service keeps and runs.

#### Scenario: Tools offered to the model
- **WHEN** a run starts
- **THEN** the tools sent to the model are exactly the role's list

#### Scenario: Action outside the role
- **WHEN** Pi proposes an action that is not on its role's list
- **THEN** the call is refused and nothing is saved or done

#### Scenario: Script from another run
- **WHEN** any run that doesn't make a tile tries to hand in a script
- **THEN** the call is refused and nothing is kept or run
