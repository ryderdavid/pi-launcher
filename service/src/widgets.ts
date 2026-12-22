// Answers the owner keeps on their home screen. A job works each one out again from time to time, but only
// while somebody looks at it, and only by reading: it can't propose anything.
import { z } from "zod";
import type { Core } from "./core.ts";
import type { Jobs } from "./jobs.ts";
import { asWidget } from "./prompts.ts";
import { settings } from "./settings.ts";
import type { Runs } from "./runs.ts";
import type { JobRow, RunRow } from "./store.ts";
import { newId, ServiceError, short } from "./util.ts";

const Common = { title: z.string().trim().min(1).max(80).optional(), /** Minutes between two looks. */ every: z.number().int().min(15).max(10_080).optional() };
/** An answer that is there already, or a question that gets its answer here. */
export const NewWidget = z.union([z.strictObject({ chat: z.string(), ...Common }), z.strictObject({ question: z.string().trim().min(1).max(4000), ...Common })]);
export type NewWidget = z.infer<typeof NewWidget>;

type Row = { id: string; job_id: string; run_id: string | null; at: number | null; seen_at: number; created_at: number };
export type WidgetView = {
  id: string; title: string; role: string; every: number; /** When this was worked out. */ at: number | null; busy: boolean; problem: string | null;
  /** The answer, as the events of its run, so the phone draws it like any other answer. */ events: unknown[];
};
const RETRY = 10 * 60_000;
const SHOWN = "(type IN ('RUN_STARTED','TEXT_MESSAGE_START','TEXT_MESSAGE_CONTENT','TEXT_MESSAGE_END') OR (type='ACTIVITY_SNAPSHOT' AND body LIKE '%\"a2ui-surface\"%'))";

export class Widgets {
  readonly #core: Core;
  readonly #jobs: Jobs;
  readonly #runs: Runs;
  /** Which role answers a question. */
  route: (question: string) => { role: string; work: RunRow["work"] } = () => ({ role: "desk", work: "quick" });
  constructor(core: Core, jobs: Jobs, runs: Runs) {
    this.#core = core;
    this.#jobs = jobs;
    this.#runs = runs;
    // An answer nobody has seen yet doesn't need a newer one.
    jobs.wanted = (job) => {
      const widget = this.#byJob(job.id);
      return !widget || widget.at === null || widget.seen_at >= widget.at;
    };
    core.bus.on("change", ({ kind, id }) => kind === "run" && this.#ended(id));
  }
  #byJob(job: string | null): Row | undefined {
    return job === null ? undefined : this.#core.db.get<Row>("SELECT * FROM widgets WHERE job_id=?", job);
  }

  /** The phone picks the id, so the same tap sent twice makes one widget. */
  add(id: string, input: NewWidget): WidgetView {
    const { db, now, roles } = this.#core;
    const known = db.get<Row>("SELECT * FROM widgets WHERE id=?", id);
    if (known) return this.#view(known);
    let role = "desk", said: string[], work: RunRow["work"] | undefined, run: { id: string; ended_at: number | null } | undefined, title = input.title;
    if ("chat" in input) {
      const last = db.get<RunRow>("SELECT r.* FROM runs r JOIN conversations c ON c.id=r.conversation_id WHERE c.chat_id=? AND r.status IN ('done','waiting') AND r.kind!='keep' ORDER BY r.queued_at DESC, r.rowid DESC", input.chat);
      said = db.all<{ said: string }>("SELECT r.said FROM runs r JOIN conversations c ON c.id=r.conversation_id WHERE c.chat_id=? AND r.said IS NOT NULL AND r.kind!='keep' ORDER BY r.queued_at DESC, r.rowid DESC LIMIT 6", input.chat).map((row) => row.said).reverse();
      if (!last || !said.length) throw new ServiceError(409, "nothing_said", "There is no answer to keep yet.");
      role = last.role;
      work = last.work;
      run = last;
    } else {
      said = [input.question];
      const found = this.route(input.question);
      if (roles.get(found.role)) ({ role, work } = found);
    }
    title ??= short(said.at(-1)!, 60);
    // Searching the web costs money each time, so that happens once a day.
    const every = input.every ?? (role === "scout" ? 1440 : 60);
    db.tx(() => {
      const job = this.#jobs.create({ title, role, ...(work ? { work } : {}), prompt: asWidget(said), schedule: { kind: "every", minutes: every }, repeatable: true });
      db.insert("widgets", { id, job_id: job.id, run_id: run?.id ?? null, at: run?.ended_at ?? null, seen_at: now(), created_at: now() });
    });
    const row = db.get<Row>("SELECT * FROM widgets WHERE id=?", id)!;
    if (!run) this.#jobs.runNow(row.job_id, { alone: true });
    return this.#view(row);
  }

  /** For a kept ability: its first answer is the one from the trial. */
  keep(job: string, run: string | null): string {
    const { db, now } = this.#core;
    const id = newId("widget"), last = run ? db.get<RunRow>("SELECT * FROM runs WHERE id=?", run) : undefined;
    db.insert("widgets", { id, job_id: job, run_id: last?.id ?? null, at: last?.ended_at ?? null, seen_at: now(), created_at: now() });
    return id;
  }
  /** The answer of a run, as its events. */
  shown(run: string): unknown[] {
    return this.#core.db.all<{ body: string }>(`SELECT body FROM events WHERE run_id=? AND ${SHOWN} ORDER BY seq`, run).map(({ body }) => JSON.parse(body));
  }
  /** What the phone shows. While it is in view, one that got old is worked out again. */
  list(look: boolean): WidgetView[] {
    const { db, now } = this.#core;
    const rows = db.all<Row>("SELECT * FROM widgets ORDER BY created_at, rowid");
    // While everything is paused, the last answers just stay.
    if (look && settings(this.#core).paused === null) {
      db.run("UPDATE widgets SET seen_at=?", now());
      for (const row of rows) if ((row.at ?? 0) + this.#every(row) <= now() && !this.#tried(row)) this.#jobs.runNow(row.job_id, { alone: true });
    }
    return rows.map((row) => this.#view(row));
  }
  /** Works one out again now, because the owner asked. */
  again(id: string): WidgetView {
    const row = this.#row(id);
    if (this.#latest(row)?.ended_at !== null) this.#jobs.runNow(row.job_id, { alone: true });
    return this.#view(row);
  }
  remove(id: string): void {
    const { db } = this.#core;
    const row = db.get<Row>("SELECT * FROM widgets WHERE id=?", id);
    if (!row) return;
    const latest = this.#latest(row);
    if (latest?.ended_at === null) this.#runs.stop(latest.id);
    db.tx(() => (this.#jobs.remove(row.job_id), db.run("DELETE FROM widgets WHERE id=?", id)));
  }

  #row(id: string): Row {
    const row = this.#core.db.get<Row>("SELECT * FROM widgets WHERE id=?", id);
    if (!row) throw new ServiceError(404, "no_widget", "There is no such widget.");
    return row;
  }
  #job(row: Row): JobRow {
    return this.#core.db.get<JobRow>("SELECT * FROM jobs WHERE id=?", row.job_id)!;
  }
  #every(row: Row): number {
    return ((JSON.parse(this.#job(row).schedule) as { minutes?: number }).minutes ?? 1440) * 60_000;
  }
  #latest(row: Row): RunRow | undefined {
    return this.#core.db.get<RunRow>("SELECT * FROM runs WHERE job_id=? ORDER BY queued_at DESC, rowid DESC", row.job_id);
  }
  /** One is on its way, or it just failed. */
  #tried(row: Row): boolean {
    const last = this.#latest(row);
    return last !== undefined && (last.ended_at === null || last.ended_at + RETRY > this.#core.now());
  }
  #ended(runId: string): void {
    const { db } = this.#core;
    const run = db.get<RunRow>("SELECT * FROM runs WHERE id=?", runId);
    const widget = run && this.#byJob(run.job_id);
    if (!run || !widget || run.status !== "done" || widget.run_id === run.id) return;
    db.tx(() => {
      db.update("widgets", widget.id, { run_id: run.id, at: run.ended_at });
      // Only the newest answer is ever shown.
      db.run("DELETE FROM events WHERE run_id IN (SELECT id FROM runs WHERE job_id=? AND id!=? AND ended_at IS NOT NULL)", run.job_id, run.id);
    });
  }
  #view(row: Row): WidgetView {
    const job = this.#job(row);
    const last = this.#latest(row);
    const failed = last && last.ended_at !== null && last.status !== "done";
    const events = row.run_id ? this.shown(row.run_id) : [];
    return { id: row.id, title: job.title, role: job.role, every: this.#every(row) / 60_000, at: row.at, busy: last?.ended_at === null, problem: failed ? (last.reason ?? "It couldn't be worked out again.") : null, events };
  }
}
