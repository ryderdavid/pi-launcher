// What an answer rests on. Whatever Pi reads is kept here with a number, so the owner can see it beside the
// answer, check a quote against it, and have the answer worked out again without it.
import { z } from "zod";
import type { Core } from "./core.ts";
import { addresses } from "./addresses.ts";
import type { RunRow } from "./store.ts";
import { tool, type Found, type Tool } from "./tools/types.ts";
import { ServiceError, short } from "./util.ts";

export type SourceRow = { chat_id: string; n: number; run_id: string; tool: string; what: string; title: string; detail: string | null; url: string | null; text: string | null; at: number };
/** Without its text, which stays on the Mac until the owner opens it. */
export type SourceView = { n: number; title: string; detail: string | null; url: string | null; at: number };
export type Claim = { claim: string; source: number; quote: string; checked: boolean };
export type Why = { sure: "quite" | "fairly" | "guess"; claims: Claim[] };

const KEEP_MS = 30 * 86_400_000;
const LONGEST = 200_000;

export class Evidence {
  readonly #core: Core;
  constructor(core: Core) {
    this.#core = core;
  }

  chatOf(run: Pick<RunRow, "conversation_id">): string {
    return this.#core.db.get<{ chat_id: string }>("SELECT chat_id FROM conversations WHERE id=?", run.conversation_id)!.chat_id;
  }
  /** What the owner doesn't count in this conversation. */
  #without(run: Pick<RunRow, "conversation_id">): Set<string> {
    const row = this.#core.db.get<{ without: string | null }>("SELECT without FROM conversations WHERE id=?", run.conversation_id);
    return new Set(row?.without ? (JSON.parse(row.without) as string[]) : []);
  }
  leftOut(run: RunRow, what: string | undefined): boolean {
    return what !== undefined && this.#without(run).has(what);
  }

  /** Keeps one thing that was read. The same thing with the same words keeps its number. */
  put(chat: string, runId: string, name: string, subject: string | undefined, { title, detail, url, text, more }: Found): { n: number; fresh: boolean } {
    const { db, now } = this.#core;
    const address = url ? addresses(url)[0] : undefined;
    const what = subject ?? address ?? `${name}:${title}`;
    return db.tx(() => {
      const before = db.get<SourceRow>("SELECT * FROM sources WHERE chat_id=? AND what=? ORDER BY n DESC", chat, what);
      if (before?.text && more) {
        // Read again from the same place, it is already there.
        if (!before.text.includes(text)) db.run("UPDATE sources SET text=substr(text||?,1,?) WHERE chat_id=? AND n=?", `\n${text}`, LONGEST, chat, before.n);
        return { n: before.n, fresh: false };
      }
      if (before?.text?.startsWith(text.slice(0, LONGEST))) return { n: before.n, fresh: false };
      const { n } = db.get<{ n: number }>("SELECT coalesce(max(n),0)+1 n FROM sources WHERE chat_id=?", chat)!;
      db.insert("sources", { chat_id: chat, n, run_id: runId, tool: name, what, title: short(title, 160) || "Untitled", detail: detail ? short(detail, 160) : null, url: address ?? null, text: text.slice(0, LONGEST), at: now() });
      return { n, fresh: true };
    });
  }
  /** Keeps what a tool found and gives back the text for Pi, each part under its number. Also says which are new. */
  keep(run: RunRow, name: string, subject: string | undefined, found: Found[]): { text: string; fresh: SourceView[] } {
    const chat = this.chatOf(run);
    const without = this.#without(run);
    const fresh: SourceView[] = [];
    const parts: string[] = [];
    for (const one of found) {
      const address = one.url ? addresses(one.url)[0] : undefined;
      if (without.has(subject ?? address ?? `${name}:${one.title}`) || (address && without.has(address))) continue;
      const { n, fresh: isNew } = this.put(chat, run.id, name, subject, one);
      if (isNew) fresh.push(this.view(chat, n));
      parts.push(label(n, one.title, address, one.text));
    }
    return { text: parts.length ? parts.join("\n\n") : "The owner doesn't count what this found. Work without it, and don't look for it elsewhere.", fresh };
  }

  #row(chat: string, n: number): SourceRow {
    const row = this.#core.db.get<SourceRow>("SELECT * FROM sources WHERE chat_id=? AND n=?", chat, n);
    if (!row) throw new ServiceError(404, "no_source", "There is no such source.");
    return row;
  }
  view(chat: string, n: number): SourceView {
    const { title, detail, url, at } = this.#row(chat, n);
    return { n, title, detail, url, at };
  }
  /** The whole text, for the owner's own screen. */
  read(chat: string, n: number): SourceView & { text: string } {
    const { text } = this.#row(chat, n);
    if (text === null) throw new ServiceError(410, "source_gone", "This is no longer kept on your Mac, so it can't be checked.");
    return { ...this.view(chat, n), text };
  }
  /** What an answer of this role may still rest on: the latest of each thing that it read or was given, without what is left out. */
  standing(chat: string, without: string[], role: string): SourceRow[] {
    const mine = new Set(this.#core.db.all<{ n: number }>(
      "SELECT s.n FROM sources s JOIN runs r ON r.id=s.run_id WHERE s.chat_id=? AND r.role=? UNION SELECT h.n FROM heard h JOIN conversations c ON c.id=h.conversation_id WHERE c.chat_id=? AND c.role=?", chat, role, chat, role).map((row) => row.n));
    const latest = new Map(this.of(chat).filter((row) => mine.has(row.n)).map((row) => [row.what, row]));
    return [...latest.values()].filter((row) => !without.includes(row.what));
  }
  of(chat: string): SourceRow[] {
    return this.#core.db.all<SourceRow>("SELECT * FROM sources WHERE chat_id=? ORDER BY n", chat);
  }
  /** Texts are let go after a month. That something was read stays. */
  tidy(): void {
    this.#core.db.run("UPDATE sources SET text=NULL WHERE text IS NOT NULL AND at<?", this.#core.now() - KEEP_MS);
  }
}

export const label = (n: number, title: string, url: string | undefined | null, text: string): string => `[Source ${n}] ${title}${url ? `\n${url}` : ""}\n${text}`;

/** Letters and numbers only, so a different quotation mark or line break doesn't matter, and different words do. */
const plain = (text: string): string => text.normalize("NFKC").toLowerCase().replace(/[^\p{L}\p{N}]+/gu, " ").trim();
/** Whether the words are really in there. A quote may leave something out with "…". */
export function holds(text: string, quote: string): boolean {
  const whole = ` ${plain(text)} `;
  const parts = quote.split(/…|\.\.\.|\[[^\]]*\]/).map(plain).filter(Boolean);
  if (parts.join("").length < 3) return false;
  let at = 0;
  for (const part of parts) {
    const found = whole.indexOf(` ${part} `, at);
    if (found < 0) return false;
    at = found + part.length;
  }
  return true;
}

/** Pi says what its answer rests on. Each quote is looked up, so a reason is never just its word. */
export const showWhy = (evidence: () => Evidence, core: () => Core, show: (runId: string, why: Why) => void): Tool =>
  tool({
    name: "show_why",
    description: `Show the owner what your answer rests on, drawn beside it. Call it once, before you write any words, whenever you recommend something or state facts from sources you read here. Give one to five reasons, the most important first. Each names one source by its number, such as 3 for [Source 3], and quotes the words in it that support the reason, copied exactly. The service looks each quote up, and shows one it can't find as not checked. Say honestly how sure all of it together makes you.`,
    schema: z.strictObject({
      sure: z.enum(["quite", "fairly", "guess"]).describe("quite: good sources agree. fairly: some doubt is left. guess: little to go on"),
      claims: z.array(z.strictObject({ claim: z.string().trim().min(1).max(140).describe("The reason, as one short sentence for the owner"), source: z.number().int().min(1), quote: z.string().trim().min(3).max(400).describe("Copied word for word") })).min(1).max(5),
    }),
    label: () => "",
    run: async ({ sure, claims }, { runId }) => {
      const run = core().db.get<RunRow>("SELECT * FROM runs WHERE id=?", runId)!;
      const chat = evidence().chatOf(run);
      const all = new Map(evidence().of(chat).map((row) => [row.n, row]));
      const checked = claims.map((claim): Claim => {
        const row = all.get(claim.source);
        if (!row) throw new Error(`There is no source ${claim.source} here. Nothing was shown. Use the numbers you were given, and only for what you read.`);
        if (evidence().leftOut(run, row.what)) throw new Error(`The owner doesn't count source ${claim.source}. Nothing was shown. Leave it out and try once more.`);
        return { ...claim, checked: row.text !== null && holds(row.text, claim.quote) };
      });
      show(runId, { sure, claims: checked });
      const missing = checked.filter((c) => !c.checked).map((c) => c.source);
      return `Shown.${missing.length ? ` These quotes aren't in their sources word for word, so the owner sees them as not checked: source ${missing.join(", ")}.` : ""} Now say the answer in a few sentences, without repeating the reasons.`;
    },
  });
