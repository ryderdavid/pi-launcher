// Has a real model make tiles, and a phone or emulator try them. It costs real money (some cents a tile), so it is run by hand:
//   node test/tile-trials.ts anthropic:claude-sonnet-5-6 [low] [port] [folder]
// Then one command a line: make SIZE words, change words, tell words, script yes, keep, quit. Scripts that a model writes really run on this Mac.
// What was asked and what came of it goes into the folder, which is never inside the repository.
import { mkdirSync, mkdtempSync, readFileSync, writeFileSync } from "node:fs";
import { homedir, tmpdir } from "node:os";
import { join } from "node:path";
import { createInterface } from "node:readline";
import { defaultConfigFile, loadConfig, loadKeys } from "../src/config.ts";
import { firebaseSender } from "../src/push.ts";
import { HOUSE_KEY, HouseServer } from "./house-server.ts";
import { World } from "./world.ts";

const [model = "anthropic:claude-sonnet-5-6", thinking = "low", port = "4399", folder = "/tmp/pil-tiles/trials"] = process.argv.slice(2);
const home = join(homedir(), ".config/pi-launcher"), mine = loadConfig(defaultConfigFile());
const models = structuredClone(JSON.parse(readFileSync(join(home, "config.json"), "utf8")).models);
models.work.desk = [model];
models.thinking.desk = thinking;
const { openrouter, anthropic, google } = loadKeys(join(home, "keys.json"));
const house = await new HouseServer().start(Number(port) - 1);
const world = await World.create({ port: Number(port), /** For connections added from the phone. */ keysFile: join(mkdtempSync(join(tmpdir(), "pi-trial-")), "keys.json"), models, dailyCapUsd: 1e9, homeAssistant: { url: house.url, phoneUrl: house.url }, timeZone: Intl.DateTimeFormat().resolvedOptions().timeZone }, {
  keys: { ...(openrouter ? { openrouter } : {}), ...(anthropic ? { anthropic } : {}), ...(google ? { google } : {}), homeassistant: HOUSE_KEY }, push: firebaseSender(mine.firebaseFile!), tickMs: 1000,
});
const { tiles, core } = world.service, say = (...words: unknown[]) => console.log(...words);
core.db.run("UPDATE jobs SET enabled=0, next_due=NULL");
const calls = new Map<string, string[]>();
core.bus.on("run", (run, e) => { if (e.t === "tool_start") calls.set(run, [...(calls.get(run) ?? []), e.name === "tile_help" ? `help:${(e.args as any)?.page}` : e.name]); if (e.t === "tool_end" && e.failed) calls.get(run)?.push(`FAILED ${e.text.slice(0, 300)}`); });

let id = "", tile: { id: string; name: string; text: string; size: any } | undefined, from = 0;
async function done(): Promise<void> {
  let seen = "";
  for (;;) {
    const now = tiles.view(id), line = `${now.status} ${now.step} ${now.tries}`;
    if (line !== seen) say(`  ${((Date.now() - from) / 1000).toFixed(0)}s ${(seen = line)}`);
    if (!["working", "waiting"].includes(now.status)) break;
    await new Promise((next) => setTimeout(next, 300));
  }
  const now = tiles.view(id), out = join(folder, `${model.replace(/[^a-z0-9.]+/gi, "-")}-${new Date().toTimeString().slice(0, 8).replaceAll(":", "")}`);
  mkdirSync(out, { recursive: true, mode: 0o700 });
  const runs = core.db.all("SELECT r.id, r.cost, r.turns, r.status, r.reason FROM runs r JOIN conversations c ON c.id=r.conversation_id WHERE r.kind='tile' AND c.id=(SELECT conversation_id FROM runs WHERE id=(SELECT run_id FROM makings WHERE id=?)) ORDER BY r.queued_at", id);
  const drafts = core.db.all("SELECT * FROM drafts WHERE making=? ORDER BY n", id);
  for (const d of drafts) {
    writeFileSync(join(out, `${d.n}.tile`), d.text);
    if (d.inputs !== "[]") writeFileSync(join(out, `${d.n}.scripts.json`), d.inputs);
    if (d.picture) writeFileSync(join(out, `${d.n}.png`), d.picture);
  }
  const report = { words: now.words, size: now.size, status: now.status, said: now.said, seconds: Math.round((Date.now() - from) / 1000), cost: runs.reduce((sum, r) => sum + r.cost, 0), tries: now.tries, calls: runs.map((r) => calls.get(r.id) ?? []), runs, drafts: drafts.map((d) => ({ n: d.n, line: d.line, ...(d.result ? { errors: JSON.parse(d.result).errors, notes: JSON.parse(d.result).notes, height: JSON.parse(d.result).height } : { unchecked: true }) })) };
  writeFileSync(join(out, "report.json"), JSON.stringify(report, null, 2));
  say("DONE", JSON.stringify({ out, ...report, runs: undefined }, null, 1));
}
const commands: Record<string, (rest: string) => unknown> = {
  link: async () => say((await world.call("POST", "/v1/pair/code")).link),
  make: async (rest) => { const [size = "", ...words] = rest.split(" "); id = `trial-${Date.now()}`; from = Date.now(); tiles.start(id, null, { words: words.join(" "), size: size as any }); await done(); },
  change: async (rest) => { if (!tile) throw new Error("Keep one first."); id = `trial-${Date.now()}`; from = Date.now(); tiles.start(id, null, { words: rest, size: tile.size, tile: { id: tile.id, name: tile.name, text: tile.text } }); await done(); },
  tell: async (rest) => { from = Date.now(); tiles.tell(id, rest || null); await done(); },
  script: async (rest) => { from = Date.now(); say(JSON.stringify(tiles.view(id).scripts)); tiles.answer(id, rest === "yes"); await done(); },
  // stand NAME FILE SECONDS what it tells
  stand: (rest) => { const [name = "", file = "", every = "60", ...about] = rest.split(" "); world.service.scripts.stand({ name, every: Number(every), text: readFileSync(file, "utf8") }, about.join(" ")); say("STANDS", name); },
  keep: () => { const got = tiles.keep(id).tile; tile = { id: got.id, name: got.name, text: got.text, size: got.size }; say("KEPT", got.name, got.version); },
  // For one that was asked for on the phone itself.
  watch: async () => { from = Date.now(); while (!tiles.list().length) await new Promise((next) => setTimeout(next, 300)); id = tiles.list()[0]!.id; from = Date.now(); await done(); },
  spent: () => say("SPENT", world.service.runs.spentToday().toFixed(4)),
  quit: async () => { commands.spent!(""); await world.close(); await house.stop(); process.exit(0); },
};
say(`ready on ${port} with ${model}, thinking ${thinking}`);
await commands.link!("");
for await (const line of createInterface({ input: process.stdin })) {
  const [name = "", ...rest] = line.trim().split(" ");
  try { commands[name] ? await commands[name]!(rest.join(" ")) : say("?", Object.keys(commands).join(" ")); } catch (error) { say("FAILED", String(error)); }
}
