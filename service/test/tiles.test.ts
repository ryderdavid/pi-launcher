import assert from "node:assert/strict";
import { existsSync, readFileSync, statSync } from "node:fs";
import { join } from "node:path";
import { setTimeout as sleep } from "node:timers/promises";
import { afterEach, beforeEach, describe, test } from "node:test";
import { ToolServer } from "./tool-server.ts";
import { until, World } from "./world.ts";

const alive = (pid: number) => { try { process.kill(pid, 0); return true; } catch { return false; } };

describe("tiles", () => {
  let world: World;
  beforeEach(async () => (world = await World.create({}, { scriptMs: 1500 })));
  afterEach(() => world.close());
  const look = (name: string, more = "") => world.call("GET", `/v1/scripts/${name}?look=true${more}`);
  const file = (name: string) => join(world.sandbox.data, name);
  const runs = () => (existsSync(file("count")) ? readFileSync(file("count"), "utf8").length : 0);
  const counting = (rest: string) => `#!/bin/sh\nprintf x >> '${file("count")}'\n${rest}`;

  test("A script feeds a tile", async () => {
    world.service.scripts.put({ name: "sessions", every: 60, text: counting(`echo '{"open": '$(wc -c < '${file("count")}')'}'`) });
    const first = await look("sessions");
    assert.deepEqual([JSON.parse(first.text), first.problem, first.every], [{ open: 1 }, null, 60]);
    assert.ok(Math.abs(first.at - world.now() / 1000) < 5, "with its time, in seconds");
    assert.deepEqual(await look("sessions"), first, "not again before its time");
    world.pass(61_000);
    assert.equal(JSON.parse((await look("sessions")).text).open, 2);
    assert.equal(JSON.parse((await look("sessions", "&now=true")).text).open, 3, "or when the owner asks");
    // It runs as the owner, from their home, in any language, and none of the service's keys are in reach.
    world.service.scripts.put({ name: "who", every: 60, text: "#!/usr/bin/env python3\nimport os, json\nprint(json.dumps([os.getcwd() == os.path.expanduser('~'), sorted(os.environ)]))" });
    const [home, names] = JSON.parse((await look("who")).text);
    assert.equal(home, true);
    assert.deepEqual(names.filter((name: string) => /KEY|TOKEN|PI_/.test(name)), []);
    assert.equal(statSync(join(world.sandbox.data, "scripts", "sessions")).mode & 0o777, 0o700);
    // A restart keeps the script and what it said.
    await world.restart();
    assert.equal(JSON.parse((await world.call("GET", "/v1/scripts/sessions")).text).open, 3);
    assert.deepEqual((await world.call("GET", "/v1/scripts")).map((s: any) => s.id), ["sessions", "who"]);
    assert.equal((await world.raw("GET", "/v1/scripts/nobody")).status, 404);
  });

  test("A script fails", async () => {
    const { scripts } = world.service;
    scripts.put({ name: "flaky", every: 10, text: `#!/bin/sh\n[ -f '${file("broken")}' ] && { echo "Traceback" >&2; echo "no such session" >&2; exit 3; }\ntouch '${file("broken")}'\necho good` });
    const good = await look("flaky");
    world.pass(11_000);
    const bad = await look("flaky");
    assert.deepEqual([bad.text, bad.at, bad.problem], ["good\n", good.at, "no such session"], "the last good one stays, with its age");

    // One that hangs is ended, with what it started.
    scripts.put({ name: "slow", every: 10, text: `#!/bin/sh\nsleep 60 &\necho $! > '${file("child")}'\nsleep 60` });
    const slow = await look("slow");
    assert.match(slow.problem, /more than 1\.5 seconds/);
    await until(() => !alive(Number(readFileSync(file("child"), "utf8"))), "the end of what it started");
    scripts.put({ name: "leaves", every: 10, text: `#!/bin/sh\nsleep 60 &\necho $! > '${file("left")}'\necho done` });
    assert.equal((await look("leaves")).text, "done\n");
    assert.equal(alive(Number(readFileSync(file("left"), "utf8"))), false, "nothing is left running after a good one either");

    scripts.put({ name: "loud", every: 10, text: "#!/bin/sh\nyes" });
    assert.match((await look("loud")).problem, /more than 1 MB/);
    scripts.put({ name: "nothing", every: 10, text: "#!/no/such/thing\n" });
    assert.match((await look("nothing")).problem, /couldn't be started/);
    assert.deepEqual((await world.raw("GET", "/health", undefined, null)).body, { ok: true }, "the service goes on");
  });

  test("Nobody looks", async () => {
    world.service.scripts.put({ name: "quiet", every: 5, text: counting("echo hi") });
    for (let i = 0; i < 5; i++) world.pass(60_000);
    await world.call("GET", "/v1/scripts/quiet");
    await sleep(200);
    assert.equal(runs(), 0);
    // Two tiles that read it make one run.
    await Promise.all([look("quiet"), look("quiet")]);
    assert.equal(runs(), 1);
  });

  test("a script that still runs doesn't hold up a stop", async () => {
    await world.restart({}, { scriptMs: 60_000 });
    world.service.scripts.put({ name: "long", every: 10, text: `#!/bin/sh\necho $$ > '${file("long")}'\nsleep 50` });
    const asked = look("long").catch(() => null);
    await until(() => existsSync(file("long")) && readFileSync(file("long"), "utf8").trim() !== "", "its start");
    const from = Date.now();
    await world.service.stop();
    assert.ok(Date.now() - from < 5000);
    assert.equal(alive(Number(readFileSync(file("long"), "utf8"))), false);
    await asked;
    await world.start();
  });

  test("a changed script starts afresh, and a draft leaves nothing behind", async () => {
    const { scripts } = world.service;
    scripts.put({ name: "one", every: 60, text: "#!/bin/sh\necho old" });
    await look("one");
    scripts.put({ name: "one", every: 90, text: "#!/bin/sh\necho old" });
    assert.deepEqual((({ text, every }) => [text, every])(await world.call("GET", "/v1/scripts/one")), ["old\n", 90], "only its rhythm changed");
    scripts.put({ name: "one", every: 90, text: "#!/bin/sh\necho new" });
    assert.equal((await world.call("GET", "/v1/scripts/one")).text, null);
    assert.equal((await look("one")).text, "new\n");
    const tried = await scripts.try({ name: "one", every: 5, text: "#!/bin/sh\necho careful >&2\necho tried" });
    assert.deepEqual(tried, { text: "tried\n", problem: null, complaint: "careful\n" });
    assert.equal((await world.call("GET", "/v1/scripts/one")).text, "new\n");
    scripts.remove("one");
    assert.equal(existsSync(join(world.sandbox.data, "scripts", "one")), false);
  });

  test("A tile that would change something", async () => {
    const board = await new ToolServer().start();
    board.tools = [{ name: "post_note", title: "Post a note", description: "Puts a note up.", annotations: { readOnlyHint: false } }];
    try {
      await world.call("POST", "/v1/connections", { name: "Board", kind: "mcp", url: board.url });
      await world.call("PUT", "/v1/access/server:Board/parts/post_note", { set: "ask" });
      const { status, body } = await world.raw("POST", "/v1/connections/Board/read", { what: "post_note", values: { text: "hi" } });
      assert.deepEqual([status, body.message, board.calls], [403, "Post a note changes something, and a tile only reads.", []]);
    } finally {
      await board.stop();
    }
  });
});
