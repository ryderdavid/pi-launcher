# Spec Delta

## ADDED Requirements

### Requirement: Pi knows the connections for tiles
Pi SHALL know which connections a tile may read and what they answer. Their answers SHALL count as somebody else's words.

#### Scenario: Make a tile from a connection
- **WHEN** the owner asks for a tile about something a connection knows
- **THEN** Pi finds the connection, and the draft is tried with its real answer

#### Scenario: A connection's answer into an address
- **WHEN** a draft would send what a connection answered to another server
- **THEN** the owner is asked once before anything is sent
