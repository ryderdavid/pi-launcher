import assert from "node:assert/strict";
import { afterEach, beforeEach, describe, test } from "node:test";
import { MailWorld, PRIYA } from "./mail-world.ts";
import { Phone } from "./phone.ts";
import { HOUR, list, propose, type World } from "./world.ts";

const ID = "ability-0001";
const send = (text: string) => ({ action: "mail.send", args: { to: [PRIYA], subject: "Late", text } });
const draft = (more: Record<string, unknown> = {}) => ({
  name: "draft_ability",
  args: {
    title: "Late parcels", role: "desk", about: "Writes to the shop when a parcel is late.", steps: "Look for parcels that are late and write to the shop.",
    when: { kind: "daily", time: "09:00", days: [1, 2, 3, 4, 5] },
    uses: [{ name: "search_mail", for: "see which parcels are coming." }, { name: "mail.send", for: "Write to the shop" }, { name: "list.add", for: "put it on your list" }], ...more,
  },
});
const names = (world: World, i = -1): string[] => (world.model.asked.at(i)!.body.tools ?? []).map((t: any) => t.function?.name ?? t.name).sort();

describe("grow", () => {
  let world: MailWorld;
  beforeEach(async () => void (world = await MailWorld.open()));
  afterEach(() => world.close());
  const view = () => world.call("GET", `/v1/abilities/${ID}`);
  /** The draft is there, and the run that wrote it has said its last words. */
  const finished = async () => {
    const { run } = await view();
    await world.ended(run);
    return view();
  };
  const drafted = async (more: Record<string, unknown> = {}) => {
    world.model.script({ tools: [draft(more)] }, "There it is.");
    await world.call("PUT", `/v1/abilities/${ID}`, { text: "Tell the shop when my parcel is late" });
    return finished();
  };
  const tried = async (...replies: Parameters<typeof world.model.script>) => {
    world.model.clear();
    world.model.script(...replies);
    const { trial } = await world.call("POST", `/v1/abilities/${ID}/try`);
    await world.ended(trial.run);
    return view();
  };

  test("Try it once", async () => {
    const phone = await Phone.paired(world);
    world.post.mail({ email: "shop@parcel.test" }, "Your parcel is late", "Sorry.");
    const ability = await drafted();
    assert.deepEqual(names(world, 0), ["draft_ability"], "drafting can do nothing else");
    assert.deepEqual(ability.can.map((c: any) => [c.name, c.on, c.changes, c.outside]), [["search_mail", true, false, false], ["mail.send", true, true, false], ["list.add", true, true, false]]);
    assert.equal(ability.when, "Every weekday at 9:00 am");
    assert.deepEqual([ability.tried, ability.canKeep], [false, false]);
    const early = await world.raw("POST", `/v1/abilities/${ID}/keep`);
    assert.deepEqual([early.status, early.body.code], [409, "not_tried"]);

    const after = await tried({ tools: [{ name: "search_mail", args: { query: "in:inbox" } }] }, { tools: [propose([send("Where is it?"), list("Call the shop")])] }, "I'd write to the shop.");
    // It really looked, and says exactly what it would have done.
    assert.match(world.told(), /Your parcel is late/);
    assert.deepEqual(after.trial.would.map((w: any) => [w.action, w.level, w.title]), [["mail.send", "ask", "Write to Priya"], ["list.add", "direct", after.trial.would[1].title]]);
    assert.ok(after.trial.would[0].lines.includes("Where is it?"));
    assert.equal(after.trial.said, "I'd write to the shop.");
    assert.deepEqual([after.tried, after.canKeep], [true, true]);
    // Nothing happened, nothing waits for a yes, and nothing will happen later.
    world.pass(HOUR);
    await world.restart();
    world.pass(HOUR);
    assert.deepEqual(world.post.calls.filter((c) => /send|draft|archive|update/.test(c.tool)), []);
    assert.equal(world.service.core.db.get<{ n: number }>("SELECT count(*) n FROM items")!.n, 0);
    assert.equal(world.service.core.db.get<{ n: number }>("SELECT count(*) n FROM cards")!.n, 0);
    await phone.sync();
    assert.deepEqual([...phone.entries.values()].filter((e) => e.section !== "done" || /parcel/i.test(JSON.stringify(e))), []);
  });

  test("Trying twice at once", async () => {
    await drafted();
    world.model.clear();
    world.model.script({ text: "Looked.", delayMs: 500 });
    const [a, b] = await Promise.all([1, 2].map(() => world.call("POST", `/v1/abilities/${ID}/try`)));
    assert.equal(a.trial.run, b.trial.run);
    await world.ended(a.trial.run);
  });

  test("A failed try doesn't count", async () => {
    await drafted();
    world.model.clear();
    world.model.always({ status: 400 });
    const { trial } = await world.call("POST", `/v1/abilities/${ID}/try`);
    assert.equal((await world.ended(trial.run)).status, "failed");
    const after = await view();
    assert.deepEqual([after.tried, after.canKeep], [false, false]);
    assert.ok(after.trial.why);
  });

  test("Access removed", async () => {
    await drafted();
    let ability = await world.call("PATCH", `/v1/abilities/${ID}`, { off: ["search_mail", "something else"] });
    assert.deepEqual(ability.missing, ["It can't see which parcels are coming."]);
    assert.equal(ability.can[0].on, false);
    // The trial doesn't have it, and nor does the kept one.
    await tried("I couldn't look.");
    assert.ok(!names(world).includes("search_mail"));
    assert.ok(names(world).includes("propose_action"));
    ability = await world.call("POST", `/v1/abilities/${ID}/keep`);
    world.model.clear();
    world.model.script({ tools: [propose([{ action: "mail.archive", args: { mails: ["M1"] } }])] }, "No.");
    const run = await world.ended((await world.call("POST", `/v1/jobs/${ability.job}/run`)).id);
    assert.ok(!names(world).includes("search_mail"));
    assert.ok(!names(world).includes("hand_over"), "nor can it pass the work to someone who has");
    // Its role may archive, but this ability didn't ask for that.
    assert.deepEqual(run.items, []);
  });

  test("Keep and drop", async () => {
    await drafted({ show: "widget", when: { kind: "every", minutes: 60 }, uses: [{ name: "search_mail", for: "see which parcels are coming" }] });
    await tried("Two parcels are late.");
    const kept = await world.call("POST", `/v1/abilities/${ID}/keep`);
    assert.equal(kept.status, "kept");
    assert.deepEqual(await world.call("POST", `/v1/abilities/${ID}/keep`), kept, "the same tap twice makes one");
    const has = async () => [(await world.call("GET", "/v1/jobs")).some((j: any) => j.id === kept.job), (await world.call("GET", "/v1/skills")).some((s: any) => s.id === kept.skill), (await world.call("GET", "/v1/widgets")).length === 1];
    assert.deepEqual(await has(), [true, true, true]);
    const [widget] = await world.call("GET", "/v1/widgets");
    assert.equal(widget.events.map((e: any) => (e.type === "TEXT_MESSAGE_CONTENT" ? e.delta : "")).join(""), "Two parcels are late.", "the trial's answer is already there");

    const { change } = await world.call("DELETE", `/v1/abilities/${ID}`);
    assert.deepEqual(await has(), [false, false, false]);
    assert.deepEqual(await world.call("GET", "/v1/abilities"), []);
    world.pass(2 * HOUR);
    assert.equal((await world.runs()).filter((r) => r.job === kept.job).length, 0);

    await world.call("POST", `/v1/changes/${change.id}/undo`);
    assert.deepEqual(await has(), [true, true, true]);
    assert.equal((await view()).status, "kept");
    assert.ok((await world.call("GET", `/v1/jobs/${kept.job}`)).nextDue > world.now());
  });

  test("Only when asked", async () => {
    await drafted({ when: { kind: "request" } });
    await tried("Fine.");
    const kept = await world.call("POST", `/v1/abilities/${ID}/keep`);
    assert.equal(kept.job, null);
    const skill = (await world.call("GET", "/v1/skills")).find((s: any) => s.id === kept.skill);
    assert.deepEqual([skill.title, skill.on], ["Late parcels", true]);
  });

  test("Ability asks for more", async () => {
    // Desk can't read the web, and never will: that is what keeps private things in.
    let ability = await drafted({ uses: [{ name: "read_page", for: "look up the shop" }] });
    assert.deepEqual(ability.needs.map((n: any) => [n.service, n.role, n.possible]), [["web", "Desk", false]]);
    await tried("I can't.");
    assert.ok(!names(world).includes("read_page"), "the trial doesn't get it either");
    let refused = await world.raw("POST", `/v1/abilities/${ID}/keep`);
    assert.deepEqual([refused.status, refused.body.code], [409, "needs_access"]);

    // Keeper can be given mail, by the owner and in Tools only.
    world.model.clear();
    world.model.script({ tools: [draft({ role: "keeper", uses: [{ name: "search_mail", for: "see parcels" }] })] }, "Changed.");
    await world.call("POST", `/v1/abilities/${ID}/tell`, { text: "let Keeper do it" });
    ability = await finished();
    assert.equal(ability.role, "keeper");
    assert.equal(ability.tried, false, "a new draft is tried again");
    assert.deepEqual(ability.needs.map((n: any) => [n.service, n.possible]), [["mail", true]]);
    await tried("Nothing.");
    refused = await world.raw("POST", `/v1/abilities/${ID}/keep`);
    assert.match(refused.body.message, /Keeper doesn't have .*under Tools/);
    assert.ok(!names(world).includes("search_mail"));
    await world.call("PUT", "/v1/access/mail/roles/keeper", { on: true });
    await tried("Now I can.");
    assert.ok(names(world).includes("search_mail"));
    const kept = await world.call("POST", `/v1/abilities/${ID}/keep`);
    assert.equal(kept.status, "kept");
    // Taken away again, the kept one loses it as well.
    await world.call("PUT", "/v1/access/mail/roles/keeper", { on: false });
    world.model.clear();
    world.model.script("No mail.");
    await world.ended((await world.call("POST", `/v1/jobs/${kept.job}/run`)).id);
    assert.ok(!names(world).includes("search_mail"));
  });

  test("A draft with things that don't exist", async () => {
    world.model.script({ tools: [draft({ uses: [{ name: "run_code", for: "do anything" }] })] }, { tools: [draft({ role: "boss" })] }, "I can't do it.");
    await world.call("PUT", `/v1/abilities/${ID}`, { text: "Do anything" });
    const ability = await finished();
    assert.equal(ability.status, "failed");
    assert.match(world.told(), /There is no \\+"run_code/);
    assert.match(world.told(), /There is no role/);
    assert.equal(ability.why, "I can't do it.");
    assert.equal((await world.raw("POST", `/v1/abilities/${ID}/try`)).status, 409);
  });
});
