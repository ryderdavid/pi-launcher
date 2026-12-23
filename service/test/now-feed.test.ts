import assert from "node:assert/strict";
import { afterEach, beforeEach, describe, test } from "node:test";
import { Phone } from "./phone.ts";
import { HOUR, list, outbox, propose, until, World } from "./world.ts";

const show = (args: Record<string, unknown>) => ({ name: "show_on_now", args });

describe("now-feed", () => {
  let world: World;
  let phone: Phone;
  beforeEach(async () => {
    world = await World.create();
    phone = await Phone.paired(world);
  });
  afterEach(() => world.close());

  test("Repeated update", async () => {
    const job = await world.call("POST", "/v1/jobs", { title: "Watch the parcel", role: "desk", prompt: "look" });
    const run = async () => world.ended((await world.call("POST", `/v1/jobs/${job.id}/run`)).id);
    world.model.script({ tools: [show({ subject: "Order 7", title: "Your parcel is five stops away", state: "live", progress: 0.5 })] }, "Five stops.");
    await run();
    await phone.sync();
    assert.deepEqual(phone.section("underway").map((e) => [e.title, e.progress]), [["Your parcel is five stops away", 0.5]]);
    assert.deepEqual(phone.section("done").map((e) => [e.title, e.detail]), [["Watch the parcel", "Five stops."]]);
    const before = phone.entries.size;

    world.model.script({ tools: [show({ subject: "order 7", title: "Your parcel is two stops away", state: "live", progress: 0.8 })] }, "Two stops.");
    await run();
    await phone.sync();
    assert.equal(phone.entries.size, before);
    assert.deepEqual(phone.section("underway").map((e) => [e.title, e.progress]), [["Your parcel is two stops away", 0.8]]);
    assert.deepEqual(phone.section("done").map((e) => e.detail), ["Two stops."]);
  });

  test("the result of a removed job stays, without leading to a job that is gone", async () => {
    const job = await world.call("POST", "/v1/jobs", { title: "Filter wheels", role: "desk", prompt: "compare" });
    world.model.script("The third one.");
    await world.ended((await world.call("POST", `/v1/jobs/${job.id}/run`)).id);
    await phone.sync();
    const shown = () => phone.section("done").map((e) => [e.subject.split(":")[0], e.title, e.detail]);
    const at = phone.section("done")[0]!.at;
    assert.deepEqual(shown(), [["job", "Filter wheels", "The third one."]]);
    const { change } = await world.call("DELETE", `/v1/jobs/${job.id}`);
    await phone.sync();
    assert.deepEqual(shown(), [["talk", "Filter wheels", "The third one."]]);
    assert.equal(phone.section("done")[0]!.at, at, "it is as old as it was");
    await world.restart();
    await phone.sync();
    assert.deepEqual(shown(), [["talk", "Filter wheels", "The third one."]]);
    await world.call("POST", `/v1/changes/${change.id}/undo`);
    await phone.sync();
    assert.deepEqual(shown(), [["job", "Filter wheels", "The third one."]]);
  });

  test("a card moves from needs you to done, with only the changes sent", async () => {
    const card = await world.ask({ tools: [propose([outbox("hello")], { why: "You asked." })] }, "write hello");
    await phone.sync();
    const [entry] = phone.section("needs");
    assert.deepEqual([entry!.title, entry!.detail, entry!.card!.items[0]!.fields[0]!.value], ["Add to the outbox", "You asked.", "hello"]);
    assert.equal((await phone.sync()).length, 0);
    const waiting = phone.sync(20);
    const from = Date.now();
    await phone.decide(card);
    assert.ok((await waiting).length > 0);
    assert.ok(Date.now() - from < 3000, "a held request answers as soon as something changes");
    await phone.sync();
    assert.deepEqual([phone.section("needs").length, phone.section("done")[0]!.detail], [0, "Done"]);
  });

  test("a plain no leaves nothing behind", async () => {
    const card = await world.ask({ tools: [propose([outbox("hello")])] });
    await phone.sync();
    await phone.decide(card, { approve: [] });
    await phone.sync();
    assert.equal(phone.entries.size, 0);
  });

  test("what Pi did without asking is listed with undo", async () => {
    world.model.script({ tools: [propose([list("milk")])] }, "Added.");
    await world.run("add milk");
    await phone.sync();
    const item = phone.section("done").find((e) => e.kind === "item")!;
    assert.deepEqual([item.title, item.item!.canUndo], ["Add to shopping", true]);
    await phone.raw("POST", `/v1/items/${item.item!.id}/undo`);
    await phone.sync();
    assert.equal(phone.entries.get(item.subject)!.detail, "Undone");
  });

  test("Always do this", async () => {
    world.service.approvals.setLevel("list.add", "ask");
    const card = await world.ask({ tools: [propose([list("milk"), outbox("hi")])] });
    assert.deepEqual(card.items.map((i) => i.canAlways), [true, false]);
    assert.equal((await phone.decide(card, { always: ["outbox.append"] })).status, 403, "not where the minimum is to ask");
    assert.equal((await phone.decide(card, { always: ["list.add"] })).status, 200);
    world.model.script({ tools: [propose([list("bread")])] }, "Added.");
    const next = await world.run("add bread");
    assert.deepEqual([next.status, next.items[0]!.status, next.items[0]!.canUndo], ["done", "done", true]);
    await phone.sync();
    assert.ok(phone.section("done").some((e) => e.item?.args && (e.item.args as any).text === "bread"));
  });

  test("a phone with old numbers starts again", async () => {
    await world.ask({ tools: [propose([outbox("hello")])] });
    await phone.sync();
    phone.feedId = "feed_of_another_mac";
    await phone.sync();
    assert.equal(phone.section("needs").length, 1);
    phone.version += 500;
    await phone.sync();
    assert.equal(phone.section("needs").length, 1);
  });

  test("changes made while the service was stopping are caught up", async () => {
    const card = await world.ask({ tools: [propose([outbox("hello")])] });
    await phone.sync();
    world.service.core.db.run("UPDATE items SET status='executing' WHERE card_id=?", card.id);
    world.service.core.db.run("UPDATE cards SET status='decided' WHERE id=?", card.id);
    await world.restart();
    await phone.sync();
    const [entry] = phone.section("needs");
    assert.match(entry!.detail!, /may or may not have happened/);
  });

  test("old finished entries leave by themselves", async () => {
    world.model.script("Hello.");
    await world.run("hi");
    await phone.sync();
    assert.equal(phone.section("done").length, 1);
    world.pass(7 * 24 * HOUR + 1000);
    await until(async () => (await phone.sync(), phone.entries.size === 0), "the entry to go");
  });
});
