# Spec Delta

## ADDED Requirements

### Requirement: A tile can read from a connection
A tile SHALL be able to show what an API or a ticked MCP tool that only reads answers, without holding its key.

#### Scenario: A tile from a connection
- **WHEN** a tile reads from a connection
- **THEN** the Mac asks, the key isn't on the phone, and it is asked again only while the tile is looked at

#### Scenario: A connection that is gone
- **WHEN** the connection was removed or its tool isn't ticked any more
- **THEN** the tile says so and shows its last data with its age

#### Scenario: A tile that would change something
- **WHEN** a tile names a tool that changes something
- **THEN** it doesn't run, and the message says why
