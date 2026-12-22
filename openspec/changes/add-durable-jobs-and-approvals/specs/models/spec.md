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

### Requirement: A backup route keeps the same model
When the usual route has no credit or can't be reached, the service SHALL be able to call the same model directly at its maker, if config allows it for that kind of work. Work that needs zero data retention SHALL NOT use a direct route. Spending on every route SHALL count toward the one daily cap.

#### Scenario: Usual route out of credit
- **WHEN** OpenRouter refuses a quick question for lack of credit and a direct route is configured
- **THEN** the same model answers through the direct route, and the run records which route was used

#### Scenario: Private work has no backup
- **WHEN** the usual route fails for work that needs zero data retention
- **THEN** the run fails with that reason and no direct call is made

#### Scenario: Cap covers every route
- **WHEN** spending on two routes together reaches the daily cap
- **THEN** no further paid run starts on either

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
