import assert from "node:assert/strict";
import { afterEach, beforeEach, describe, test } from "node:test";
import { HOUR, outbox, propose, TOKEN, until, World } from "./world.ts";

describe("jobs", () => {
  let world: World;
  beforeEach(async () => void (world = await World.create()));
  afterEach(() => world.close());
  const job = (extra: Record<string, unknown> = {}) => world.call("POST", "/v1/jobs", { title: "Job", role: "desk", prompt: "the prompt", ...extra });
  const every = (minutes: number) => ({ kind: "every", minutes });
  const alive = (pid: number) => {
    try {
      return process.kill(pid, 0);
    } catch {
      return false;
    }
  };
  const pidOf = (id: string) => world.service.core.db.get<{ pid: number }>("SELECT pid FROM runs WHERE id=?", id)!.pid;

  test("Due job", async () => {
    world.model.script("The result.");
    const { id } = await job({ schedule: { kind: "once", at: world.now() + HOUR } });
    world.service.tick();
    assert.equal((await world.runs()).length, 0);
    world.pass(HOUR + 1000);
    const run = await world.ended((await world.runs())[0]!.id);
    assert.equal(run.status, "done");
    assert.equal(run.result, "The result.");
    assert.equal(run.job, id);
    world.pass(24 * HOUR);
    assert.equal((await world.runs()).length, 1);
  });

  test("Run now", async () => {
    const { id } = await job();
    const answer = await world.raw("POST", `/v1/jobs/${id}/run`);
    assert.equal(answer.status, 202);
    assert.equal((await world.ended(answer.body.id)).status, "done");
  });

  test("Same tap sent twice", async () => {
    const { id } = await job();
    const tap = () => fetch(`${world.service.url}/v1/jobs/${id}/run`, { method: "POST", headers: { authorization: `Bearer ${TOKEN}`, "idempotency-key": "tap-00001" } }).then((r) => r.json());
    const [a, b]: any[] = await Promise.all([tap(), tap()]);
    assert.equal(a.id, b.id);
    assert.equal((await world.runs()).length, 1);
  });

  test("Two due jobs", async () => {
    world.model.always({ text: "ok", delayMs: 300 });
    await job({ schedule: every(60) });
    await job({ schedule: every(60) });
    world.pass(HOUR);
    const [second, first] = await world.runs();
    const pid = await until(() => pidOf(first!.id));
    assert.equal((await world.call("GET", `/v1/runs/${second!.id}`)).status, "queued");
    await until(async () => (await world.call("GET", `/v1/runs/${second!.id}`)).status === "running");
    assert.equal(alive(pid), false);
    const a = await world.ended(first!.id);
    const b = await world.ended(second!.id);
    assert.ok(b.startedAt! >= a.endedAt!);
  });

  test("Owner asks during a long job", async () => {
    world.model.script({ text: "slow", delayMs: 4000 }, "quick answer");
    await job({ schedule: every(60) });
    world.pass(HOUR);
    const [slow] = await world.runs();
    await until(() => world.model.asked.length === 1);
    const quick = await world.run("now please");
    assert.equal(quick.result, "quick answer");
    assert.equal((await world.call("GET", `/v1/runs/${slow!.id}`)).status, "running");
  });

  test("Separate conversations", async () => {
    await world.run("ALPHA request");
    await world.run("BETA request");
    const last = JSON.stringify(world.model.asked.at(-1)!.body);
    assert.ok(last.includes("BETA"));
    assert.ok(!last.includes("ALPHA"));
  });

  test("Asleep overnight", async () => {
    const { id } = await job({ schedule: every(60) });
    await world.service.stop();
    world.offset += 8 * HOUR + 60_000;
    await world.start();
    const view = await world.call("GET", `/v1/jobs/${id}`);
    assert.equal(view.runs.length, 1);
    assert.ok(view.nextDue > world.now() && view.nextDue <= world.now() + HOUR);
    await world.ended(view.runs[0].id);
    world.service.tick();
    assert.equal((await world.runs()).length, 1);
  });

  test("Cap reached", async () => {
    world.model.script({ text: "dear", cost: 3 });
    await world.restart({ dailyCapUsd: 3 });
    await world.run("one", { work: "quick" });
    const { id } = await job();
    const run = await world.call("POST", `/v1/jobs/${id}/run`);
    world.service.tick();
    const waiting = await until(async () => {
      const view = await world.call("GET", `/v1/runs/${run.id}`);
      return view.reason && view;
    });
    assert.equal(waiting.status, "queued");
    assert.match(waiting.reason, /spending limit of \$3/);
    assert.equal(world.model.asked.length, 1);
    world.pass(24 * HOUR);
    assert.equal((await world.ended(run.id)).status, "done");
  });

  test("Cap crossed during a run", async () => {
    await world.restart({ dailyCapUsd: 1 });
    world.model.script({ text: "a", cost: 0.6, tools: [propose([{ action: "list.add", args: { text: "x" } }])] }, { text: "b", cost: 0.6, tools: [propose([{ action: "list.add", args: { text: "y" } }])] });
    const run = await world.run("go", { work: "quick" });
    assert.equal(run.status, "capped");
    assert.ok(Math.abs(run.cost - 1.2) < 1e-9);
    assert.ok(world.model.asked.length <= 3);
    assert.equal(run.canContinue, true);
  });

  test("Stuck run", async () => {
    world.model.always({ text: "never", delayMs: 60_000 });
    const { id } = await job({ minutes: 0.02 });
    const run = await world.call("POST", `/v1/jobs/${id}/run`);
    const pid = await until(() => pidOf(run.id));
    const ended = await world.ended(run.id);
    assert.equal(ended.status, "timed_out");
    assert.match(ended.reason!, /limit of 0.02 minutes/);
    assert.equal(alive(pid), false);
    world.model.always("next one");
    assert.equal((await world.run("after")).result, "next one");
  });

  test("Long job", async () => {
    await world.restart({ limits: { minutes: 0.01 } });
    world.model.script({ text: "patience", delayMs: 1500 }, { text: "cut off", delayMs: 1500 });
    const run = await world.run("long", { minutes: 1 });
    assert.equal(run.status, "done");
    assert.ok(run.endedAt! - run.startedAt! > 600);
    assert.equal((await world.run("default")).status, "timed_out");
    assert.equal((await world.raw("POST", "/v1/jobs", { title: "x", role: "desk", prompt: "p", minutes: 121 })).status, 400);
  });

  test("the turn limit stops a run that keeps going", async () => {
    world.model.always({ text: "again", tools: [propose([{ action: "list.add", args: { text: "x" } }])] });
    const run = await world.run("loop", { turns: 3 });
    assert.equal(run.status, "turn_limit");
    assert.equal(run.turns, 3);
  });

  test("Continue after the time limit", async () => {
    // Long enough that Pi has asked the model once, also on a busy Mac.
    world.model.script({ text: "first part", tools: [propose([{ action: "list.add", args: { text: "x" } }])] }, { text: "never", delayMs: 60_000 });
    const run = await world.run("ORIGINAL request", { minutes: 0.15 });
    assert.equal(run.status, "timed_out");
    world.model.script("finished");
    const next = await world.call("POST", `/v1/runs/${run.id}/continue`);
    const again = await world.call("POST", `/v1/runs/${run.id}/continue`);
    assert.equal(again.id, next.id);
    const ended = await world.ended(next.id);
    assert.equal(ended.result, "finished");
    assert.equal(ended.conversation, run.conversation);
    const sent = JSON.stringify(world.model.asked.at(-1)!.body.messages);
    for (const part of ["ORIGINAL request", "first part", "Carry on from where you were"]) assert.ok(sent.includes(part), part);
  });

  test("Cut off before Pi heard", async () => {
    const card = await world.ask({ tools: [propose([outbox("a")], { next: "Go on" })] });
    world.service.runs.url = "";
    const { body } = await world.approve(card);
    world.service.core.db.run("UPDATE runs SET status='running' WHERE id=?", body.followUp);
    await world.restart();
    const next = await world.call("POST", `/v1/runs/${body.followUp}/continue`);
    await world.ended(next.id);
    assert.match(JSON.stringify(world.model.asked.at(-1)!.body.messages), /The owner has decided/);
  });

  for (const repeatable of [true, false])
    test(repeatable ? "Killed during a repeatable job" : "Killed during any other job", async () => {
      world.model.script({ text: "never", delayMs: 60_000 });
      await job({ repeatable, schedule: every(60) });
      world.pass(HOUR);
      const [run] = await world.runs();
      await until(() => world.model.asked.length === 1);
      await world.restart();
      const runs = await world.runs();
      assert.equal(runs.find((r) => r.id === run!.id)!.status, "interrupted");
      assert.equal(runs.length, repeatable ? 2 : 1);
      if (repeatable) assert.equal((await world.ended(runs[0]!.id)).status, "done");
      await world.restart();
      assert.equal((await world.runs()).length, repeatable ? 2 : 1);
    });

  test("a card saved just before a restart is still shown, and its run is not repeated", async () => {
    world.model.script({ tools: [propose([outbox("a")]), propose([{ action: "list.add", args: { text: "slow" } }])] });
    const run = await world.run("x", { repeatable: true });
    const { db } = world.service.core;
    db.run("UPDATE runs SET status='running', kind='job' WHERE id=?", run.id);
    db.run("UPDATE cards SET status='collecting'");
    await world.restart();
    assert.equal((await world.call("GET", "/v1/approvals")).length, 1);
    assert.deepEqual((await world.runs()).map((r) => r.status), ["waiting"]);
  });
});
