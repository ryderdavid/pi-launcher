// The twelve blocks an answer can be built from. Pi fills them in, this file checks them, and the app
// draws them. A block can't do anything: its button only says something to Pi, in the owner's name.
import { z } from "zod";
import { jsonSchema, tool, type Tool } from "../tools/types.ts";

const text = (most: number) => z.string().trim().min(1).max(most);
const title = text(80).optional();
const tone = z.enum(["plain", "good", "warm", "alert", "cool"]).optional().describe("Colour, by meaning");
const Time = z.string().regex(/^\d{4}-\d\d-\d\dT\d\d:\d\d$/, "Write times as 2026-12-22T21:40").describe("Local time, like 2026-12-22T21:40");
/** Opens the phone's own messages with the words filled in. The owner sends them there. */
const Phone = z.string().regex(/^\+?[\d ().-]{5,24}$/, "Write only the number").optional().describe("Their phone number, if this goes as a text message");
/** Sent to Pi as the owner's next words. */
const button = z.strictObject({ label: text(40), say: text(300).describe("What the owner says to you by tapping it, in their words. {choice} becomes what is chosen in the block.") }).optional();

export const BLOCKS = {
  Timeline: { about: "Things that happen in order, sized by time: a plan for tonight, a day.", schema: z.strictObject({ title, items: z.array(z.strictObject({ label: text(60), start: Time, end: Time.optional(), tone })).min(1).max(8) }) },
  Compare: {
    about: "Two to four options, ranked by what the owner weighs. Give each option a score from 0 to 100 for every want.",
    schema: z.strictObject({
      title, wants: z.array(z.strictObject({ name: text(24), weight: z.number().min(0).max(100) })).min(1).max(4),
      options: z.array(z.strictObject({ name: text(40), facts: z.array(text(40)).max(3).default([]), scores: z.array(z.number().min(0).max(100)).min(1).max(4), why: text(200).optional().describe("One sentence, shown when this option is first") })).min(2).max(4), button,
    }).refine((b) => b.options.every((o) => o.scores.length === b.wants.length), "Every option needs one score for each want"),
  },
  Slots: {
    about: "Times to choose from. Write them as 2026-12-22T09:00 with the length in minutes, and the owner sees them over their own calendar. With a message, {choice} in it becomes the time they pick; with a phone number too, it opens as a text on their phone.",
    schema: z.strictObject({
      title, slots: z.array(text(30)).min(2).max(8), minutes: z.number().int().min(5).max(1440).optional().describe("How long it takes"),
      message: text(1000).optional().describe("Words to send, with {choice} where the time goes"), to: text(80).optional().describe("Who the message is for"), phone: Phone, button,
      // From the owner's real calendar. Pi can't fill these in.
      days: z.array(z.strictObject({ day: z.string(), busy: z.array(z.strictObject({ title: z.string(), start: Time, end: Time })), clashes: z.record(z.string(), z.string()) })).optional(), unchecked: z.string().optional(),
    }),
  },
  Ticks: { about: "A list to tick off or choose from.", schema: z.strictObject({ title, items: z.array(z.strictObject({ text: text(120), done: z.boolean().default(false) })).min(1).max(20), button }) },
  Ask: { about: "One yes or no question about what the owner wants. For doing something, call propose_action instead.", schema: z.strictObject({ question: text(120), effect: text(160).optional().describe("What a yes leads to"), yes: text(24).default("Yes"), no: text(24).default("No") }) },
  Trend: { about: "One number over time, with an optional limit.", schema: z.strictObject({ title, unit: z.string().max(6).default("").describe("Goes before the number for money, such as $, and after it otherwise"), points: z.array(z.strictObject({ label: text(20), value: z.number() })).min(2).max(60), limit: z.strictObject({ label: text(30), value: z.number() }).optional() }) },
  Dial: { about: "One value to turn up or down, such as a temperature.", schema: z.strictObject({ title: text(60), value: z.number(), min: z.number(), max: z.number(), step: z.number().positive().default(1), unit: z.string().max(6).default(""), button }).refine((b) => b.min < b.max && b.value >= b.min && b.value <= b.max, "The value must be between min and max") },
  Switches: { about: "Steps in a plan that the owner can turn on or off.", schema: z.strictObject({ title, items: z.array(z.strictObject({ label: text(60), on: z.boolean() })).min(1).max(8), button }) },
  Draft: { about: "Words in the owner's name, which they can change before they go.", schema: z.strictObject({ to: text(80).optional(), phone: Phone, text: text(4000), button }) },
  Progress: { about: "How far something is.", schema: z.strictObject({ title: text(80), done: z.number().int().min(0), of: z.number().int().min(1).max(20), detail: text(120).optional() }).refine((b) => b.done <= b.of, "done can't be more than of") },
  Pick: { about: "One choice of two to six, when it is a matter of taste.", schema: z.strictObject({ title, options: z.array(z.strictObject({ label: text(40), detail: text(60).optional(), colour: z.string().regex(/^#[0-9a-fA-F]{6}$/).optional() })).min(2).max(6), button }) },
  /** Only the service makes these, from what was really done. */
  Receipt: { about: "What was done, with a way back.", schema: z.strictObject({ text: text(200), item: z.string() }) },
} as const;
export type BlockName = keyof typeof BLOCKS;
/** What Pi may show. A receipt is a statement that something happened, so it isn't Pi's to make. */
export const FOR_PI = (Object.keys(BLOCKS) as BlockName[]).filter((name) => name !== "Receipt");

export const CATALOG = "pi.launcher/v1";
export const A2UI = "1.0";
export type Block = { component: BlockName } & Record<string, unknown>;
/** An A2UI 1.0 surface with the blocks under each other. */
export const surface = (id: string, blocks: Block[]) => [
  { version: A2UI, createSurface: { surfaceId: id, catalogId: CATALOG } },
  { version: A2UI, updateComponents: { surfaceId: id, components: [{ id: "root", component: "Column", children: blocks.map((_, i) => `b${i}`) }, ...blocks.map((block, i) => ({ id: `b${i}`, ...block }))] } },
];

/** What only the service fills in. */
const OURS = ["days", "unchecked"];
const one = FOR_PI.map((name) => z.strictObject({ component: z.literal(name), ...Object.fromEntries(Object.entries(BLOCKS[name].schema.shape).filter(([key]) => !OURS.includes(key))) }));
export const Shown = z.strictObject({ blocks: z.array(z.discriminatedUnion("component", one as any)).min(1).max(3) });

export const isTime = (text: string): boolean => Time.safeParse(text).success;

export const showBlocks = (show: (runId: string, blocks: Block[]) => void, fill: (block: Block) => Promise<Block> = async (block) => block): Tool =>
  tool({
    name: "show_blocks",
    description: `Show part of your answer as something to look at and use, drawn by the owner's phone. Use it when a picture, a choice or a list says it better than words, at most once or twice in an answer. Call this before you write any words. Once it is shown, say the answer in one or two sentences, without repeating what the block shows. You are told what the owner sets in it when they next speak.\n${FOR_PI.map((name) => `- ${name}: ${BLOCKS[name].about}`).join("\n")}`,
    schema: Shown,
    label: () => "",
    run: async ({ blocks }: any, { runId }) => {
      const good = blocks.map(({ component, ...props }: any, i: number) => {
        const checked = BLOCKS[component as BlockName].schema.safeParse(props);
        if (!checked.success) throw new Error(`Block ${i + 1} (${component}): ${checked.error.issues[0]!.path.join(".")} ${checked.error.issues[0]!.message}. Nothing was shown. Correct it and try once more.`);
        return { component, ...checked.data };
      });
      show(runId, await Promise.all(good.map(fill)));
      return "Shown. Now say the answer in one or two sentences.";
    },
  });

/** What the app and its tests share: catalog/blocks.json, written by scripts/catalog.mjs. */
export const catalog = (examples: Block[]) => ({
  a2ui: A2UI, catalogId: CATALOG,
  components: Object.fromEntries((Object.keys(BLOCKS) as BlockName[]).map((name) => [name, { about: BLOCKS[name].about, schema: jsonSchema(BLOCKS[name].schema) }])),
  examples,
});
