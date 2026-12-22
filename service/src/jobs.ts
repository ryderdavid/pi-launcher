// Stored jobs and their times. Several missed times count as one.
import { z } from "zod";
import type { Core } from "./core.ts";
import { WORK } from "./models.ts";
import type { Runs } from "./runs.ts";
import type { JobRow } from "./store.ts";
import { newId, ServiceError } from "./util.ts";

export const Schedule = z.discriminatedUnion("kind", [
  z.strictObject({ kind: z.literal("once"), at: z.number().int().positive() }),
  z.strictObject({ kind: z.literal("every"), minutes: z.number().int().min(1).max(525_600) }),
  z.strictObject({ kind: z.literal("request") }),
]);
export type Schedule = z.infer<typeof Schedule>;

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
});
export type NewJob = z.input<typeof NewJob>;
export type JobView = { id: string; title: string; role: string; work: string; prompt: string; schedule: Schedule; repeatable: boolean; minutes: number | null; turns: number | null; enabled: boolean; nextDue: number | null; lastRun: string | null };

export class Jobs {
  readonly #core: Core;
  readonly #runs: Runs;
  constructor(core: Core, runs: Runs) {
    this.#core = core;
    this.#runs = runs;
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
    const id = newId("job");
    const now = this.#core.now();
    this.#core.db.insert("jobs", {
      id, title: job.title, role: job.role, work: job.work ?? role.work, prompt: job.prompt, schedule: JSON.stringify(job.schedule), repeatable: job.repeatable ? 1 : 0,
      minutes: job.minutes ?? null, turns: job.turns ?? null, enabled: job.enabled ? 1 : 0, next_due: firstDue(job.schedule, now), created_at: now,
    });
    this.#core.bus.emit("change", { kind: "job", id });
    return this.view(id);
  }

  runNow(id: string): string {
    return this.#queue(this.#job(id), "owner");
  }
  #queue(job: JobRow, lane: "owner" | "schedule"): string {
    return this.#runs.add({ kind: lane === "owner" ? "owner" : "job", role: job.role, work: job.work, prompt: job.prompt, jobId: job.id, minutes: job.minutes, turns: job.turns });
  }

  setEnabled(id: string, enabled: boolean): JobView {
    const job = this.#job(id);
    this.#core.db.update("jobs", id, { enabled: enabled ? 1 : 0, ...(enabled && !job.enabled ? { next_due: firstDue(JSON.parse(job.schedule), this.#core.now()) } : {}) });
    this.#core.bus.emit("change", { kind: "job", id });
    return this.view(id);
  }
  remove(id: string): void {
    this.#job(id);
    this.#core.db.update("jobs", id, { deleted_at: this.#core.now(), enabled: 0 });
    this.#core.bus.emit("change", { kind: "job", id });
  }

  /** Queues every job whose time has come, once each. */
  tick(): void {
    const { db, now } = this.#core;
    for (const job of db.all<JobRow>("SELECT * FROM jobs WHERE enabled=1 AND deleted_at IS NULL AND next_due<=? ORDER BY next_due", now()))
      db.tx(() => {
        db.update("jobs", job.id, { next_due: nextDue(JSON.parse(job.schedule), job.next_due!, now()) });
        // One that is still waiting for its turn already covers this time.
        if (!db.get("SELECT 1 FROM runs WHERE job_id=? AND status='queued' AND kind='job'", job.id)) this.#queue(job, "schedule");
      });
  }

  view(id: string): JobView {
    const job = this.#job(id);
    return {
      id: job.id, title: job.title, role: job.role, work: job.work, prompt: job.prompt, schedule: JSON.parse(job.schedule), repeatable: job.repeatable === 1, minutes: job.minutes, turns: job.turns,
      enabled: job.enabled === 1, nextDue: job.next_due, lastRun: this.#core.db.get<{ id: string }>("SELECT id FROM runs WHERE job_id=? ORDER BY queued_at DESC, rowid DESC", id)?.id ?? null,
    };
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

function firstDue(schedule: Schedule, now: number): number | null {
  return schedule.kind === "once" ? schedule.at : schedule.kind === "every" ? now + schedule.minutes * 60_000 : null;
}
/** The first time after now that keeps to the original rhythm. */
function nextDue(schedule: Schedule, due: number, now: number): number | null {
  if (schedule.kind !== "every") return null;
  const step = schedule.minutes * 60_000;
  return due + (Math.floor((now - due) / step) + 1) * step;
}
