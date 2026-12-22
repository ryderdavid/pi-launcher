// The owner's Obsidian vault. Reading is free. Every change is small, made on the newest text, and read back.
import { constants, copyFileSync, existsSync, readdirSync, readFileSync, realpathSync, renameSync, rmSync, statSync, writeFileSync } from "node:fs";
import { basename, dirname, join } from "node:path";
import { ServiceError, sha256, short, sleep } from "../util.ts";
import { HandsOff } from "./mcp.ts";

export type Saved = {
  id: string; title: string; url: string; site: string | null; author: string | null;
  /** When it was added, as 2026-12-22 or 2026-12. */ added: string | null;
  done: boolean; /** The name of a note about it. */ note: string | null; /** False for a course, a repository and the like. */ article: boolean;
};

const BOX = /^(\s*[-*+] )\[([ xX])\](\s+)(.*)$/;
const LINK = /\[((?:[^[\]]|\[[^\]]*\])*)\]\((https?:\/\/(?:[^\s()]|\([^\s()]*\))+)[^)]*\)/;
const BARE = /https?:\/\/[^\s)>\]]+/;
const TRACKING = /^(utm_.+|fbclid|gclid|mc_[ce]id|igshid|ref_src)$/;

/** The same page however it was linked. */
export function plainUrl(address: string): string {
  try {
    const url = new URL(address);
    url.hash = "";
    for (const key of [...url.searchParams.keys()]) if (TRACKING.test(key)) url.searchParams.delete(key);
    return `${url.host.replace(/^www\./, "")}${url.pathname.replace(/\/$/, "")}${url.search}`;
  } catch {
    return address;
  }
}
export const savedId = (address: string): string => `read_${sha256(plainUrl(address)).slice(0, 16)}`;

function parseLine(line: string, month: string | null): Saved | undefined {
  const box = BOX.exec(line);
  if (!box) return;
  const body = box[4]!;
  const link = LINK.exec(body);
  const url = link?.[2] ?? BARE.exec(body)?.[0];
  if (!url) return;
  // What stands after the title: where it is from, who wrote it, when it was added, and a note about it.
  const rest = link ? body.slice(link.index + link[0].length) : body;
  const site = /\*([^*]+)\*(?:\s*\(([^)]*)\))?/.exec(rest);
  const added = /added\s+(?:\[\[(?:[^\]|]*\/)?)?(\d{4}-\d\d-\d\d)/.exec(rest)?.[1] ?? month;
  const note = [...rest.matchAll(/\[\[([^\]|#]+)(?:[|#][^\]]*)?\]\]/g)].map((m) => m[1]!.trim()).find((name) => !/^(.*\/)?\d{4}-\d\d-\d\d$/.test(name)) ?? null;
  const named = (link?.[1] ?? body.split(/\s+—\s+/)[0]!.replace(BARE, "")).replace(/[*_`]/g, "").trim();
  const host = new URL(url).host.replace(/^www\./, "");
  const from = site?.[1]?.trim() ?? null;
  const author = site?.[2]?.trim() || null;
  const title = !named || /^untitled\b/i.test(named) ? `Saved from ${from ?? host}${author ? `, ${author}` : ""}` : named;
  return { id: savedId(url), title: short(title, 300), url, site: from ?? host, author, added, done: box[2] !== " ", note, article: !/\bnot an article\b/i.test(rest) };
}

/** Every checkbox line with a web address in it, wherever it stands in the note. */
export function parseList(text: string): Saved[] {
  const found = new Map<string, Saved>();
  let month: string | null = null;
  for (const line of text.split(/\r?\n/)) {
    if (/^#{1,6}\s/.test(line)) month = /\b(\d{4}-\d\d)\b/.exec(line)?.[1] ?? null;
    const item = parseLine(line, month);
    if (item && !found.has(item.id)) found.set(item.id, item);
  }
  return [...found.values()];
}

/** Ticks or unticks one line and leaves every other character alone. Null when the line isn't there. */
export function tick(text: string, id: string, done: boolean): string | null {
  const lines = text.split("\n");
  let there = false;
  for (const [i, line] of lines.entries()) {
    const box = BOX.exec(line.replace(/\r$/, ""));
    if (!box || parseLine(line.replace(/\r$/, ""), null)?.id !== id) continue;
    there = true;
    if ((box[2] !== " ") === done) continue;
    const at = box[1]!.length + 1;
    lines[i] = `${line.slice(0, at)}${done ? "x" : " "}${line.slice(at + 1)}`;
  }
  return there ? lines.join("\n") : null;
}

/** Words from a web page must stay words: no links, tags, scripts or queries for Obsidian to act on. */
export const inert = (text: string): string => text.replace(/\s+/g, " ").trim().replace(/[\\`[\]*_^|~$#%{}=]/g, "\\$&").replace(/</g, "&lt;").replace(/^([-+>]|\d+[.)])(?=\s)/, "\\$1");

export type Mark = { id: string; kind: "keep" | "note"; text: string };
const written = (mark: Mark): string => (mark.kind === "keep" ? `> ${inert(mark.text)} ^pi-${mark.id}` : `${inert(mark.text)} ^pi-${mark.id}`);
const headingOf = (title: string, url: string): string => `## [${inert(title)}](${url.replace(/[()\s<>]/g, (c) => encodeURIComponent(c).replace("(", "%28").replace(")", "%29"))})`;

/** Adds a mark under its article's heading, or a new heading at the end. */
export function addMark(text: string, title: string, url: string, mark: Mark): string {
  if (new RegExp(`\\^pi-${mark.id}\\s*$`, "m").test(text)) return text;
  const eol = text.includes("\r\n") ? "\r\n" : "\n";
  const lines = text.split(/\r?\n/);
  const address = headingOf("", url).slice("## []".length);
  const head = lines.findIndex((line) => line.startsWith("## ") && line.trimEnd().endsWith(address));
  let end = lines.length;
  if (head >= 0) end = lines.findIndex((line, i) => i > head && /^#{1,2}\s/.test(line));
  if (end < 0) end = lines.length;
  // After the last thing written there, with the spacing the owner left below it.
  while (end > 0 && !lines[end - 1]!.trim()) end--;
  lines.splice(end, 0, ...(head >= 0 ? [] : ["", headingOf(title, url)]), "", written(mark));
  if (lines.at(-1) !== "") lines.push("");
  return lines.join(eol);
}
/** Takes a mark out again. "changed" when the owner has worked on it since. */
export function dropMark(text: string, mark: Mark): string | "gone" | "changed" {
  const lines = text.split("\n");
  const at = lines.findIndex((line) => new RegExp(`\\^pi-${mark.id}\\s*$`).test(line));
  if (at < 0) return "gone";
  if (lines[at]!.trimEnd() !== written(mark)) return "changed";
  lines.splice(at, !lines[at + 1]?.trim() && !lines[at - 1]?.trim() ? 2 : 1);
  return lines.join("\n");
}

export type VaultConfig = { dir: string; list: string; clippings: string; marks: string };

export class Vault {
  readonly #config: VaultConfig;
  readonly #handsOff: () => boolean;
  #turn: Promise<unknown> = Promise.resolve();
  #notes: { at: number; byName: Map<string, string> } | undefined;
  /** Runs between reading a file and replacing it. Tests use it to be the owner, typing at that moment. */
  meanwhile: (file: string) => void = () => {};

  constructor(config: VaultConfig, handsOff: () => boolean) {
    this.#config = config;
    this.#handsOff = handsOff;
  }
  get there(): boolean {
    return existsSync(this.#path(this.#config.list));
  }
  #path(file: string): string {
    return join(this.#config.dir, file);
  }
  /** Changes whenever the list or the clippings do. */
  stamp(): string {
    const at = (file: string) => { try { const { mtimeMs, size } = statSync(this.#path(file)); return `${mtimeMs}/${size}`; } catch { return "none"; } };
    return `${at(this.#config.list)} ${at(this.#config.clippings)}`;
  }
  list(): Saved[] {
    return parseList(readFileSync(this.#path(this.#config.list), "utf8"));
  }

  tick(id: string, done: boolean): Promise<void> {
    return this.#change(this.#config.list, (text) => {
      const next = tick(text, id, done);
      if (next === null) throw new ServiceError(404, "not_on_list", "This isn't on your reading list any more.");
      return next;
    });
  }
  mark(title: string, url: string, mark: Mark): Promise<void> {
    return this.#change(this.#config.marks, (text) => addMark(text, title, url, mark), "# Reading Highlights\n");
  }
  async unmark(mark: Mark): Promise<void> {
    if (!existsSync(this.#path(this.#config.marks))) return;
    await this.#change(this.#config.marks, (text) => {
      const next = dropMark(text, mark);
      if (next === "changed") throw new ServiceError(409, "note_changed", "You changed this in Obsidian, so it stays there.");
      return next === "gone" ? text : next;
    });
  }

  /** One at a time. If the note changes while we work, the work is done again on the new text. */
  #change(file: string, edit: (text: string) => string, fresh?: string): Promise<void> {
    const work = async () => {
      if (this.#handsOff()) throw new HandsOff();
      const path = this.#path(file);
      if (!existsSync(path)) {
        if (fresh === undefined || !existsSync(dirname(path))) throw new ServiceError(503, "vault_away", "Your Obsidian vault can't be reached on the Mac.");
        try { writeFileSync(path, fresh, { flag: "wx", mode: 0o644 }); } catch (error: any) { if (error.code !== "EEXIST") throw error; }
      }
      // Through a link, the note itself is changed and the link stays a link.
      const real = realpathSync(path);
      const beside = join(dirname(real), `.${basename(real)}.pi-tmp`);
      for (let round = 0; round < 6; round++) {
        if (round) await sleep(80 * round);
        const before = readFileSync(real, "utf8");
        const after = edit(before);
        if (after === before) return;
        try {
          // A copy keeps the file's own dates and rights. The swap is one step, so a crash can't leave half a note.
          rmSync(beside, { force: true });
          copyFileSync(real, beside, constants.COPYFILE_FICLONE);
          writeFileSync(beside, after);
          this.meanwhile(path);
          if (readFileSync(real, "utf8") !== before) continue;
          renameSync(beside, real);
        } finally {
          rmSync(beside, { force: true });
        }
        // Something else may have written its own older copy over ours just now.
        await sleep(40);
        const now = readFileSync(real, "utf8");
        if (now === after || edit(now) === now) return;
      }
      throw new ServiceError(503, "vault_busy", "This note keeps changing in Obsidian. Try again in a moment.");
    };
    const next = this.#turn.then(work, work);
    this.#turn = next.catch(() => {});
    return next;
  }

  /** What the owner's own note about an article says in one line. */
  summary(name: string): string | null {
    const file = this.#byName().get(name.split("/").at(-1)!.toLowerCase());
    if (!file) return null;
    try {
      const front = /^---\r?\n([\s\S]*?)\r?\n---/.exec(readFileSync(file, "utf8").slice(0, 20_000))?.[1] ?? "";
      const said = /^summary:[ \t]*(.*(?:\r?\n[ \t]+.*)*)/m.exec(front)?.[1]?.replace(/^[>|]-?\s*/, "").replace(/\s+/g, " ").trim() ?? "";
      const plain = /^".*"$/.test(said) || /^'.*'$/.test(said) ? said.slice(1, -1).replace(/\\"/g, '"').replace(/''/g, "'") : said;
      return plain ? short(plain, 400) : null;
    } catch {
      return null;
    }
  }
  #walk(dir: string, each: (path: string, name: string) => void, deep = 0): void {
    if (deep > 12) return;
    let entries;
    try { entries = readdirSync(dir, { withFileTypes: true }); } catch { return; }
    for (const entry of entries) {
      if (entry.name.startsWith(".") || entry.name === "node_modules") continue;
      const path = join(dir, entry.name);
      if (entry.isDirectory()) this.#walk(path, each, deep + 1);
      else if (entry.isFile() && entry.name.endsWith(".md")) each(path, entry.name.slice(0, -3));
    }
  }
  #byName(): Map<string, string> {
    if (!this.#notes || Date.now() - this.#notes.at > 3_600_000) {
      const byName = new Map<string, string>();
      this.#walk(this.#config.dir, (path, name) => { if (!byName.has(name.toLowerCase())) byName.set(name.toLowerCase(), path); });
      this.#notes = { at: Date.now(), byName };
    }
    return this.#notes.byName;
  }

  /** Pages the owner clipped, by the id they have on the list. Their words are already here. */
  clippings(): Map<string, string> {
    const found = new Map<string, string>();
    this.#walk(this.#path(this.#config.clippings), (path) => {
      try {
        const front = /^---\r?\n([\s\S]*?)\r?\n---/.exec(readFileSync(path, "utf8").slice(0, 20_000))?.[1];
        const source = front && /^(?:source|url):[ \t]*["']?(https?:\/\/[^\s"']+)/m.exec(front)?.[1];
        if (source) found.set(savedId(source), path);
      } catch {
        // A note that can't be read is simply not used.
      }
    });
    return found;
  }
}
