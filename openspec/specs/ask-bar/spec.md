# ask-bar Specification

## Purpose

Defines the one bar for apps, the house and Pi: what the owner types there, what Enter does, and how a request becomes something Pi keeps doing.

## Requirements

### Requirement: One bar finds and asks
The bar SHALL show matching apps, house devices, reading and Pi as the owner types, and Enter SHALL do the most likely one.

#### Scenario: Open an app
- **WHEN** the owner types an app's name and presses Enter
- **THEN** the app opens and Pi is not involved

#### Scenario: Ask Pi
- **WHEN** the owner types a question
- **THEN** it goes to Pi in one tap, with the text kept if it fails

### Requirement: Once or always
The bar SHALL offer to do a request once or keep doing it.

#### Scenario: Keep doing it
- **WHEN** the owner picks it for a request
- **THEN** a job is created with a schedule Pi suggests, shown in plain words, and undo
