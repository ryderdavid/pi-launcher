# Design: Add a connection

## Context

- `connections.json` may hold `servers` (name, address, name of a key). They are read once at the start (`service.ts`). `Connected` lists their tools, gives Pi none until the owner ticks it, holds back one that changed, and has every tool that isn't marked as reading go through `tool.use`, which asks.
- `Mcp` sends a key only as `Authorization: Bearer`. Astrospheric's MCP server (looked at on 23 December 2026) answers without a key and wants it in a header called `APIKey`. Its API wants it inside the body, and reads with POST.
- `pi-launcher key` only knows the built-in services.
- `Scripts` has standing ones with a sentence about each. Only tiles read them.
- Roles, ticks and undo are in `Access` and `Changes`, and a connected server already is a row on Tools.

## Decisions

### C1. One list
A table `connections`: name, kind (`mcp` or `api`), address, about, how the key goes along, and for an API how it is tested and whether its POST only reads. Servers from `connections.json` still work and are shown as set up on the Mac. A change counts at once, without a restart, because `Connected` gets its servers from the list instead of a fixed map.

### C2. Paste an address
The Mac says hello to it as to an MCP server. If it answers as one, the page shows its name and tools. If not, it is an API, and the owner says in a sentence what it is for. Nothing is saved before the test has shown something, unless the owner saves it anyway because it is off at the moment.

### C2b. Servers that don't say what only reads
Astrospheric's eight tools carry no mark at all (looked at on 23 December 2026), though all of them only look things up. Today such a tool counts as changing something, so Pi would ask before every forecast, and no tile could use it. That stays so until the owner says otherwise, for all unmarked tools at once or one by one. A tool that the server itself marks as changing something can't be set to only reading. The owner's word is kept with the tool's shape, so it falls away when the tool changes.

### C3. Keys go to the Mac and stay there
The phone sends a key once, over its private line, and keeps no copy. It goes into the keys file under the connection's own name. No route gives it back, no log or model sees it, and a Pi process doesn't get it. It is sent only to the address it was given for: another host, or a redirect, never gets it. A changed address asks for the key again.

It can go as a bearer, in a header, in the address or in the body. The Mac tries the usual one first, and the page offers the others when it is refused.

`https` anywhere, plain `http` only inside the home network or Tailscale.

No fingerprint for adding: a new connection does nothing until its tools are ticked, and what changes something still asks.

### C4. Sign-in in the browser
For MCP servers that ask for it: OAuth with PKCE as the MCP specification describes, with the service registering itself where the server allows that. The browser on the phone opens the sign-in page and comes back to the app, which hands the code to the Mac. Tokens are kept and renewed there. When renewing fails, Engine says so with one button.

### C5. What Pi can do with an API
`read_api` reads, `api.call` changes. GET reads. POST reads only when the owner said so for this connection. Everything else is proposed and asks, like `tool.use`, and says "can't tell" when the line drops partway. Pi gives a path and values; the address and key are added by the service, so Pi can't aim it anywhere else.

### C5b. Pi knows what is connected
Seen with a real model: asked whether a park is open, Desk passed the question to Scout, which searched the web, although a connection knew it. It has to call `find_tools` to learn what there is, and had no reason to. So each role is told in one line what is connected for it: an API's sentence, a server's ticked tools. The same question was then answered from the connection.

### C5c. Nothing is on for nobody
A new connection is on for no role. The first time something of it is switched on, Desk gets it, in the same change, because otherwise it would do nothing. The owner sees the tick.

### C6. Standing scripts in a conversation
`read_feed` gives Pi what a standing script last printed, running it first when it is due. Pictures are left out. They are one row on Tools, "From your Mac", and off for each role until ticked. Scout can't have them, like other things of the owner's own.

### C7. Tiles read through the Mac
`source x = pi.from("Name", "path or tool", {values}) every 1h json`. The service does the asking, keeps the last answer with its time, and asks again only while a tile is looked at. Only reading is possible, and only MCP tools the owner ticked. With the Mac away the tile shows what it had, with its age.

What a connection answers counts as somebody else's words, as with chats: a new script after it waits for one tap, and a tile that would send it on to another server asks once.

What counts as handing on: an answer put into the address of another server, or into another connection. Not: going back to the same connection, such as with an id from its list, and opening a picture whose address the answer gave whole. Whoever wrote that address knew nothing else of the owner's when they did, and asking at every picture would teach the owner to say yes without reading.

A tile may read what is switched on, whichever role has it: roles are about Pi, and a tile is the owner's. The service keeps the last answer to each question in memory, so several tiles and phones share it and a service that counts its calls is asked once in its time.

### C8. Removing
Its ticks, answers and tiles' access end at once. Undo brings it back for as long as undo is offered, and after that the key is deleted. A tile that read from it says that it isn't connected.

## Tried on the emulator

23 December 2026, by touch at the size of the owner's phone, with real services. Astrospheric's MCP server without a key: 8 tools, the header `APIKey` suggested, used by Pi at once, and Pi said that the key is missing. The national parks API with a wrong key, then its public test key in a header of its own: added, asked by Pi, removed and undone. Asked for "Zion today: a photo, whether it is open, and what is closed", Claude Sonnet 5.6 made the tile from the connection in 2 drafts, 23 seconds and $0.07. Kept, then the connection removed: the tile kept its last answer, and the launcher said under it that something isn't connected. After undo it was as before.

Desk answered "Is my scope imaging?" from a standing script with real data. An answer about the moon was a day off, which was a fault of that script, now corrected. MCP tools that answer in plain words lost their answer on the way to Pi; that is corrected too.

A letter was lost while typing where the address field turned from one line into several, and a wrong address counted as an API. Both are corrected.

## Risks

- Sign-in differs from server to server. It is tried with two real ones the owner uses, and the page says plainly when a server can't be connected.
- The owner can be wrong about an unmarked tool. Its name and description stand next to the choice, and Remove or Off ends it.
- A server decides itself which of its tools "only read". A wrong mark could change something without a question. That is so today; the page shows the mark next to each tool before it is ticked.
- A key typed on the phone passes through its keyboard. The Mac command stays as the other way.
