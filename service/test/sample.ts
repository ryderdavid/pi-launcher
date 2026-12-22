// One conversation as the service really sends it, for the app's tests to replay: catalog/conversation.json.
// Everything in it is made up. Run: node test/sample.ts
import { readFileSync, writeFileSync } from "node:fs";
import { pathToFileURL } from "node:url";
import { z } from "zod";
import { tool } from "../src/tools/types.ts";
import { Screen, type Seen } from "./screen.ts";
import { outbox, propose, until, World } from "./world.ts";

export const SAMPLE = new URL("../../catalog/conversation.json", import.meta.url);
const examples = JSON.parse(readFileSync(new URL("../../catalog/blocks.json", import.meta.url), "utf8")).examples as any[];
const show = (name: string) => ({ name: "show_blocks", args: { blocks: [examples.find((e) => e.component === name)] } });

export async function sample(): Promise<Seen[]> {
  const page = tool({ name: "read_page", description: "Read", schema: z.strictObject({ url: z.string() }), label: ({ url }) => `Read ${new URL(url).hostname}`, run: async ({ url }) => ({ found: [url.includes("moon") ? { title: "Moon tonight", detail: "moon.example", url, text: "The moon is 78 percent lit and sets at 2:10." } : { title: "Sky tonight", detail: "sky.example", url, text: "Clouds until 9:30. It clears at 9:40, and stays clear until morning." }] }) });
  const world = await World.create({}, { tools: [page] });
  try {
    const screen = new Screen(world, "chat_sample0001");
    const looks = [{ name: "read_page", args: { url: "https://sky.example/tonight" } }, { name: "read_page", args: { url: "https://moon.example/" } }];
    world.model.script(
      { tools: looks },
      { tools: [{ name: "show_why", args: { sure: "fairly", claims: [{ claim: "The clouds are gone by 9:40", source: 1, quote: "It clears at 9:40" }, { claim: "The moon sets around 2", source: 2, quote: "sets at 2 am" }] } }, show("Timeline")] },
      { text: "Yes. It clears at **9:40** and the Rosette Nebula stays high until about 2. The moon is bright, so shoot hydrogen and oxygen.", pieces: 24, pieceMs: 25 },
      { text: "I can tell the group.", tools: [propose([outbox("Observing from 9:40 tonight.")], { why: "You wanted them to know.", next: "Say that they know" })] },
      { text: "They know. Clear skies." },
      { tools: [{ name: "hand_over", args: { to: "scout", request: "Compare three filter wheels." } }] },
      { tools: [show("Compare")] }, "The 7 slot. You own six filters.",
      { text: "The 5 slot is cheaper, but it leaves one of your filters in the box.", pieces: 12, pieceMs: 700 },
    );
    await screen.say("Is tonight worth setting up for?", { forwardedProps: { role: "scout" } }, "run_sample0001");
    await screen.follow();
    await screen.ended(1);
    await screen.say("Tell the group", {}, "run_sample0002");
    await screen.ended(2);
    await world.approve((await world.call("GET", "/v1/approvals"))[0]);
    await screen.ended(3);
    await screen.say("Which filter wheel should I buy?", { forwardedProps: { role: "desk" } }, "run_sample0003");
    await screen.ended(5);
    await screen.say("And the cheap one?", {}, "run_sample0004");
    await until(() => screen.events.at(-1)?.type === "TEXT_MESSAGE_CONTENT", "the first words");
    await world.call("POST", `/v1/chats/${screen.chat}/stop`);
    await screen.ended(6);
    world.model.script({ tools: [{ name: "show_why", args: { sure: "guess", claims: [{ claim: "The clouds are gone by 9:40", source: 1, quote: "It clears at 9:40" }] } }] }, "It clears, but I'm guessing about the moon.");
    await world.call("POST", `/v1/chats/${screen.chat}/without`, { sources: [2] });
    await screen.ended(7);
    world.model.always({ status: 503, error: "down" });
    await screen.say("Are you there?", {}, "run_sample0005");
    await screen.ended(8);
    return screen.events;
  } finally {
    await world.close();
  }
}

if (import.meta.url === pathToFileURL(process.argv[1]!).href) {
  const events = await sample();
  writeFileSync(SAMPLE, `[\n${events.map((e) => JSON.stringify(e)).join(",\n")}\n]\n`);
  console.log(`${events.length} events: ${[...new Set(events.map((e) => e.type))].join(", ")}`);
  process.exit();
}
