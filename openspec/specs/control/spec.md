# control Specification

## Purpose

Defines how the owner sees and changes what Pi does.

## Requirements

### Requirement: Every job can be seen and changed
The owner SHALL be able to see all jobs over the day and pause, change, run or remove each one. Removing SHALL have undo.

#### Scenario: Pause all
- **WHEN** the owner pauses everything
- **THEN** no job starts, and it is clear how to resume

#### Scenario: Change in words
- **WHEN** the owner writes "weekends too"
- **THEN** the change is shown in plain words and applied with undo

#### Scenario: Clock change
- **WHEN** the clocks change overnight
- **THEN** a 7 am job runs once at 7 am

#### Scenario: Event job
- **WHEN** a matching mail arrives
- **THEN** the job runs once for it

### Requirement: Access is clear
The owner SHALL be able to see and change which role has which tool, and each tool's level, within its minimum.

#### Scenario: Set every tool at once
- **WHEN** the owner picks Trust it for a whole server
- **THEN** locks and other fixed minimums stay as they are and are marked

#### Scenario: Role loses a tool
- **WHEN** a tool is unticked during a run
- **THEN** the next run doesn't have it

### Requirement: Cost and health are visible
Engine SHALL show whether the service, the model and each connection work, and today's spending against the cap. For each kind of work it SHALL name the model and where it runs, read from config.

#### Scenario: Connection broken
- **WHEN** a sign-in has expired
- **THEN** it is named, with one button to fix it

#### Scenario: Keys stay hidden
- **WHEN** any screen or API shows keys
- **THEN** only the name and the last use are shown
