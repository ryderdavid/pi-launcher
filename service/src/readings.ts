// What tiles read from connections. This Mac asks, so no key is on a phone, and only while a tile is looked at. Nothing can be changed from here.
import { z } from "zod";
import type { Connected } from "./connected.ts";
import type { Connections } from "./connections.ts";
import type { Core } from "./core.ts";
import type { ScriptSaid } from "./scripts.ts";
import { canonical, message, ServiceError, short } from "./util.ts";

export const Asked = z.strictObject({ what: z.string().max(2000), values: z.record(z.string(), z.unknown()).default({}), /** Seconds an answer stays good. */ every: z.number().min(60).max(604_800).default(900), /** The owner asked for it anew. */ now: z.boolean().default(false) });
type Kept = { at: number | null; text: string | null; problem: string | null; triedAt: number };
/** One that a tile may read, as Pi is told. */
export type ForTiles = { name: string; kind: "mcp" | "api"; about: string; probe: string | null; tools: { tool: string; about: string; inputs: unknown }[] };
const MOST = 400_000, KEEP = 200, AGAIN = 60_000;

export class Readings {
  readonly #core: Core;
  readonly #connections: Connections;
  readonly #connected: Connected;
  /** Whether the owner switched reading on for an API. */
  readonly #reads: (api: string) => boolean;
  readonly #kept = new Map<string, Kept>();
  readonly #busy = new Map<string, Promise<void>>();
  constructor(parts: { core: Core; connections: Connections; connected: Connected; reads: (api: string) => boolean }) {
    this.#core = parts.core;
    this.#connections = parts.connections;
    this.#connected = parts.connected;
    this.#reads = parts.reads;
  }

  all(): ForTiles[] {
    return this.#connections.list().flatMap(({ name, kind, about, probe }): ForTiles[] => {
      if (kind === "api") return this.#reads(name) ? [{ name, kind, about, probe, tools: [] }] : [];
      const tools = this.#connected.known(name).filter((t) => t.state === "on" && t.reads).map(({ tool, about, inputs }) => ({ tool, about, inputs }));
      return tools.length ? [{ name, kind, about, probe, tools }] : [];
    });
  }
  /** Why a tile can't read this. Null when it can. `what` is a tool, or a path. */
  wrong(name: string, what: string | null): { code: string; why: string } | null {
    const one = this.#connections.list().find((c) => c.name === name);
    if (!one) return { code: "no_connection", why: `${name} isn't connected.` };
    if (one.kind === "api") return this.#reads(name) ? null : { code: "not_on", why: `Reading from ${name} is switched off.` };
    if (what === null) return null;
    const tool = this.#connected.known(name).find((t) => t.tool === what);
    if (!tool || tool.state === "gone") return { code: "no_tool", why: `${name} has nothing called ${short(what, 80)}.` };
    // What the owner has said about it is all that counts here: a server that doesn't say what a tool does gets no benefit of the doubt.
    if (!tool.reads) return { code: "changes", why: tool.silent ? `${name} doesn't say if ${tool.title} changes anything, and a tile only reads. The owner can say it on its page.` : `${tool.title} changes something, and a tile only reads.` };
    return tool.state === "on" ? null : { code: "not_on", why: tool.state === "changed" ? `${tool.title} has changed since you allowed it.` : `${tool.title} is switched off.` };
  }

  /** The last answer while it is good, or a new one. Phones and tiles that ask the same share it. */
  async read(name: string, asked: z.infer<typeof Asked>): Promise<ScriptSaid> {
    const wrong = this.wrong(name, asked.what);
    if (wrong) throw new ServiceError(wrong.code === "no_connection" ? 404 : 403, wrong.code, wrong.why);
    const { now } = this.#core, row = this.#connections.row(name);
    const key = canonical([row.name, row.url, row.key, row.created_at, asked.what, asked.values]);
    const was = this.#kept.get(key);
    const good = was && now() - was.triedAt < (was.problem ? Math.min(AGAIN, asked.every * 1000) : asked.every * 1000);
    if (!good || asked.now) {
      if (!this.#busy.has(key)) this.#busy.set(key, this.#ask(key, name, asked).finally(() => this.#busy.delete(key)));
      await this.#busy.get(key);
    }
    const { at, text, problem } = this.#kept.get(key)!;
    return { at: at === null ? null : at / 1000, text, problem, every: asked.every };
  }
  async #ask(key: string, name: string, { what, values }: z.infer<typeof Asked>): Promise<void> {
    const { now } = this.#core, was = this.#kept.get(key);
    let next: Kept;
    try {
      const text = await this.#fetch(name, what, values);
      // Half an answer can't be read as JSON, and a phone has no use for this much.
      if (text.length >= MOST) throw new Error("It answered too much for a tile. Ask for less, such as with a limit.");
      next = { at: now(), text, problem: null, triedAt: now() };
    } catch (error) {
      next = { at: was?.at ?? null, text: was?.text ?? null, problem: short(message(error), 300), triedAt: now() };
    }
    this.#kept.delete(key);
    this.#kept.set(key, next);
    while (this.#kept.size > KEEP) this.#kept.delete(this.#kept.keys().next().value!);
  }
  async #fetch(name: string, what: string, values: Record<string, unknown>): Promise<string> {
    const row = this.#connections.row(name);
    if (row.kind === "mcp") {
      const got = await this.#connected.readNow(name, what, values);
      return typeof got === "string" ? got : (JSON.stringify(got) ?? "");
    }
    const posts = row.post_reads === 1, query = new URLSearchParams(Object.entries(values).map(([k, v]) => [k, typeof v === "object" ? JSON.stringify(v) : String(v)]));
    const path = posts || !query.size ? what : `${what}${what.includes("?") ? "&" : "?"}${query}`;
    const { status, text } = await this.#connections.fetch(this.#connections.aim(row), posts ? "POST" : "GET", path, posts ? values : undefined).catch((error) => {
      if (error instanceof ServiceError) throw error;
      throw new Error(error?.name === "TimeoutError" ? `${name} took too long.` : `${name} can't be reached.`);
    });
    if (status === 401 || status === 403) throw new Error(`${name} doesn't accept the key.`);
    if (status >= 400) throw new Error(status === 404 ? `${name} has nothing at ${short(path, 100)}.` : `${name} refused this (${status}): ${short(text, 160)}`);
    return text;
  }
}
