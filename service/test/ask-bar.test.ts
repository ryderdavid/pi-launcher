import assert from "node:assert/strict";
import { afterEach, beforeEach, describe, test } from "node:test";
import { Screen } from "./screen.ts";
import { propose, World } from "./world.ts";

const job = (extra: Record<string, unknown> = {}) => ({ action: "job.create", args: { title: "Morning weather", role: "desk", request: "Say in one sentence what the weather does today.", when: { kind: "daily", time: "07:10", days: [1, 2, 3, 4, 5] }, ...extra } });

describe("ask-bar", () => {
  let world: World;
  let screen: Screen;
  beforeEach(async () => {
    world = await World.create();
    screen = new Screen(world);
  });
  afterEach(() => world.close());

  test("Keep doing it", async () => {
    world.model.script({ tools: [propose([job()])] }, "Every weekday at 7:10 you'll get the weather.");
    await screen.say("Tell me the weather", { forwardedProps: { keep: true } });
    await screen.follow();
    await screen.ended();
    const [made] = await world.call("GET", "/v1/jobs");
    assert.deepEqual([made.title, made.when, made.enabled], ["Morning weather", "Every weekday at 7:10 am", true]);
    assert.ok(made.nextDue > world.now());
    const [{ item }] = screen.activity("pi.item");
    const { items } = await world.call("GET", `/v1/runs/${(await world.runs())[0]!.id}`);
    assert.deepEqual([items[0].id, items[0].title, items[0].lines[0], items[0].canUndo], [item, "Morning weather", "Every weekday at 7:10 am", true]);
    // It can do nothing else: no reading, no other action.
    const sent = world.model.asked[0]!.body;
    assert.deepEqual(sent.tools.map((t: any) => t.function?.name ?? t.name), ["propose_action"]);
    assert.ok(!JSON.stringify(sent.tools).includes("outbox"));
    await world.call("POST", `/v1/items/${item}/undo`);
    assert.deepEqual(await world.call("GET", "/v1/jobs"), []);
  });

  test("only the first job of a tap is made without asking, and none in ordinary talk", async () => {
    world.model.script({ tools: [propose([job(), job({ title: "Another" })])] });
    await screen.say("Tell me the weather", { forwardedProps: { keep: true } });
    await screen.follow();
    await screen.ended();
    assert.deepEqual((await world.call("GET", "/v1/jobs")).map((j: any) => j.title), ["Morning weather"]);
    world.model.script({ tools: [propose([job({ title: "Third" })])] });
    await screen.say("Hello");
    await screen.ended(2);
    assert.equal((await world.call("GET", "/v1/jobs")).length, 1);
    assert.equal((await world.call("GET", "/v1/approvals")).length, 2);
  });
});
