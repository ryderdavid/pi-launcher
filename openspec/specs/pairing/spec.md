# pairing Specification

## Purpose

Defines how the phone and the service trust each other.

## Requirements

### Requirement: Pairing takes one scan
The service SHALL show a code that works once and expires after five minutes. The phone SHALL receive its own token, which the owner can revoke.

#### Scenario: Scan and go
- **WHEN** the owner scans a fresh code
- **THEN** the phone is connected without typing anything

#### Scenario: Old code
- **WHEN** the code was used or is older than five minutes
- **THEN** pairing is refused with a way to get a new one

#### Scenario: Phone revoked
- **WHEN** the owner revokes the phone
- **THEN** its next request is refused and the app offers to pair again

### Requirement: A fingerprint is proved, not claimed
Approving a `fingerprint` item SHALL need a signature over the card's digest, made by a key that the phone uses only after a fingerprint. The service SHALL verify it.

#### Scenario: Good fingerprint
- **WHEN** the owner confirms with a fingerprint
- **THEN** the signature is verified and the action runs once

#### Scenario: Replayed signature
- **WHEN** a signature for another card or an earlier version is sent
- **THEN** the service refuses it

#### Scenario: Fingerprint cancelled
- **WHEN** the owner cancels the prompt
- **THEN** nothing is sent and the card stays
