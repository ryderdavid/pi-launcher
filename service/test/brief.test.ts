import assert from "node:assert/strict";
import { afterEach, beforeEach, describe, test } from "node:test";
import { ahead, MailWorld, PRIYA } from "./mail-world.ts";
import { propose, until } from "./world.ts";

describe("brief", () => {
  let world: MailWorld;
  beforeEach(async () => {
    world = await MailWorld.withBrief();
    // Half past six in the morning, whenever this is run.
    const time = new Date().toLocaleTimeString("en-GB", { timeZone: "Europe/London", hour: "2-digit", minute: "2-digit" }).split(":").map(Number) as [number, number];
    world.offset = (24 * 60 - (time[0] * 60 + time[1]) + 6 * 60 + 30) * 60_000;
  });
  afterEach(() => world.close());
  const today = () => new Date(world.now()).toLocaleDateString("sv-SE", { timeZone: "Europe/London" });
  const brief = () => world.call("GET", "/v1/brief");
  const looked = () => until(async () => { const b = await brief(); return b.looked && ["done", "waiting"].includes(b.looked.status) ? b : undefined; }, "the look through the mail");

  test("Clear several", async () => {
    world.post.event("Change review", `${today()}T09:00`, "PT1H30M");
    world.post.event("Lunch with Sam", `${today()}T12:00`, "PT1H", { locations: ["Corner Café"], participants: [PRIYA] });
    const [one, two] = [world.post.mail(PRIYA, "Firmware", "Thursday?"), world.post.mail({ email: "news@shop.test" }, "Sale", "Buy")];
    const reply = (text: string) => ({ action: "mail.send", args: { replyTo: one.id, to: [PRIYA], text } });
    const things = [reply("Thursday works."), reply("And the plan follows."), { action: "mail.archive", args: { mails: [two.id] } }, { action: "event.add", args: { title: "Vet", start: `${ahead(3)}T09:00` } }, { action: "list.add", args: { list: "to do", text: "Stamps" } }];
    world.model.script({ tools: [propose(things, { why: "The quote is late." })] });
    // Nobody is there at seven, so nothing is archived without asking.
    world.pass(31 * 60_000);
    const b = await looked();
    assert.equal(b.line, "2 things today, the first at 9 am. Free after 1 pm.");
    assert.deepEqual(b.events.map((e: any) => e.about), ["Change review, 9 am to 10:30 am.", "Lunch with Sam, 12 pm to 1 pm, at Corner Café. With Priya Nair."]);
    assert.deepEqual([b.missing, b.unread, b.every.when], [[], 2, "Every day at 7:00 am"]);
    const { card } = b;
    const { entries } = await world.call("GET", "/v1/feed");
    const entry = entries.find((e: any) => e.subject === `card:${card.id}`);
    assert.deepEqual([entry.brief, entry.section, entry.title], [true, "needs", `${card.items.length} small things to clear`]);
    // Three are ticked and one isn't: one decision, and an outcome for each.
    const chosen = card.items.filter((_: any, i: number) => i !== 1);
    await world.call("POST", `/v1/approvals/${card.id}/decide`, { digest: card.digest, approve: chosen.map((i: any) => i.id) });
    world.pass(61_000);
    const after = await until(async () => { const { card } = await brief(); return card.items.every((i: any) => !["approved", "executing"].includes(i.status)) ? card : undefined; }, "all of them");
    assert.deepEqual(after.items.map((i: any) => i.status), card.items.map((_: any, i: number) => (i === 1 ? "skipped" : "done")));
    assert.deepEqual(world.post.sent.map((m) => m.text), ["Thursday works."]);
    assert.equal(two.labels.includes("Inbox"), false);
  });

  test("Quiet day", async () => {
    world.model.script("Nothing needs you this morning.");
    const { run } = await world.call("POST", "/v1/brief/look");
    assert.equal((await world.call("POST", "/v1/brief/look")).run, run, "a second tap doesn't look twice");
    const b = await looked();
    assert.deepEqual([b.line, b.looked.said, b.card, b.events, b.missing], ["Nothing is planned today.", "Nothing needs you this morning.", null, [], []]);
  });

  test("Source missing", async () => {
    world.post.event("Change review", `${today()}T09:00`);
    world.post.onlyDown = /email/;
    const b = await brief();
    assert.deepEqual([b.line, b.unread, b.missing], ["One thing today, at 9 am. Free after 10 am.", null, [{ source: "Mail", why: "Fastmail isn't working right now." }]]);
    world.post.onlyDown = /events/;
    const c = await brief();
    assert.deepEqual([c.line, c.unread, c.missing.map((m: any) => m.source)], ["Your calendar couldn't be read.", 0, ["Calendar"]]);
    // Nothing was ever connected: it says so, and doesn't offer what can't work.
    await world.restart(undefined, { keys: { openrouter: "k1", anthropic: "k2" } });
    assert.deepEqual((await brief()).missing.map((m: any) => m.source), ["Mail and calendar"]);
    assert.ok(!world.service.core.roles.get("desk")!.tools.includes("read_mail"));
  });

  test("the job is made once, and stays away when removed", async () => {
    const jobs = await world.call("GET", "/v1/jobs");
    assert.deepEqual(jobs.map((j: any) => [j.title, j.when, j.enabled]), [["Morning brief", "Every day at 7:00 am", true]]);
    await world.restart();
    assert.equal((await world.call("GET", "/v1/jobs")).length, 1);
    await world.call("DELETE", `/v1/jobs/${jobs[0].id}`);
    await world.restart();
    assert.equal((await world.call("GET", "/v1/jobs")).length, 0);
    assert.equal((await brief()).every, null);
  });
});
