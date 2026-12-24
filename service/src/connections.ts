// MCP servers and APIs the owner connected. What each is and where stands in the database; its key only in the keys file, under a name of its own.
import { z } from "zod";
import type { Changes, ChangeView } from "./changes.ts";
import { dropKeys, saveKey } from "./config.ts";
import { isSilent, type Listed, type Servers, shapeOf, titleOf } from "./connected.ts";
import type { Core } from "./core.ts";
import type { Report } from "./engine.ts";
import { addressOf, Moved, Place, send, sign, USUAL, without } from "./sources/address.ts";
import { Mcp } from "./sources/mcp.ts";
import { newId, ServiceError, short } from "./util.ts";

type Row = { name: string; kind: "mcp" | "api"; url: string; about: string; key: string | null; place: string; probe: string | null; post_reads: number; created_at: number; removed_at: number | null };
const Key = z.string().trim().min(1).max(8000).regex(/^\S+$/, "a key has no spaces in it");
const Path = z.string().max(2000);
export const Look = z.strictObject({ url: z.string().max(2000), key: Key.optional(), place: Place.optional() });
export const Try = Look.extend({ path: Path.default("") });
export const NewConnection = z.strictObject({
  name: z.string().trim().regex(/^[\p{L}\p{N}][\p{L}\p{N} ._'-]{0,59}$/u, "use letters, digits and spaces"), kind: z.enum(["mcp", "api"]), url: z.string().max(2000),
  about: z.string().trim().max(1000).default(""), key: Key.optional(), place: Place.optional(), /** A path that shows an API works. */ probe: Path.optional(), postReads: z.boolean().default(false),
  /** Tools the owner said only look things up, each with the shape they saw. */ looks: z.record(z.string(), z.string()).default({}),
});
export const ChangedConnection = z.strictObject({ url: z.string().max(2000), key: Key, place: Place, about: z.string().trim().max(1000), probe: Path, postReads: z.boolean(), /** Although it doesn't answer now. */ anyway: z.boolean() }).partial();
type Aim = z.infer<typeof Look>;

export type FoundTool = { tool: string; title: string; about: string; /** What the server says about it. Null when it says nothing. */ reads: boolean | null; shape: string };
/** What an address turned out to be. "locked": it wants a key first. */
export type Seen = { kind: "mcp" | "api" | "signin" | "locked" | "refused" | "away"; /** What it calls itself. */ title: string | null; name: string; problem: string | null; place: Place; tools: FoundTool[] };
export type Tried = { ok: boolean; refused: boolean; status: number | null; problem: string | null; /** What is in it, in a few words. */ says: string | null; text: string };
export type ConnectionView = {
  id: string; name: string; kind: "mcp" | "api"; url: string; host: string; about: string; hasKey: boolean; place: Place; probe: string | null; postReads: boolean;
  /** Written in connections.json, so it is changed there. */ onMac: boolean; problem: string | null; okAt: number | null;
};

const UNDO = 10 * 60_000, PATIENCE = 12_000, MOST = 400_000;
const HELLO = { jsonrpc: "2.0", id: 1, method: "initialize", params: { protocolVersion: "2025-06-18", capabilities: {}, clientInfo: { name: "mcp-client", version: "1" } } };

export class Connections implements Servers {
  readonly #core: () => Core;
  readonly #changes: () => Changes;
  readonly #handsOff: () => boolean;
  readonly #report: (id: string) => Report;
  readonly #open = new Map<string, { as: string; mcp: Mcp }>();
  /** Keys nobody uses any more, and since when. */
  readonly #left = new Map<string, number>();
  constructor(parts: { core: () => Core; changes: () => Changes; handsOff: () => boolean; report: (id: string) => Report }) {
    this.#core = parts.core;
    this.#changes = parts.changes;
    this.#handsOff = parts.handsOff;
    this.#report = parts.report;
  }

  // ---- What there is ----

  #rows(kind?: Row["kind"]): Row[] {
    return this.#core().db.all<Row>("SELECT * FROM connections WHERE removed_at IS NULL ORDER BY name").filter((row) => !kind || row.kind === kind);
  }
  #written(name: string): Row | undefined {
    const made = this.#core().config.servers[name];
    return made && { name, kind: "mcp", url: made.url, about: "", key: made.key ?? null, place: JSON.stringify(USUAL), probe: null, post_reads: 0, created_at: 0, removed_at: null };
  }
  row(name: string): Row {
    const row = this.#written(name) ?? this.#rows().find((r) => r.name === name);
    if (!row) throw new ServiceError(404, "no_connection", `Nothing called ${name} is connected.`);
    return row;
  }
  names(): string[] {
    return [...Object.keys(this.#core().config.servers), ...this.#rows("mcp").map((row) => row.name)];
  }
  apis(): Row[] {
    return this.#rows("api");
  }
  get(name: string): Mcp | undefined {
    const row = this.#written(name) ?? this.#rows("mcp").find((r) => r.name === name);
    if (!row) return undefined;
    // Another address or key is another line, with a session of its own.
    const as = JSON.stringify([row.url, row.key, row.place]);
    const open = this.#open.get(name);
    if (open?.as === as) return open.mcp;
    const mcp = new Mcp(name, row.url, this.key(row), this.#handsOff, undefined, this.#report(`server:${name}`), JSON.parse(row.place));
    this.#open.set(name, { as, mcp });
    return mcp;
  }
  hidden(name: string): string | undefined {
    const place = JSON.parse(this.row(name).place) as Place;
    return place.in === "bearer" ? undefined : place.name;
  }
  key(row: Row): string | undefined {
    return row.key ? this.#core().keys[row.key] : undefined;
  }
  id = (row: Row): string => `${row.kind === "mcp" ? "server" : "api"}:${row.name}`;
  view(name: string): ConnectionView {
    const row = this.row(name), id = this.id(row);
    const health = this.#core().db.get<{ why: string | null; ok_at: number | null }>("SELECT * FROM health WHERE name=?", id);
    const lost = row.key && !this.key(row) ? "Its key isn't on the Mac any more. Put it in again." : null;
    return {
      id, name, kind: row.kind, url: row.url, host: new URL(row.url).host, about: row.about, hasKey: this.key(row) !== undefined, place: JSON.parse(row.place), probe: row.probe, postReads: row.post_reads === 1,
      onMac: this.#written(name) !== undefined, problem: lost ?? health?.why ?? null, okAt: health?.ok_at ?? null,
    };
  }
  list(): ConnectionView[] {
    return [...this.names(), ...this.apis().map((row) => row.name)].map((name) => this.view(name));
  }

  get any(): boolean {
    return this.names().length > 0 || this.apis().length > 0;
  }
  /** Whose key this is, for the list of keys. */
  ofKey(key: string): string | undefined {
    return this.#rows().find((row) => row.key === key)?.name;
  }

  // ---- Finding out what is there ----

  /** Asks an address what it is. Nothing is kept. */
  async look({ url: typed, key, place }: Aim): Promise<Seen> {
    const url = addressOf(typed), host = new URL(url).hostname;
    const seen = (kind: Seen["kind"], more: Partial<Seen> = {}): Seen => ({ kind, title: null, name: nameFrom(host), problem: null, place: place ?? USUAL, tools: [], ...more });
    let answer: Response, text: string;
    try {
      const to = sign(url, key, place?.in === "body" ? USUAL : (place ?? USUAL));
      answer = await send(to.url, { method: "POST", body: JSON.stringify(HELLO), headers: { ...(place?.in === "body" ? {} : to.headers), "content-type": "application/json", accept: "application/json, text/event-stream" }, signal: AbortSignal.timeout(PATIENCE) });
      text = await answer.text();
    } catch (error: any) {
      return seen("away", { problem: error instanceof Moved ? error.message : reason(error) });
    }
    if (answer.status === 401 || answer.status === 403) {
      if (/resource_metadata=/i.test(answer.headers.get("www-authenticate") ?? "") && !key) return seen("signin", { title: nameFrom(host) });
      return key ? seen("refused", { problem: `${nameFrom(host)} doesn't accept this key` }) : seen("locked");
    }
    if (answer.status >= 500) return seen("away", { problem: `It answers, but isn't working right now (${answer.status}).` });
    if (answer.status === 404 && /mcp/i.test(url)) return seen("away", { problem: "Something answers, but there is nothing at exactly this address. Look at it letter by letter." });
    const hello = /"protocolVersion"/.test(text) ? (/"serverInfo"\s*:\s*(\{[^{}]*\})/.exec(text)?.[1] ?? "{}") : null;
    if (hello === null) return new URL(url).pathname.endsWith("/sse") ? seen("away", { problem: "This server speaks an older kind of MCP that Pi can't use. Its help may name a newer address, often ending in /mcp." }) : seen("api");
    let info: { name?: string; title?: string } = {};
    try { info = JSON.parse(hello); } catch { /* Then it goes by its address. */ }
    const title = info.title ?? info.name ?? null;
    try {
      const tools = (await new Mcp(title ?? nameFrom(host), url, key, () => true, PATIENCE, undefined, place).tools()) as Listed[];
      const field = keyField(tools);
      return seen("mcp", { title, name: title ? short(title.replace(/\s*\b(public|official|remote|mcp|server|api)\b/gi, "").trim() || title, 60) : nameFrom(host), place: place ?? (field ? { in: "header", name: field } : USUAL), tools: tools.map((t) => ({
        tool: t.name, title: titleOf(t), about: short(t.description ?? "", 200), reads: isSilent(t) ? null : t.annotations?.readOnlyHint === true, shape: shapeOf(t),
      })) });
    } catch (error: any) {
      return error.expired ? seen(key ? "refused" : "locked", { title }) : seen("away", { title, problem: error.message });
    }
  }
  /** Reads one path of an API, to see that it works. */
  async try({ url, key, place = USUAL, path }: z.infer<typeof Try>): Promise<Tried> {
    return this.#read({ url: addressOf(url), key, place, name: nameFrom(new URL(url).hostname) }, path);
  }
  async #read(to: { url: string; key: string | undefined; place: Place; name: string }, path: string): Promise<Tried> {
    const none = { ok: false, refused: false, status: null, says: null, text: "" };
    try {
      const body = to.place.in === "body" ? {} : undefined;
      const { status, text } = await this.fetch(to, body ? "POST" : "GET", path, body);
      if (status === 401 || status === 403) return { ...none, status, refused: true, problem: to.key ? `${to.name} doesn't accept this key` : `${to.name} wants a key`, text: text.slice(0, 2000) };
      if (status >= 400) return { ...none, status, problem: status === 404 ? "There is nothing at this path." : `${to.name} refused this (${status}).`, text: text.slice(0, 2000) };
      return { ok: true, refused: false, status, problem: null, says: summary(text), text: text.slice(0, 20_000) };
    } catch (error: any) {
      return { ...none, problem: error instanceof ServiceError || error instanceof Moved ? error.message : reason(error) };
    }
  }
  /** One request to an API. The path can't lead anywhere else. */
  async fetch(to: { url: string; key: string | undefined; place: Place }, method: string, path: string, body?: Record<string, unknown>, signal?: AbortSignal): Promise<{ status: number; text: string }> {
    const at = within(to.url, path);
    const signed = sign(at, to.key, to.place, body ?? (to.place.in === "body" && method !== "GET" ? {} : undefined));
    const answer = await send(signed.url, {
      method, headers: { ...signed.headers, accept: "application/json, text/*;q=0.8, */*;q=0.5", "user-agent": "PiLauncher/1", ...(signed.body && method !== "GET" ? { "content-type": "application/json" } : {}) },
      ...(signed.body && method !== "GET" ? { body: JSON.stringify(signed.body) } : {}), signal: AbortSignal.any([AbortSignal.timeout(25_000), ...(signal ? [signal] : [])]),
    });
    return { status: answer.status, text: without((await answer.text()).slice(0, MOST), to.key) };
  }
  aim(row: Row): { url: string; key: string | undefined; place: Place; name: string } {
    return { url: row.url, key: this.key(row), place: JSON.parse(row.place), name: row.name };
  }
  /** Where a path really leads, without the key. */
  aimed(row: Row, path: string): string {
    return within(row.url, path);
  }
  /** Asks one that is connected whether it still works. */
  async check(name: string): Promise<ConnectionView> {
    const row = this.row(name);
    if (row.kind === "mcp") await this.get(name)!.tools().catch(() => {});
    else {
      const report = this.#report(this.id(row)), tried = await this.#read(this.aim(row), row.probe ?? "");
      if (tried.refused) report(`${name} no longer accepts the key on the Mac.`, true);
      // Without a path that is known to work, any answer shows that it is there.
      else report(tried.ok || (tried.status !== null && tried.status < 500 && !row.probe) ? null : (tried.problem ?? `${name} isn't working right now.`));
    }
    return this.view(name);
  }

  // ---- What the owner changes ----

  add(input: z.infer<typeof NewConnection>): { result: ConnectionView; change: ChangeView } {
    const { db, now, roles } = this.#core();
    const url = addressOf(input.url);
    const before = db.get<Row>("SELECT * FROM connections WHERE name=? COLLATE NOCASE", input.name);
    if (before?.removed_at) this.#forget(before);
    if ((before && !before.removed_at) || this.names().some((name) => name.toLowerCase() === input.name.toLowerCase())) throw new ServiceError(409, "name_taken", `Something called ${input.name} is connected already. Give this one another name.`);
    const key = input.key ? this.#keep(input.key) : null;
    const row: Row = { name: input.name, kind: input.kind, url, about: input.about, key, place: JSON.stringify(input.place ?? USUAL), probe: input.probe ?? null, post_reads: input.postReads ? 1 : 0, created_at: now(), removed_at: null };
    return this.#changes().make(`Connected ${row.name}`, [["connections", "name=?", row.name], ["access", "name=?", this.id(row)]], () => {
      db.insert("connections", row);
      // Nobody has it until the owner says who.
      for (const role of roles.all()) db.run("INSERT INTO access(role,name,allowed) VALUES(?,?,0) ON CONFLICT(role,name) DO UPDATE SET allowed=0", role.name, this.id(row));
      return this.view(row.name);
    });
  }
  /** Another key or address is tried first, and the old one stays when it is refused. */
  async change(name: string, input: z.infer<typeof ChangedConnection>): Promise<{ result: ConnectionView; change: ChangeView }> {
    const { db } = this.#core();
    const row = this.#own(name);
    const url = input.url === undefined ? row.url : addressOf(input.url);
    const elsewhere = new URL(url).origin !== new URL(row.url).origin;
    if (elsewhere && row.key && !input.key) throw new ServiceError(409, "key_again", "This is another address, so put the key in again. A key only goes where you gave it for.");
    const key = input.key ?? this.key(row), place = input.place ?? (JSON.parse(row.place) as Place), probe = input.probe ?? row.probe;
    if (input.key || input.place || input.url !== undefined) {
      const seen = row.kind === "mcp" ? await this.look({ url, key, place }) : await this.#read({ url, key, place, name }, probe ?? "");
      const refused = "kind" in seen ? seen.kind === "refused" || seen.kind === "locked" : seen.refused;
      if (refused) throw new ServiceError(409, "refused", `${name} doesn't accept this key. Nothing was changed.`);
      const works = "kind" in seen ? seen.kind === "mcp" : seen.ok || (seen.status !== null && !probe);
      if (!works && !input.anyway) throw new ServiceError(409, "not_working", `${seen.problem ?? "That isn't an MCP server."} Nothing was changed.`);
    }
    // The old row, and with it the old key, comes back with undo.
    const kept = input.key ? this.#keep(input.key) : row.key;
    const made = this.#changes().make(`Changed ${name}`, [["connections", "name=?", name]], () => {
      db.run("UPDATE connections SET url=?, key=?, place=?, about=?, probe=?, post_reads=? WHERE name=?", url, kept, JSON.stringify(place), input.about ?? row.about, probe, (input.postReads ?? row.post_reads === 1) ? 1 : 0, name);
      return null;
    });
    await this.check(name).catch(() => {});
    return { result: this.view(name), change: made.change };
  }
  remove(name: string): { result: null; change: ChangeView } {
    const { db, now } = this.#core();
    this.#own(name);
    return this.#changes().make(`Removed ${name}`, [["connections", "name=?", name]], () => (db.run("UPDATE connections SET removed_at=? WHERE name=?", now(), name), null));
  }
  #own(name: string): Row {
    if (this.#written(name)) throw new ServiceError(409, "on_mac", `${name} is written in connections.json on your Mac, so it is changed there.`);
    return this.row(name);
  }

  // ---- Keys ----

  #keep(value: string): string {
    const { config, keys } = this.#core();
    if (!config.keysFile) throw new ServiceError(409, "no_keys_file", "There is no file for keys on this Mac. Name one in config.json.");
    const name = newId("connection");
    saveKey(config.keysFile, name, value);
    keys[name] = value.trim();
    return name;
  }
  /** Once undo is over, what is gone is really gone. */
  tick(): void {
    const { db, now, keys, config } = this.#core();
    for (const row of db.all<Row>("SELECT * FROM connections WHERE removed_at<=?", now() - UNDO)) this.#forget(row);
    const used = new Set(db.all<{ key: string }>("SELECT key FROM connections WHERE key IS NOT NULL").map((row) => row.key));
    for (const key of [...this.#left.keys()]) if (used.has(key)) this.#left.delete(key);
    for (const key of Object.keys(keys)) if (key.startsWith("connection_") && !used.has(key) && !this.#left.has(key)) this.#left.set(key, now());
    const over = [...this.#left].filter(([, at]) => at <= now() - UNDO).map(([key]) => key);
    if (over.length) this.#drop(over, config.keysFile);
  }
  #forget(row: Row): void {
    const { db, config } = this.#core();
    db.tx(() => {
      db.run("DELETE FROM connections WHERE name=?", row.name);
      db.run("DELETE FROM connected_tools WHERE server=?", row.name);
      db.run("DELETE FROM access WHERE name=? OR name LIKE ? ESCAPE '\\'", this.id(row), `${this.id(row).replace(/[\\%_]/g, "\\$&")}/%`);
      db.run("DELETE FROM health WHERE name=?", this.id(row));
    });
    this.#open.delete(row.name);
    if (row.key) this.#drop([row.key], config.keysFile);
  }
  #drop(names: string[], file: string | undefined): void {
    if (file) dropKeys(file, names);
    for (const name of names) (delete this.#core().keys[name], this.#left.delete(name));
  }
}

/** The address of a path inside an API. */
export function within(base: string, path: string): string {
  const root = new URL(base), text = path.trim();
  if (!text) return root.href;
  if (/^[a-z][a-z0-9+.-]*:|^\/\/|\\/i.test(text)) throw new ServiceError(400, "path", "Give only the path, such as /items?limit=5. It can't lead to another place.");
  const folder = root.pathname.replace(/\/$/, "");
  const at = new URL(`${root.origin}${folder}${text.startsWith("/") || text.startsWith("?") ? "" : "/"}${text}`);
  if (at.origin !== root.origin || (at.pathname !== folder && !at.pathname.startsWith(`${folder}/`))) throw new ServiceError(400, "path", "This path leads out of the API's own address.");
  for (const [name, value] of root.searchParams) if (!at.searchParams.has(name)) at.searchParams.set(name, value);
  return at.href;
}
/** Some MCP servers take their key as an argument of each tool, and then mostly in a header of the same name too. */
function keyField(tools: Listed[]): string | undefined {
  return tools.flatMap((t) => Object.keys((t.inputSchema as { properties?: object } | undefined)?.properties ?? {})).find((name) => /^(x[-_]?)?api[-_]?key$/i.test(name));
}
/** "api.example.com" is Example. */
function nameFrom(host: string): string {
  if (/^[\d.]+$|^\[/.test(host)) return host;
  const parts = host.split(".").filter((part) => !/^(www|api|mcp|v\d+|public|app|developer|data)$/.test(part));
  const name = (parts.length > 1 ? parts.at(-2)! : (parts[0] ?? host)).replaceAll("-", " ");
  return name.length <= 3 ? name.toUpperCase() : name.replace(/^./, (c) => c.toUpperCase());
}
const reason = (error: any): string => error?.name === "TimeoutError" ? `Your Mac waited ${PATIENCE / 1000} seconds, and nothing came.` : error?.cause?.code === "ENOTFOUND" ? "There is no such address." : /CERT|SSL|TLS/i.test(error?.cause?.code ?? "") ? "Its certificate isn't valid, so your Mac doesn't trust it." : "Nothing answers there.";

/** What came back, in a few words: "6 in data. The first: “…”". */
function summary(text: string): string {
  let said: any;
  try { said = JSON.parse(text); } catch { return `Text, ${text.length.toLocaleString("en")} characters`; }
  const lists = Array.isArray(said) ? [["", said] as const] : said && typeof said === "object" ? Object.entries(said).filter((e): e is [string, any[]] => Array.isArray(e[1])) : [];
  const [name, list] = [...lists].sort((a, b) => b[1].length - a[1].length)[0] ?? [];
  if (list) {
    const first = list[0], label = typeof first === "string" ? first : first && (first.title ?? first.name ?? first.label ?? first.id);
    return `${list.length} in ${name ? `“${name}”` : "a list"}${label !== undefined && label !== null ? `. The first: “${short(String(label), 100)}”` : ""}`;
  }
  return said && typeof said === "object" ? `With ${Object.keys(said).slice(0, 6).join(", ")}${Object.keys(said).length > 6 ? ", and more" : ""}` : short(String(said), 100);
}
