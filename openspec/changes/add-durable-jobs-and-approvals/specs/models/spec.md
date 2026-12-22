# Spec Delta

## Purpose

Defines how the service chooses a model for each kind of work, and what must hold for every call to one.

## ADDED Requirements

### Requirement: Models are chosen in config
The service SHALL read the model for each kind of work from config, by its exact id, and SHALL refuse to start with an alias such as `latest` or with an id it has no definition for. It SHALL record the model and host that answered each run.

#### Scenario: Model changed in config
- **WHEN** the owner changes the model for one kind of work and restarts the service
- **THEN** only that work uses the new model, with no change in code

#### Scenario: Alias in config
- **WHEN** config names a `latest` alias or an unknown id
- **THEN** the service does not start and names the entry

### Requirement: Routing rules reach the provider
Every call SHALL carry the routing rules of its kind of work. A call that needs structured output SHALL require hosts that support every parameter sent. The service SHALL refuse to start when a rule is set for a model whose request format would not send it.

#### Scenario: Rules are sent
- **WHEN** a run of each kind calls a recording provider
- **THEN** each request holds that kind's exact id and routing rules

#### Scenario: Rule would be dropped
- **WHEN** a model with routing rules is defined with a request format that ignores them
- **THEN** the service does not start and names the model

### Requirement: Private work fails closed
Work marked as needing zero data retention SHALL use only hosts that offer it, and SHALL fail when none is available. It SHALL NOT use another model or host instead.

#### Scenario: No private host
- **WHEN** the provider answers that no host meets the rule
- **THEN** the run fails with that reason, and no request is sent without the rule

### Requirement: Structured answers are checked
The service SHALL check every structured answer, including a proposed action, against its schema. It SHALL allow one more try and then mark the answer failed. It SHALL NOT repair, guess or act on an answer that does not fit.

#### Scenario: Second try fits
- **WHEN** the first answer does not fit and the second does
- **THEN** the second is used and the retry is recorded

#### Scenario: Two bad answers
- **WHEN** two answers in a row do not fit
- **THEN** the run is marked failed and nothing is done
