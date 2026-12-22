// Stored jobs and their times. Several missed times count as one.
import { z } from "zod";
import type { Changes, ChangeView } from "./changes.ts";
import type { Core } from "./core.ts";
import { WORK } from "./models.ts";
import type { Runs } from "./runs.ts";
import type { JobRow } from "./store.ts";
import { inWords, nextTime, Schedule } from "./schedule.ts";
import { changeSettings, isQuiet, settings } from "./settings.ts";
import { newId, ServiceError } from "./util.ts";

/** What a job may do with nobody there. Every action keeps its own minimum whatever this says. */
export const ALONE = ["look", "ask", "trust"] as const;
export type Alone = (typeof ALONE)[number];

export const NewJob = z.strictObject({
  title: z.string().trim().min(1).max(120),
  role: z.string(),
  work: z.enum(WORK).optional(),
  prompt: z.string().trim().min(1).max(50_000),
  schedule: Schedule.default({ kind: "request" }),
  /** Safe to start again by itself after a restart cut it off. */
  repeatable: z.boolean().default(false),
  minutes: z.number().positive().optional(),
  turns: z.number().int().positive().optional(),
  enabled: z.boolean().default(true),
  alone: z.enum(ALONE).default("ask"),
  /** Waits until the quiet hours are over. */
  quiet: z.boolean().default(false),
  /** The only tools and actions it may use. Without this, those of its role. */
  uses: z.array(z.string()).max(60).optional(),
});
const { title, prompt, enabled, alone, quiet } = NewJob.shape;
/** What the owner can change about a job, by hand or in words. What isn't named stays as it is, so nothing here has a default. */
export const JobChange = z.strictObject({ title, prompt, schedule: Schedule, enabled: enabled.unwrap(), alone: alone.unwrap(), quiet: quiet.unwrap() }).partial();
export type NewJob = z.input<typeof NewJob>;
export type JobView = { id: string; title: string; role: string; work: string; prompt: string; schedule: Schedule; when: string; repeatable: boolean; minutes: number | null; turns: number | null; enabled: boolean; nextDue: number | null; lastRun: string | null; alone: Alone; quiet: boolean; uses: string[] | null };

export class Jobs {
  readonly #core: Core;
  readonly #runs: Runs;
  readonly #changes: Changes;
  /** What can start a job here. A sentence means that this can't. */
  canStart: (schedule: Schedule) => string | undefined = () => undefined;
  /** Whether a time that has come is worth a run. Set by those who keep jobs for something only looked at now and then. */
  wanted: (job: JobRow) => boolean = () => true;
  constructor(core: Core, runs: Runs, changes: Changes) {
    this.#core = core;
    this.#runs = runs;
    this.#changes = changes;
  }

  create(input: unknown): JobView {
    const parsed = NewJob.safeParse(input);
    if (!parsed.success) throw new ServiceError(400, "invalid", parsed.error.issues[0]!.message, { field: parsed.error.issues[0]!.path.join(".") });
    const job = parsed.data;
    const role = this.#core.roles.get(job.role);
    if (!role) throw new ServiceError(400, "no_role", `There is no role "${job.role}".`);
    const { limits } = this.#core.config;
    if ((job.minutes ?? 0) > limits.maxMinutes || (job.turns ?? 0) > limits.maxTurns)
      throw new ServiceError(400, "over_ceiling", `A job can have up to ${limits.maxMinutes} minutes and ${limits.maxTurns} turns.`);
    this.#check(job.schedule);
    const id = newId("job");
    const now = this.#core.now();
    this.#core.db.insert("jobs", {
      id, title: job.title, role: job.role, work: job.work ?? role.work, prompt: job.prompt, schedule: JSON.stringify(job.schedule), repeatable: job.repeatable ? 1 : 0,
      minutes: job.minutes ?? null, turns: job.turns ?? null, enabled: job.enabled ? 1 : 0, next_due: this.#next(job.schedule), created_at: now,
      alone: job.alone, quiet: job.quiet ? 1 : 0, since: now, uses: job.uses ? JSON.stringify(job.uses) : null,
    });
    this.#core.bus.emit("change", { kind: "job", id });
    return this.view(id);
  }

  /** `alone` keeps the rules for when nobody asked: the owner wanted a look, not what comes of it. */
  runNow(id: string, how: { alone?: boolean } = {}): string {
    return this.#queue(this.#job(id), "owner", how.alone);
  }
  #check(schedule: Schedule): void {
    const why = this.canStart(schedule);
    if (why) throw new ServiceError(409, "cant_start", why);
  }
  #next(schedule: Schedule, due?: number): number | null {
    return nextTime(schedule, this.#core.now(), this.#core.config.timeZone, due, settings(this.#core).home);
  }
  #queue(job: JobRow, lane: "owner" | "schedule", alone = lane === "schedule", because = ""): string {
    return this.#runs.add({ kind: alone ? "job" : "owner", lane, role: job.role, work: job.work, prompt: because ? `${job.prompt}\n\n${because}` : job.prompt, jobId: job.id, minutes: job.minutes, turns: job.turns, title: job.title });
  }

  /** Something happened that a job waits for, such as a mail. It starts at most once for each. */
  because(id: string, key: string, words: string): string | undefined {
    const { db, now } = this.#core;
    return db.tx(() => {
      const job = this.#job(id);
      if (!job.enabled || this.resting(job) || (job.quiet && isQuiet(this.#core))) return undefined;
      if (!db.run("INSERT OR IGNORE INTO job_events(job_id,key,at) VALUES(?,?,?)", id, key, now())) return undefined;
      return this.#queue(job, "schedule", true, words);
    });
  }
  /** Jobs that wait for something to happen. */
  waiting(kind: "mail"): JobRow[] {
    return this.#core.db.all<JobRow>("SELECT * FROM jobs WHERE enabled=1 AND deleted_at IS NULL AND json_extract(schedule,'$.kind')=?", kind);
  }
  /** Everything rests, or this job's role does. */
  resting(job: Pick<JobRow, "role">): boolean {
    const { paused, rolesOff } = settings(this.#core);
    return paused !== null || rolesOff.includes(job.role);
  }

  change(id: string, input: z.infer<typeof JobChange>): { result: JobView; change: ChangeView } {
    const { db, now } = this.#core;
    const job = this.#job(id);
    const next = Object.fromEntries(Object.entries(input).filter(([, value]) => value !== undefined)) as z.infer<typeof JobChange>;
    if (next.schedule) {
      this.#check(next.schedule);
      if (next.schedule.kind !== "every" && db.get("SELECT 1 FROM widgets WHERE job_id=?", id)) throw new ServiceError(409, "widget_needs_every", "This one keeps a widget fresh, so it runs every so often, not at a set time.");
    }
    const was = this.view(id);
    const only = Object.keys(next).length === 1;
    return this.#changes.make(only && next.enabled !== undefined ? `${next.enabled ? "Resumed" : "Paused"} ${job.title}` : `Changed ${job.title}`, [["jobs", "id=?", id]], () => {
      const schedule = next.schedule ?? (JSON.parse(job.schedule) as Schedule);
      const again = next.schedule !== undefined || (next.enabled === true && !job.enabled);
      db.update("jobs", id, {
        title: next.title, prompt: next.prompt, alone: next.alone, schedule: next.schedule && JSON.stringify(next.schedule), enabled: next.enabled === undefined ? undefined : Number(next.enabled), quiet: next.quiet === undefined ? undefined : Number(next.quiet),
        ...(again ? { next_due: this.#next(schedule), since: now() } : {}),
      });
      return this.view(id);
    }, () => differences(was, this.view(id)));
  }
  /** Stops everything that starts by itself, until the owner says otherwise. What was missed meanwhile isn't caught up, apart from jobs for one set moment. */
  pause(on: boolean): { result: null; change: ChangeView } {
    const { db, now } = this.#core;
    return this.#changes.make(on ? "Paused everything" : "Resumed everything", [["meta", "key='settings'"]], () => {
      changeSettings(this.#core, { paused: on ? (settings(this.#core).paused ?? now()) : null });
      if (!on) db.run("UPDATE jobs SET since=? WHERE enabled=1", now());
      return null;
    }, () => ({ after: on ? "Nothing starts by itself until you resume." : "Jobs start again at their next time." }));
  }
  /** After the time zone, the place or an undo moved what the times mean. */
  retime(ids?: string[]): void {
    const { db, now } = this.#core;
    for (const job of db.all<JobRow>("SELECT * FROM jobs WHERE deleted_at IS NULL")) {
      if (ids && !ids.includes(job.id)) continue;
      const schedule = JSON.parse(job.schedule) as Schedule;
      if (schedule.kind === "once" && (!ids || db.get("SELECT 1 FROM runs WHERE job_id=?", job.id))) continue;
      // One that keeps its own rhythm, or is due already, stays as it is.
      if (!ids && (schedule.kind === "every" || (job.next_due !== null && job.next_due <= now()))) continue;
      db.update("jobs", job.id, { next_due: this.#next(schedule), ...(ids ? { since: now() } : {}) });
    }
  }

  /** For the owner, with a way back. */
  drop(id: string): { result: null; change: ChangeView } {
    const { title } = this.#job(id);
    return this.#changes.make(`Removed ${title}`, [["jobs", "id=?", id], ["widgets", "job_id=?", id], ["skills", "job_id=?", id]], () => {
      this.#core.db.run("DELETE FROM widgets WHERE job_id=?", id);
      this.#core.db.run("UPDATE skills SET job_id=NULL WHERE job_id=?", id);
      this.remove(id);
      return null;
    });
  }
  remove(id: string): void {
    this.#job(id);
    this.#core.db.update("jobs", id, { deleted_at: this.#core.now(), enabled: 0 });
    this.#core.bus.emit("change", { kind: "job", id });
  }

  /** Queues every job whose time has come, once each. */
  tick(): void {
    const { db, now } = this.#core;
    const quiet = isQuiet(this.#core);
    for (const job of db.all<JobRow>("SELECT * FROM jobs WHERE enabled=1 AND deleted_at IS NULL AND next_due<=? ORDER BY next_due", now()))
      db.tx(() => {
        const schedule = JSON.parse(job.schedule) as Schedule;
        const resting = this.resting(job);
        // It stays due, and starts when the quiet hours are over, or when the owner resumes.
        if ((job.quiet && quiet) || (resting && schedule.kind === "once")) return;
        db.update("jobs", job.id, { next_due: this.#next(schedule, job.next_due!) });
        if (resting) return;
        // One that is still waiting for its turn already covers this time.
        if (this.wanted(job) && !db.get("SELECT 1 FROM runs WHERE job_id=? AND status IN ('queued','running') AND kind='job'", job.id)) this.#queue(job, "schedule");
      });
  }

  view(id: string): JobView {
    const job = this.#job(id);
    return {
      id: job.id, title: job.title, role: job.role, work: job.work, prompt: job.prompt, schedule: JSON.parse(job.schedule), when: inWords(JSON.parse(job.schedule), this.#core.config.timeZone), repeatable: job.repeatable === 1, minutes: job.minutes, turns: job.turns,
      enabled: job.enabled === 1, nextDue: job.next_due, lastRun: this.#core.db.get<{ id: string }>("SELECT id FROM runs WHERE job_id=? ORDER BY queued_at DESC, rowid DESC", id)?.id ?? null,
      alone: job.alone, quiet: job.quiet === 1, uses: job.uses ? JSON.parse(job.uses) : null,
    };
  }
  /** When it starts in this span, for a drawing of the day. Quiet hours are drawn over it. */
  times(job: JobView, to: number): number[] {
    const { config } = this.#core;
    const { home } = settings(this.#core);
    const times: number[] = [];
    for (let at = job.nextDue; job.enabled && at !== null && at < to && times.length < 100; at = nextTime(job.schedule, at, config.timeZone, at, home)) times.push(at);
    return times;
  }
  list(): JobView[] {
    return this.#core.db.all<{ id: string }>("SELECT id FROM jobs WHERE deleted_at IS NULL ORDER BY created_at").map((row) => this.view(row.id));
  }
  #job(id: string): JobRow {
    const job = this.#core.db.get<JobRow>("SELECT * FROM jobs WHERE id=? AND deleted_at IS NULL", id);
    if (!job) throw new ServiceError(404, "no_job", "There is no such job.");
    return job;
  }
}

const MEANS: Record<Alone, string> = { look: "Look only", ask: "Ask first", trust: "Trust it" };
/** What is different, in the words the screens use. */
export function differences(was: JobView, is: JobView): { before: string | null; after: string | null } {
  const parts = (job: JobView) => [job.title, job.when, job.prompt, MEANS[job.alone], job.quiet ? "Keeps quiet hours" : "Also in quiet hours", job.enabled ? "On" : "Paused"];
  const [a, b] = [parts(was), parts(is)];
  const differs = a.map((part, i) => part !== b[i]);
  const say = (of: string[]) => of.filter((_, i) => differs[i]).join("\n") || null;
  return { before: say(a), after: say(b) };
}
