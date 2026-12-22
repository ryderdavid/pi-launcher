import assert from "node:assert/strict";
import { afterEach, beforeEach, describe, test } from "node:test";
import { HOUR, propose, until, World } from "./world.ts";
import { Phone } from "./phone.ts";

const ID = "widget-one", CHAT = "chat-for-widgets", RUN = "run-for-widgets";
const words = (view: any) => view.events.filter((e: any) => e.type === "TEXT_MESSAGE_CONTENT").map((e: any) => e.delta).join("");

describe("widgets", () => {
  let world: World;
  beforeEach(async () => (world = await World.create()));
  afterEach(() => world.close());
  const say = async (text: string) => {
    await world.call("POST", "/v1/chats/run", { threadId: CHAT, runId: RUN, messages: [{ role: "user", content: text }] });
    return world.ended(RUN);
  };
  const look = async (yes = true) => (await world.call("GET", `/v1/widgets?look=${yes}`))[0];
  const settled = () => until(async () => { const view = await look(false); return !view.busy && view; }, "the widget");
  const jobRuns = async () => (await world.runs()).filter((run) => run.job);

  test("Keep as widget", async () => {
    const phone = await Phone.paired(world);
    world.model.script({ tools: [{ name: "show_blocks", args: { blocks: [{ component: "Progress", title: "Parcel", steps: ["Sent", "On its way", "Here"], at: 1 }] } }] }, "Two stops away.");
    await say("Where is my parcel?");
    const kept = await world.call("PUT", `/v1/widgets/${ID}`, { chat: CHAT });
    assert.equal(kept.title, "Where is my parcel?");
    assert.equal(words(kept), "Two stops away.");
    assert.ok(kept.at > 0);
    assert.deepEqual(await world.call("PUT", `/v1/widgets/${ID}`, { chat: CHAT }), kept, "the same tap twice makes one");
    assert.deepEqual(await jobRuns(), [], "the answer is already there");

    // While it is looked at, a job works it out again once it is an hour old.
    await look();
    assert.equal((await jobRuns()).length, 0, "not before");
    world.model.script("It is at your door.");
    world.pass(HOUR + 1000);
    const next = await settled();
    assert.equal(words(next), "It is at your door.");
    assert.ok(next.at - kept.at >= HOUR, "and says when");
    // The model was told what was asked, and had no way to propose anything.
    const asked = world.model.asked.at(-1)!.body;
    assert.match(JSON.stringify(asked), /Where is my parcel\?/);
    const names = (asked.tools ?? []).map((tool: any) => tool.function?.name ?? tool.name);
    assert.ok(names.includes("show_blocks"), "it can still show something");
    assert.deepEqual(names.filter((name: string) => /propose_action|hand|show_on_now/.test(name)), []);
    await phone.sync();
    assert.deepEqual([...phone.entries.keys()].filter((subject) => subject.startsWith("job:")), [], "Now stays quiet");

    // Nobody looked since, so it costs nothing.
    world.pass(5 * HOUR);
    assert.equal((await jobRuns()).length, 1);
    // Looking again brings a new one at once, and the old answer stays until then.
    world.model.script("Delivered.");
    assert.equal(words(await look()), "It is at your door.");
    assert.equal(words(await settled()), "Delivered.");

    await world.call("DELETE", `/v1/widgets/${ID}`);
    assert.deepEqual(await world.call("GET", "/v1/widgets"), []);
    assert.deepEqual((await world.call("GET", "/v1/jobs")).filter((job: any) => job.title === "Where is my parcel?"), []);
  });

  test("a question becomes a widget, and a failure keeps the last answer", async () => {
    world.model.script("The moon is half full.");
    const made = await world.call("PUT", `/v1/widgets/${ID}`, { question: "How full is the moon?", every: 60 });
    assert.equal(made.busy, true);
    assert.equal(words(await settled()), "The moon is half full.");
    await world.restart();
    assert.equal(words(await look(false)), "The moon is half full.", "after a restart too");
    world.model.always({ status: 400, error: "no" });
    world.pass(2 * HOUR);
    await look();
    const after = await settled();
    assert.ok(after.problem, "it says so");
    // It isn't tried again and again while someone keeps looking.
    const tries = (await jobRuns()).length;
    await look(); await look();
    assert.equal((await jobRuns()).length, tries);
    assert.equal(words(after), "The moon is half full.");
  });

  test("a widget can't propose", async () => {
    world.model.script({ tools: [propose([{ action: "outbox.append", args: { text: "hello" } }])] }, "Nothing new.");
    await world.call("PUT", `/v1/widgets/${ID}`, { question: "Anything new?" });
    await settled();
    assert.deepEqual(await world.call("GET", "/v1/approvals"), []);
    assert.deepEqual(world.outbox(), []);
  });
});
