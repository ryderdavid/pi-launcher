# jobs Specification

## Purpose

Defines stored jobs, when they run, what limits them, and what happens after a restart.

## Requirements

### Requirement: Jobs run with no client attached
The service SHALL store a job's role, prompt, schedule and limits, and SHALL run it at its time with no client connected. A job SHALL be scheduled once at a time, every N minutes, or only on request.

#### Scenario: Due job
- **WHEN** a job's time arrives and no client is connected
- **THEN** the job runs in a new Pi process and its result is stored

#### Scenario: Run now
- **WHEN** a client asks for a job to run
- **THEN** it is queued and the answer holds the run's id

#### Scenario: Same tap sent twice
- **WHEN** a client asks again with the same tap id because the first answer was lost
- **THEN** it gets the first run, and no second run starts

### Requirement: The owner does not wait behind scheduled jobs
The service SHALL run at most two jobs at a time by default, and SHALL keep one place for runs the owner started and for follow-ups. A run the owner started SHALL be started at once when that place is free, not at the next clock check.

#### Scenario: Two due jobs
- **WHEN** two scheduled jobs are due together
- **THEN** the second starts after the first run's process has exited

#### Scenario: Owner asks during a long job
- **WHEN** a scheduled job is running and the owner starts another
- **THEN** the owner's run starts without waiting for the scheduled one

### Requirement: One process for each run
The service SHALL start a new process for each run, and it SHALL be gone when the run ends. A run SHALL start a new conversation, except that a follow-up or a continued run SHALL reopen the conversation it belongs to.

#### Scenario: Separate conversations
- **WHEN** two different jobs run one after the other
- **THEN** the second sees nothing of the first conversation

### Requirement: Missed times collapse into one run
When several times of a job passed while the service or the Mac was not running, the service SHALL run it once and then return to its schedule.

#### Scenario: Asleep overnight
- **WHEN** an hourly job missed eight times and the service starts
- **THEN** it runs once, and its next time is in the future

### Requirement: Runaways are stopped
The service SHALL enforce a daily spending cap over all jobs, and a time limit and turn limit per run. Each job MAY set its own time and turn limits, up to a ceiling in config. The service SHALL stop the process when a limit is reached and record which one.

#### Scenario: Cap reached
- **WHEN** today's recorded spending has reached the cap
- **THEN** no new run starts, and waiting jobs show the cap as the reason

#### Scenario: Cap crossed during a run
- **WHEN** a message takes today's spending over the cap
- **THEN** the run is stopped and marked as stopped by the cap

#### Scenario: Stuck run
- **WHEN** a run passes its time limit
- **THEN** its process is stopped, the run is marked timed out, and the next job can start

#### Scenario: Long job
- **WHEN** a job with its own 60 minute limit passes the 10 minute default
- **THEN** it keeps running

### Requirement: A stopped run can be continued
The owner SHALL be able to continue a run that was timed out, interrupted or stopped by the cap. It SHALL carry on in the same conversation with fresh time and turn limits, and SHALL NOT pass the daily cap.

#### Scenario: Continue after the time limit
- **WHEN** the owner continues a run that was timed out
- **THEN** a new run reopens the same conversation and carries on

#### Scenario: Cut off before Pi heard
- **WHEN** a run was cut off before its message was saved in the conversation, and the owner continues it
- **THEN** Pi is told that message, not only to carry on

### Requirement: Restarts are honest
At start-up the service SHALL mark runs that were under way as interrupted. It SHALL run a job again by itself only when the job is marked repeatable, and at most once per interruption.

#### Scenario: Killed during a repeatable job
- **WHEN** the service is killed during a repeatable job and starts again
- **THEN** the old run is marked interrupted and one new run is queued

#### Scenario: Killed during any other job
- **WHEN** the service is killed during a job not marked repeatable
- **THEN** the run is marked interrupted and nothing is queued
