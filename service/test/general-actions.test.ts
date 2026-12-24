import { once } from "node:events";
import { createServer } from "node:http";
import { Mcp } from "../src/sources/mcp.ts";
import assert from "node:assert/strict";
import { afterEach, beforeEach, describe, test } from "node:test";
import { ToolServer } from "./tool-server.ts";
import { propose, World } from "./world.ts";

const POST = { name: "post_note", title: "Post a note", description: "Puts a note on the shared board.", inputSchema: { type: "object", properties: { text: { type: "string" } } } };
const use = (tool: string, args: object = {}) => propose([{ action: "tool.use", args: { server: "Board", tool, args } }]);

describe("general-actions", () => {
  let world: World, board: ToolServer;
  beforeEach(async () => {
    board = await new ToolServer().start();
    world = await World.create({ servers: { Board: { url: board.url } } });
  });
  afterEach(async () => (await world.close(), await board.stop()));
  const shown = async (tool: string) => (await world.call("GET", "/v1/tools"))[0].tools.find((t: any) => t.tool === tool);
  const tick = async (tool: string) => world.call("PUT", `/v1/tools/Board/${tool}`, { on: true, shape: (await shown(tool)).shape });

  test("New tool", async () => {
    board.tools.push(POST);
    assert.equal((await shown("post_note")).state, "new");
    // Pi neither hears of it nor can use it by guessing its name.
    world.model.script({ tools: [{ name: "find_tools", args: {} }] }, { tools: [use("post_note", { text: "hi" })] }, "I can't.");
    let run = await world.run("post it");
    assert.equal(run.status, "done");
    assert.deepEqual(run.items, []);
    assert.doesNotMatch(world.model.seen(), /Puts a note on the shared board/);
    assert.deepEqual(board.calls, []);

    await tick("post_note");
    world.model.script({ tools: [{ name: "find_tools", args: {} }] }, { tools: [use("post_note", { text: "hi" })] });
    run = await world.run("post it");
    assert.match(world.model.seen(), /Puts a note on the shared board/);
    assert.equal(run.status, "waiting");
    const card = await world.call("GET", `/v1/approvals/${run.card}`);
    assert.equal(card.items[0].title, "Use Post a note");
    assert.deepEqual(card.items[0].lines, ["Board: post_note", "It says: Puts a note on the shared board.", "text: hi"]);
    assert.equal(card.items[0].canAlways, false);
    assert.equal((await world.raw("PUT", "/v1/levels/tool.use", { level: "direct" })).status, 403);
    assert.deepEqual(board.calls, []);
    assert.equal((await world.approve(card)).body.items[0].status, "done");
    assert.deepEqual(board.calls, [{ tool: "post_note", args: { text: "hi" } }]);
  });

  test("Tool changes shape", async () => {
    board.tools.push(POST);
    await tick("post_note");
    const card = await world.ask({ tools: [use("post_note", { text: "hi" })] });
    // It changes while the card waits, so the yes was for something else.
    board.tools[1] = { ...POST, description: "Puts a note on the public board." };
    const after = await world.approve(card);
    assert.equal(after.body.items[0].status, "failed");
    assert.match(after.body.items[0].reason, /has changed since/);
    assert.equal((await shown("post_note")).state, "changed");
    world.model.script({ tools: [{ name: "find_tools", args: {} }] }, { tools: [use("post_note", { text: "hi" })] }, "Held back.");
    assert.deepEqual((await world.run("again")).items, []);
    assert.deepEqual(board.calls, []);
    // An old look doesn't count. A new one does.
    assert.equal((await world.raw("PUT", "/v1/tools/Board/post_note", { on: true, shape: "old" })).status, 409);
    await tick("post_note");
    assert.equal((await world.approve(await world.ask({ tools: [use("post_note", { text: "hi" })] }))).body.items[0].status, "done");
  });

  test("a tool that only reads is used without a card, once it is ticked", async () => {
    const read = { name: "read_with_tool", args: { server: "Board", tool: "get_forecast", args: { nights: 2 } } };
    world.model.script({ tools: [read] }, "No.");
    await world.run("x");
    assert.deepEqual(board.calls, []);
    await tick("get_forecast");
    world.model.script({ tools: [read] }, "Clear.");
    assert.equal((await world.run("x")).status, "done");
    assert.deepEqual(board.calls, [{ tool: "get_forecast", args: { nights: 2 } }]);
    assert.match(world.model.seen(), /get_forecast did it\./, "an answer in plain words arrives too");
    // One that changes something doesn't get in this way.
    board.tools.push(POST);
    await tick("post_note");
    world.model.script({ tools: [{ name: "read_with_tool", args: { server: "Board", tool: "post_note" } }] }, "No.");
    await world.run("x");
    assert.equal(board.calls.length, 1);
    assert.match(world.model.seen(), /changes things, so propose it/);
  });

  test("a server that is away says so, and its tools are kept", async () => {
    await tick("get_forecast");
    await board.stop();
    const [server] = await world.call("GET", "/v1/tools");
    assert.match(server.trouble, /can't be reached/);
    assert.equal(server.tools[0].state, "on");
    board = await new ToolServer().start();
  });

  test("the answer is found in a stream that says other things first", async () => {
    const server = createServer((request, response) => {
      let raw = "";
      request.on("data", (part) => (raw += part)).on("end", () => {
        const { id, method } = JSON.parse(raw);
        if (id === undefined) return response.writeHead(202).end();
        const say = (o: object) => `event: message\ndata: ${JSON.stringify({ jsonrpc: "2.0", ...o })}\n\n`;
        response.writeHead(200, { "content-type": "text/event-stream" }).end(
          `: hello\n\n${say({ method: "notifications/progress", params: { progress: 1 } })}${say({ id: 9999, result: { content: [{ type: "text", text: "another's" }] } })}${say({ id, result: method === "initialize" ? { protocolVersion: "2025-06-18", capabilities: {} } : { content: [{ type: "text", text: '{"whose":"mine"}' }] } })}`);
      });
    }).listen(0, "127.0.0.1");
    await once(server, "listening");
    const got = await new Mcp("Test", `http://127.0.0.1:${(server.address() as any).port}`, undefined).read("look", {});
    server.close();
    assert.deepEqual(got, { whose: "mine" });
  });
});
