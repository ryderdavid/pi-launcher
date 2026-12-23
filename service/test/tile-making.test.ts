import assert from "node:assert/strict";
import { afterEach, beforeEach, describe, test } from "node:test";
import type { Wake } from "../src/push.ts";
import { Phone } from "./phone.ts";
import { until, World } from "./world.ts";

const PNG = "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg==";
const never = new AbortController().signal;

describe("tile-making", () => {
  let world: World, phone: Phone, sent: Wake[];
  beforeEach(async () => {
    sent = [];
    world = await World.create({}, { checkMs: 400, push: async (wake) => (sent.push(wake), "sent" as const), pushWaits: [0] });
    phone = await Phone.paired(world);
    await phone.raw("PUT", "/v1/me/push", { token: "address-1" });
  });
  afterEach(() => world.close());
  const draft = (text: string, more = {}) => world.service.checks.ask({ making: "m1", phone: phone.id, size: "large", text, scripts: {}, ...more }, never);
  const look = async (wait = 0) => (await phone.raw("GET", `/v1/tiles/checks?wait=${wait}`)).body;
  const answer = (id: string, body: object = {}) => phone.raw("POST", `/v1/tiles/checks/${id}`, body);

  test("a draft goes to the phone and comes back", async () => {
    assert.deepEqual(await look(10), { drafts: [], more: false }, "nobody is held while Pi makes nothing");
    world.service.checks.busy = () => true;
    const line = look(10);
    await new Promise((done) => setTimeout(done, 50));
    const asked = draft("tile {}", { scripts: { s: { at: 1, text: "hi", problem: null, every: 5 } } });
    const { drafts, more } = await line;
    assert.deepEqual([drafts.length, drafts[0].text, drafts[0].size, drafts[0].scripts.s.text, more], [1, "tile {}", "large", "hi", true]);
    assert.equal((await answer(drafts[0].id, { errors: [], notes: ["small"], samples: { a: "{}" }, picture: PNG, height: 300 })).status, 204);
    const { checked } = await asked;
    assert.deepEqual({ ...checked, picture: checked!.picture!.toString("base64") }, { errors: [], notes: ["small"], samples: { a: "{}" }, height: 300, picture: PNG });
    assert.deepEqual(sent, [], "the line was open, so no push was needed");
    assert.deepEqual(await look(), { drafts: [], more: true }, "a correction may follow");
  });

  test("a closed app is woken, and Google learns nothing", async () => {
    const asked = draft("tile \"Secret\" {}");
    await until(() => sent.length === 1, "a push");
    assert.deepEqual(sent, [{ to: "address-1", data: { look: "draft", draft: "1" }, loud: true }]);
    const { drafts } = await look();
    await answer(drafts[0].id);
    assert.ok((await asked).checked);
  });

  test("Answer for an older draft", async () => {
    const first = draft("one");
    const [old] = (await look()).drafts;
    const second = draft("two");
    const late = await answer(old.id, { errors: ["about the first"] });
    assert.deepEqual([late.status, late.body.code], [409, "older_draft"]);
    const [now] = (await look()).drafts;
    assert.equal(now.text, "two");
    await answer(now.id, { notes: ["about the second"] });
    assert.equal((await answer(now.id)).status, 409, "and only once");
    assert.equal((await first).checked, null);
    assert.deepEqual((await second).checked!.notes, ["about the second"]);
  });

  test("the draft waits for a phone that is away, also over a restart", async () => {
    const { checked, id } = await draft("tile {}");
    assert.equal(checked, null);
    await world.restart();
    const heard: unknown[] = [];
    world.service.checks.late = (...all) => heard.push(all);
    const { drafts } = await look();
    assert.equal(drafts[0].id, id);
    await answer(id, { errors: ["1:1: oops"] });
    assert.deepEqual(heard, [["m1", id, { errors: ["1:1: oops"], notes: [], samples: {}, height: null, picture: null }]]);
  });

  test("only the phone that asked tries it", async () => {
    const other = await Phone.paired(world);
    const asked = draft("tile {}");
    assert.deepEqual((await other.raw("GET", "/v1/tiles/checks")).body.drafts, []);
    const [{ id }] = (await look()).drafts;
    assert.equal((await other.raw("POST", `/v1/tiles/checks/${id}`, {})).status, 409);
    await answer(id);
    await asked;
  });
});
