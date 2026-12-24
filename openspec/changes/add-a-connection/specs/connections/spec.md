# Spec Delta

## ADDED Requirements

### Requirement: A connection is added by its address
The owner SHALL be able to add an MCP server or an API from the phone, and SHALL see that it works before it is saved. It SHALL be usable without a restart.

#### Scenario: Add an MCP server
- **WHEN** the owner pastes the address of an MCP server
- **THEN** its name and tools are shown, with those that change something marked, and none is on yet

#### Scenario: Tools without a mark
- **WHEN** a server doesn't say whether its tools change anything
- **THEN** they count as changing something, until the owner says that they only look things up

#### Scenario: Marked tool that changes later
- **WHEN** a tool the owner called reading is changed by its server
- **THEN** it is held back until the owner looks again

#### Scenario: Add an API
- **WHEN** the address isn't an MCP server
- **THEN** the owner says what it is for, tries one path, and sees a piece of the answer

#### Scenario: Address that doesn't answer
- **WHEN** nothing answers at the address
- **THEN** the page says so, keeps what was typed, and offers to save it anyway

#### Scenario: Plain http outside
- **WHEN** the address is plain http and outside the home network and Tailscale
- **THEN** it isn't added, and the page says why

### Requirement: Keys stay on the Mac
A key SHALL be kept only on the Mac and SHALL be sent only to the address it was given for. No screen, route, log, tile or model SHALL ever show it.

#### Scenario: Key typed on the phone
- **WHEN** the owner types a key and saves
- **THEN** the Mac has it, the phone keeps none, and only the name can be read back

#### Scenario: Key in another place
- **WHEN** a service wants its key in a header of its own, in the address or in the body
- **THEN** the owner can choose that, and the test shows whether it is accepted

#### Scenario: Redirect to another host
- **WHEN** a connection answers with a redirect to another host
- **THEN** it isn't followed, and the key isn't sent there

### Requirement: Sign-in in the browser
The owner SHALL be able to connect an MCP server that needs a sign-in. The service SHALL renew it by itself.

#### Scenario: Sign in
- **WHEN** a server asks for a sign-in
- **THEN** the phone's browser opens its page, and afterwards the app shows the server's tools

#### Scenario: Sign-in that ran out
- **WHEN** a sign-in can't be renewed
- **THEN** the connection is named under Engine, with one button to sign in again

### Requirement: Pi uses an API within its ticks
Pi SHALL be able to read from an API that the owner ticked for its role. What changes something SHALL be proposed first.

#### Scenario: Read from an API
- **WHEN** the owner asks something that a ticked API knows
- **THEN** Pi reads it and names it as the source

#### Scenario: Change through an API
- **WHEN** Pi wants to send something that isn't marked as reading
- **THEN** the owner sees the address, the path and the values, and decides

#### Scenario: Aim elsewhere
- **WHEN** Pi gives a path that leads to another host
- **THEN** nothing is sent

### Requirement: Standing scripts in a conversation
Pi SHALL be able to read the owner's standing scripts when the owner ticked them for its role.

#### Scenario: Ask about a feed
- **WHEN** the owner asks Pi about something a standing script tells
- **THEN** Pi answers from what it prints and says how old that is

### Requirement: A connection can be removed
Removing SHALL end all use at once and SHALL have undo. The key SHALL be deleted once undo is over.

#### Scenario: Remove a connection
- **WHEN** the owner removes a connection and doesn't undo it
- **THEN** Pi and tiles can't use it any more, and its key is gone from the Mac
