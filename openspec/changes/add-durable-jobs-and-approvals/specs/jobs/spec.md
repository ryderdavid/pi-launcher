# Spec Delta

## Purpose

Defines stored jobs, when they run, what limits them, and what happens after a restart.

## ADDED Requirements

### Requirement: Jobs run with no client attached
The service SHALL store a job's role, prompt, schedule and limits, and SHALL run it at its time with no client connected. A job SHALL be scheduled once at a time, every N minutes, or only on request.

#### Scenario: Due job
- **WHEN** a job's time arrives and no client is connected
- **THEN** the job runs in a new Pi process and its result is stored

#### Scenario: Run now
- **WHEN** a client asks for a job to run
- **THEN** it is queued and the answer holds the run's id

### Requirement: One job at a time, one process each
The service SHALL run at most one job at a time and SHALL start a new process and conversation for each run. The process SHALL be gone when the run ends.

#### Scenario: Two due jobs
- **WHEN** two jobs are due together
- **THEN** the second starts after the first run's process has exited, and sees nothing of the first conversation

### Requirement: Missed times collapse into one run
When several times of a job passed while the service or the Mac was not running, the service SHALL run it once and then return to its schedule.

#### Scenario: Asleep overnight
- **WHEN** an hourly job missed eight times and the service starts
- **THEN** it runs once, and its next time is in the future

### Requirement: Runaways are stopped
The service SHALL enforce a daily spending cap over all jobs, and a time limit and turn limit per run. It SHALL stop the process when a limit is reached and record which one.

#### Scenario: Cap reached
- **WHEN** today's recorded spending has reached the cap
- **THEN** no new run starts, and waiting jobs show the cap as the reason

#### Scenario: Cap crossed during a run
- **WHEN** a message takes today's spending over the cap
- **THEN** the run is stopped and marked as stopped by the cap

#### Scenario: Stuck run
- **WHEN** a run passes its time limit
- **THEN** its process is stopped, the run is marked timed out, and the next job can start

### Requirement: Restarts are honest
At start-up the service SHALL mark runs that were under way as interrupted. It SHALL run a job again by itself only when the job is marked repeatable, and at most once per interruption.

#### Scenario: Killed during a repeatable job
- **WHEN** the service is killed during a repeatable job and starts again
- **THEN** the old run is marked interrupted and one new run is queued

#### Scenario: Killed during any other job
- **WHEN** the service is killed during a job not marked repeatable
- **THEN** the run is marked interrupted and nothing is queued
