// The design rests on these facts about Pi 1.10.0. If one fails after an update, stop and rethink.
import assert from "node:assert/strict";
import { spawn } from "node:child_process";
import { readFileSync } from "node:fs";
import { createServer } from "node:http";
import type { AddressInfo } from "node:net";
import { homedir } from "node:os";
import { join } from "node:path";
import { createInterface } from "node:readline";
import { after, before, test } from "node:test";
import { type FromPi, type Open, PROPOSE, type ToolAnswer } from "../src/pi/protocol.ts";
import { ModelServer } from "./model-server.ts";
import { createSandbox, type Sandbox } from "./sandbox.ts";

let model: ModelServer;
let sandbox: Sandbox;
let answers: (path: string, body: any) => ToolAnswer = () => ({ text: "ok" });
const service = createServer(async (request, response) => {
  let raw = "";
  for await (const chunk of request) raw += chunk;
  response.setHeader("content-type", "application/json");
  response.end(JSON.stringify(answers(request.url!, JSON.parse(raw))));
});
before(async () => {
  model = await new ModelServer().start();
  sandbox = createSandbox();
  await new Promise<void>((done) => service.listen(0, "127.0.0.1", done));
});
after(async () => {
  await model.stop();
  service.close();
  sandbox.cleanup();
});

const tool = (name: string) => ({ name, description: name, parameters: { type: "object", properties: { items: { type: "array", items: { type: "object" } } } } });

/** Runs one real Pi process to its end and returns everything it said. */
async function pi(prompt: string, sessionFile: string | null = null): Promise<FromPi[]> {
  const child = spawn(process.execPath, [new URL("../src/pi/process.ts", import.meta.url).pathname], { stdio: ["pipe", "pipe", "inherit"], env: { PATH: process.env.PATH } });
  const events: FromPi[] = [];
  const open: Open = {
    t: "open", cwd: sandbox.root, agentDir: sandbox.agent, sessionDir: join(sandbox.data, "sessions"), sessionFile, system: "You are a test.",
    tools: [tool(PROPOSE), tool("look")], thinking: "off", keys: { openrouter: "test" }, service: `http://127.0.0.1:${(service.address() as AddressInfo).port}`,
    models: [{ provider: "openrouter", id: "test/model-1", api: "openai-completions", baseUrl: model.url, free: false, contextWindow: 100_000, maxTokens: 1000, reasoning: false, input: ["text"], routing: { require_parameters: true } }],
  };
  child.stdin.write(`${JSON.stringify(open)}\n`);
  for await (const line of createInterface({ input: child.stdout })) {
    const event = JSON.parse(line) as FromPi;
    events.push(event);
    if (event.t === "opened") child.stdin.write(`${JSON.stringify({ t: "go", prompt, runKey: "k", stay: false })}\n`);
    if (event.t === "open_failed") child.kill();
  }
  return events;
}
const find = <T extends FromPi["t"]>(events: FromPi[], t: T) => events.find((e) => e.t === t) as Extract<FromPi, { t: T }> | undefined;

test("the pinned SDK is the one installed", () => {
  const root = new URL("..", import.meta.url).pathname;
  const pinned = JSON.parse(readFileSync(join(root, "package.json"), "utf8")).dependencies["@earendil-works/pi-coding-agent"];
  const installed = JSON.parse(readFileSync(join(root, "node_modules/@earendil-works/pi-coding-agent/package.json"), "utf8")).version;
  assert.equal(pinned, "1.10.0");
  assert.equal(installed, pinned);
});

test("tests refuse any path inside ~/.pi", () => {
  assert.throws(() => createSandbox(join(homedir(), ".pi", "agent", "x")), /Pi Studio/);
});

test("a Pi process runs with our folders and only our tools, and reports cost and host", async () => {
  model.script({ text: "Hello there.", cost: 0.0123, host: "Host A" });
  const events = await pi("hi");
  const opened = find(events, "opened")!;
  assert.deepEqual(opened.active.toSorted(), ["look", PROPOSE]);
  assert.deepEqual(opened.callable.toSorted(), ["look", PROPOSE]);
  const said = find(events, "message")!;
  assert.equal(said.text, "Hello there.");
  assert.equal(said.cost, 0.0123);
  assert.equal(said.host, "Host A");
  assert.equal(find(events, "end")!.outcome, "done");
  const { body } = model.asked.at(-1)!;
  assert.deepEqual(body.provider, { require_parameters: true });
  assert.deepEqual(body.tools.map((t: any) => t.function.name).toSorted(), ["look", PROPOSE]);
});

test("asking ends the run after its other calls finish, and the conversation reopens in a new process", async () => {
  const calls: string[] = [];
  answers = (path, body) => {
    calls.push(path);
    return path.endsWith("propose") ? { text: "Waiting for the owner.", asked: true } : { text: `looked ${body.name}` };
  };
  // A normal result in the same message means "terminate" alone would not end the run.
  model.script({ text: "One moment.", tools: [{ name: PROPOSE, args: { items: [] } }, { name: "look", args: {} }] });
  const before = model.asked.length;
  const first = await pi("please ask");
  assert.equal(find(first, "end")!.outcome, "asked");
  assert.deepEqual(calls.toSorted(), ["/run/propose", "/run/tool"]);
  assert.ok(model.asked.length - before <= 2, "at most one more request may start before the stop");

  const file = find(first, "opened")!.sessionFile!;
  model.script("Carrying on.");
  const second = await pi("the owner said yes", file);
  assert.equal(find(second, "end")!.outcome, "done");
  const sent = JSON.stringify(model.asked.at(-1)!.body.messages);
  for (const part of ["please ask", "Waiting for the owner.", "looked look", "the owner said yes"]) assert.ok(sent.includes(part), part);
});

test("a damaged conversation file is reported, not silently replaced", async () => {
  const events = await pi("hello", join(sandbox.data, "sessions", "missing.jsonl"));
  assert.equal(find(events, "open_failed")?.reason, "session");
});
