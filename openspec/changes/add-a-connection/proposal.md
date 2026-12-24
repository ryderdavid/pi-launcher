# Proposal: Add a connection

## Why

The owner asked on 23 December 2026 whether MCP servers and APIs can be added. They can, but only by editing two files on the Mac and restarting the service. What is connected also reaches only half of the launcher: tiles can't use an MCP server, and Pi can't read the owner's standing scripts in a conversation, so "Is my scope imaging?" can't be answered from a feed that already knows. The owner asked for this page to be planned.

## What Changes

- A page in the app, under Tools, to add, test, change and remove a connection: an MCP server or an API. The owner pastes an address, and the Mac finds out what it is.
- Keys are typed on the phone or on the Mac, and kept only on the Mac.
- Tiles can read from a connection, with the key staying on the Mac.
- Pi can use APIs and the owner's standing scripts in a conversation, by the same ticks as everything else.

## Capabilities

### New Capabilities

- `connections`: Defines how the owner adds MCP servers and APIs, where keys stay, and what Pi may do with them.

### Modified Capabilities

- `control`: Tools gets a way to add and remove connections, and lists standing scripts.
- `tiles`: Adds a source that reads from a connection.
- `tile-making`: Pi knows the connections it may read, and what they answer counts as somebody else's words.

## Impact

**Service:** one table, the MCP client's ways to sign in, a small client for APIs, two tools and one action for Pi, one route for tiles. No new port or background item. **App:** two pages, one tile source.

**What a model gets to see:** what a ticked connection answers, when Pi uses it or makes a tile about it. Never a key.

**Out of scope:** signing in to servers in the browser (the owner skipped it on 24 December 2026), MCP servers that run as a program on the Mac, a catalogue of servers, changing something through a connection by tapping a tile, prompts and resources of MCP servers, webhooks, and sharing connections with Pi Studio.
