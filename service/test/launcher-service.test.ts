import assert from "node:assert/strict";
import { spawnSync } from "node:child_process";
import { chmodSync, writeFileSync } from "node:fs";
import { homedir } from "node:os";
import { join } from "node:path";
import { after, before, describe, test } from "node:test";
import { outbox, propose, TOKEN, World } from "./world.ts";

describe("launcher-service", () => {
  let world: World;
  before(async () => void (world = await World.create()));
  after(() => world.close());

  const main = (config: string) => spawnSync(process.execPath, [new URL("../src/main.ts", import.meta.url).pathname, "serve"], { env: { PATH: process.env.PATH, HOME: homedir(), PI_LAUNCHER_CONFIG: config }, encoding: "utf8", timeout: 10_000 });
  const write = (name: string, body: object, mode: number) => {
    const file = join(world.sandbox.root, name);
    writeFileSync(file, JSON.stringify(body), { mode });
    chmodSync(file, mode); // Whatever the shell's own mask is.
    return file;
  };

  test("Missing or wrong token", async () => {
    await world.ask({ tools: [propose([outbox("secret plan")])] });
    for (const token of [null, "wrong", `${TOKEN}x`]) {
      const answer = await world.raw("GET", "/v1/approvals", undefined, token);
      assert.equal(answer.status, 401);
      assert.deepEqual(Object.keys(answer.body), ["code", "message"]);
      assert.ok(!JSON.stringify(answer.body).includes("secret"));
    }
    assert.deepEqual((await world.raw("GET", "/health", undefined, null)).body, { ok: true });
  });

  test("Token file open to others", () => {
    const file = write("open.json", { token: TOKEN }, 0o644);
    const result = main(file);
    assert.equal(result.status, 1);
    assert.match(result.stderr, /open\.json can be read by other users/);
  });

  test("Path inside the Studio agent folder", () => {
    for (const agentDir of [join(homedir(), ".pi", "agent"), join(homedir(), ".pi", "agent", "launcher")]) {
      const file = write("studio.json", { ...world.service.core.config, agentDir }, 0o600);
      const result = main(file);
      assert.equal(result.status, 1);
      assert.match(result.stderr, /belongs to Pi Studio/);
    }
  });

  test("Raw host command", async () => {
    const { id } = await world.call("POST", "/v1/jobs", { title: "T", role: "desk", prompt: "p" });
    const asked = world.model.asked.length;
    const command = { t: "catalog.setTools", tools: ["bash"] };
    for (const path of ["/v1/jobs", `/v1/jobs/${id}/run`, "/v1/sessions", "/rpc", "/run/tool"]) {
      const { status } = await world.raw("POST", path, command);
      assert.ok([400, 401, 404].includes(status), `${path}: ${status}`);
    }
    assert.equal((await world.call("GET", `/v1/jobs/${id}`)).runs.length, 0);
    assert.equal(world.model.asked.length, asked);
  });

  test("Job with a private prompt", async () => {
    const marker = "MARKER-7f3a";
    const card = await world.ask({ text: `${marker} said`, tools: [propose([outbox(`${marker} args`)], { why: marker, next: marker })] }, `${marker} prompt`);
    world.model.script(`${marker} again`);
    const { body } = await world.approve(card, { note: `${marker} note` });
    await world.ended(body.followUp);
    assert.deepEqual(world.outbox(), [`${marker} args`]);
    assert.ok(world.log.length > 5);
    assert.ok(!world.log.join("").includes(marker), "the marker is in the logs");
    assert.ok(!world.log.join("").includes(TOKEN));
  });
});
