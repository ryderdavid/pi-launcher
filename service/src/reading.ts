// The reading list: what is saved in the owner's vault, its words cleaned and kept here, and what they mark in it.
import { existsSync, mkdirSync, readdirSync, readFileSync, rmSync, writeFileSync } from "node:fs";
import { join } from "node:path";
import { z } from "zod";
import { type Block, type Clean, cleanPage, fromMarkdown, wordsIn } from "./clean.ts";
import type { Core } from "./core.ts";
import type { Saved, Vault } from "./sources/vault.ts";
import { fetchPublic, getPublic, Refused } from "./tools/web.ts";
import { message, ServiceError, short } from "./util.ts";

export type Web = { page(url: string, signal: AbortSignal): Promise<{ url: string; html: string }>; picture(url: string, signal: AbortSignal): Promise<{ type: string; bytes: Buffer }> };
const REAL: Web = {
  async page(url, signal) {
    const page = await fetchPublic(url, signal);
    if (!/html/.test(page.type)) throw new Refused("That isn't a page.");
    return { url: page.url.href, html: page.body };
  },
  async picture(url, signal) {
    const { type, bytes } = await getPublic(url, { accept: "image/avif;q=0,image/webp,image/png,image/jpeg,image/gif", types: /^image\/(png|jpeg|gif|webp)\b/i, most: 4_000_000, whole: true }, signal);
    return { type, bytes };
  },
};

/** A minute holds this many words for most people. */
const PER_MINUTE = 230;
/** Fewer words than this is a cookie notice or a sign-in page, not an article. */
const FEWEST = 120;
const PICTURES = 12;
/** All pictures of one article together. */
const HEAVY = 12_000_000;
const NO_TEXT = "This page has no text that can be shown here. You can read the page itself.";
const KIND = { png: "image/png", jpg: "image/jpeg", gif: "image/gif", webp: "image/webp" } as const;

export const MarkInput = z.strictObject({ kind: z.enum(["keep", "note"]), text: z.string().trim().min(1).max(6000), block: z.number().int().min(0).nullable().default(null) });
type MarkRow = { id: string; item: string; title: string; kind: "keep" | "note"; text: string; block: number | null; at: number };
export type MarkView = { id: string; kind: "keep" | "note"; text: string; block: number | null; at: number };
type ArticleRow = { id: string; url: string; state: "waiting" | "ready" | "none"; title: string | null; blocks: string | null; words: number; why: string | null; tries: number; next_at: number };
export type ItemView = Omit<Saved, "note" | "article"> & { state: ArticleRow["state"]; minutes: number | null; why: string | null; picture: boolean; note: { name: string; summary: string } | null };

export class Reading {
  readonly #core: Core;
  readonly #vault: Vault | undefined;
  readonly #web: Web;
  readonly #stop = new AbortController();
  #stamp = "";
  #list: Saved[] = [];
  #clipped = new Map<string, string>();
  #problem: string | null = null;
  #looked = 0;
  #work: Promise<void> | undefined;
  /** Marks are kept and dropped one after another, so an undo can't overtake what it undoes. */
  #turn: Promise<unknown> = Promise.resolve();

  constructor(core: Core, vault: Vault | undefined, web: Web = REAL) {
    this.#core = core;
    this.#vault = vault;
    this.#web = web;
  }
  get vault(): Vault | undefined {
    return this.#vault;
  }
  #row(id: string): ArticleRow | undefined {
    return this.#core.db.get<ArticleRow>("SELECT * FROM articles WHERE id=?", id);
  }
  #folder(id: string): string {
    return join(this.#core.config.dataDir, "reading", id);
  }

  /** Reads the list again when it changed. */
  #look(): void {
    if (!this.#vault?.there) return;
    const { db, now } = this.#core;
    const stamp = this.#vault.stamp();
    if (stamp === this.#stamp && now() - this.#looked < 3_600_000) return;
    try {
      this.#list = this.#vault.list();
      this.#clipped = this.#vault.clippings();
      this.#problem = null;
    } catch (error) {
      this.#problem = "Your reading list can't be read on the Mac.";
      this.#core.log("reading", { problem: (error as any)?.code ?? "unreadable" });
      return;
    }
    this.#stamp = stamp;
    this.#looked = now();
    db.tx(() => {
      for (const item of this.#list) {
        const row = this.#row(item.id);
        if (!row) db.insert("articles", { id: item.id, url: item.url, state: item.article || this.#clipped.has(item.id) ? "waiting" : "none", why: item.article ? undefined : NO_TEXT, seen_at: now() });
        // Clipped after the page itself couldn't be read: now its words are here.
        else if (row.state !== "ready" && this.#clipped.has(item.id)) db.run("UPDATE articles SET state='waiting', next_at=0, seen_at=? WHERE id=?", now(), item.id);
        else db.run("UPDATE articles SET seen_at=? WHERE id=?", now(), item.id);
      }
      const old = db.all<{ id: string }>("SELECT id FROM articles WHERE seen_at<?", now() - 30 * 86_400_000);
      for (const { id } of old) { db.run("DELETE FROM articles WHERE id=?", id); rmSync(this.#folder(id), { recursive: true, force: true }); }
    });
  }

  tick(): void {
    if (!this.#vault) return;
    this.#look();
    this.#work ??= this.#fetchAll().finally(() => { this.#work = undefined; });
  }
  /** One page after another, the newest first, and only what the owner hasn't read. */
  async #fetchAll(): Promise<void> {
    const { db, now, log } = this.#core;
    for (;;) {
      if (this.#stop.signal.aborted) return;
      const due = new Map(db.all<ArticleRow>("SELECT * FROM articles WHERE state='waiting' AND next_at<=?", now()).map((row) => [row.id, row]));
      const item = this.#list.find((i) => !i.done && due.has(i.id));
      if (!item) return;
      const row = due.get(item.id)!;
      const none = (why: string) => db.run("UPDATE articles SET state='none', why=?, next_at=0 WHERE id=?", why, item.id);
      try {
        const clean = await this.#clean(item);
        if (this.#stop.signal.aborted) return;
        if (clean.words < FEWEST) none(NO_TEXT);
        else db.run("UPDATE articles SET state='ready', title=?, blocks=?, words=?, why=NULL WHERE id=?", clean.title, JSON.stringify(await this.#pictures(item.id, clean.blocks)), clean.words, item.id);
      } catch (error) {
        if (this.#stop.signal.aborted) return;
        const again = row.tries + 1;
        if (error instanceof Refused || again >= 3) none(NO_TEXT);
        else db.run("UPDATE articles SET tries=?, next_at=? WHERE id=?", again, now() + (again === 1 ? 10 * 60_000 : 12 * 3_600_000), item.id);
        log("article", { id: item.id, tries: again, problem: error instanceof Refused ? "refused" : short(message(error), 60).replace(/\s/g, "_") });
      }
    }
  }
  async #clean(item: Saved): Promise<Clean> {
    const file = this.#clipped.get(item.id);
    if (file) {
      const clean = fromMarkdown(readFileSync(file, "utf8").slice(0, 2_000_000));
      if (clean.words >= FEWEST) return clean;
    }
    if (!item.article) return { title: null, blocks: [], words: 0 };
    const page = await this.#web.page(item.url, this.#stop.signal);
    return cleanPage(page.html, page.url);
  }
  /** The phone never asks another server for a picture: that would tell it who reads what. */
  async #pictures(id: string, blocks: Block[]): Promise<object[]> {
    const folder = this.#folder(id);
    rmSync(folder, { recursive: true, force: true });
    const out: object[] = [];
    let n = 0;
    let asked = 0;
    let heavy = 0;
    for (const block of blocks) {
      if (block.k !== "img") { out.push(block); continue; }
      if (asked++ >= PICTURES || this.#stop.signal.aborted) continue;
      try {
        const { type, bytes } = await this.#web.picture(block.url, this.#stop.signal);
        const end = Object.entries(KIND).find(([, kind]) => type.toLowerCase().startsWith(kind))?.[0];
        if (!end || bytes.length < 2000 || (heavy += bytes.length) > HEAVY) continue;
        mkdirSync(folder, { recursive: true, mode: 0o700 });
        writeFileSync(join(folder, `${n}.${end}`), bytes, { mode: 0o600 });
        out.push({ k: "img", n: n++, t: block.t });
      } catch {
        // An article reads well without one of its pictures.
      }
    }
    return out;
  }

  view() {
    const vault = this.#vault;
    const { db, now } = this.#core;
    if (!vault?.there) return { at: now(), connected: false, problem: "There is no reading list on your Mac yet.", items: [], marks: {}, kept: [] };
    this.#look();
    const rows = new Map(db.all<ArticleRow>("SELECT id, url, state, title, NULL blocks, words, why, tries, next_at FROM articles").map((row) => [row.id, row]));
    const marks: Record<string, MarkView[]> = {};
    for (const { item, title: _, ...mark } of db.all<MarkRow>("SELECT * FROM marks ORDER BY at, id")) (marks[item] ??= []).push(mark);
    return {
      at: now(), connected: true, problem: this.#problem,
      items: this.#list.map(({ note, article: _, ...item }): ItemView => {
        const row = rows.get(item.id);
        const summary = note ? vault.summary(note) : null;
        const title = item.title.startsWith("Saved from ") && row?.title ? short(row.title, 300) : item.title;
        return { ...item, title, state: row?.state ?? "waiting", minutes: row?.state === "ready" ? Math.max(1, Math.round(row.words / PER_MINUTE)) : null, why: row?.state === "none" ? row.why : null, picture: row?.state === "ready" && existsSync(this.#folder(item.id)), note: note && summary ? { name: note.split("/").at(-1)!, summary } : null };
      }),
      marks,
      // Something worth seeing again: kept a while ago.
      kept: db.all<MarkRow>("SELECT * FROM marks WHERE kind='keep' AND at<? ORDER BY at DESC LIMIT 40", now() - 7 * 86_400_000).map(({ text, title, at }) => ({ text: short(text, 220), title, at })),
    };
  }
  #saved(id: string): Saved {
    this.#look();
    const item = this.#list.find((i) => i.id === id);
    if (!item) throw new ServiceError(404, "not_on_list", "This isn't on your reading list any more.");
    return item;
  }
  article(id: string) {
    const row = this.#row(id);
    if (!row) throw new ServiceError(404, "not_on_list", "This isn't on your reading list any more.");
    if (row.state !== "ready") throw new ServiceError(409, row.state === "none" ? "no_text" : "not_yet", row.state === "none" ? NO_TEXT : "Your Mac is still fetching this one.");
    const blocks = JSON.parse(row.blocks!) as Block[];
    return { id, url: row.url, minutes: Math.max(1, Math.round(wordsIn(blocks) / PER_MINUTE)), blocks };
  }
  picture(id: string, n: number): { type: string; bytes: Buffer } {
    const folder = this.#row(id) ? this.#folder(id) : "";
    const file = folder && existsSync(folder) ? readdirSync(folder).find((name) => name.startsWith(`${n}.`)) : undefined;
    if (!file) throw new ServiceError(404, "no_picture", "This picture isn't here.");
    return { type: KIND[file.split(".")[1] as keyof typeof KIND], bytes: readFileSync(join(folder, file)) };
  }

  #next<T>(work: () => Promise<T>): Promise<T> {
    const next = this.#turn.then(work, work);
    this.#turn = next.catch(() => {});
    return next;
  }
  #open(): Vault {
    if (!this.#vault?.there) throw new ServiceError(409, "vault_away", "Your Obsidian vault can't be reached on the Mac.");
    return this.#vault;
  }
  async setRead(id: string, read: boolean): Promise<{ id: string; done: boolean }> {
    await this.#open().tick(id, read);
    this.#stamp = "";
    return { id, done: read };
  }
  /** Sent again after a lost line, it is there once: the note itself carries the mark's name. */
  keep(id: string, mark: string, input: z.infer<typeof MarkInput>): Promise<MarkView> {
    return this.#next(() => this.#keep(id, mark, input));
  }
  async #keep(id: string, mark: string, input: z.infer<typeof MarkInput>): Promise<MarkView> {
    const { db, now } = this.#core;
    const before = db.get<MarkRow>("SELECT * FROM marks WHERE id=?", mark);
    if (before) return { id: mark, kind: before.kind, text: before.text, block: before.block, at: before.at };
    const { title, url } = this.#saved(id);
    const said = { id: mark, kind: input.kind, text: input.text, block: input.block, at: now() };
    await this.#open().mark(title, url, said);
    db.run("INSERT OR IGNORE INTO marks (id, item, title, kind, text, block, at) VALUES (?,?,?,?,?,?,?)", mark, id, title, said.kind, said.text, said.block, said.at);
    return said;
  }
  drop(mark: string): Promise<void> {
    return this.#next(() => this.#drop(mark));
  }
  async #drop(mark: string): Promise<void> {
    const row = this.#core.db.get<MarkRow>("SELECT * FROM marks WHERE id=?", mark);
    if (!row) return;
    await this.#open().unmark(row);
    this.#core.db.run("DELETE FROM marks WHERE id=?", mark);
  }

  async close(): Promise<void> {
    this.#stop.abort();
    await this.#work;
  }
}
