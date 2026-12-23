// The real service with the scripted model, for trying the app on a device. Nothing here is real:
// no keys, no network, a temporary folder. Usage: node test/demo.ts [port]
// It prints a pairing link, and then takes one command on each line: link, card, two, move, door, direct, live, slow, change, tile FILE, revoke, status, quit.
import { mkdirSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { createInterface } from "node:readline";
import { crc32, deflateSync } from "node:zlib";
import { z } from "zod";
import { listAdd, outboxAppend } from "../src/actions/files.ts";
import { action } from "../src/actions/types.ts";
import { defaultConfigFile, loadConfig } from "../src/config.ts";
import { ROLES } from "../src/roster.ts";
import { firebaseSender } from "../src/push.ts";
import { FakeWeb, Library } from "./library.ts";
import { HOUSE_KEY, HouseServer } from "./house-server.ts";
import { MailWorld, PRIYA, use } from "./mail-world.ts";
import { Search } from "./search-server.ts";
import { list, outbox, propose } from "./world.ts";

const port = Number(process.argv[2] ?? 4399);
const door = action({
  name: "door.unlock", label: "Unlock a door", description: "Demo", schema: z.strictObject({ door: z.string() }), level: "fingerprint", min: "fingerprint",
  show: ({ door }) => ({ title: `Unlock the ${door}?`, lines: ["Only a demo. No door will open."], verb: "Unlock" }), execute: () => ({}),
});
const roles = ROLES.map((role) => ({ ...role, actions: [...role.actions, "door.unlock"] }));
// "--push" sends real, empty pushes through Firebase to whichever phone pairs with this demo.
const push = process.argv.includes("--push") ? firebaseSender(loadConfig(defaultConfigFile()).firebaseFile!) : async () => "sent" as const;
const search = await new Search().start();
search.pages = [
  { url: "https://example.com/", title: "Seven slot wheel: two years on", content: "I have had mine since the first batch.\n\nMine is quiet. I could not hear it over the fan, even at two in the morning.\n\n" + "The belt needed one adjustment in the first winter, which took ten minutes. ".repeat(12) },
  { url: "https://example.org/", title: "The 7 slot wheel", content: "Carries seven 2 inch filters. Weighs 1.1 kg.\n\nLoud and proud, 45 dB. Best price today." },
];
// An invented vault with a few articles, one that has a real picture, and one that no page can be made of.
const vault = mkdtempSync(join(tmpdir(), "pi-demo-vault-"));
const story = (title: string, about: string, parts: number) => `<html><body><article><h1>${title}</h1>${Array.from({ length: parts }, (_, i) => `${i % 5 === 4 ? `<h2>Part ${(i + 1) / 5 + 1}</h2>` : ""}<p>${about} This is paragraph ${i + 1}, and it takes its time. ${"Most of it is patience, some of it is luck, and the rest is written down so that nobody has to find it out twice. ".repeat(1 + (i % 3))}</p>`).join("")}</article></body></html>`;
const web = new FakeWeb();
web.pages.set("https://lab.test/threats", story("Threat modelling a home network", "Start with what you would miss most.", 90)).set("https://agents.test/tools", story("Tool permissions that people actually read", "A permission nobody reads protects nobody.", 24));
const png = (w: number, h: number) => {
  const chunk = (type: string, data: Buffer) => { const body = Buffer.concat([Buffer.from(type), data]), size = Buffer.alloc(4), sum = Buffer.alloc(4); size.writeUInt32BE(data.length); sum.writeUInt32BE(crc32(body)); return Buffer.concat([size, body, sum]); };
  const head = Buffer.alloc(13); head.writeUInt32BE(w, 0); head.writeUInt32BE(h, 4); head.set([8, 2, 0, 0, 0], 8);
  const rows = Buffer.alloc((w * 3 + 1) * h);
  for (let y = 0; y < h; y++) for (let x = 0; x < w; x++) rows.set([20 + (180 * x) / w, 40 + (60 * y) / h, 90 + (120 * y) / h], y * (w * 3 + 1) + 1 + x * 3);
  return Buffer.concat([Buffer.from([137, 80, 78, 71, 13, 10, 26, 10]), chunk("IHDR", head), chunk("IDAT", deflateSync(rows)), chunk("IEND", Buffer.alloc(0))]);
};
web.picture = async () => ({ type: "image/png", bytes: png(900, 500) });
const shelf = new Library(vault);
shelf.write("Resources/Reading List.md", shelf.read().replace("### 2026-10\n", "- [ ] [Threat modelling a home network](https://lab.test/threats) — *Home Lab Weekly*, n.d. · added 2026-11-01\n- [ ] [Tool permissions that people actually read](https://agents.test/tools) — *Agents*, n.d. · added 2026-10-30\n### 2026-10\n"));
let handsOff = false;
// An invented house. A phone on a cable needs its port too: adb reverse tcp:4398 tcp:4398
const house = await new HouseServer().start(port - 1);
house.slowMs = 400;
const world = await MailWorld.open({ port, vault: { dir: vault }, search: { url: search.url, model: "quick" }, homeAssistant: { url: house.url, phoneUrl: house.url }, timeZone: Intl.DateTimeFormat().resolvedOptions().timeZone }, { roles, actions: [outboxAppend, listAdd, door], tickMs: 1000, keys: { openrouter: "k1", anthropic: "k2", fastmail: "mail-key", homeassistant: HOUSE_KEY }, push, web, handsOff: () => handsOff });
await world.call("PATCH", "/v1/settings", { quiet: { on: false, from: "22:30", to: "07:00" } });
const say = (...words: unknown[]) => console.log(...words);
let last = "";
// An invented day, on this Mac's own clock.
const here = { timeZone: Intl.DateTimeFormat().resolvedOptions().timeZone };
const dayFrom = (days: number) => new Date(Date.now() + days * 86_400_000).toLocaleDateString("sv-SE");
const vendor = { name: "Orbit Supplies", email: "sales@orbit.test" };
const firmware = world.post.mail(PRIYA, "Switch firmware", "Which evening suits you for the switch firmware? Thursday at 9?");
const quote = world.post.mail(vendor, "Your quote", "You will have the quote by Monday.");
const news = [1, 2, 3].map((n) => world.post.mail({ name: "Deals", email: `deals${n}@shop.test` }, `Winter sale, part ${n}`, "Buy more."));
world.post.event("Change review", `${dayFrom(0)}T09:00`, "PT1H30M", here);
world.post.event("Lunch with Sam", `${dayFrom(0)}T12:00`, "PT1H", { ...here, locations: ["Corner Café"], participants: [PRIYA] });
world.post.event("Vendor call", `${dayFrom(0)}T13:00`, "PT1H", here);
world.post.event("Planning", `${dayFrom(1)}T13:00`, "PT2H", here);
world.post.event("Demo", `${dayFrom(2)}T14:00`, "PT1H", here);
const dentist = world.post.event("Dentist", `${dayFrom(1)}T10:00`, "PT45M", here);
const ask = async (...items: { action: string; args: unknown }[]) => {
  const card = await world.ask({ tools: [propose(items, { why: "You asked for this a moment ago." })] }, "demo");
  last = card.id;
  say("card", card.id);
};
// What Pi answers to the next question asked on the phone.
const examples = JSON.parse(readFileSync(new URL("../../catalog/blocks.json", import.meta.url), "utf8")).examples as any[];
const show = (...names: string[]) => ({ name: "show_blocks", args: { blocks: names.map((name) => examples.find((e) => e.component === name)) } });
const words = (text: string, pieceMs = 60) => ({ text, pieces: Math.ceil(text.length / 6), pieceMs });
const answers: Record<string, () => unknown> = {
  plan: () => world.model.script({ tools: [{ name: "now", args: {} }], delayMs: 700 }, { tools: [show("Timeline", "Switches")] }, words("Yes. It clears at **9:40** and the Rosette Nebula stays high until about 2. The moon is bright, so shoot hydrogen and oxygen.")),
  wheels: () => world.model.script({ tools: [show("Compare")] }, words("The 7 slot, by a little. Move the sliders if something else matters more.")),
  draft: () => world.model.script({ tools: [propose([outbox("Thursday 9 pm works for me.")], { why: "You asked me to tell the group.", next: "Say that they know" })] }, words("They know.")),
  times: () => world.model.script({ tools: [use("show_blocks", { blocks: [{ component: "Slots", title: "New time for the dentist", slots: [`${dayFrom(1)}T11:00`, `${dayFrom(1)}T15:30`, `${dayFrom(2)}T08:30`, `${dayFrom(2)}T14:30`, `${dayFrom(3)}T10:30`], minutes: 45, message: "Hi, could we move Thursday to {choice} instead? Thank you.", to: "the clinic", phone: "+1 555 0100" }] })] }, words("They have five openings. I'd take the early one: before work, and clear of everything.")),
  why: () => world.model.script({ tools: [use("search_web", { query: "7 slot wheel noise" })] }, { tools: [use("show_why", { sure: "fairly", claims: [{ claim: "Owners say it is quiet", source: 1, quote: "Mine is quiet. I could not hear it" }, { claim: "It takes all your filters", source: 2, quote: "Carries seven 2 inch filters" }, { claim: "It is light enough", source: 2, quote: "Weighs 900 grams" }] })] }, words("Get the 7 slot. Owners say it's quiet, and it takes every filter you have.")),
  without: () => world.model.script({ tools: [use("show_why", { sure: "guess", claims: [{ claim: "The shop measured 45 dB", source: 2, quote: "45 dB" }] })] }, words("Then I'm less sure. The shop's own number says it is loud.")),
  page: () => world.model.script(words("In short: this page is an example that anyone may use in documents. There is nothing to buy and nothing to decide.")),
  long: () => world.model.script(words("Once upon a time there was a telescope that nobody had used for years. ".repeat(30), 120)),
  all: () => world.model.script({ tools: [show("Slots", "Pick", "Dial")] }, words("Three to try.")),
  earlier: async () => {
    const job = (await world.call("GET", "/v1/jobs")).find((j: any) => j.title === "Parcels");
    world.model.script({ tools: [propose([{ action: "job.change", args: { job: job.id, when: { kind: "daily", time: "08:30", days: [1, 2, 3, 4, 5, 6, 7] } } }])] }, words("Done."));
  },
  teach: () => world.model.script({ delayMs: 900, tools: [use("draft_ability", {
    title: "Windows at sunset", role: "keeper", about: "Looks at every window at sunset and tells you which are open.", steps: "Look at the house. Name the windows that are open. Put closing them on the list.",
    when: { kind: "sun", event: "sunset", offset: 0 }, uses: [{ name: "look_at_house", for: "see which windows are open" }, { name: "list.add", for: "remind you to close them" }],
  })] }, words("There it is.")),
  teachmore: () => world.model.script({ tools: [use("draft_ability", {
    title: "Bills in the house", role: "keeper", about: "Turns the porch light on when a bill comes.", steps: "Look for bills.",
    when: { kind: "request" }, uses: [{ name: "search_mail", for: "find bills" }, { name: "house.do", for: "turn the light on" }],
  })] }, words("There it is.")),
  try: () => world.model.script({ delayMs: 900, tools: [use("look_at_house", {})] }, { tools: [propose([list("Close the study window")])] }, words("The window in the study is open.")),
  // The next tile asked for: a draft with a mistake, then a good one.
  making: () => {
    const file = (style: string) => `tile "Denver" {\n  size: large\n  source h = http("https://api.weather.gov/gridpoints/BOU/63,62/forecast/hourly") every 30m json\n  let hours = (h.data.properties.periods ?? []).take(6)\n  says: h.there ? "Denver, \${hours[0].temperature} degrees" : "Denver, nothing yet"\n  Column {\n    gap: 8\n    Text { text: "Denver"; ${style} }\n    Text { text: "Nothing yet"; style: muted; visible: !h.there }\n    for x in hours { Row { Text { text: fmtTime(parseTime(x.startTime), "HHmm"); style: muted; width: 60 }; Text { text: "\${x.temperature}°"; style: label; width: 50 }; Text { text: x.shortForecast; weight: 1; maxLines: 1 } } }\n  }\n}`;
    const hand = (style: string, changed: string) => ({ tools: [{ name: "try_tile", args: { tile: file(style), changed } }], delayMs: 1500 });
    world.model.script(hand("syle: heading", "The next hours in Denver"), hand("style: heading", "The next hours in Denver"), "It shows the next six hours in Denver.");
  },
  fail: () => world.model.always({ status: 503, error: "down" }),
  fine: () => world.model.always(words("Everything is fine here.")),
};
for (const [name, script] of Object.entries(answers)) answers[name] = async () => (world.model.clear(), await script(), say("next", name));
const commands: Record<string, (...words: any[]) => unknown> = {
  link: async () => say((await world.call("POST", "/v1/pair/code", { url: `http://127.0.0.1:${port}` })).link),
  card: () => ask(outbox("Thursday 9 pm works for the switch firmware. I’ll post the rollback plan by noon.")),
  two: () => ask(outbox("One short line"), list("oat milk")),
  move: () => ask({ action: "event.change", args: { event: dentist.id, was: `${dayFrom(1)}T10:00`, start: `${dayFrom(2)}T08:30` } }),
  door: () => ask({ action: "door.unlock", args: { door: "front door" } }),
  direct: async () => (world.model.script({ tools: [propose([list("oat milk")])] }, "Added oat milk."), say("run", (await world.run("Add oat milk to the list")).status)),
  live: async () => (world.model.script({ tools: [{ name: "show_on_now", args: { subject: "parcel", title: "Your parcel is two stops away", detail: "Demo", state: "live", progress: 0.8 } }] }, "Watching."), say("run", (await world.run("Watch my parcel")).status)),
  change: async () => {
    const card = await world.call("GET", `/v1/approvals/${last}`);
    await world.call("POST", `/v1/approvals/${last}/edit`, { digest: card.digest, item: card.items[0].id, args: { text: "Friday 9 pm is better." } });
    say("changed");
  },
  // Says no to everything that still waits, so the next thing tried starts from a quiet page.
  clean: async () => {
    for (const { card } of (await world.call("GET", "/v1/feed")).entries) if (card?.status === "pending") await world.call("POST", `/v1/approvals/${card.id}/decide`, { digest: card.digest, approve: [] });
    say("clean");
  },
  jobs: async () => {
    const add = (job: object) => world.call("POST", "/v1/jobs", job);
    await add({ title: "Parcels", role: "desk", prompt: "Look for parcels and tell me when one arrives.", schedule: { kind: "daily", time: "09:00", days: [1, 2, 3, 4, 5] } });
    await add({ title: "Doors and heating at night", role: "keeper", prompt: "Look whether everything is shut.", schedule: { kind: "daily", time: "22:45" }, alone: "look" });
    await add({ title: "Price of the filter wheel", role: "scout", prompt: "Watch the price.", schedule: { kind: "every", minutes: 360 } });
    say("jobs", (await world.call("GET", "/v1/jobs")).length);
  },
  skill: () => {
    const folder = join(world.sandbox.data, "skills", "tidy-receipts");
    mkdirSync(folder, { recursive: true });
    writeFileSync(join(folder, "SKILL.md"), "---\nname: Tidy receipts\ndescription: Lists this month's receipts.\n---\nFind every receipt from this month and list them with the total.");
    say("a skill was put in the folder");
  },
  keydead: () => (world.post.mood = "key", say("the mail key is dead")),
  revoke: async () => {
    for (const phone of await world.call("GET", "/v1/phones")) await world.call("DELETE", `/v1/phones/${phone.id}`);
    say("revoked");
  },
  phones: async () => say(JSON.stringify(await world.call("GET", "/v1/phones"))),
  brief: async () => {
    world.model.clear();
    world.model.script({ tools: [propose([
      { action: "mail.send", args: { replyTo: firmware.id, to: [PRIYA], text: "Thursday 9 pm works for the switch firmware. I'll post the rollback plan by noon." } },
      { action: "mail.send", args: { replyTo: quote.id, to: [vendor, { email: "boss@orbit.test" }], text: "Morning. Could you send the quote before our 1 pm call?" } },
      { action: "event.add", args: { title: "Dentist", start: `${dayFrom(4)}T08:30`, minutes: 45 } }, { action: "mail.archive", args: { mails: news.map((m) => m.id) } },
    ], { why: "The quote was promised for Monday and hasn't come." })] });
    say("look", (await world.call("POST", "/v1/brief/look")).run);
  },
  sent: () => say(JSON.stringify({ sent: world.post.sent.map((m) => m.text), drafts: world.post.drafts.map((m) => m.text), events: world.post.events.map((e) => e.title), inbox: world.post.mails.filter((m) => m.labels.includes("Inbox")).length })),
  maildown: () => (world.post.mood = "down", say("mail is down")),
  mailup: () => (world.post.mood = "well", say("mail is up")),
  list: () => say(shelf.read()),
  marks: () => { try { say("marks", JSON.stringify(shelf.marks())); } catch { say("marks", "none yet"); } },
  emptylist: () => (shelf.write("Resources/Reading List.md", "# Reading List\n"), say("the list is empty")),
  handsoff: () => (handsOff = !handsOff, say("hands off", handsOff)),
  housedown: () => (house.down(), say("the house is down")),
  houseup: () => (house.mood = "well", say("the house is up")),
  back: () => (house.set("binary_sensor.back_door", house.state("binary_sensor.back_door") === "on" ? "off" : "on"), say("back door", house.state("binary_sensor.back_door"))),
  calls: () => say(JSON.stringify(house.calls.map((c) => [`${c.domain}.${c.service}`, ...c.targets]))),
  // Has a tile tried by the phone, from a file. The picture lands next to it.
  tile: async (file: string, size = "large") => {
    const from = Date.now();
    const { checked } = await world.service.checks.ask({ making: "demo", phone: null, size, text: readFileSync(file, "utf8"), scripts: {} }, new AbortController().signal);
    if (checked?.picture) writeFileSync(`${file}.png`, checked.picture);
    say("tile", checked ? JSON.stringify({ ms: Date.now() - from, height: checked.height, errors: checked.errors, notes: checked.notes, picture: checked.picture?.length ?? 0 }) : "no phone answered");
  },
  outbox: () => say(JSON.stringify(world.outbox())),
  status: async () => say(JSON.stringify((await world.call("GET", "/v1/feed")).entries.map((e: any) => [e.section, e.title, e.detail, e.alert]))),
  ...answers,
  quit: async () => (await world.close(), await search.stop(), await house.stop(), rmSync(vault, { recursive: true, force: true }), process.exit(0)),
};
say(`ready on ${port}`);
await commands.link!();
for await (const line of createInterface({ input: process.stdin })) {
  const [name = "", ...rest] = line.trim().split(" "), command = commands[name];
  try {
    command ? await command(...rest) : say("?", Object.keys(commands).join(" "));
  } catch (error) {
    say("failed", String(error));
  }
}
