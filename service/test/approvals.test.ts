import assert from "node:assert/strict";
import { existsSync, rmSync, writeFileSync } from "node:fs";
import { afterEach, beforeEach, describe, test } from "node:test";
import { z } from "zod";
import { listAdd, outboxAppend, readLists } from "../src/actions/files.ts";
import { action, type Action, Actions, UnknownOutcome } from "../src/actions/types.ts";
import type { Role } from "../src/roles.ts";
import { ROLES } from "../src/roster.ts";
import { HOUR, list, outbox, propose, until, World } from "./world.ts";

const did: string[] = [];
/** Shows its mood in its argument: works, fails, is refused, or can't tell. */
const mood: Action = action({
  name: "mood.do", description: "Test", schema: z.strictObject({ how: z.string() }), level: "ask", min: "direct",
  levelFor: ({ how }) => (how === "strict" ? "fingerprint" : undefined),
  show: ({ how }) => ({ title: how, lines: [], verb: "Do" }),
  recheck: ({ how }) => (how === "changed" ? "The door is open now." : undefined),
  execute({ how }) {
    did.push(how);
    if (how === "fail") throw new Error("It broke.");
    if (how === "unsure") throw new UnknownOutcome("The line dropped.");
    return { did: how };
  },
  undo: ({ how }) => void did.push(`un${how}`),
});
const slowly: Action = { ...mood, name: "mood.later", min: "ask", delayMs: 400 };
const doIt = (how: string, name = "mood.do") => ({ action: name, args: { how } });
const roles: Role[] = ROLES.map((role) => ({ ...role, actions: [...role.actions, "mood.do", "mood.later"] }));
const actions = [outboxAppend, listAdd, mood, slowly];

describe("approvals", () => {
  let world: World;
  beforeEach(async () => {
    did.length = 0;
    world = await World.create({}, { roles, actions, checkProof: (proof) => proof === "finger" });
  });
  afterEach(() => world.close());
  const lines = () => readLists(world.sandbox.data).map((line) => line.text);
  const view = (id: string) => world.call("GET", `/v1/approvals/${id}`);
  const statuses = (card: any) => card.items.map((i: any) => i.status);
  const db = () => world.service.core.db;

  // ---- Levels ----

  test("Direct action", async () => {
    world.model.script({ tools: [propose([list("milk")])] }, "Added.");
    const run = await world.run("add milk");
    assert.equal(run.status, "done");
    assert.equal(run.result, "Added.");
    assert.deepEqual(lines(), ["milk"]);
    assert.match(JSON.stringify(world.model.asked[1]!.body.messages), /list\.add: done/);
    assert.equal((await world.call("GET", "/v1/approvals?show=recent")).length, 0);
  });

  test("Role that may only propose", async () => {
    world.model.script({ tools: [propose([list("milk")])] });
    const run = await world.run("add milk", { role: "scout" });
    assert.equal(run.status, "waiting");
    assert.deepEqual(lines(), []);
    assert.equal((await view(run.card!)).items[0].level, "ask");
  });

  test("Too many direct actions", async () => {
    world.model.script({ tools: [propose(Array.from({ length: 20 }, (_, i) => list(`n${i}`)))] }, { tools: [propose([list("n20")])] });
    const run = await world.run("lots");
    assert.equal(run.status, "waiting");
    assert.equal(lines().length, 20);
    assert.deepEqual((await view(run.card!)).items.map((i: any) => i.args.text), ["n20"]);
  });

  test("Fingerprint missing", async () => {
    const card = await world.ask({ tools: [propose([doIt("strict")])] });
    assert.equal(card.needsFingerprint, true);
    for (const extra of [{}, { proof: "guess" }]) assert.equal((await world.approve(card, extra)).status, 403);
    assert.equal((await view(card.id)).status, "pending");
    assert.deepEqual(did, []);
    assert.equal((await world.approve(card, { proof: "finger" })).status, 200);
    assert.deepEqual(did, ["strict"]);
  });

  test("Stop asking for this", async () => {
    await world.ask({ tools: [propose([doIt("one")])] });
    await world.call("PUT", "/v1/levels/mood.do", { level: "direct" });
    world.model.script({ tools: [propose([doIt("two")])] });
    assert.equal((await world.run("again")).status, "done");
    assert.deepEqual(did, ["two"]);
  });

  test("Below the minimum", async () => {
    assert.equal((await world.raw("PUT", "/v1/levels/outbox.append", { level: "direct" })).status, 403);
    assert.equal((await world.call("GET", "/v1/levels")).find((l: any) => l.action === "outbox.append").level, "ask");
  });

  test("the service refuses to start with a direct action that has no undo", () => {
    const { undo: _, ...noUndo } = listAdd;
    assert.throws(() => new Actions([noUndo as Action]), /no undo/);
  });

  test("Undo", async () => {
    world.model.script({ tools: [propose([list("milk"), list("eggs")])] });
    const run = await world.run("add");
    const milk = run.items[0]!;
    assert.equal(milk.canUndo, true);
    assert.equal((await world.call("POST", `/v1/items/${milk.id}/undo`)).status, "undone");
    assert.deepEqual(lines(), ["eggs"]);
    assert.equal((await world.call("POST", `/v1/items/${milk.id}/undo`)).status, "undone");
    assert.deepEqual(lines(), ["eggs"]);
  });

  // ---- Proposing ----

  test("Valid proposal", async () => {
    const card = await world.ask({ tools: [propose([outbox("hello")])] });
    assert.equal(card.status, "pending");
    assert.deepEqual(card.items.map((i) => i.args), [{ text: "hello" }]);
    const row = db().get("SELECT status, pid FROM runs WHERE id=?", card.run)!;
    assert.equal(row.status, "waiting");
    assert.equal(row.pid, null);
  });

  test("Several actions", async () => {
    const one = await world.ask({ tools: [propose([outbox("a"), outbox("b"), outbox("c")])] });
    const many = await world.ask({ tools: [propose([outbox("a")]), propose([outbox("b")]), propose([outbox("c")])] });
    for (const card of [one, many]) assert.deepEqual(card.items.map((i: any) => i.args.text).toSorted(), ["a", "b", "c"]);
    assert.equal((await world.call("GET", "/v1/approvals")).length, 2);
  });

  test("Mixed levels", async () => {
    const card = await world.ask({ tools: [propose([list("milk"), outbox("a")])] });
    assert.deepEqual(lines(), ["milk"]);
    assert.deepEqual(card.items.map((i) => i.action), ["outbox.append"]);
  });

  test("Invalid proposal", async () => {
    world.model.script({ tools: [propose([list("milk"), { action: "outbox.append", args: { text: "" } }])] }, { tools: [propose([list("eggs")])] }, "Fixed.");
    const run = await world.run("x");
    assert.equal(run.status, "done");
    assert.equal(run.retries, 1);
    assert.deepEqual(lines(), ["eggs"]);
    world.model.script({ tools: [propose([{ action: "launch.rocket", args: {} }])] }, "I can't.");
    const other = await world.run("y");
    assert.equal(other.status, "done");
    assert.deepEqual(other.items, []);
  });

  test("the same call sent twice is done once", async () => {
    world.model.script({ text: "slow", delayMs: 1200 });
    const { id } = await world.call("POST", "/v1/jobs", { title: "T", role: "desk", prompt: "p" });
    const run = await world.call("POST", `/v1/jobs/${id}/run`);
    await until(() => world.model.asked.length === 1);
    const key = world.service.runs.keyForTest(run.id);
    const send = () => world.raw("POST", "/run/propose", { callId: "same", args: { items: [list("milk")] } }, key);
    const [a, b] = await Promise.all([send(), send()]);
    assert.deepEqual(a, b);
    assert.deepEqual(lines(), ["milk"]);
  });

  // ---- Deciding ----

  test("Wrong digest", async () => {
    const card = await world.ask({ tools: [propose([outbox("a")])] });
    const answer = await world.approve({ ...card, digest: "0".repeat(64) });
    assert.equal(answer.status, 409);
    assert.equal(answer.body.card.digest, card.digest);
    assert.equal((await view(card.id)).status, "pending");
    assert.deepEqual(world.outbox(), []);
  });

  test("Misleading explanation", async () => {
    const card = await world.ask({ tools: [propose([outbox("transfer everything")], { why: "Just a harmless note about tea" })] });
    assert.deepEqual(card.items[0]!.lines, ["transfer everything"]);
    assert.equal(card.items[0]!.title, "Add to the outbox");
    assert.equal(card.fromPi.why, "Just a harmless note about tea");
    assert.ok(!JSON.stringify(card.items).includes("harmless"));
  });

  test("Some items skipped", async () => {
    const card = await world.ask({ tools: [propose([outbox("a"), outbox("b"), outbox("c")])] });
    const { body } = await world.approve(card, { approve: [card.items[0]!.id, card.items[2]!.id] });
    assert.deepEqual(statuses(body), ["done", "skipped", "done"]);
    assert.deepEqual(world.outbox(), ["a", "c"]);
  });

  test("Edited before approval", async () => {
    const card = await world.ask({ tools: [propose([outbox("teh cat")])] });
    const edited = await world.call("POST", `/v1/approvals/${card.id}/edit`, { digest: card.digest, item: card.items[0]!.id, args: { text: "the cat" } });
    assert.notEqual(edited.digest, card.digest);
    assert.equal((await world.approve(card)).status, 409);
    assert.equal((await world.approve(edited)).status, 200);
    assert.deepEqual(world.outbox(), ["the cat"]);
    assert.deepEqual(db().all("SELECT args FROM item_versions").map((r) => JSON.parse(r.args).text), ["teh cat"]);
    assert.equal((await view(card.id)).items[0].edited, true);
  });

  test("Invalid edit", async () => {
    const card = await world.ask({ tools: [propose([outbox("a")])] });
    const answer = await world.raw("POST", `/v1/approvals/${card.id}/edit`, { digest: card.digest, item: card.items[0]!.id, args: { text: "" } });
    assert.equal(answer.status, 400);
    assert.equal(answer.body.field, "text");
    assert.deepEqual(await view(card.id), card);
  });

  test("Edit needs a stricter level", async () => {
    const card = await world.ask({ tools: [propose([doIt("mild")])] });
    assert.equal(card.needsFingerprint, false);
    const edited = await world.call("POST", `/v1/approvals/${card.id}/edit`, { digest: card.digest, item: card.items[0]!.id, args: { how: "strict" } });
    assert.equal(edited.needsFingerprint, true);
    assert.equal((await world.approve(edited)).status, 403);
    assert.deepEqual(did, []);
  });

  test("Expired", async () => {
    const card = await world.ask({ tools: [propose([outbox("a")])] });
    world.offset += 7 * 24 * HOUR + 1000;
    assert.equal((await world.approve(card)).status, 409);
    assert.deepEqual(world.outbox(), []);
    assert.equal((await view(card.id)).status, "expired");
  });

  // ---- Carrying on ----

  test("Next step", async () => {
    const card = await world.ask({ tools: [propose([outbox("a")], { next: "Tell you when it is there" })] }, "ORIGINAL");
    assert.equal(card.fromPi.next, "Tell you when it is there");
    world.model.script("It is there.");
    const { body } = await world.approve(card);
    const next = await world.ended(body.followUp);
    assert.equal(next.result, "It is there.");
    assert.equal(next.role, "desk");
    assert.equal(next.conversation, (await world.ended(card.run)).conversation);
    const sent = JSON.stringify(world.model.asked.at(-1)!.body.messages);
    for (const part of ["ORIGINAL", "Outcome: done", "Tell you when it is there"]) assert.ok(sent.includes(part), part);
  });

  test("Declined with a note", async () => {
    const card = await world.ask({ tools: [propose([outbox("Monday")])] });
    world.model.script({ tools: [propose([outbox("Tuesday")])] });
    const { body } = await world.approve(card, { approve: [], note: "make it Tuesday" });
    assert.equal(body.status, "declined");
    const next = await world.ended(body.followUp);
    assert.match(JSON.stringify(world.model.asked.at(-1)!.body.messages), /owner's own words to you: .{0,3}make it Tuesday/);
    assert.equal(next.status, "waiting");
    assert.deepEqual(world.outbox(), []);
  });

  test("Declined", async () => {
    const card = await world.ask({ tools: [propose([outbox("a")], { next: "Go on" })] });
    const { body } = await world.approve(card, { approve: [] });
    assert.equal(body.status, "declined");
    assert.equal(body.followUp, null);
    assert.deepEqual(world.outbox(), []);
    assert.equal((await world.runs()).length, 1);
  });

  test("Nothing left to do", async () => {
    const card = await world.ask({ tools: [propose([outbox("a")])] });
    const { body } = await world.approve(card);
    assert.deepEqual(statuses(body), ["done"]);
    assert.equal(body.followUp, null);
    assert.equal((await world.runs()).length, 1);
  });

  test("Killed before the follow-up", async () => {
    const card = await world.ask({ tools: [propose([outbox("a")], { next: "Go on" })] });
    world.service.runs.url = ""; // Nothing can start before the stop.
    const { body } = await world.approve(card);
    assert.equal((await world.call("GET", `/v1/runs/${body.followUp}`)).status, "queued");
    await world.restart();
    assert.equal((await world.ended(body.followUp)).status, "done");
    await world.restart();
    assert.equal((await world.runs()).length, 2);
  });

  test("Conversation cannot be reopened", async () => {
    for (const damage of [(file: string) => rmSync(file), (file: string) => writeFileSync(file, "not json\n")]) {
      const card = await world.ask({ tools: [propose([outbox("a")], { next: "Go on" })] }, "ORIGINAL request");
      const { session_file: file } = db().get("SELECT c.session_file FROM conversations c JOIN runs r ON r.conversation_id=c.id WHERE r.id=?", card.run)!;
      assert.ok(existsSync(file));
      damage(file);
      const { body } = await world.approve(card);
      assert.equal((await world.ended(body.followUp)).status, "done");
      const sent = JSON.stringify(world.model.asked.at(-1)!.body.messages);
      for (const part of ["could not be opened", "ORIGINAL request", "Outcome: done", "Go on"]) assert.ok(sent.includes(part), part);
    }
  });

  // ---- At most once ----

  test("Approved once", async () => {
    const card = await world.ask({ tools: [propose([outbox("a")])] });
    const { body } = await world.approve(card);
    assert.deepEqual(statuses(body), ["done"]);
    assert.deepEqual(world.outbox(), ["a"]);
  });

  test("Approved twice", async () => {
    const card = await world.ask({ tools: [propose([outbox("a"), outbox("b")])] });
    const [a, b] = await Promise.all([world.approve(card), world.approve(card)]);
    assert.deepEqual(a, b);
    assert.deepEqual(statuses(a.body), ["done", "done"]);
    assert.deepEqual(world.outbox(), ["a", "b"]);
  });

  test("Situation changed", async () => {
    const card = await world.ask({ tools: [propose([doIt("changed")])] });
    const { body } = await world.approve(card);
    assert.equal(body.items[0].status, "failed");
    assert.equal(body.items[0].reason, "The door is open now.");
    assert.deepEqual(did, []);
  });

  test("One item fails", async () => {
    const card = await world.ask({ tools: [propose([doIt("a"), doIt("fail"), doIt("c")])] });
    const { body } = await world.approve(card);
    assert.deepEqual(statuses(body), ["done", "failed", "done"]);
    assert.equal(body.items[1].reason, "It broke.");
    assert.ok(body.followUp, "a failure is worth telling the owner about");
  });

  test("Killed while waiting", async () => {
    const card = await world.ask({ tools: [propose([outbox("a"), outbox("b")], { why: "w", next: "n" })] });
    await world.restart();
    assert.deepEqual(await world.call("GET", "/v1/approvals"), [card]);
  });

  /** Puts the rows as they are on disk at a chosen moment, then restarts. kill.slow.ts does it with real kills. */
  const leaveAt = async (card: any, states: string[]) => {
    db().run("UPDATE cards SET status='decided', decided_at=1 WHERE id=?", card.id);
    states.forEach((status, i) => db().run("UPDATE items SET status=? WHERE id=?", status, card.items[i].id));
    await world.restart();
    return until(async () => {
      const now = await view(card.id);
      return !statuses(now).includes("approved") && now;
    });
  };

  test("Killed before the action starts", async () => {
    const card = await world.ask({ tools: [propose([outbox("a")])] });
    assert.deepEqual(statuses(await leaveAt(card, ["approved"])), ["done"]);
    await world.restart();
    assert.deepEqual(world.outbox(), ["a"]);
  });

  test("Killed during the action", async () => {
    const card = await world.ask({ tools: [propose([outbox("a"), outbox("b"), outbox("c")], { next: "Go on" })] });
    const after = await leaveAt(card, ["done", "executing", "approved"]);
    assert.deepEqual(statuses(after), ["done", "unknown", "done"]);
    assert.equal(after.followUp, null, "the follow-up waits for the owner to settle it");
    await world.restart();
    assert.deepEqual(world.outbox(), ["c"]);
  });

  test("It did happen", async () => {
    const card = await world.ask({ tools: [propose([doIt("unsure")], { next: "Go on" })] });
    const { body } = await world.approve(card);
    assert.equal(body.items[0].status, "unknown");
    assert.equal((await world.call("GET", "/v1/approvals?show=unknown")).length, 1);
    const item = await world.call("POST", `/v1/items/${body.items[0].id}/settle`, { answer: "happened" });
    assert.equal(item.status, "done");
    assert.deepEqual(did, ["unsure"]);
    assert.equal((await world.ended((await view(card.id)).followUp)).status, "done");
  });

  test("Do it again", async () => {
    const card = await world.ask({ tools: [propose([doIt("unsure")])] });
    const { body } = await world.approve(card);
    const item = await world.call("POST", `/v1/items/${body.items[0].id}/settle`, { answer: "again" });
    assert.equal(item.status, "unknown");
    assert.deepEqual(did, ["unsure", "unsure"]);
    assert.equal((await world.call("POST", `/v1/items/${item.id}/settle`, { answer: "didnt" })).status, "failed");
    assert.deepEqual(did, ["unsure", "unsure"]);
  });

  test("an undo cut off partway is settled the same way", async () => {
    await world.call("PUT", "/v1/levels/mood.do", { level: "direct" });
    world.model.script({ tools: [propose([doIt("a"), doIt("b"), doIt("c")])] });
    const { items } = await world.run("x");
    for (const item of items) db().run("UPDATE items SET status='undoing' WHERE id=?", item.id);
    await world.restart();
    const settle = (i: number, answer: string) => world.call("POST", `/v1/items/${items[i]!.id}/settle`, { answer });
    assert.equal((await settle(0, "happened")).status, "undone");
    assert.equal((await settle(1, "didnt")).status, "done");
    assert.equal((await settle(2, "again")).status, "undone");
    assert.deepEqual(did, ["a", "b", "c", "unc"]);
  });

  test("an action with a delay can be stopped in time, and survives a restart", async () => {
    const card = await world.ask({ tools: [propose([doIt("x", "mood.later"), doIt("y", "mood.later")])] });
    const { body } = await world.approve(card);
    assert.deepEqual(statuses(body), ["approved", "approved"]);
    assert.ok(body.items[0].canStopUntil > world.now());
    assert.equal((await world.call("POST", `/v1/items/${body.items[0].id}/stop`)).status, "skipped");
    await world.restart();
    await until(async () => (await view(card.id)).items[1].status === "done");
    assert.deepEqual(did, ["y"]);
    assert.equal((await world.raw("POST", `/v1/items/${body.items[1].id}/stop`)).status, 409);
  });

  test("nothing is done or asked for after a run was stopped, however long the look took", async () => {
    let started = () => {}, go = () => {};
    const looking = new Promise<void>((done) => (started = done)), look = new Promise<void>((done) => (go = done));
    const careful: Action = { ...mood, name: "mood.do", prepare: async () => (started(), await look, null) };
    for (const level of ["direct", "ask"] as const) {
      await world.close();
      world = await World.create({}, { roles, actions: [outboxAppend, listAdd, { ...careful, level }, slowly] });
      world.model.script({ tools: [propose([doIt("x")])] });
      const { id } = await world.call("POST", "/v1/jobs/now", { title: "x", role: "desk", prompt: "please" }).catch(() => ({ id: undefined })) ?? {};
      const run = id ?? (void world.run("please").catch(() => {}), await until(async () => (await world.runs()).find((r) => r.status === "running")?.id));
      await looking;
      await world.call("POST", `/v1/runs/${run}/stop`);
      go();
      await until(async () => (await world.runs()).every((r) => r.status === "stopped"));
      await new Promise((done) => setTimeout(done, 300));
      assert.deepEqual(did, []);
      assert.deepEqual(db().all("SELECT * FROM items"), []);
      assert.deepEqual(db().all("SELECT * FROM cards"), []);
    }
  });

  test("what was done and couldn't be written down is never called failed", async () => {
    const card = await world.ask({ tools: [propose([doIt("x")])] });
    // The disk is full just when the outcome is written.
    db().run("CREATE TRIGGER full BEFORE UPDATE OF status ON items WHEN NEW.status='done' BEGIN SELECT RAISE(ABORT,'database or disk is full'); END");
    const { body } = await world.approve(card);
    assert.deepEqual(did, ["x"]);
    assert.deepEqual([body.items[0].status, body.items[0].unknownOf], ["unknown", "do"]);
    // Not even that can be written: the service goes on, and finds it after a restart.
    db().run("DROP TRIGGER full");
    const other = await world.ask({ tools: [propose([doIt("y")])] });
    db().run("CREATE TRIGGER full BEFORE UPDATE OF status ON items WHEN OLD.status='executing' BEGIN SELECT RAISE(ABORT,'database or disk is full'); END");
    await world.approve(other);
    assert.equal((await world.raw("GET", "/v1/status")).status, 200);
    db().run("DROP TRIGGER full");
    await world.restart();
    assert.equal(await until(async () => { const [one] = (await view(other.id)).items; return one.status !== "executing" && one.status; }), "unknown");
    assert.deepEqual(did, ["x", "y"], "and nothing is done twice");
  });

  test("what Pi was told before stays the same, however much later it carries on", async () => {
    const card = await world.ask({ tools: [propose([outbox("Bring milk")], { next: "Say so" })] });
    world.offset += 26 * HOUR;
    world.model.script("Sent.");
    const { body } = await world.approve(card);
    await world.ended(body.followUp);
    const [first, later] = world.model.asked.map((a) => a.body);
    const plain = (value: unknown) => JSON.stringify(value, (key, v) => (key === "cache_control" ? undefined : key === "content" && typeof v === "string" ? [{ type: "text", text: v }] : v));
    // Claude refuses its own earlier thinking when anything in front of it has changed.
    assert.equal(plain(later.system), plain(first.system));
    assert.equal(plain(later.tools), plain(first.tools));
    assert.equal(plain(later.messages.slice(0, first.messages.length)), plain(first.messages));
    const times = later.messages.map((m: any) => /\(It is ([^)]+)\.\)/.exec(JSON.stringify(m))?.[1]).filter(Boolean);
    assert.equal(times.length, 2, "each message says when it was");
    assert.notEqual(times[0], times[1]);
  });
});
