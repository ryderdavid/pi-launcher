# Design: Control screens and Grow

## Decisions

### D1. Plain words, real settings
Each control maps to one setting of the service. "Tell Pi something about this job" returns the change as a before and after, applied with undo.

### D2. Three words for levels
Look only, Ask first, Trust it. "Trust it" is offered only where the action's minimum allows. The Job screen's "Buy it" is left out, because spending always asks.

### D3. An ability is a recipe, not code
Grow makes a skill text, a schedule, a list of tools and a block. It can use only tools and actions that already exist. A dry run shows what it would have proposed and does nothing.

### D4. Skills written by others
A skill that the owner did not write is off until it has been opened. Skills are kept in the service's own folder, never in `~/.pi`.

### D5. Job times
Adds clock times, weekdays, quiet hours and events (a delivery mail, sunset) to step 1's schedules, in the phone's time zone, right across a clock change.
