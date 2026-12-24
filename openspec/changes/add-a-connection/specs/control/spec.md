# Spec Delta

## ADDED Requirements

### Requirement: Connections are managed from Tools
Tools SHALL offer adding a connection, and each one's page SHALL offer testing, changing and removing it. Standing scripts SHALL be listed there.

#### Scenario: Add from Tools
- **WHEN** the owner taps Add a connection and finishes it
- **THEN** it is a row on Tools like the others, and its page opens to choose roles and tools

#### Scenario: Change a key
- **WHEN** the owner puts in a new key for a connection
- **THEN** it is tested first, and the old one stays if the new one is refused
