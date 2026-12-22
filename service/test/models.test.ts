import assert from "node:assert/strict";
import { afterEach, beforeEach, describe, test } from "node:test";
import { Models } from "../src/models.ts";
import { modelsFor, outbox, propose, World } from "./world.ts";

describe("models", () => {
  let world: World;
  beforeEach(async () => void (world = await World.create()));
  afterEach(() => world.close());
  const config = () => modelsFor(world.model.url);

  test("Model changed in config", async () => {
    const models = config();
    models.work.quick = ["openrouter:google/gemini-4-neon"];
    await world.restart({ models });
    await world.run("x", { work: "quick" });
    await world.run("x", { work: "checks" });
    assert.deepEqual(world.model.asked.map((a) => a.body.model), ["google/gemini-4-neon", "anthropic/claude-haiku-5.5"]);
  });

  test("Alias in config", () => {
    for (const id of ["google/gemini-flash-latest", "nobody/unknown-1"]) {
      const models = config();
      models.work.quick = [`openrouter:${id}`];
      assert.throws(() => new Models(models), new RegExp(id));
    }
    const models = config();
    models.definitions[0]!.id = "google/gemini-latest";
    assert.throws(() => new Models(models), /alias/);
  });

  test("Rules are sent", async () => {
    const expected = { quick: "google/gemini-helium", desk: "claude-sonnet-5-6", research: "google/gemini-4-neon", checks: "anthropic/claude-haiku-5.5", house: "anthropic/claude-haiku-5.5" };
    for (const [work, id] of Object.entries(expected)) {
      const run = await world.run("x", { work });
      const { body, path } = world.model.asked.at(-1)!;
      assert.equal(body.model, id);
      if (path.includes("/messages")) assert.equal(run.model, `anthropic:${id}`);
      else {
        assert.deepEqual(body.provider, { require_parameters: true });
        assert.equal(run.model, `openrouter:${id}`);
        assert.equal(run.host, "Scripted Host");
      }
    }
  });

  test("Rule would be dropped", () => {
    const models = config();
    models.definitions.at(-1)!.routing = { require_parameters: true };
    assert.throws(() => new Models(models), /anthropic:claude-sonnet-5-6 has routing rules/);
  });

  test("Usual route fails", async () => {
    world.model.script({ status: 402, error: "Your credit balance is too low" }, { text: "From the backup.", tools: [propose([{ action: "list.add", args: { text: "x" } }])] }, "Still here.");
    const run = await world.run("x");
    assert.equal(run.result, "Still here.");
    assert.equal(run.model, "openrouter:anthropic/claude-sonnet-5.6");
    assert.deepEqual(world.model.asked.map((a) => a.body.model), ["claude-sonnet-5-6", "anthropic/claude-sonnet-5.6", "anthropic/claude-sonnet-5.6"]);

    const models = config();
    models.definitions.at(-1)!.baseUrl = "http://127.0.0.1:9";
    await world.restart({ models });
    assert.equal((await world.run("y")).model, "openrouter:anthropic/claude-sonnet-5.6");
  });

  test("Cap covers every route", async () => {
    await world.restart({ dailyCapUsd: 0.00025 });
    await world.run("direct"); // 100 in, 20 out: $0.00014 at the listed price
    const second = await world.run("router", { work: "quick" });
    assert.equal(second.status, "capped");
    const routes = world.service.core.db.all("SELECT DISTINCT route FROM spending").map((r) => r.route);
    assert.equal(routes.length, 2);
    for (const work of ["quick", "desk"]) {
      const { id } = await world.call("POST", "/v1/jobs", { title: "T", role: "desk", prompt: "p", work });
      const run = await world.call("POST", `/v1/jobs/${id}/run`);
      world.service.tick();
      assert.match((await world.call("GET", `/v1/runs/${run.id}`)).reason, /spending limit/);
    }
    assert.equal(world.model.asked.length, 2);
  });

  test("a message with no price is recorded as unknown", async () => {
    const models = config();
    delete models.definitions[0]!.cost;
    await world.restart({ models });
    const run = await world.run("x", { work: "quick" });
    assert.equal(run.costUnknown, true);
    assert.equal(run.cost, 0);
  });

  test("Second try fits", async () => {
    world.model.script({ tools: [propose([{ action: "outbox.append", args: { words: "x" } }])] }, { tools: [propose([outbox("x")])] });
    const run = await world.run("x");
    assert.equal(run.status, "waiting");
    assert.equal(run.retries, 1);
    assert.deepEqual(run.items.map((i) => i.args), [{ text: "x" }]);
  });

  test("Two bad answers", async () => {
    world.model.script({ tools: [propose([{ action: "outbox.append", args: { words: "x" } }])] }, { tools: [{ name: "propose_action", args: { items: "x" } }] }, { tools: [propose([outbox("x")])] });
    const run = await world.run("x");
    assert.equal(run.status, "failed");
    assert.match(run.reason!, /twice in a row/);
    assert.deepEqual(run.items, []);
    assert.deepEqual(world.outbox(), []);
  });
});
