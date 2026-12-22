# Proposal: House and widgets

Build step 6.

## Why

Lights and locks are the things a home screen is touched for most. They should respond at once, work with the Mac off, and be safe.

## What Changes

- Connect the phone straight to Home Assistant.
- Add House, OpenHouse with the floor plan and the evening ahead, and a widget page.
- Host ordinary Android widgets, including Claude's.
- Give Pi one general house action and one general action for connected MCP tools, each with levels.

## Capabilities

### New Capabilities

- `house`: Defines control of the house from the phone and by Pi.
- `widgets`: Defines widgets on the home screen.
- `general-actions`: Defines actions for the house and connected tools that need no new code.

### Modified Capabilities

None.

## Impact

**Code:** `app/` House and widgets; `service/` general actions. **Needs from the owner:** a Home Assistant token for the phone and one for the service, and the room layout.

**Out of scope:** Changing the Home Assistant setup, cameras beyond still pictures, creating automations without showing them first.
