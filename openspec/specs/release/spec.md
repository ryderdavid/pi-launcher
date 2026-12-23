# release Specification

## Purpose

Defines what the owner receives: one app to install, with a way to update and a way back.

## Requirements

### Requirement: One file to install
The release SHALL be one signed APK that installs over the last one, with its checksum, version and tag.

#### Scenario: Fresh install
- **WHEN** the APK is installed on a clean emulator
- **THEN** it opens, can be made the home app, and works with nothing connected

#### Scenario: Update
- **WHEN** a newer APK is installed over it
- **THEN** settings, pairing and saved content are kept

#### Scenario: Way back
- **WHEN** the owner chooses another home app or uninstalls
- **THEN** the phone is as it was

### Requirement: The report is honest
`docs/RELEASE-REPORT.md` SHALL list what works, what was tested where, what was not tested, and what needs the owner.

#### Scenario: Unfinished feature
- **WHEN** a feature isn't complete
- **THEN** it is named in the report and hidden or clearly marked in the app
