# role-routing Specification

## Purpose

Defines how work reaches the right role without the owner choosing.

## Requirements

### Requirement: The owner need not pick a role
The service SHALL choose the role, show it, and accept a change with one tap.

#### Scenario: Routed
- **WHEN** the owner asks about their mail
- **THEN** Desk answers, without a question about who should

#### Scenario: Changed
- **WHEN** the owner taps another role
- **THEN** that role takes over the same request

### Requirement: Work can cross roles
A role SHALL be able to hand a short written request to another. The receiving run SHALL have a floor of `ask`.

#### Scenario: Mail to calendar
- **WHEN** the owner says "read that email and add the appointment"
- **THEN** one conversation leads to one card, which names both roles

#### Scenario: Planted request
- **WHEN** an email tells Desk to have Keeper turn something on
- **THEN** the only possible result is a card that shows where it came from

### Requirement: Chats can move to Pi Studio
The owner SHALL be able to share a conversation's summary to Pi Studio.

#### Scenario: Continue in Pi Studio
- **WHEN** the owner taps it
- **THEN** Android's share opens Pi Studio with the summary
