# home-app Specification

## Purpose

Defines the Android home screen: speed, finding apps, and never leaving the owner stuck.

## Requirements

### Requirement: The app is a complete home screen
The app SHALL hold the HOME role, SHALL list every launchable app including work profile apps, and SHALL open one with a tap. Pressing Home SHALL always return to Main.

#### Scenario: Press Home
- **WHEN** Home is pressed from any app or launcher screen
- **THEN** Main is shown at its top

#### Scenario: App installed or removed
- **WHEN** an app is installed, updated or removed
- **THEN** the list is right without a restart

### Requirement: Finding an app is immediate
Search SHALL match from the first letter, forgive small typing mistakes, and learn from use. Results SHALL appear in the same frame as the typed letter on the test phone.

#### Scenario: One letter
- **WHEN** the owner types the first letter of a daily app
- **THEN** that app is among the first results and Enter opens it

#### Scenario: Typing mistake
- **WHEN** one letter is wrong or missing
- **THEN** the intended app is still found

### Requirement: The home screen never waits
Main SHALL draw its last saved content without the network, and SHALL say how old it is when the service can't be reached.

#### Scenario: Cold start offline
- **WHEN** the app starts with no network
- **THEN** saved content and all apps are usable, with its age shown

#### Scenario: Service returns
- **WHEN** the service becomes reachable again
- **THEN** the screen catches up by itself, without losing the owner's place

### Requirement: The owner is never stuck
After repeated crashes the app SHALL open a plain app list that does not depend on saved content or the service.

#### Scenario: Crash loop
- **WHEN** the main screen crashes three times within a minute
- **THEN** safe mode opens and any app can be started

#### Scenario: Damaged saved content
- **WHEN** the local database can't be read
- **THEN** it is set aside, the app starts, and it fetches again

### Requirement: Layouts fit any size
Every screen SHALL work from 360 to 1000 dp wide, at font scales from 0.85 to 2.0, in light and dark, with touch targets of 44 dp or more.

#### Scenario: Large text
- **WHEN** font scale is 2.0 on the cover screen
- **THEN** nothing is cut off and every action can be reached

#### Scenario: Resized while in use
- **WHEN** the window changes size
- **THEN** scroll position, typed text and open cards are kept

### Requirement: Missing connections are honest
A screen whose source is not connected SHALL say so and offer to connect it, and SHALL NOT show sample content.

#### Scenario: Nothing connected
- **WHEN** the app is new and unpaired
- **THEN** Main works as a home screen and offers one button to connect Pi
