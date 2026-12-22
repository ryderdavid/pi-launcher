# launcher-service Specification

## Purpose

Defines the service process, its API and storage, and how it stays apart from Pi Studio.

## Requirements

### Requirement: The API is private
The service SHALL listen on 127.0.0.1 only and SHALL refuse every request except the health check unless it carries the service's token. The token file SHALL be readable by its owner only, and the service SHALL refuse to start otherwise.

#### Scenario: Missing or wrong token
- **WHEN** a request to list approvals has no token or a wrong one
- **THEN** the service answers 401 and reveals nothing about jobs or approvals

#### Scenario: Token file open to others
- **WHEN** the config file can be read by other users
- **THEN** the service does not start and names the file

### Requirement: The service stays apart from Pi Studio
The service SHALL use its own port, token, data folder, agent folder and pinned SDK. It SHALL NOT read or write `~/.pi` or the Studio daemon's config.

#### Scenario: Path inside the Studio agent folder
- **WHEN** the configured agent folder is `~/.pi/agent` or inside it
- **THEN** the service does not start

### Requirement: Clients cannot reach Pi directly
The API SHALL offer only the service's own operations and SHALL NOT forward host commands from a client.

#### Scenario: Raw host command
- **WHEN** a client sends a body holding a host command such as `catalog.setTools`
- **THEN** the service answers 400 or 404 and no Pi process receives it

### Requirement: Logs hold no private text
Logs SHALL hold ids, states, counts and durations, and SHALL NOT hold prompts, model output, action arguments or credentials.

#### Scenario: Job with a private prompt
- **WHEN** a job whose prompt and proposed arguments hold a marker text runs and is approved
- **THEN** the marker appears nowhere in the logs
