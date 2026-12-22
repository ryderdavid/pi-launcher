import assert from "node:assert/strict";
import { generateKeyPairSync } from "node:crypto";
import { writeFileSync } from "node:fs";
import { join } from "node:path";
import { afterEach, beforeEach, describe, test } from "node:test";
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
