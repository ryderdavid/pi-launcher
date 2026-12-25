// What the phone shows on Now. One entry for each subject, updated in place, each change with the
// next version number, so a phone only ever asks for what came after the last number it has.
import type { Approvals, CardView, ItemView } from "./approvals.ts";
import type { Changed, Core } from "./core.ts";
import type { RunView } from "./runs.ts";
import type { Runs } from "./runs.ts";
import { isQuiet, settings } from "./settings.ts";
import type { CardRow, ConversationRow, ItemRow, JobRow, RunRow } from "./store.ts";
import { newId, short } from "./util.ts";

const KEEP_DONE = 7 * 86_400_000;
const KEEP_GONE = 30 * 86_400_000;

export type Section = "needs" | "underway" | "done";
export type Body = {
  section: Section; kind: "card" | "item" | "run" | "news"; role: string; title: string; detail: string | null;
  /** Opens the morning brief instead of its own page. */ brief?: true; card?: CardView; item?: ItemView; run?: Pick<RunView, "id" | "status" | "canContinue" | "startedAt"> & { chat: string }; progress?: number | null;
};
export type Entry = Body & { subject: string; version: number; at: number; /** "held" waits for the end of quiet hours. */ alert: Alert };
type Alert = "none" | "held" | "sent";
type FeedRow = { subject: string; version: number; section: Section; body: string; alert: Alert; at: number; gone: number };
export type News = { subject: string; title: string; detail?: string | undefined; state: "live" | "done"; progress?: number | undefined };


export class Feed {
  readonly #core: Core;
  readonly #approvals: Approvals;
  readonly #runs: Runs;
  readonly #watched: (chatId: string) => boolean;
  readonly #waiting = new Set<() => void>();
  /** Called when a phone should look: there is something new to answer, or something was answered. */
  wake: (subject: string, loud: boolean) => void = () => {};
  readonly id: string;

  constructor(core: Core, approvals: Approvals, runs: Runs, watched: (chatId: string) => boolean = () => false) {
    this.#core = core;
    this.#approvals = approvals;
    this.#runs = runs;
    this.#watched = watched;
    // A phone that knew another database starts again from nothing.
    core.db.run("INSERT OR IGNORE INTO meta(key,value) VALUES('feed_id',?)", newId("feed"));
    this.id = this.#meta("feed_id")!;
    core.bus.on("change", (change) => this.#changed(change));
  }
  #meta(key: string): string | undefined {
    return this.#core.db.get<{ value: string }>("SELECT value FROM meta WHERE key=?", key)?.value;
  }
  #setMeta(key: string, value: string): void {
    this.#core.db.run("INSERT INTO meta(key,value) VALUES(?,?) ON CONFLICT(key) DO UPDATE SET value=excluded.value", key, value);
  }
  get version(): number {
    return Number(this.#meta("feed_version") ?? 0);
  }

  // ---- Writing ----

  #changed({ kind, id }: Changed): void {
    const { db } = this.#core;
    if (kind === "card") return this.#card(id);
    if (kind === "item") {
      const item = db.get<ItemRow>("SELECT * FROM items WHERE id=?", id);
      if (item) item.card_id ? this.#card(item.card_id) : this.#item(id);
      return;
    }
    if (kind === "job") {
      const [from, to] = this.#keptJob(id) ? [this.#talkOf(id), `job:${id}`] : [`job:${id}`, this.#talkOf(id)];
      const before = from ? db.get<FeedRow>("SELECT * FROM feed WHERE subject=? AND gone=0", from) : undefined;
      // Removed, or put back: what it last found stays, but only a job that exists leads to its settings.
      if (before && to) {
        this.#remove(from!);
        this.#run(to, before.at);
      } else if (db.get("SELECT 1 FROM feed WHERE subject=? AND gone=0", `job:${id}`)) this.#run(`job:${id}`);
      return;
    }
    const run = db.get<RunRow>("SELECT * FROM runs WHERE id=?", id);
    // These show on the page they were started from.
    if (!run || run.kind === "change" || run.kind === "grow" || run.kind === "tile" || run.kind === "try") return;
    if (run.kind === "followup" && run.card_id) this.#card(run.card_id);
    else this.#run(run.job_id && this.#keptJob(run.job_id) ? `job:${run.job_id}` : `talk:${this.#chatOf(run)}`);
  }
  #keptJob(id: string): boolean {
    return !!this.#core.db.get("SELECT 1 FROM jobs WHERE id=? AND deleted_at IS NULL", id);
  }
  /** Where the last run of a job stands once the job itself is gone. */
  #talkOf(job: string): string | null {
    const run = this.#core.db.get<RunRow>("SELECT * FROM runs WHERE job_id=? AND kind!='followup' ORDER BY queued_at DESC, rowid DESC", job);
    return run ? `talk:${this.#chatOf(run)}` : null;
  }
  #chatOf(run: { conversation_id: string }): string {
    return this.#core.db.get<ConversationRow>("SELECT * FROM conversations WHERE id=?", run.conversation_id)!.chat_id!;
  }
  #isBrief(job: string | null): boolean {
    return job !== null && job === this.#meta("brief_job");
  }
  /** What the owner is looking at doesn't need a line on Now as well. Once seen, it is gone for good. */
  watchedChanged(chatId: string): void {
    const subject = `talk:${chatId}`;
    if (this.#watched(chatId)) this.#remove(subject);
    else if (this.#core.db.get("SELECT 1 FROM runs r JOIN conversations c ON c.id=r.conversation_id WHERE c.chat_id=? AND r.status IN ('queued','running')", chatId)) this.#run(subject);
  }

  /** After a restart: anything that changed while nobody was listening. */
  recover(): void {
    const { db } = this.#core;
    for (const { id } of db.all<{ id: string }>("SELECT DISTINCT c.id FROM cards c LEFT JOIN items i ON i.card_id=c.id WHERE c.status='pending' OR i.status IN ('approved','unknown')")) this.#card(id);
    for (const { id } of db.all<{ id: string }>("SELECT id FROM items WHERE card_id IS NULL AND status='unknown'")) this.#item(id);
    for (const row of db.all<FeedRow>("SELECT * FROM feed WHERE gone=0 AND section!='done'")) this.#refresh(row.subject);
    for (const { id } of db.all<{ id: string }>("SELECT id FROM runs WHERE status IN ('queued','interrupted') AND queued_at>?", this.#core.now() - 86_400_000)) this.#changed({ kind: "run", id });
  }
  #refresh(subject: string): void {
    const [kind, id] = [subject.slice(0, subject.indexOf(":")), subject.slice(subject.indexOf(":") + 1)];
    if (kind === "card") this.#card(id);
    else if (kind === "item") this.#item(id);
    else if (kind !== "news") this.#run(subject);
  }

  #card(id: string): void {
    const { db } = this.#core;
    if (db.get<CardRow>("SELECT * FROM cards WHERE id=?", id)?.status === "collecting") return;
    const card = this.#approvals.view(id);
    const next = card.followUp ? this.#runs.view(card.followUp) : null;
    const working = next !== null && (next.status === "queued" || next.status === "running");
    const is = (...status: string[]) => card.items.some((item) => status.includes(item.status));
    const title = card.items.length === 1 ? card.items[0]!.title : `${card.items.length} things to check`;
    const brief = this.#isBrief(db.get<RunRow>("SELECT * FROM runs WHERE id=?", card.run)!.job_id);
    const n = card.items.length;
    const base = { kind: "card" as const, role: card.role, title: brief ? `${n === 1 ? "One small thing" : `${n} small things`} to clear` : title, card, ...(brief ? { brief: true as const } : {}) };
    if (card.status === "pending") return this.#put(`card:${id}`, { ...base, section: "needs", detail: card.fromPi.why });
    if (card.status === "expired") return this.#put(`card:${id}`, { ...base, section: "done", detail: "It expired. Nothing was done." });
    if (is("unknown")) return this.#put(`card:${id}`, { ...base, section: "needs", detail: "This may or may not have happened. Please check." });
    if (is("approved", "executing", "undoing")) return this.#put(`card:${id}`, { ...base, section: "underway", detail: null });
    if (working) return this.#put(`card:${id}`, { ...base, section: "underway", detail: "Pi is carrying on" });
    // A plain no leaves nothing to show.
    if (card.status === "declined" && !next) return this.#remove(`card:${id}`);
    const failed = card.items.find((item) => item.status === "failed");
    const detail = next?.result ? short(next.result, 400) : (next?.reason ?? failed?.reason ?? (is("done") ? "Done" : is("undone") ? "Undone" : "Nothing was done"));
    this.#put(`card:${id}`, { ...base, section: "done", detail });
  }

  /** Something Pi did without asking. Always listed, so nothing done alone is hidden. */
  #item(id: string): void {
    const item = this.#approvals.item(id);
    const role = this.#core.db.get<RunRow>("SELECT * FROM runs WHERE id=?", item.run)!.role;
    const base = { kind: "item" as const, role, title: item.title, item };
    if (item.status === "unknown") this.#put(`item:${id}`, { ...base, section: "needs", detail: "This may or may not have happened. Please check." });
    else if (item.status === "approved" && item.canStopUntil) this.#put(`item:${id}`, { ...base, section: "underway", detail: null });
    else if (item.status === "skipped" && item.reason) this.#put(`item:${id}`, { ...base, section: "done", detail: item.reason });
    else if (item.status === "done" || item.status === "undone" || item.status === "failed") this.#put(`item:${id}`, { ...base, section: "done", detail: item.status === "failed" ? item.reason : item.status === "undone" ? "Undone" : "Done without asking" });
  }

  /** The latest run of a job or of a conversation. A repeated job changes its one entry. */
  #run(subject: string, at?: number): void {
    const { db } = this.#core;
    const id = subject.slice(subject.indexOf(":") + 1);
    const latest = db.get<{ id: string }>(`SELECT r.id FROM runs r JOIN conversations c ON c.id=r.conversation_id WHERE ${subject.startsWith("job:") ? "r.job_id" : "c.chat_id"}=? AND r.kind!='followup' ORDER BY r.queued_at DESC, r.rowid DESC`, id);
    if (!latest) return;
    if (subject.startsWith("talk:") && this.#watched(id)) return this.#remove(subject);
    // A widget shows its own answers.
    if (subject.startsWith("job:") && db.get("SELECT 1 FROM widgets WHERE job_id=?", id)) return this.#remove(subject);
    const run = this.#runs.view(latest.id);
    const job = run.job ? db.get<JobRow>("SELECT * FROM jobs WHERE id=?", run.job) : undefined;
    const row = db.get<RunRow>("SELECT * FROM runs WHERE id=?", run.id)!;
    const chat = this.#chatOf(row);
    const { title } = db.get<{ title: string }>("SELECT title FROM chats WHERE id=?", chat)!;
    const { status, canContinue, startedAt } = run;
    const base = { kind: "run" as const, role: run.role, title: job?.title ?? title, ...(this.#isBrief(run.job) ? { brief: true as const } : {}), run: { id: run.id, status, canContinue, startedAt, chat } };
    if (status === "waiting") return this.#remove(subject); // Its card says it all.
    if (status === "queued") return this.#put(subject, { ...base, section: "underway", detail: row.reason ?? "Waiting for its turn" });
    if (status === "running") return this.#put(subject, { ...base, section: "underway", detail: "Working on it" });
    this.#put(subject, { ...base, section: "done", detail: status === "done" ? short(run.result ?? "Done", 400) : run.reason }, at);
  }

  /** A live line from Pi, such as a parcel on its way. The same subject again changes the same line. */
  tell(role: string, news: News): void {
    this.#put(`news:${role}:${short(news.subject.toLowerCase(), 80)}`, {
      section: news.state === "live" ? "underway" : "done", kind: "news", role, title: short(news.title, 100), detail: news.detail ? short(news.detail, 200) : null, progress: news.progress ?? null,
    });
  }

  /** Something only the owner can do, away from the phone. It stays until it is settled, and doesn't wait for the end of quiet hours. */
  need(subject: string, title: string, detail: string): void {
    this.#put(`news:${subject}`, { section: "needs", kind: "news", role: "pi", title, detail, progress: null }, undefined, true);
  }
  /** What is still open of these. */
  needed(prefix: string): string[] {
    return this.#core.db.all<{ subject: string }>("SELECT subject FROM feed WHERE gone=0 AND section='needs' AND subject LIKE 'news:%'").map((row) => row.subject.slice(5)).filter((subject) => subject.startsWith(prefix));
  }
  settled(subject: string): void {
    this.#remove(`news:${subject}`);
  }

  #put(subject: string, body: Body, at = this.#core.now(), atNight = false): void {
    const { db } = this.#core;
    const text = JSON.stringify(body);
    let wake: boolean | null = null;
    db.tx(() => {
      const before = db.get<FeedRow>("SELECT * FROM feed WHERE subject=?", subject);
      if (before && !before.gone && before.body === text) return;
      let alert: Alert = "none";
      if (body.section === "needs") {
        alert = before && !before.gone && before.alert !== "none" ? before.alert : isQuiet(this.#core) && !atNight && !this.#urgent(body) ? "held" : "sent";
        if (alert === "sent" && (before?.gone || before?.alert !== "sent")) wake = true;
      } else if (before?.alert === "sent" && !before.gone) wake = false;
      this.#write(subject, { section: body.section, body: text, alert, at, gone: 0 });
    });
    this.#tell(subject, wake);
  }
  #remove(subject: string): void {
    const before = this.#core.db.get<FeedRow>("SELECT * FROM feed WHERE subject=? AND gone=0", subject);
    if (!before) return;
    this.#core.db.tx(() => this.#write(subject, { section: before.section, body: "{}", alert: "none", at: this.#core.now(), gone: 1 }));
    this.#tell(subject, before.alert === "sent" ? false : null);
  }
  #write(subject: string, row: Omit<FeedRow, "subject" | "version">): void {
    const version = this.version + 1;
    this.#setMeta("feed_version", String(version));
    this.#core.db.run(
      `INSERT INTO feed(subject,version,section,body,alert,at,gone) VALUES(?,?,?,?,?,?,?)
       ON CONFLICT(subject) DO UPDATE SET version=excluded.version, section=excluded.section, body=excluded.body, alert=excluded.alert, at=excluded.at, gone=excluded.gone`,
      subject, version, row.section, row.body, row.alert, row.at, row.gone,
    );
  }
  #tell(subject: string, wake: boolean | null): void {
    this.#core.bus.emit("feed", this.version);
    for (const done of [...this.#waiting]) done();
    if (wake !== null) this.wake(subject, wake);
  }
  #urgent(body: Body): boolean {
    const { urgent } = settings(this.#core);
    return [...(body.card?.items ?? []), ...(body.item ? [body.item] : [])].some((item) => urgent.includes(item.action));
  }

  tick(): void {
    const { db, now } = this.#core;
    if (!isQuiet(this.#core)) {
      const held = db.all<FeedRow>("SELECT * FROM feed WHERE alert='held' AND gone=0 AND section='needs' ORDER BY at");
      if (held.length) {
        db.tx(() => held.forEach((row) => this.#write(row.subject, { ...row, alert: "sent" })));
        // One sound for the whole night.
        this.#tell(held[0]!.subject, true);
      }
    }
    for (const row of db.all<FeedRow>("SELECT * FROM feed WHERE section='done' AND gone=0 AND at<?", now() - KEEP_DONE)) this.#remove(row.subject);
    const old = db.get<{ v: number | null }>("SELECT max(version) v FROM feed WHERE gone=1 AND at<?", now() - KEEP_GONE)!.v;
    if (old !== null) db.tx(() => { this.#setMeta("feed_forgot", String(old)); db.run("DELETE FROM feed WHERE gone=1 AND at<?", now() - KEEP_GONE); });
  }

  // ---- Reading ----

  since(version: number, feed?: string): { feed: string; version: number; reset: boolean; entries: (Entry | { subject: string; version: number; gone: true })[] } {
    const now = this.version;
    // Another database, a number from the future, or one from before what is remembered.
    const reset = version > 0 && (feed !== this.id || version > now || version < Number(this.#meta("feed_forgot") ?? 0));
    const from = reset ? 0 : version;
    const rows = this.#core.db.all<FeedRow>(`SELECT * FROM feed WHERE version>? ${from === 0 ? "AND gone=0" : ""} ORDER BY version`, from);
    return { feed: this.id, version: now, reset, entries: rows.map((row) => (row.gone ? { subject: row.subject, version: row.version, gone: true } : { ...(JSON.parse(row.body) as Body), subject: row.subject, version: row.version, at: row.at, alert: row.alert })) };
  }

  /** Resolves at the next change, after `ms`, or when the phone hangs up. */
  next(ms: number, signal: AbortSignal): Promise<void> {
    return new Promise((resolve) => {
      const done = () => {
        clearTimeout(timer);
        signal.removeEventListener("abort", done);
        this.#waiting.delete(done);
        resolve();
      };
      const timer = setTimeout(done, ms);
      signal.addEventListener("abort", done);
      this.#waiting.add(done);
    });
  }
  close(): void {
    for (const done of [...this.#waiting]) done();
  }
}
