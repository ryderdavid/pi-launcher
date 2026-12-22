// The real service with the scripted model, for trying the app on a device. Nothing here is real:
// no keys, no network, a temporary folder. Usage: node test/demo.ts [port]
// It prints a pairing link, and then takes one command on each line: link, card, two, door, direct, live, slow, change, revoke, status, quit.
import { createInterface } from "node:readline";
import { z } from "zod";
import { listAdd, outboxAppend } from "../src/actions/files.ts";
import { action } from "../src/actions/types.ts";
import { defaultConfigFile, loadConfig } from "../src/config.ts";
import { ROLES } from "../src/roster.ts";
import { firebaseSender } from "../src/push.ts";
import { list, outbox, propose, World } from "./world.ts";

const port = Number(process.argv[2] ?? 4399);
const door = action({
  name: "door.unlock", label: "Unlock a door", description: "Demo", schema: z.strictObject({ door: z.string() }), level: "fingerprint", min: "fingerprint",
  show: ({ door }) => ({ title: `Unlock the ${door}?`, lines: ["Only a demo. No door will open."], verb: "Unlock" }), execute: () => ({}),
});
const roles = ROLES.map((role) => ({ ...role, actions: [...role.actions, "door.unlock"] }));
// "--push" sends real, empty pushes through Firebase to whichever phone pairs with this demo.
const push = process.argv.includes("--push") ? firebaseSender(loadConfig(defaultConfigFile()).firebaseFile!) : async () => "sent" as const;
const world = await World.create({ port }, { roles, actions: [outboxAppend, listAdd, door], tickMs: 1000, push });
await world.call("PATCH", "/v1/settings", { quiet: { on: false, from: "22:30", to: "07:00" } });
const say = (...words: unknown[]) => console.log(...words);
let last = "";
const ask = async (...items: { action: string; args: unknown }[]) => {
  const card = await world.ask({ tools: [propose(items, { why: "You asked for this a moment ago." })] }, "demo");
  last = card.id;
  say("card", card.id);
};
const commands: Record<string, () => unknown> = {
  link: async () => say((await world.call("POST", "/v1/pair/code", { url: `http://127.0.0.1:${port}` })).link),
  card: () => ask(outbox("Thursday 9 pm works for the switch firmware. I’ll post the rollback plan by noon.")),
  two: () => ask(outbox("One short line"), list("oat milk")),
  door: () => ask({ action: "door.unlock", args: { door: "front door" } }),
  direct: async () => (world.model.script({ tools: [propose([list("oat milk")])] }, "Added oat milk."), say("run", (await world.run("Add oat milk to the list")).status)),
  live: async () => (world.model.script({ tools: [{ name: "show_on_now", args: { subject: "parcel", title: "Your parcel is two stops away", detail: "Demo", state: "live", progress: 0.8 } }] }, "Watching."), say("run", (await world.run("Watch my parcel")).status)),
  change: async () => {
    const card = await world.call("GET", `/v1/approvals/${last}`);
    await world.call("POST", `/v1/approvals/${last}/edit`, { digest: card.digest, item: card.items[0].id, args: { text: "Friday 9 pm is better." } });
    say("changed");
  },
  revoke: async () => {
    for (const phone of await world.call("GET", "/v1/phones")) await world.call("DELETE", `/v1/phones/${phone.id}`);
    say("revoked");
  },
  phones: async () => say(JSON.stringify(await world.call("GET", "/v1/phones"))),
  outbox: () => say(JSON.stringify(world.outbox())),
  status: async () => say(JSON.stringify((await world.call("GET", "/v1/feed")).entries.map((e: any) => [e.section, e.title, e.detail, e.alert]))),
  quit: async () => (await world.close(), process.exit(0)),
};
say(`ready on ${port}`);
await commands.link!();
for await (const line of createInterface({ input: process.stdin })) {
  const command = commands[line.trim()];
  try {
    command ? await command() : say("?", Object.keys(commands).join(" "));
  } catch (error) {
    say("failed", String(error));
  }
}
