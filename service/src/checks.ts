// Drafts of tiles on their way to the phone and back. Only the phone knows how a tile really looks, so it is the one that tries them.
// It holds a line open while Pi is at work, and a push wakes it when the app is closed.
import { EventEmitter } from "node:events";
import { z } from "zod";
import type { Core } from "./core.ts";
import type { ScriptSaid } from "./scripts.ts";
import { newId } from "./util.ts";

const Lines = z.array(z.string().max(4000)).max(60);
export const CheckedInput = z.object({
  errors: Lines.default([]), notes: Lines.default([]), samples: z.record(z.string().max(200), z.string().max(8000)).default({}),
  /** A PNG in base64. */ picture: z.base64().max(6_000_000).nullish(), /** In dp. */ height: z.number().nullish(),
  /** It wasn't tried: these would get text from the owner's chats, notifications or connections. */ servers: z.array(z.string().max(300)).max(20).default([]),
});
/** What the phone found. The picture is apart from the words. */
export type Checked = { errors: string[]; notes: string[]; samples: Record<string, string>; height: number | null; picture: Buffer | null; servers: string[] };
export type DraftInput = { making: string; /** The phone the owner asked on. Null for any. */ phone: string | null; size: string; text: string; scripts: Record<string, ScriptSaid>; /** What Pi says about it. */ line?: string; /** Its scripts, as they were handed in. */ inputs?: string; /** Who may get text from chats and notifications. */ servers?: string[] };
type Row = { id: string; making: string; n: number; phone: string | null; size: string; text: string; scripts: string; servers: string; asked_at: number; checked_at: number | null; result: string | null; picture: Buffer | null };
/** What the phone gets to try. */
export type DraftView = { id: string; size: string; text: string; scripts: Record<string, ScriptSaid>; servers: string[]; /** The tile it changes. */ tile: string | null };

const PATIENCE = 60_000;

export class Checks {
  readonly #core: Core;
  readonly #patience: number;
  readonly #news = new EventEmitter<{ draft: []; checked: [id: string] }>();
  /** Lines that phones hold open now. */
  readonly #lines = new Map<string, number>();
  /** Makes this phone look, or every one. */
  nudge: (phone: string | null) => void = () => {};
  /** Whether Pi is making something for this phone, so that another draft may come soon. */
  busy: (phone: string | null) => boolean = () => false;
  /** An answer came after nobody waited for it any more. */
  late: (making: string, draft: string, checked: Checked) => void = () => {};
  readonly #waiting = new Set<string>();

  constructor(core: Core, patience = PATIENCE) {
    this.#core = core;
    this.#patience = patience;
    this.#news.setMaxListeners(0);
  }

  /** Has a draft tried. Null when no phone answered in time: it then stays, and [late] tells when the answer comes. */
  async ask(input: DraftInput, signal: AbortSignal): Promise<{ id: string; checked: Checked | null }> {
    const { db, now } = this.#core;
    const id = newId("draft");
    db.tx(() => {
      const last = db.get<{ n: number }>("SELECT max(n) AS n FROM drafts WHERE making=?", input.making)?.n ?? 0;
      // Pictures are large, and only the latest is ever looked at.
      db.run("UPDATE drafts SET picture=NULL WHERE making=?", input.making);
      db.insert("drafts", { id, making: input.making, n: last + 1, phone: input.phone, size: input.size, text: input.text, scripts: JSON.stringify(input.scripts), line: input.line, inputs: input.inputs, servers: JSON.stringify(input.servers ?? []), asked_at: now() });
    });
    this.#waiting.add(id);
    const answered = new Promise<void>((done) => {
      const end = () => { clearTimeout(timer); signal.removeEventListener("abort", end); this.#news.off("checked", heard); done(); };
      const heard = (which: string) => which === id && end();
      const timer = setTimeout(end, this.#patience);
      this.#news.on("checked", heard);
      signal.addEventListener("abort", end);
      if (signal.aborted) end();
    });
    this.#news.emit("draft");
    if (!this.#held(input.phone)) this.nudge(input.phone);
    await answered;
    this.#waiting.delete(id);
    return { id, checked: this.result(id) };
  }
  #held(phone: string | null): boolean {
    return phone === null ? this.#lines.size > 0 : this.#lines.has(phone);
  }

  /** What this phone should try now. */
  outstanding(phone: string | null): DraftView[] {
    return this.#core.db.all<Row & { tile: string | null }>("SELECT d.*, (SELECT tile_id FROM makings WHERE id=d.making) AS tile FROM drafts d WHERE checked_at IS NULL AND (phone IS NULL OR phone=?1 OR ?1 IS NULL) AND n=(SELECT max(n) FROM drafts WHERE making=d.making) ORDER BY asked_at, rowid", phone)
      .map(({ id, size, text, scripts, servers, tile }) => ({ id, size, text, tile, scripts: JSON.parse(scripts), servers: JSON.parse(servers) }));
  }
  /** Calls `tell` once when a draft for this phone comes, unless the signal ends first. */
  onDraft(phone: string | null, signal: AbortSignal, tell: () => void): void {
    const heard = () => { if (this.outstanding(phone).length) (off(), tell()); };
    const off = () => { this.#news.off("draft", heard); signal.removeEventListener("abort", off); };
    this.#news.on("draft", heard);
    signal.addEventListener("abort", off);
  }
  /** Holds the line until there is something to try, as long as Pi is at work. */
  async next(phone: string | null, wait: number, signal: AbortSignal): Promise<{ drafts: DraftView[]; more: boolean }> {
    const key = phone ?? "";
    this.#lines.set(key, (this.#lines.get(key) ?? 0) + 1);
    try {
      const until = Date.now() + wait * 1000;
      for (;;) {
        const drafts = this.outstanding(phone), left = until - Date.now();
        if (drafts.length || left <= 0 || signal.aborted || !this.busy(phone)) return { drafts, more: drafts.length > 0 || this.busy(phone) };
        await new Promise<void>((done) => {
          const end = () => { clearTimeout(timer); this.#news.off("draft", end); signal.removeEventListener("abort", end); done(); };
          const timer = setTimeout(end, left);
          this.#news.on("draft", end);
          signal.addEventListener("abort", end);
        });
      }
    } finally {
      const left = this.#lines.get(key)! - 1;
      left ? this.#lines.set(key, left) : this.#lines.delete(key);
    }
  }

  /** False when nobody needs this answer: there is a newer draft, or it was answered before. */
  answer(phone: string | null, id: string, { picture, height, ...words }: z.infer<typeof CheckedInput>): boolean {
    const { db, now } = this.#core;
    if (!this.outstanding(phone).some((draft) => draft.id === id)) return false;
    db.update("drafts", id, { checked_at: now(), result: JSON.stringify({ ...words, height: height ?? null }), picture: picture ? Buffer.from(picture, "base64") : undefined });
    const { making } = db.get<Row>("SELECT * FROM drafts WHERE id=?", id)!;
    const waited = this.#waiting.has(id);
    this.#news.emit("checked", id);
    if (!waited) this.late(making, id, this.result(id)!);
    return true;
  }
  result(id: string): Checked | null {
    const row = this.#core.db.get<Row>("SELECT * FROM drafts WHERE id=?", id);
    return row?.result ? { servers: [], ...JSON.parse(row.result), picture: row.picture ? Buffer.from(row.picture) : null } : null;
  }
  /** Nobody wants what this work made any more. */
  drop(making: string): void {
    this.#core.db.run("DELETE FROM drafts WHERE making=?", making);
  }
}
