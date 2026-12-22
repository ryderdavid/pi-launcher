import assert from "node:assert/strict";
import { afterEach, beforeEach, describe, test } from "node:test";
import { z } from "zod";
import { listAdd, outboxAppend } from "../src/actions/files.ts";
import { action } from "../src/actions/types.ts";
import { drawQr } from "../src/main.ts";
import { ROLES } from "../src/roster.ts";
import { Phone } from "./phone.ts";
import { outbox, propose, World } from "./world.ts";

let opened = 0;
const unlock = action({
  name: "door.unlock", description: "Test", schema: z.strictObject({ door: z.string() }), level: "fingerprint", min: "fingerprint",
  show: ({ door }) => ({ title: `Unlock the ${door}`, lines: [], verb: "Unlock" }), editable: [{ key: "door", label: "Door" }],
  execute: () => void opened++,
});
const roles = ROLES.map((role) => ({ ...role, actions: [...role.actions, "door.unlock"] }));
const door = { action: "door.unlock", args: { door: "front door" } };

describe("pairing", () => {
  let world: World;
  beforeEach(async () => {
    opened = 0;
    world = await World.create({}, { roles, actions: [outboxAppend, listAdd, unlock] });
  });
  afterEach(() => world.close());

  test("Scan and go", async () => {
    const { link } = await world.call("POST", "/v1/pair/code", { url: "https://mac.example.ts.net:8460" });
    const read = new URL(link);
    assert.equal(read.protocol, "pilauncher:");
    assert.equal(read.searchParams.get("u"), "https://mac.example.ts.net:8460");
    const phone = new Phone(world);
    assert.equal((await phone.scan(link)).status, 200);
    assert.equal((await phone.raw("GET", "/v1/status")).status, 200);
    assert.deepEqual((await phone.raw("GET", "/v1/phones")).body.map((p: any) => [p.name, p.canProve, p.me]), [["Test phone", true, true]]);
    // Nothing that could be used to get in is kept in readable form.
    const saved = JSON.stringify([world.service.core.db.all("SELECT * FROM phones"), world.service.core.db.all("SELECT * FROM pair_codes")]);
    assert.ok(!saved.includes(phone.token) && !saved.includes(read.searchParams.get("c")!));
    assert.ok(!world.log.join().includes(phone.token));
    assert.ok(drawQr(link).split("\n").length > 15);
  });

  test("a lost answer can be asked for again, by the same phone only", async () => {
    const { link } = await world.call("POST", "/v1/pair/code");
    const phone = new Phone(world);
    await phone.scan(link);
    const lost = phone.token;
    assert.equal((await phone.scan(link)).status, 200);
    assert.equal((await phone.raw("GET", "/v1/phones")).body.length, 1);
    assert.equal((await world.raw("GET", "/v1/status", undefined, lost)).status, 401);
    await phone.scan((await world.call("POST", "/v1/pair/code")).link);
    assert.equal((await phone.raw("GET", "/v1/phones")).body.length, 1, "and a new code later doesn't make a second phone of it");
  });

  test("Old code", async () => {
    const { link } = await world.call("POST", "/v1/pair/code");
    await new Phone(world).scan(link);
    const used = await new Phone(world).scan(link);
    assert.deepEqual([used.status, used.body.code], [410, "old_code"]);
    assert.match(used.body.message, /Make a new one/);

    const late = (await world.call("POST", "/v1/pair/code")).link;
    world.pass(5 * 60_000 + 1);
    assert.equal((await new Phone(world).scan(late)).status, 410);
    assert.equal((await new Phone(world).scan("pilauncher://pair?c=not-a-code-that-was-ever-made")).status, 410);
    assert.equal((await new Phone(world).scan((await world.call("POST", "/v1/pair/code")).link)).status, 200);
  });

  test("Phone revoked", async () => {
    const phone = await Phone.paired(world);
    const other = await Phone.paired(world);
    await world.call("DELETE", `/v1/phones/${phone.id}`);
    const answer = await phone.raw("GET", "/v1/feed");
    assert.equal(answer.status, 401);
    assert.match(answer.body.message, /Connect it again/);
    assert.equal((await other.raw("GET", "/v1/feed")).status, 200);
    const card = await world.ask({ tools: [propose([door])] });
    assert.equal((await other.decide(card, { proof: phone.prove(card, card.items.map((i) => i.id)) })).status, 403, "its fingerprint no longer counts either");
    assert.equal((await phone.scan((await world.call("POST", "/v1/pair/code")).link)).status, 200, "and it can be connected again");
  });

  test("a phone that is taken off loses the lines it still has open", async () => {
    const phone = await Phone.paired(world), other = await Phone.paired(world);
    world.model.script({ text: "One two three four five six", pieces: 6, pieceMs: 400 });
    const said = await world.call("POST", "/v1/chats/run", { threadId: "chat-lines", runId: "run-lines", messages: [{ id: "msg-lines", role: "user", content: "Count" }], tools: [], context: [], state: null, forwardedProps: {} });
    const open = (p: Phone) => fetch(`${world.service.url}/v1/chats/${said.chat}/events`, { headers: { authorization: `Bearer ${p.token}`, accept: "text/event-stream" } });
    const [mine, theirs] = [await open(phone), await open(other)];
    const feed = await phone.raw("GET", "/v1/feed");
    const held = phone.raw("GET", `/v1/feed?since=${feed.body.version}&feed=${feed.body.feed}&wait=50`);
    const read = async (r: Response) => { let text = ""; for await (const part of r.body!) text += Buffer.from(part); return text; };
    let over = false;
    const mineEnds = read(mine).catch(() => "").then((text) => ((over = true), text));
    await new Promise((done) => setTimeout(done, 200));
    await world.call("DELETE", `/v1/phones/${phone.id}`);
    assert.doesNotMatch(await mineEnds, /six/);
    assert.equal((await held).status, 401);
    assert.ok(over);
    void theirs.body!.cancel();
  });

  test("a phone can't make codes for other phones", async () => {
    const phone = await Phone.paired(world);
    assert.equal((await phone.raw("POST", "/v1/pair/code")).status, 403);
  });

  test("Good fingerprint", async () => {
    const phone = await Phone.paired(world);
    const card = await world.ask({ tools: [propose([door])] });
    const ids = card.items.map((i) => i.id);
    assert.deepEqual([(await phone.decide(card)).body.code, opened], ["fingerprint", 0]);
    const proof = phone.prove(card, ids);
    const done = await phone.decide(card, { proof });
    assert.deepEqual([done.status, done.body.items[0].status, opened], [200, "done", 1]);
    await phone.decide(card, { proof });
    assert.equal(opened, 1, "the same proof again does nothing more");
  });

  test("Replayed signature", async () => {
    const phone = await Phone.paired(world);
    const first = await world.ask({ tools: [propose([door])] });
    const old = phone.prove(first, first.items.map((i) => i.id));
    await phone.decide(first, { proof: old });
    assert.equal(opened, 1);

    const second = await world.ask({ tools: [propose([door, outbox("hello")])] });
    const ids = second.items.map((i) => i.id);
    assert.equal((await phone.decide(second, { proof: old })).status, 403, "for another card");
    const early = phone.prove(second, ids);
    const edited = (await phone.raw("POST", `/v1/approvals/${second.id}/edit`, { digest: second.digest, item: ids[0], args: { door: "back door" } })).body;
    assert.equal((await phone.decide(edited, { proof: early })).status, 403, "for an earlier version");
    assert.equal((await phone.decide(edited, { proof: phone.prove(edited, [ids[0]!]) })).status, 403, "for other items than the ones chosen");
    assert.equal((await phone.decide(edited, { proof: new Phone(world).prove(edited, ids) })).status, 403, "from a phone nobody paired");
    assert.equal((await phone.decide(edited, { proof: { ...new Phone(world).prove(edited, ids), phone: phone.id } })).status, 403, "with another key");
    assert.equal(opened, 1);
    assert.equal((await phone.decide(edited, { proof: phone.prove(edited, ids) })).status, 200);
    assert.equal(opened, 2);
  });
});
