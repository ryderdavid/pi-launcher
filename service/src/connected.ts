// Tools of other servers the owner connected. Nobody here has looked at them, so Pi gets none until the owner ticks it, and one that changes
// after that is held back until they look again.
import { z } from "zod";
import { action, type Action } from "./actions/types.ts";
import type { Core } from "./core.ts";
import type { Mcp } from "./sources/mcp.ts";
import { type Tool, tool } from "./tools/types.ts";
import { canonical, ServiceError, sha256, short } from "./util.ts";

export type Listed = { name: string; title?: string; description?: string; inputSchema?: unknown; annotations?: { title?: string; readOnlyHint?: boolean; destructiveHint?: boolean } };
type Row = { server: string; tool: string; title: string; about: string; inputs: string; reads: number; shape: string; ticked: string | null; gone: number; seen_at: number; silent: number; said: string | null };
/** The servers there are now. They come and go while the service runs. */
export type Servers = { names(): string[]; get(name: string): Mcp | undefined; /** The argument that holds the key. Pi never hears of it. */ hidden(name: string): string | undefined };
export type ToolView = { server: string; tool: string; title: string; about: string; inputs: unknown; /** It only looks things up: the server says so, or the owner. */ reads: boolean; /** The server doesn't say. */ silent: boolean; shape: string; state: "new" | "on" | "off" | "changed" | "gone" };
const REFRESH = 10 * 60_000;

export class Connected {
  readonly #core: () => Core;
  readonly #servers: Servers;
  readonly #trouble = new Map<string, string>();
  #lookedAt = 0;
  /** Whether a role may use this server. */
  may: (role: string, server: string) => boolean = () => true;
  /** What else there is beside servers, told the same way. */
  also: (role: string, find: string | undefined) => string[] = () => [];
  constructor(core: () => Core, servers: Servers) {
    this.#core = core;
    this.#servers = servers;
  }
  names(): string[] {
    return this.#servers.names();
  }
  get any(): boolean {
    return this.#servers.names().length > 0;
  }

  /** Reads what a server offers now, and keeps what the owner ticked only where nothing changed. */
  async look(server: string): Promise<void> {
    const { db, now } = this.#core();
    const mcp = this.#servers.get(server);
    if (!mcp) throw new ServiceError(404, "no_server", "That isn't connected.");
    try {
      const listed = (await mcp.tools()) as Listed[];
      this.#trouble.delete(server);
      db.tx(() => {
        db.run("UPDATE connected_tools SET gone=1 WHERE server=?", server);
        for (const t of listed) {
          const inputs = canonical(hide(t.inputSchema ?? {}, this.#servers.hidden(server)));
          const shape = shapeOf(t);
          const row = { title: titleOf(t), about: t.description ?? "", inputs, reads: t.annotations?.readOnlyHint === true ? 1 : 0, silent: isSilent(t) ? 1 : 0, shape, gone: 0, seen_at: now() };
          const known = db.get<Row>("SELECT * FROM connected_tools WHERE server=? AND tool=?", server, t.name);
          if (known) db.run("UPDATE connected_tools SET title=?, about=?, inputs=?, reads=?, silent=?, shape=?, gone=0, seen_at=? WHERE server=? AND tool=?", row.title, row.about, row.inputs, row.reads, row.silent, row.shape, row.seen_at, server, t.name);
          else db.insert("connected_tools", { server, tool: t.name, ticked: null, ...row });
        }
      });
    } catch (error) {
      this.#trouble.set(server, error instanceof Error ? error.message : String(error));
      throw error;
    }
  }
  /** Now and then, so a change is noticed before Pi trips over it. */
  tick(): void {
    if (!this.any || Date.now() - this.#lookedAt < REFRESH) return;
    this.#lookedAt = Date.now();
    for (const name of this.#servers.names()) void this.look(name).catch(() => {});
  }

  async view(): Promise<{ server: string; trouble: string | null; tools: ToolView[] }[]> {
    await Promise.all(this.#servers.names().map((name) => this.look(name).catch(() => {})));
    return this.#servers.names().map((server) => ({ server, trouble: this.#trouble.get(server) ?? null, tools: this.#core().db.all<Row>("SELECT * FROM connected_tools WHERE server=? ORDER BY tool", server).filter((row) => !row.gone || row.ticked).map(view) }));
  }
  /** As last seen, without asking the server. */
  known(server: string): ToolView[] {
    return this.#core().db.all<Row>("SELECT * FROM connected_tools WHERE server=? ORDER BY tool", server).filter((row) => !row.gone || row.ticked).map(view);
  }
  /** `shape` is what the owner looked at. When it changed in between, they look again first. */
  set(server: string, name: string, on: boolean, shape: string): ToolView {
    const { db, log } = this.#core();
    const row = this.#row(server, name);
    if (!row) throw new ServiceError(404, "no_tool", "There is no such tool.");
    if (on && row.shape !== shape) throw new ServiceError(409, "tool_changed", "This tool has changed since you looked at it.", { tool: view(row) });
    db.run("UPDATE connected_tools SET ticked=? WHERE server=? AND tool=?", on ? shape : "", server, name);
    log("tool_set", { on: String(on) });
    return view(this.#row(server, name)!);
  }

  /** The owner has just seen what it has, so none of it is news. */
  met(server: string): void {
    this.#core().db.run("UPDATE connected_tools SET ticked='' WHERE server=? AND ticked IS NULL", server);
  }
  /** The owner's word on tools whose server doesn't say. It holds for the shape they looked at. */
  say(server: string, looks: boolean, tools?: Record<string, string>): void {
    const { db } = this.#core();
    for (const row of db.all<Row>("SELECT * FROM connected_tools WHERE server=? AND silent=1 AND gone=0", server)) {
      if (tools && tools[row.tool] !== row.shape) continue;
      db.run("UPDATE connected_tools SET said=? WHERE server=? AND tool=?", looks ? row.shape : null, server, row.tool);
    }
  }

  #row(server: string, name: string): Row | undefined {
    return this.#core().db.get<Row>("SELECT * FROM connected_tools WHERE server=? AND tool=?", server, name);
  }
  /** A ticked tool as it is at this moment, asked from the server itself. */
  async #ready(server: string, name: string): Promise<{ row: Row; mcp: Mcp }> {
    const mcp = this.#servers.get(server);
    if (!mcp || !this.#row(server, name)?.ticked) throw new Error(`There is no ${name} on ${server} that you may use. Look with find_tools.`);
    await this.look(server);
    const row = this.#row(server, name)!;
    if (row.gone) throw new Error(`${server} no longer has ${name}.`);
    if (row.shape !== row.ticked) throw new Error(`${row.title} has changed since the owner allowed it. It is held back until they look at it again under Tools.`);
    return { row, mcp };
  }

  /** For a tile: a ticked tool that only reads. */
  async readNow(server: string, name: string, args: object): Promise<unknown> {
    const { row, mcp } = await this.#ready(server, name);
    if (!onlyReads(row)) throw new Error(`${row.title} changes something, and a tile only reads.`);
    return mcp.read(name, args);
  }

  readonly tools = (): Tool[] => [
    tool({
      name: "find_tools", description: "See which tools of the owner's connected services you may use, with their inputs. Those that only read are used with read_with_tool. The others are proposed with tool.use, and the owner sees them first.",
      schema: z.strictObject({ find: z.string().max(80).optional().describe("Part of a name or description") }), label: () => "Look at the connected tools",
      run: async ({ find }, { role }) => {
        const rows = this.#core().db.all<Row>("SELECT * FROM connected_tools WHERE gone=0 AND ticked=shape ORDER BY server, tool").filter((r) => this.#servers.get(r.server) && this.may(role, r.server) && (!find || `${r.tool} ${r.title} ${r.about}`.toLowerCase().includes(find.toLowerCase())));
        const more = this.also(role, find);
        return rows.length || more.length ? [...more, ...rows.slice(0, 40).map((r) => `- server "${r.server}", tool "${r.tool}" (${onlyReads(r) ? "reads: read_with_tool" : "changes things: propose tool.use"})\n  ${short(r.about, 600)}\n  inputs: ${r.inputs.slice(0, 3000)}`)].join("\n") : "None that you may use. The owner can allow more under Tools.";
      },
    }),
    tool({
      name: "read_with_tool", description: "Use a connected tool that only reads. Find it with find_tools first.", private: true,
      schema: z.strictObject({ server: z.string().max(60), tool: z.string().max(120), args: z.record(z.string(), z.unknown()).default({}) }), label: ({ server }) => `Read from ${server}`,
      run: async ({ server, tool: name, args }, { signal, role }) => {
        if (!this.may(role, server)) throw new Error(`There is no ${name} on ${server} that you may use. Look with find_tools.`);
        const { row, mcp } = await this.#ready(server, name);
        if (!onlyReads(row)) throw new Error(`${name} changes things, so propose it with tool.use.`);
        const got = await mcp.read(name, args, signal);
        return { found: [{ title: row.title, detail: server, text: (typeof got === "string" ? got : JSON.stringify(got, null, 1) ?? "It gave nothing.").slice(0, 40_000) }] };
      },
    }),
  ];

  readonly action = (): Action =>
    action({
      name: "tool.use", label: "Use a connected tool", description: "Use a tool of a connected service that changes something. Find it and its inputs with find_tools first. The owner sees the real name and inputs, and decides.",
      schema: z.strictObject({ server: z.string().min(1).max(60), tool: z.string().min(1).max(120), args: z.record(z.string(), z.unknown()).default({}) }), level: "ask", min: "ask",
      mayUse: ({ server }, role) => this.may(role, server),
      prepare: async ({ server, tool: name }) => {
        const { row } = await this.#ready(server, name);
        return { title: row.title, about: short(row.about, 240), shape: row.shape };
      },
      show: ({ server, tool: name, args }, facts: { title: string; about: string } | null) => ({
        title: `Use ${facts?.title ?? name}`, verb: "Use it",
        lines: [`${server}: ${name}`, ...(facts?.about ? [`It says: ${facts.about}`] : []), ...Object.entries(args).map(([key, value]) => `${key}: ${typeof value === "string" ? value : JSON.stringify(value)}`)],
        warn: ["Pi can't undo this one."],
      }),
      execute: async ({ server, tool: name, args }, { facts }) => {
        const { row, mcp } = await this.#ready(server, name);
        // What the owner said yes to is this shape and no other.
        if (row.shape !== (facts as { shape: string }).shape) throw new Error("This tool has changed since you were asked, so nothing was done.");
        const got = await mcp.write(name, args);
        return { said: (typeof got === "string" ? got : (JSON.stringify(got) ?? "")).slice(0, 4000) };
      },
    });
}

const onlyReads = (row: Row): boolean => row.reads === 1 || (row.silent === 1 && row.said === row.shape);
/** "rise_set" is for programs. */
export const titleOf = (t: Listed): string => short(t.title ?? t.annotations?.title ?? t.name.replaceAll(/[_-]+/g, " ").trim().replace(/^./, (c) => c.toUpperCase()), 100);
/** Says neither that it only reads nor that it changes something. */
export const isSilent = (t: Listed): boolean => t.annotations?.readOnlyHint === undefined && t.annotations?.destructiveHint !== true;
export const shapeOf = (t: Listed): string => sha256(canonical([t.title ?? null, t.description ?? "", canonical(t.inputSchema ?? {}), t.annotations ?? null]));
function hide(schema: any, name: string | undefined): unknown {
  if (!name || !schema?.properties?.[name]) return schema;
  const { [name]: _, ...properties } = schema.properties;
  return { ...schema, properties, ...(schema.required ? { required: schema.required.filter((one: string) => one !== name) } : {}) };
}
const view = (row: Row): ToolView => ({
  server: row.server, tool: row.tool, title: row.title, about: row.about, inputs: JSON.parse(row.inputs), reads: onlyReads(row), silent: row.silent === 1, shape: row.shape,
  state: row.gone ? "gone" : row.ticked === null ? "new" : row.ticked === "" ? "off" : row.ticked === row.shape ? "on" : "changed",
});
