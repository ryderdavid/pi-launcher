// Small programs that feed tiles. Pi writes them, the owner knows that, and they run as the owner. Each one runs only while a tile
// that reads it is looked at, and as often as it says itself. What it last printed stays, with its age.
import { type ChildProcess, spawn } from "node:child_process";
import { chmodSync, mkdirSync, renameSync, rmSync, writeFileSync } from "node:fs";
import { homedir } from "node:os";
import { join } from "node:path";
import { setTimeout as sleep } from "node:timers/promises";
import { z } from "zod";
import type { Core } from "./core.ts";
import { type Read, type Tool, tool } from "./tools/types.ts";
import { newId, ServiceError, short } from "./util.ts";

export const ScriptInput = z.strictObject({
  name: z.string().regex(/^[a-z0-9][a-z0-9-]{0,40}$/, "a name is small letters, digits and dashes, like coding-sessions"),
  /** Seconds between two runs. */ every: z.number().int().min(5).max(604_800),
  text: z.string().max(200_000).regex(/^#!\s*\//, "the first line says what runs it, like #!/usr/bin/env python3"),
});
export type ScriptInput = z.infer<typeof ScriptInput>;
type Row = Omit<ScriptInput, "name"> & { /** Its name. */ id: string; /** What a standing one tells. */ about: string | null; said: string | null; at: number | null; problem: string | null; tried_at: number | null; created_at: number };
/** As a phone reads it. Times are in seconds, like everything in a tile. */
export type ScriptSaid = { at: number | null; text: string | null; problem: string | null; every: number };
export type Ran = { text: string; problem: string | null; /** What it complained about, for Pi. */ complaint: string };

const LONGEST = 60_000, MOST = 1_000_000, PATIENCE = 20_000;

export class Scripts {
  readonly #core: Core;
  readonly #longest: number;
  readonly #running = new Map<string, Promise<void>>();
  readonly #children = new Set<ChildProcess>();
  constructor(core: Core, longest = LONGEST) {
    this.#core = core;
    this.#longest = longest;
    mkdirSync(this.#dir, { recursive: true, mode: 0o700 });
  }
  get #dir(): string {
    return join(this.#core.config.dataDir, "scripts");
  }
  #file(name: string, text: string): string {
    const file = join(this.#dir, name), next = `${file}.new`;
    writeFileSync(next, text.endsWith("\n") ? text : `${text}\n`, { mode: 0o700 });
    chmodSync(next, 0o700);
    renameSync(next, file);
    return file;
  }
  #row(name: string): Row {
    const row = this.#core.db.get<Row>("SELECT * FROM scripts WHERE id=?", name);
    if (!row) throw new ServiceError(404, "no_script", `There is no script called ${name}.`);
    return row;
  }

  /** One of the owner's own, which any tile may read. It stays when none does. */
  stand(input: ScriptInput, about: string): void {
    this.put(input);
    this.#core.db.update("scripts", input.name, { about });
  }
  unstand(name: string): void {
    if (this.#row(name).about === null) throw new ServiceError(409, "tile_script", `${name} belongs to a tile and goes with it.`);
    this.remove(name);
  }
  standing(): { name: string; every: number; about: string; said: string | null }[] {
    return this.#core.db.all<Row>("SELECT * FROM scripts WHERE about IS NOT NULL ORDER BY id").map(({ id, every, about, said }) => ({ name: id, every, about: about!, said }));
  }
  /** Keeps one, new or changed. What the old one printed stays only while the words are the same. */
  put(input: ScriptInput): void {
    const { db, now } = this.#core;
    const { name, every, text } = input, was = db.get<Row>("SELECT * FROM scripts WHERE id=?", name);
    if (!was) db.insert("scripts", { id: name, every, text, created_at: now() });
    else if (was.text === text) db.update("scripts", name, { every });
    else db.update("scripts", name, { every, text, said: null, at: null, problem: null, tried_at: null });
    this.#file(name, text);
  }
  remove(name: string): void {
    this.#core.db.run("DELETE FROM scripts WHERE id=?", name);
    rmSync(join(this.#dir, name), { force: true });
  }
  list(): (Omit<Row, "text" | "said"> & { file: string })[] {
    return this.#core.db.all<Row>("SELECT * FROM scripts ORDER BY id").map(({ text: _text, said: _said, ...row }) => ({ ...row, file: join(this.#dir, row.id) }));
  }

  /** Whether a role may read this standing one. */
  may: (role: string, name: string) => boolean = () => false;
  /** For a conversation: what a standing one says now, without its pictures. */
  async tell(name: string, role: string): Promise<Read> {
    const mine = this.standing().filter((s) => this.may(role, s.name)), one = mine.find((s) => s.name === name);
    if (!one) throw new Error(`There is no ${name} that you may read. There is: ${mine.map((s) => s.name).join(", ") || "nothing"}.`);
    const { at, text, problem } = await this.read(name, { look: true, now: false });
    const { now, config } = this.#core;
    if (at === null || text === null) throw new Error(problem ? `It has never worked. ${problem}` : "It is still running for the first time. Try again in a moment.");
    const minutes = Math.floor((now() / 1000 - at) / 60), old = minutes < 1 ? "just now" : minutes < 120 ? `${minutes} minutes ago` : `${Math.floor(minutes / 60)} hours ago`;
    const head = `This is from ${old}.${problem ? ` It can't be read now (${problem}), so say how old this is.` : ""} ${short(one.about, 600)}`;
    return { found: [{ title: name.replaceAll("-", " "), detail: `From your Mac, ${old}`, text: `${head}\n\n${plain(text, config.timeZone).slice(0, 40_000)}` }] };
  }

  /** What it last printed. Looked at, it runs when its time has come, and a short one is waited for. */
  async read(name: string, how: { look: boolean; now: boolean }): Promise<ScriptSaid> {
    const { now } = this.#core;
    const row = this.#row(name);
    const due = how.now || (row.tried_at ?? 0) + row.every * 1000 <= now();
    if (how.look && due && !this.#running.has(name)) this.#running.set(name, this.#again(row).finally(() => this.#running.delete(name)));
    const busy = this.#running.get(name);
    if (how.look && busy) await Promise.race([busy, sleep(PATIENCE, undefined, { ref: false })]);
    const { said, at, problem, every } = this.#row(name);
    return { at: at === null ? null : at / 1000, text: said, problem, every };
  }
  async #again(row: Row): Promise<void> {
    const { db, now } = this.#core;
    db.update("scripts", row.id, { tried_at: now() });
    const ran = await this.#run(this.#file(row.id, row.text));
    // It may have been changed or taken away meanwhile. Then this answer belongs to nobody.
    if (db.get<Row>("SELECT * FROM scripts WHERE id=?", row.id)?.text !== row.text) return;
    db.update("scripts", row.id, ran.problem ? { problem: ran.problem } : { said: ran.text, at: now(), problem: null });
  }
  /** Runs a draft once, and keeps nothing of it. */
  async try(input: ScriptInput): Promise<Ran> {
    const name = newId("draft"), file = this.#file(name, input.text);
    try {
      return await this.#run(file);
    } finally {
      rmSync(file, { force: true });
    }
  }

  /** From the owner's home folder and with the owner's programs, like a script they start themselves. It ends with everything it started. */
  #run(file: string): Promise<Ran> {
    const home = homedir();
    const env = { HOME: home, USER: process.env.USER ?? "", LANG: process.env.LANG ?? "en_US.UTF-8", TMPDIR: process.env.TMPDIR ?? "/tmp", PATH: [`${home}/.local/bin`, `${home}/bin`, "/opt/homebrew/bin", "/usr/local/bin", "/usr/bin", "/bin", "/usr/sbin", "/sbin"].join(":") };
    return new Promise((done) => {
      const child = spawn(file, [], { cwd: home, env, detached: true, stdio: ["ignore", "pipe", "pipe"] });
      this.#children.add(child);
      const said: Buffer[] = [];
      let size = 0, complaint = "", why: string | null = null;
      const end = () => { try { if (child.pid) process.kill(-child.pid, "SIGKILL"); } catch { /* It is over already. */ } };
      const stop = (reason: string) => { why ??= reason; end(); };
      const timer = setTimeout(() => stop(`It took more than ${this.#longest / 1000} seconds`), this.#longest);
      child.stdout!.on("data", (part: Buffer) => ((size += part.length) > MOST ? stop("It printed more than 1 MB") : said.push(part)));
      child.stderr!.on("data", (part: Buffer) => (complaint = (complaint + part).slice(-4000)));
      const finish = (code: number | null, error?: Error) => {
        clearTimeout(timer);
        this.#children.delete(child);
        const problem = why ?? (error ? `It couldn't be started: ${error.message}` : code === 0 ? null : complaint.trim().split("\n").at(-1)?.slice(0, 200) || `It ended with ${code}`);
        done({ text: problem ? "" : Buffer.concat(said).toString("utf8"), problem, complaint });
      };
      child.on("error", (error) => finish(null, error));
      // What it left running would hold its output open, so that goes first.
      child.on("exit", end);
      child.on("close", (code) => finish(code));
    });
  }
  async close(): Promise<void> {
    for (const child of this.#children) try { if (child.pid) process.kill(-child.pid, "SIGKILL"); } catch { /* It is over already. */ }
    await Promise.allSettled(this.#running.values());
  }
}

/** The service lists its tools before it has any scripts, so this asks for them when it is used. */
export const feedTool = (scripts: () => Scripts): Tool =>
  tool({
    name: "read_feed", description: "Read what one of the owner's own scripts on their Mac says now. You were told their names and what each knows.", private: true,
    schema: z.strictObject({ name: z.string().max(60) }), label: ({ name }) => `Look at ${name.replaceAll("-", " ")}`, run: ({ name }, { role }) => scripts().tell(name, role),
  });
/** For a model: pictures left out, and beside each number that is a moment, the time on the owner's clock. */
function plain(said: string, timeZone: string): string {
  const clock = new Intl.DateTimeFormat("en-GB", { timeZone, weekday: "short", day: "numeric", month: "short", year: "numeric", hour: "2-digit", minute: "2-digit" });
  const walk = (v: unknown): unknown =>
    typeof v === "string" ? (v.startsWith("data:") ? "(a picture, for tiles)" : v)
    : typeof v === "number" ? (v > 1.6e9 && v < 2.2e9 ? `${v} (${clock.format(v * 1000)})` : v)
    : Array.isArray(v) ? v.map(walk)
    : v && typeof v === "object" ? Object.fromEntries(Object.entries(v).map(([k, x]) => [k, walk(x)]))
    : v;
  try { return JSON.stringify(walk(JSON.parse(said))); } catch { return said; }
}
