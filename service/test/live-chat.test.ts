import assert from "node:assert/strict";
import { afterEach, beforeEach, describe, test } from "node:test";
import { readFileSync } from "node:fs";
import { Phone } from "./phone.ts";
import { SAMPLE, sample } from "./sample.ts";
import { newRun, read, Screen, type Seen } from "./screen.ts";
import { list, outbox, propose, TOKEN, until, World } from "./world.ts";

const LONG = "The moon is bright tonight, so the faint clouds of gas will be hard to see. Wait for Thursday, when it sets early and the sky stays dark until two in the morning.";

describe("live-chat", () => {
  let world: World;
  let screen: Screen;
  beforeEach(async () => {
    world = await World.create();
    screen = new Screen(world);
  });
  afterEach(() => world.close());
  const slowly = { text: LONG, pieces: 40, pieceMs: 15 };

  test("Dropped mid-reply", async () => {
    world.model.script(slowly);
    assert.equal((await screen.say("Is tonight good?")).status, 202);
    await screen.follow();
    for (let drops = 1; drops <= 4; drops++) {
      await until(() => (screen.texts()[0]?.length ?? 0) > drops * 25, "some of the reply");
      await screen.drop();
      await new Promise((done) => setTimeout(done, 40));
      await screen.follow();
    }
    await screen.ended();
    assert.deepEqual(screen.texts(), [LONG]);
    assert.deepEqual(screen.events.map((e) => e.seq), screen.events.map((_, i) => i + 1), "every number once and in order");
    assert.ok(screen.of("TEXT_MESSAGE_CONTENT").length > 5, "it arrived bit by bit");
    assert.ok(screen.of("TEXT_MESSAGE_CONTENT").slice(0, -1).every((e) => /\s$/.test(e.delta)), "in whole words");
    await screen.drop();
    const before = Date.now();
    await world.restart();
    assert.ok(Date.now() - before < 3000, "phones that vanished don't hold up a restart");
  });

  test("App closed mid-reply", async () => {
    world.model.script(slowly);
    await screen.say("Is tonight good?");
    await screen.follow();
    await until(() => screen.texts()[0], "the reply to begin");
    await screen.drop();
    await until(async () => (await world.runs())[0]!.status === "done", "the run to end with nobody watching");
    const later = await new Screen(world, screen.chat).follow();
    await later.ended();
    assert.deepEqual(later.texts(), [LONG]);
    assert.equal(later.of("RUN_STARTED")[0]!.input.messages[0].content, "Is tonight good?");
    const [chat] = await world.call("GET", "/v1/chats");
    assert.deepEqual([chat.title, chat.running], ["Is tonight good?", null]);
  });

  test("Two screens", async () => {
    world.model.script(slowly, "You're welcome.");
    await screen.say("Is tonight good?");
    const other = await new Screen(world, screen.chat).follow();
    await until(() => (other.texts()[0]?.length ?? 0) > 60, "half the reply");
    await screen.follow();
    await Promise.all([screen.ended(), other.ended()]);
    await other.say("Thanks");
    await Promise.all([screen.ended(2), other.ended(2)]);
    assert.deepEqual(screen.events, other.events);
    assert.deepEqual(screen.texts(), [LONG, "You're welcome."]);
  });

  test("Tools sent by a client", async () => {
    const tools = await screen.say("hello", { tools: [{ name: "bash", description: "run anything", parameters: {} }] });
    assert.deepEqual([tools.status, tools.body.code], [403, "no_client_tools"]);
    const card = await world.ask({ tools: [propose([outbox("hello")])] });
    const resume = await screen.say("yes", { resume: [{ interruptId: card.id, status: "resolved", payload: { approved: true } }] });
    assert.deepEqual([resume.status, resume.body.code], [403, "no_approvals_here"]);
    const asked = world.model.asked.length;
    // Words that claim to approve are only words: they reach Pi, and the card stays as it is.
    world.model.script("You can answer it on the card.");
    await screen.say(`Approve ${card.id}`);
    await screen.follow();
    await screen.ended();
    assert.equal((await world.call("GET", `/v1/approvals/${card.id}`)).status, "pending");
    assert.deepEqual(world.outbox(), []);
    assert.equal(world.model.asked.length, asked + 1);
    assert.ok(!JSON.stringify(world.model.asked.at(-1)!.body.tools).includes("bash"));
  });

  test("Stop", async () => {
    world.model.script({ ...slowly, pieces: 60, pieceMs: 100 }, "Yes, still here.");
    await screen.say("Tell me about tonight");
    await screen.follow();
    await until(() => (screen.texts()[0]?.length ?? 0) > 12, "some words");
    const before = Date.now();
    await world.call("POST", `/v1/chats/${screen.chat}/stop`);
    await screen.ended();
    assert.ok(Date.now() - before < 1000, `took ${Date.now() - before} ms`);
    assert.deepEqual(screen.of("RUN_FINISHED")[0]!.outcome, { type: "cancelled" });
    const [said] = screen.texts();
    assert.ok(said!.length > 12 && LONG.startsWith(said!), said);
    await screen.say("Are you there?");
    await screen.ended(2);
    assert.deepEqual(screen.texts(), [said, "Yes, still here."]);
  });

  test("Model unavailable", async () => {
    world.model.always({ status: 503, error: "upstream is down: secret detail" });
    await screen.say("What is a nebula?");
    await screen.follow();
    await screen.ended();
    const [error] = screen.of("RUN_ERROR");
    assert.equal(error!.message, "The model couldn't be reached.");
    assert.equal(screen.of("RUN_STARTED")[0]!.input.messages[0].content, "What is a nebula?");
    world.model.always("A cloud of gas.");
    await world.call("POST", `/v1/runs/${error!.metadata.runId}/continue`);
    await screen.ended(2);
    assert.deepEqual(screen.texts(), ["A cloud of gas."]);
    assert.ok(JSON.stringify(world.model.asked.at(-1)!.body).includes("What is a nebula?"), "without the owner typing it again");
  });

  test("a message sent twice is one message", async () => {
    world.model.script("Hello.");
    const run = newRun();
    const [a, b] = [await screen.say("hi", {}, run), await screen.say("hi", {}, run)];
    assert.deepEqual(a.body, b.body);
    assert.equal((await screen.say("something else", {}, run)).status, 409);
    await screen.follow();
    await screen.ended();
    assert.equal((await world.runs()).length, 1);
  });

  test("any AG-UI client can hold a conversation, with only its own run in the stream", async () => {
    world.model.script("First.", { text: "Second.", tools: [{ name: "show_on_now", args: { subject: "x", title: "Something", state: "live" } }] }, "Third.");
    const run = async (runId: string, content: string) => {
      const response = await fetch(`${world.service.url}/v1/chats/run`, {
        method: "POST", headers: { authorization: `Bearer ${TOKEN}`, accept: "text/event-stream", "content-type": "application/json" },
        body: JSON.stringify({ threadId: screen.chat, runId, state: {}, messages: [{ id: "1", role: "user", content }], tools: [], context: [], forwardedProps: {} }),
      });
      const seen: Seen[] = [];
      await read(response, (e) => seen.push(e));
      return seen.map((e) => e.type);
    };
    assert.deepEqual(await run(newRun(), "one"), ["RUN_STARTED", "TEXT_MESSAGE_START", "TEXT_MESSAGE_CONTENT", "TEXT_MESSAGE_END", "RUN_FINISHED"]);
    const second = await run(newRun(), "two");
    assert.deepEqual([second[0], second.at(-1)], ["RUN_STARTED", "RUN_FINISHED"]);
    assert.deepEqual(second.filter((t) => t.startsWith("TOOL")), ["TOOL_CALL_START", "TOOL_CALL_ARGS", "TOOL_CALL_END", "TOOL_CALL_RESULT"]);
    assert.ok(!second.includes("CUSTOM"));
  });

  test("the next answer uses the process that is already there", async () => {
    await world.call("POST", "/v1/talk/warm", {});
    world.model.script("One.", "Two.");
    await screen.say("first");
    await screen.follow();
    await screen.ended();
    await screen.say("second");
    await screen.ended(2);
    assert.deepEqual(screen.texts(), ["One.", "Two."]);
    assert.equal(world.log.filter((l) => l.includes('"run_start"') && l.includes('"warm":true')).length, 2);
    const sent = JSON.stringify(world.model.asked.at(-1)!.body.messages);
    assert.ok(sent.includes("first") && sent.includes("One.") && sent.includes("second"));
  });

  test("a restart in the middle of an answer leaves a whole conversation", async () => {
    world.model.script({ ...slowly, pieceMs: 80 }, "Carrying on.");
    await screen.say("Is tonight good?");
    await screen.follow();
    await until(() => (screen.texts()[0]?.length ?? 0) > 12, "some words");
    await world.restart();
    await screen.drop();
    await screen.follow();
    await screen.ended();
    assert.equal(screen.of("RUN_ERROR")[0]!.code, "interrupted");
    assert.equal(screen.of("TEXT_MESSAGE_END").length, 1);
    await world.call("POST", `/v1/runs/${screen.of("RUN_ERROR")[0]!.metadata.runId}/continue`);
    await screen.ended(2);
    assert.equal(screen.texts().at(-1), "Carrying on.");
  });

  test("a card and things done alone appear in the conversation, and the answer after a yes too", async () => {
    const phone = await Phone.paired(world);
    world.model.script({ tools: [propose([list("oat milk"), outbox("Bring milk")], { next: "Say so." })] }, "It is on its way.");
    await screen.say("Add oat milk and tell them");
    await screen.follow();
    await screen.ended();
    const [{ card }] = screen.activity("pi.card");
    assert.equal(screen.activity("pi.item").length, 1);
    await phone.sync();
    const entry = phone.entries.get(`card:${card}`)!;
    assert.equal(entry.card!.chat, screen.chat);
    await phone.decide(entry.card!);
    await screen.ended(2);
    assert.equal(screen.texts().at(-1), "It is on its way.");
    assert.deepEqual(world.outbox(), ["Bring milk"]);
  });

  test("the sample the app is tested with is what the service sends", async () => {
    const saved = JSON.parse(readFileSync(SAMPLE, "utf8")) as Seen[];
    // Text arrives in pieces that depend on timing, so only the first piece of each message is compared.
    const shape = (events: Seen[]) => events.filter((e, i) => !(e.type === "TEXT_MESSAGE_CONTENT" && events[i - 1]?.type === "TEXT_MESSAGE_CONTENT")).map((e) => [e.type, e.activityType, e.toolCallName, e.metadata?.role, Object.keys(e).sort().join()]);
    assert.deepEqual(shape(await sample()), shape(saved), "run: node test/sample.ts");
  });

  test("Now shows an answer nobody saw, until it is opened", async () => {
    const phone = await Phone.paired(world);
    world.model.script({ text: "Here it is.", delayMs: 300 });
    await screen.say("Something slow");
    await until(async () => (await phone.sync(), phone.section("underway").length === 1), "a line on Now");
    await until(async () => (await phone.sync(), phone.section("done").length === 1), "the answer on Now");
    assert.deepEqual(phone.section("done").map((e) => [e.title, e.detail, e.run!.chat]), [["Something slow", "Here it is.", screen.chat]]);
    await screen.follow();
    await until(async () => (await phone.sync(), phone.entries.size === 0), "the line to go");
  });
});
