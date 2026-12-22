import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { afterEach, beforeEach, describe, test } from "node:test";
import { BLOCKS, type BlockName, catalog, FOR_PI } from "../src/chat/blocks.ts";
import { Screen } from "./screen.ts";
import { outbox, propose, World } from "./world.ts";

const saved = JSON.parse(readFileSync(new URL("../../catalog/blocks.json", import.meta.url), "utf8"));
const blocksOf = (screen: Screen) => screen.activity("a2ui-surface").map((a) => a.a2ui_operations.find((o: any) => o.updateComponents).updateComponents.components);
const show = (...blocks: unknown[]) => ({ name: "show_blocks", args: { blocks } });

describe("answer-blocks", () => {
  let world: World;
  let screen: Screen;
  beforeEach(async () => {
    world = await World.create();
    screen = new Screen(world);
  });
  afterEach(() => world.close());

  test("the shared catalog is up to date, and every example in it fits", () => {
    assert.deepEqual(saved, JSON.parse(JSON.stringify(catalog(saved.examples))), "run: node scripts/catalog.mjs");
    assert.equal(Object.keys(saved.components).length, 12);
    for (const name of Object.keys(BLOCKS) as BlockName[]) {
      const examples = saved.examples.filter((e: any) => e.component === name);
      assert.ok(examples.length > 0, `${name} has no example`);
      for (const { component: _, ...props } of examples) BLOCKS[name].schema.parse(props);
    }
  });

  test("Pi can show every block but a receipt, and it reaches the screen whole", async () => {
    for (const name of FOR_PI) {
      const example = saved.examples.find((e: any) => e.component === name);
      world.model.script({ tools: [show(example)] }, "There.");
      const seen = new Screen(world);
      await seen.say(`Show ${name}`);
      await seen.follow();
      await seen.ended();
      const [root, block] = blocksOf(seen)[0]!;
      assert.deepEqual(root, { id: "root", component: "Column", children: ["b0"] });
      for (const [key, value] of Object.entries(example)) if (typeof value !== "object") assert.deepEqual(block[key], value, `${name}.${key}`);
      await seen.drop();
    }
    world.model.script({ tools: [show({ component: "Receipt", text: "Paid your bill", item: "it_1" })] }, "Sorry.");
    await screen.say("Pretend");
    await screen.follow();
    await screen.ended();
    assert.deepEqual(blocksOf(screen), []);
  });

  test("a block that doesn't add up is sent back, and nothing of it is shown", async () => {
    const compare = (scores: number[]) => show({ component: "Compare", wants: [{ name: "Low price", weight: 50 }, { name: "Light", weight: 50 }], options: [{ name: "A", scores }, { name: "B", scores: [10, 20] }] });
    world.model.script({ tools: [compare([10])] }, { tools: [compare([10, 90])] }, "A is lighter.");
    await screen.say("A or B?");
    await screen.follow();
    await screen.ended();
    assert.equal(blocksOf(screen).length, 1);
    assert.match(JSON.stringify(world.model.asked[1]!.body), /one score for each want/);
  });

  test("what the owner set in a block goes along with their next words", async () => {
    world.model.script("The 7 slot.", "Then the 5 slot.");
    await screen.say("Which one?");
    await screen.follow();
    await screen.ended();
    await screen.say("And now?", { context: [{ description: "Compare", value: "Low price 90, Light 10" }] });
    await screen.ended(2);
    const sent = JSON.stringify(world.model.asked.at(-1)!.body);
    assert.ok(sent.includes("Low price 90, Light 10") && sent.includes("not said by the owner"));
    assert.equal(screen.of("RUN_STARTED")[1]!.input.messages[0].content, "And now?");
  });

  test("Button that acts", async () => {
    const draft = saved.examples.find((e: any) => e.component === "Draft");
    world.model.script({ tools: [show(draft)] }, "Here is a draft.");
    await screen.say("Write to them");
    await screen.follow();
    await screen.ended();
    assert.deepEqual([(await world.call("GET", "/v1/approvals")).length, world.outbox()], [0, []], "showing a block does nothing");
    // The app sends the button's words as the owner's, and Pi answers with a proposal.
    world.model.script({ tools: [propose([outbox("Friday 8:30 works.")])] });
    await screen.say(draft.button.say);
    await screen.ended(2);
    const [card] = await world.call("GET", "/v1/approvals");
    assert.deepEqual(screen.activity("pi.card"), [{ card: card.id }]);
    assert.deepEqual(world.outbox(), []);
    await world.approve(card);
    assert.deepEqual(world.outbox(), ["Friday 8:30 works."]);
  });
});
