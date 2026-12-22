import assert from "node:assert/strict";
import { afterEach, beforeEach, describe, test } from "node:test";
import { opens, levelOfHouse } from "../src/actions/house.ts";
import { HOUSE_KEY, HouseServer } from "./house-server.ts";
import { propose, until, World } from "./world.ts";
import { Phone } from "./phone.ts";
import { Studio } from "./tool-server.ts";

const does = (thing: string, what: string, more: object = {}) => propose([{ action: "house.do", args: { thing, do: what, ...more } }]);
const use = (name: string, args: unknown) => ({ name, args });

describe("house", () => {
  let world: World, house: HouseServer;
  const keys = { openrouter: "k1", anthropic: "k2", homeassistant: HOUSE_KEY };
  const connected = () => ({ homeAssistant: { url: house.url, phoneUrl: "https://house.example.ts.net" } });
  beforeEach(async () => {
    house = await new HouseServer().start();
    world = await World.create(connected(), { keys });
  });
  afterEach(async () => (await world.close(), await house.stop()));
  /** Keeper is asked something, and answers with these calls. */
  const keeper = async (...calls: ReturnType<typeof does>[]) => {
    world.model.clear();
    world.model.script(...calls.map((call) => ({ tools: [call] })), "Done.");
    return world.run("please", { role: "keeper" });
  };

  test("Pi proposes to unlock", async () => {
    const run = await keeper(does("lock.front_door", "unlock"));
    assert.equal(run.status, "waiting");
    const card = await world.call("GET", `/v1/approvals/${run.card}`);
    assert.equal(card.needsFingerprint, true);
    assert.equal(card.items[0].title, "Unlock Front door");
    assert.deepEqual(card.items[0].lines, ["Hall, now locked", "lock.front_door"]);
    // It can't be lowered: not by the owner's level, not by "always", not by a plain yes.
    await world.call("PUT", "/v1/levels/house.do", { level: "direct" });
    assert.equal(card.items[0].canAlways, false);
    const plain = await world.approve(card);
    assert.equal(plain.status, 403);
    assert.equal((await world.approve(card, { always: ["house.do"] })).status, 403);
    assert.equal(house.state("lock.front_door"), "locked");
    assert.deepEqual(house.calls, []);
    const phone = await Phone.paired(world);
    const yes = await world.approve(card, { proof: phone.prove(card, card.items.map((i: any) => i.id)) });
    assert.equal(yes.status, 200);
    assert.equal(yes.body.items[0].status, "done");
    assert.equal(house.state("lock.front_door"), "unlocked");
  });

  test("Lock", async () => {
    house.set("lock.front_door", "unlocked");
    const run = await keeper(does("lock.front_door", "lock"));
    assert.equal(run.status, "done");
    assert.equal(run.card, null);
    assert.equal(run.items[0]!.status, "done");
    assert.equal(run.items[0]!.canUndo, false);
    assert.equal(house.state("lock.front_door"), "locked");
  });

  test("Paid routes unavailable", async () => {
    const studio = await new Studio(() => local.url).start();
    const { ModelServer } = await import("./model-server.ts");
    const local = await new ModelServer().start();
    try {
      studio.models = [
        { id: "big-one", type: "llm", state: "not-loaded", capabilities: ["tool_use"] }, { id: "sees-too", type: "vlm", state: "loaded", capabilities: ["tool_use"] },
        { id: "no-tools", type: "llm", state: "loaded" }, { id: "small-one", type: "llm", state: "loaded", capabilities: ["tool_use"] },
      ];
      await world.restart({ ...connected(), localModels: { url: studio.url } }, { keys });
      world.model.always({ status: 503, error: "down" });
      local.script({ tools: [use("look_at_house", {})] }, { tools: [does("light.kitchen_counter", "on")] }, "The kitchen light is on.");
      const run = await world.run("Kitchen light on", { role: "keeper" });
      assert.equal(run.status, "done");
      assert.equal(run.result, "The kitchen light is on.");
      assert.equal(run.model, "local:small-one");
      assert.equal(run.cost, 0);
      assert.equal(run.costUnknown, false);
      assert.equal(house.state("light.kitchen_counter"), "on");
      assert.deepEqual([...new Set(local.asked.map((a) => a.body.model))], ["small-one"]);
      assert.equal(studio.madeToLoad, 0);
      // Templates of local models break on a field called "items", so none is left in what was said before.
      const said = local.asked[2]!.body.messages.flatMap((m: any) => m.tool_calls ?? []).map((c: any) => JSON.parse(c.function.arguments));
      assert.deepEqual(said.map((args: object) => Object.keys(args).filter((k) => k.startsWith("items"))), [[], ["items_"]]);
      // Other work stays with its own models.
      assert.equal((await world.run("x", { role: "desk", work: "quick" })).status, "failed");
      assert.equal(local.asked.length, 3);
    } finally {
      await studio.stop();
      await local.stop();
    }
  });

  test("trouble in the local model is told in plain words", async () => {
    const studio = await new Studio(() => "").start();
    try {
      studio.models = [{ id: "small-one", type: "llm", state: "loaded", capabilities: ["tool_use"] }];
      studio.trouble = "Error rendering prompt with jinja template";
      await world.restart({ ...connected(), localModels: { url: studio.url } }, { keys });
      world.model.always({ status: 503, error: "down" });
      const run = await world.run("Kitchen light on", { role: "keeper" });
      assert.equal(run.status, "failed");
      assert.match(run.reason!, /model loaded on the Mac couldn't answer/);
      assert.doesNotMatch(run.reason!, /jinja/);
    } finally {
      await studio.stop();
    }
  });

  test("No model at all", async () => {
    const studio = await new Studio(() => "http://127.0.0.1:9").start();
    try {
      studio.models = [{ id: "big-one", type: "llm", state: "not-loaded", capabilities: ["tool_use"] }];
      await world.restart({ ...connected(), localModels: { url: studio.url } }, { keys });
      world.model.always({ status: 503, error: "down" });
      const run = await world.run("Kitchen light on", { role: "keeper" });
      assert.equal(run.status, "failed");
      assert.match(run.reason!, /No model can answer right now.*Your own taps on the house still work/);
      assert.equal(studio.madeToLoad, 0);
      // What the owner's phone needs for its own taps doesn't depend on any model.
      assert.equal((await world.call("GET", "/v1/house/access")).key, HOUSE_KEY);
    } finally {
      await studio.stop();
    }
  });

  test("a light goes on at once, and undo puts back how it was", async () => {
    const run = await keeper(does("light.studio_lamp", "set", { brightness: 20 }));
    assert.equal(run.status, "done");
    assert.equal(house.things.get("light.studio_lamp")!.attributes.brightness, 51);
    assert.equal(run.items[0]!.title, "Set Studio lamp to 20%");
    await world.call("POST", `/v1/items/${run.items[0]!.id}/undo`);
    assert.equal(house.things.get("light.studio_lamp")!.attributes.brightness, 158);
  });

  test("a scene of lights is undone light by light", async () => {
    const run = await keeper(does("scene.evening", "run"));
    assert.equal(run.status, "done");
    assert.equal(house.things.get("light.studio_lamp")!.attributes.brightness, 102);
    house.calls.length = 0;
    await world.call("POST", `/v1/items/${run.items[0]!.id}/undo`);
    assert.deepEqual(house.calls.map((c) => [c.targets[0], c.data.brightness]), [["light.living_ceiling", 102], ["light.living_corner", 128], ["light.studio_lamp", 158]]);
  });

  test("a plain switch asks until the owner says it is a light", async () => {
    let run = await keeper(does("switch.freezer", "off"));
    assert.equal(run.status, "waiting");
    const card = await world.call("GET", `/v1/approvals/${run.card}`);
    assert.match(card.items[0].warn[0], /plain switch/);
    assert.equal(card.items[0].canAlways, false);
    await world.call("POST", `/v1/approvals/${card.id}/decide`, { digest: card.digest, approve: [] });
    assert.equal(house.state("switch.freezer"), "on");
    const { homeAssistant } = connected();
    await world.restart({ homeAssistant: { ...homeAssistant, lights: ["switch.dew_heater"] } }, { keys });
    run = await keeper(does("switch.dew_heater", "on"));
    assert.equal(run.status, "done");
    assert.equal(house.state("switch.dew_heater"), "on");
  });

  test("heating stays direct within a few degrees, and asks beyond", async () => {
    assert.equal((await keeper(does("climate.downstairs", "set", { temperature: 70 }))).status, "done");
    assert.equal((await keeper(does("climate.downstairs", "set", { temperature: 85 }))).status, "waiting");
    assert.equal((await keeper(does("climate.downstairs", "off"))).status, "waiting");
    assert.equal(house.things.get("climate.downstairs")!.attributes.temperature, 70);
  });

  test("opening, and scenes that unlock, always need a fingerprint", async () => {
    for (const call of [does("cover.garage", "open"), does("scene.leaving", "run")]) {
      const run = await keeper(call);
      assert.equal((await world.call("GET", `/v1/approvals/${run.card}`)).needsFingerprint, true);
    }
    const args = { thing: "cover.x", do: "open" as const };
    assert.equal(levelOfHouse(args, null), "fingerprint");
    assert.equal(levelOfHouse({ ...args, do: "unlock" }, { kind: "light" } as any), "fingerprint");
    assert.deepEqual(house.calls, []);
  });

  test("a scene or script that was changed to open a door doesn't run on the old yes", async () => {
    house.scripts["script.bedtime"] = { sequence: [{ action: "light.turn_off", target: { entity_id: "light.bedroom" } }] };
    const cards: any[] = [];
    for (const call of [does("scene.dark_site", "run"), does("script.bedtime", "run")]) cards.push(await world.call("GET", `/v1/approvals/${(await keeper(call)).card}`));
    assert.deepEqual(cards.map((c) => [c.needsFingerprint, c.items[0].warn]), [[false, []], [false, []]]);
    (house.things.get("scene.dark_site")!.attributes.entity_id as string[]).push("lock.front_door");
    house.scripts["script.bedtime"].sequence.push({ action: "cover.open_cover", target: { entity_id: "cover.garage" } });
    for (const card of cards) {
      const { body } = await world.approve(card);
      assert.equal(body.items[0].status, "failed");
      assert.match(body.items[0].reason, /was changed in your house/);
    }
    assert.deepEqual(house.calls, []);
    await until(async () => (await world.runs()).filter((r) => r.kind === "followup" && r.status === "done").length === 2, "Pi to hear of it");
    // Asked again, it needs the finger.
    const again = await world.call("GET", `/v1/approvals/${(await keeper(does("script.bedtime", "run"))).card}`);
    assert.deepEqual([again.needsFingerprint, again.items[0].warn], [true, ["This script also opens or unlocks something."]]);
  });

  test("what a script does is read from the script", () => {
    const door = (id: string) => id !== "cover.bedroom_blind";
    const step = (action: string, target: object = {}) => ({ sequence: [{ action, target }] });
    assert.equal(opens(step("lock.unlock", { entity_id: "lock.front_door" }), door), "yes");
    assert.equal(opens(step("cover.open_cover", { entity_id: "cover.garage" }), door), "yes");
    assert.equal(opens(step("cover.open_cover", { area_id: "hall" }), door), "yes");
    assert.equal(opens(step("cover.open_cover", { entity_id: "cover.bedroom_blind" }), door), "no");
    assert.equal(opens(step("cover.close_cover", { entity_id: "cover.garage" }), door), "no");
    assert.equal(opens(step("light.turn_off", { area_id: "hall" }), door), "no");
    assert.equal(opens(step("script.other"), door), "unsure");
    assert.equal(opens({ sequence: [{ device_id: "abc", domain: "lock", type: "unlock" }] }, door), "unsure");
    assert.equal(opens(undefined, door), "unsure");
  });

  test("closing the garage can't be undone into opening it", async () => {
    house.set("cover.garage", "open");
    const run = await keeper(does("cover.garage", "close"));
    const card = await world.call("GET", `/v1/approvals/${run.card}`);
    const after = await world.approve(card);
    assert.equal(after.body.items[0].status, "done");
    assert.equal(after.body.items[0].canUndo, false);
  });

  test("a device that doesn't follow is a failure, and a lock that doesn't is unknown", async () => {
    house.stubborn.add("light.kitchen_counter").add("lock.front_door");
    const light = await keeper(does("light.kitchen_counter", "on"));
    assert.equal(light.items[0]!.status, "failed");
    assert.match(light.items[0]!.reason!, /Kitchen counter didn't answer/);
    house.loseAnswer = true;
    house.set("lock.front_door", "unlocked");
    const lock = await keeper(does("lock.front_door", "lock"));
    assert.equal(lock.items[0]!.status, "unknown");
  });

  test("while the Mac may only look, nothing in the house is changed", async () => {
    await world.restart(connected(), { keys, handsOff: () => true });
    const run = await keeper(does("light.kitchen_counter", "on"));
    assert.equal(run.items[0]!.status, "failed");
    assert.match(run.items[0]!.reason!, /look only/);
    assert.deepEqual(house.calls, []);
    assert.equal((await world.call("GET", "/v1/house/access")).lookOnly, true);
  });

  test("Keeper sees rooms and states, without settings of devices", async () => {
    world.model.script({ tools: [use("look_at_house", {})] }, "Two lights are on.");
    await world.run("What is on?", { role: "keeper" });
    const seen = world.model.seen();
    assert.match(seen, /Living room \(Ground floor\)\\n- Living room ceiling \[light.living_ceiling\]: on, 40%/);
    assert.match(seen, /Kitchen counter \[light.kitchen_counter\]: off/);
    assert.doesNotMatch(seen, /Router LED/);
    assert.doesNotMatch(seen, new RegExp(HOUSE_KEY));
  });

  test("without a house Keeper isn't offered it", async () => {
    await world.restart({}, { keys });
    await world.run("x", { role: "keeper" });
    assert.doesNotMatch(world.model.seen(), /house\.do|look_at_house/);
    assert.equal((await world.raw("GET", "/v1/house/access")).status, 404);
  });

  test("the evening ahead comes from the house's own automations, and nothing is changed", async () => {
    // Late afternoon, so all of the evening is ahead.
    const at = (await import("../src/schedule.ts")).nextTime({ kind: "daily", time: "17:00", days: [1, 2, 3, 4, 5, 6, 7] }, Date.now(), "Europe/London")!;
    world.offset = at - Date.now();
    house.things.get("sun.sun")!.attributes.next_rising = new Date(at + 14 * 3_600_000).toISOString();
    house.automations["automation.warm_kitchen"].triggers.push({ trigger: "sun", event: "sunrise", offset: "-00:30:00" });
    await world.call("POST", "/v1/jobs", { title: "Check doors and heating", role: "keeper", prompt: "Check", schedule: { kind: "daily", time: "22:45" } });
    const evening = await world.call("GET", "/v1/house/evening");
    const hours = evening.planned.map((p: any) => [new Date(p.at).toLocaleTimeString("en-GB", { timeZone: "Europe/London", hour: "2-digit", minute: "2-digit" }), p.title, p.maybe]);
    assert.deepEqual(hours, [["21:15", "House dark for the telescope", false], ["22:30", "Heating down for the night", false], ["22:45", "Check doors and heating", false], ["06:30", "Kitchen light before you’re awake", true], ["06:30", "Kitchen light before you’re awake", true]]);
    assert.deepEqual(evening.planned[0].changes, [{ id: "light.living_ceiling", state: "off" }, { id: "light.living_corner", state: "off" }, { id: "light.living_all", state: "off" }, { id: "light.studio_lamp", state: "off" }, { id: "switch.dew_heater", state: "on" }]);
    assert.deepEqual(evening.planned[1].changes, [{ id: "climate.downstairs", temperature: 62 }]);
    assert.deepEqual(evening.planned[3].changes, [{ id: "light.kitchen_counter", state: "on", brightness: 40 }]);
    assert.deepEqual(house.calls, []);
  });

  test("a house that can't be reached is said in plain words", async () => {
    house.down();
    world.model.script({ tools: [use("look_at_house", {})] }, "I can't reach the house.");
    await world.run("x", { role: "keeper" });
    assert.match(world.model.seen(), /Home Assistant can't be reached/);
    await until(async () => (await world.raw("GET", "/v1/house/evening")).body.code === "away");
  });
});
