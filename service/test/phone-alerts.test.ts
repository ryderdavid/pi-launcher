import assert from "node:assert/strict";
import { generateKeyPairSync } from "node:crypto";
import { writeFileSync } from "node:fs";
import { join } from "node:path";
import { afterEach, beforeEach, describe, test } from "node:test";
import { type Dialog, parseDialogs } from "../src/dialogs.ts";
import { firebaseSender, type Wake } from "../src/push.ts";
import { Phone } from "./phone.ts";
import { outbox, propose, until, World } from "./world.ts";

describe("phone-alerts", () => {
  let world: World;
  let phone: Phone;
  let sent: Wake[];
  let answer: () => "sent" | "gone";
  const noon = Date.UTC(2027, 0, 12, 12);
  beforeEach(async () => {
    sent = [];
    answer = () => "sent";
    world = await World.create({}, { push: async (wake) => (sent.push(wake), answer()), pushWaits: [0, 10, 10] });
    world.offset = noon - Date.now();
    phone = await Phone.paired(world);
    await phone.raw("PUT", "/v1/me/push", { token: "address-1" });
  });
  afterEach(() => world.close());

  test("Push body", async () => {
    await world.ask({ tools: [propose([outbox("a private sentence")], { why: "a private reason" })] }, "a private request");
    await until(() => sent.length === 1, "a push");
    assert.deepEqual(Object.keys(sent[0]!), ["to", "data", "loud"]);
    assert.deepEqual([sent[0]!.to, sent[0]!.loud, Object.keys(sent[0]!.data)], ["address-1", true, ["look"]]);
    assert.match(sent[0]!.data.look, /^[0-9a-f]{20}$/);
  });

  describe("a dialog on the Mac", () => {
    let waiting: Dialog[] | null;
    const needs = async () => ((await world.call("GET", "/v1/feed")).entries as { section?: string; title: string; detail: string }[]).filter((e) => e.section === "needs");
    /** Looks once, and waits for it. */
    const look = async (ms: number) => { world.pass(ms); await new Promise((done) => setTimeout(done, 50)); };
    beforeEach(async () => {
      waiting = [];
      await world.restart({}, { push: async (wake) => (sent.push(wake), "sent"), pushWaits: [0], dialogs: async () => waiting });
      waiting = [{ app: "/opt/homebrew/bin/python3.15", service: "kTCCServiceSystemPolicyRemovableVolumes", at: world.now() }];
    });

    test("Nobody at the Mac", async () => {
      await look(61_000);
      await until(() => sent.length === 1, "a push");
      const [entry, ...more] = await needs();
      assert.equal(more.length, 0);
      assert.match(entry!.detail, /^python3\.15 wants files on an external drive, since 12:00\sPM\. /);
      for (let i = 0; i < 5; i++) await look(3_600_000);
      assert.equal(sent.length, 1);
      assert.doesNotMatch(JSON.stringify(sent), /python/);
    });

    test("Dialog at night", async () => {
      world.offset += 14 * 3_600_000;
      waiting = [];
      await world.ask({ tools: [propose([outbox("one")])] });
      waiting = [{ app: "com.example.app", service: "kTCCServiceMicrophone", at: world.now() }];
      await look(61_000);
      await until(() => sent.length === 1, "a push for the dialog");
      const entries = (await world.call("GET", "/v1/feed")).entries as { kind?: string; section?: string; alert?: string }[];
      assert.deepEqual(entries.filter((e) => e.section === "needs").map((e) => `${e.kind} ${e.alert}`).sort(), ["card held", "news sent"]);
      assert.equal(sent.length, 1);
    });

    test("Answered at the Mac", async () => {
      await look(61_000);
      await until(() => sent.length === 1, "a push");
      waiting = [];
      await look(30_000);
      assert.equal((await needs()).length, 0);
      await until(() => sent.length === 2, "the push that takes it away");
      assert.equal(sent[1]!.loud, false);
    });

    test("Answered quickly", async () => {
      await look(30_000);
      waiting = [];
      await look(60_000);
      assert.deepEqual([sent.length, (await needs()).length], [0, 0]);
    });

    test("The watcher can't say", async () => {
      await look(61_000);
      waiting = null;
      await look(30_000);
      assert.equal((await needs()).length, 1);
      assert.equal(parseDialogs("no json"), null);
      assert.equal(parseDialogs(JSON.stringify({ monitor: "stale", events: [] })), null);
      assert.deepEqual(parseDialogs(JSON.stringify({ monitor: "running", events: [{ observed_at: "2026-12-25T10:15:41+00:00", app: "a", service: "s" }] })), [{ app: "a", service: "s", at: Date.UTC(2026, 11, 25, 10, 15, 41) }]);
    });

    test("one without a recorded answer isn't kept for ever", async () => {
      await look(61_000);
      await look(86_400_000);
      assert.equal((await needs()).length, 0);
    });
  });

  test("the message to Firebase holds nothing else", async () => {
    const file = join(world.sandbox.data, "firebase.json");
    const { privateKey } = generateKeyPairSync("rsa", { modulusLength: 2048, privateKeyEncoding: { format: "pem", type: "pkcs8" }, publicKeyEncoding: { format: "pem", type: "spki" } });
    writeFileSync(file, JSON.stringify({ project_id: "p", client_email: "e@x", private_key: privateKey, token_uri: "https://sign.in/token" }), { mode: 0o600 });
    const asked: { url: string; body: string }[] = [];
    const send = firebaseSender(file, (async (url: string, init: any) => {
      asked.push({ url, body: String(init.body) });
      return url.includes("sign.in") ? Response.json({ access_token: "t", expires_in: 3600 }) : Response.json({ name: "x" });
    }) as typeof fetch);
    await send({ to: "address", data: { look: "0123" }, loud: true });
    await send({ to: "address", data: { look: "0123" }, loud: false });
    assert.equal(asked.filter((a) => a.url.includes("sign.in")).length, 1, "one sign-in serves many");
    assert.deepEqual(JSON.parse(asked[1]!.body), { message: { token: "address", data: { look: "0123" }, android: { priority: "HIGH", ttl: "86400s", collapse_key: "look" } } });
  });

  test("Quiet hours", async () => {
    world.offset += 11 * 3_600_000; // 23:00
    await world.ask({ tools: [propose([outbox("one")])] });
    await world.ask({ tools: [propose([outbox("two")])] });
    await phone.sync();
    assert.deepEqual(phone.section("needs").map((e) => e.alert), ["held", "held"], "they are on Now, marked as quiet");
    world.pass(7.5 * 3_600_000); // 06:30
    assert.equal(sent.length, 0);
    world.pass(3_600_000); // 07:30
    await until(() => sent.length > 0, "the morning push");
    assert.equal(sent.length, 1, "one sound for the whole night");
    await phone.sync();
    assert.deepEqual(phone.section("needs").map((e) => e.alert), ["sent", "sent"]);
  });

  test("a kind marked urgent is not held", async () => {
    await phone.raw("PATCH", "/v1/settings", { urgent: ["outbox.append"] });
    world.offset += 12 * 3_600_000;
    await world.ask({ tools: [propose([outbox("now")])] });
    await until(() => sent.length === 1, "a push at night");
  });

  test("other phones are told quietly when a card is answered", async () => {
    const card = await world.ask({ tools: [propose([outbox("hello")])] });
    await until(() => sent.length === 1, "a push");
    await phone.decide(card);
    await until(() => sent.length === 2, "the quiet push");
    assert.deepEqual([sent[1]!.loud, sent[1]!.data], [false, sent[0]!.data]);
  });

  test("a lost push is tried again, and a dead address is forgotten", async () => {
    let tries = 0;
    answer = () => {
      if (++tries < 3) throw new Error("firebase 503");
      return "gone";
    };
    await world.ask({ tools: [propose([outbox("hello")])] });
    await until(async () => tries === 3 && !(await phone.raw("GET", "/v1/phones")).body[0].canWake, "three tries");
  });
});
