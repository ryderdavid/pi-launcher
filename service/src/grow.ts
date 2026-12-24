// Teaching Pi something new. An ability is a recipe: steps, what starts it and the tools it needs. It is tried first, which changes
// nothing, and only the owner keeps it. It never gets more than its role has.
import { z } from "zod";
import { When } from "./actions/jobs.ts";
import type { Level, Shown } from "./actions/types.ts";
import type { Access } from "./access.ts";
import type { Changes, ChangeView } from "./changes.ts";
import type { Core } from "./core.ts";
import type { Jobs } from "./jobs.ts";
import { asWidget, growPrompt } from "./prompts.ts";
import type { Role } from "./roles.ts";
import type { Runs } from "./runs.ts";
import { inWords, type Schedule } from "./schedule.ts";
import type { Skills } from "./skills.ts";
import type { RunRow } from "./store.ts";
import { tool, type Tool } from "./tools/types.ts";
import { ServiceError } from "./util.ts";
import type { Widgets } from "./widgets.ts";

/** Only shows something, so every run has them. */
const ALWAYS = ["show_blocks", "show_why", "show_on_now"];
const Draft = z.strictObject({
  title: z.string().trim().min(1).max(60).describe("A few words"), role: z.string().max(40).describe("Who does it"),
  about: z.string().trim().min(1).max(240).describe("What it does for the owner, in one short sentence"), steps: z.string().trim().min(1).max(6000).describe("Complete instructions to yourself"),
  when: z.union([When, z.strictObject({ kind: z.literal("request") }).describe("Only when the owner asks")]).describe('{"kind":"request"}, {"kind":"daily","time":"07:10","days":[1,2,3,4,5]}, {"kind":"every","minutes":60}, {"kind":"sun","event":"sunset","offset":-30} or {"kind":"mail","about":["out for delivery"]}'),
  uses: z.array(z.strictObject({ name: z.string().max(60).describe("A tool or action from the list"), for: z.string().trim().min(1).max(100).describe('What it is for, as words that follow "It can\'t", such as: see which parcels are coming') })).max(20),
  show: z.enum(["now", "widget"]).default("now"),
});
type Draft = z.infer<typeof Draft>;
export const DRAFT = { name: "draft_ability", description: "Hand in the new ability for the owner to look at. It is not used until they have tried it and kept it.", schema: Draft, label: () => "Write it down" };
type Row = { id: string; request: string; status: "drafting" | "draft" | "failed" | "kept" | "dropped"; draft: string | null; off: string; run_id: string | null; trial_id: string | null; tried_at: number | null; job_id: string | null; skill_id: string | null; widget_id: string | null; created_at: number; updated_at: number };
export type Would = Shown & { action: string; level: Level };
export type AbilityView = {
  id: string; request: string; status: Row["status"]; run: string | null; why: string | null;
  title: string | null; role: string | null; about: string | null; steps: string | null; when: string | null; show: "now" | "widget";
  /** What it can touch, each with a switch. */ can: { name: string; title: string; for: string; on: boolean; changes: boolean; /** Its role doesn't have this. */ outside: boolean }[];
  /** What no longer works, in plain words. */ missing: string[];
  /** What the owner has to give its role first, and whether they can. */ needs: { service: string; title: string; role: string; possible: boolean }[];
  trial: { run: string; status: string; said: string | null; why: string | null; would: Would[]; events: unknown[] } | null;
  tried: boolean; canKeep: boolean; job: string | null; skill: string | null;
};

export class Grow {
  readonly #core: Core;
  readonly #access: Access;
  readonly #changes: Changes;
  readonly #jobs: Jobs;
  readonly #runs: Runs;
  readonly #skills: Skills;
  readonly #widgets: Widgets;
  constructor(parts: { core: Core; access: Access; changes: Changes; jobs: Jobs; runs: Runs; skills: Skills; widgets: Widgets }) {
    this.#core = parts.core;
    this.#access = parts.access;
    this.#changes = parts.changes;
    this.#jobs = parts.jobs;
    this.#runs = parts.runs;
    this.#skills = parts.skills;
    this.#widgets = parts.widgets;
    parts.core.bus.on("change", ({ kind, id }) => kind === "run" && this.#ended(id));
  }

  /** The phone picks the id, so the same tap sent twice makes one. */
  start(id: string, request: string): AbilityView {
    const { db, now } = this.#core;
    if (!db.get("SELECT 1 FROM abilities WHERE id=?", id))
      db.tx(() => {
        db.insert("abilities", { id, request, status: "drafting", created_at: now(), updated_at: now() });
        this.#write(id, growPrompt(request, this.#catalogue()), request);
      });
    return this.view(id);
  }
  /** The owner wants the draft different. */
  tell(id: string, words: string): AbilityView {
    const row = this.#row(id);
    if (row.status === "kept") throw new ServiceError(409, "kept", "This one is kept. Change it on its own page.");
    if (row.status !== "drafting") this.#core.db.tx(() => this.#write(id, growPrompt(row.request, this.#catalogue(), row.draft ? { draft: JSON.parse(row.draft), words } : undefined), words));
    return this.view(id);
  }
  #write(id: string, prompt: string, said: string): void {
    const run = this.#runs.add({ kind: "grow", role: "desk", work: "desk", prompt, title: said });
    this.#core.db.update("abilities", id, { status: "drafting", run_id: run, updated_at: this.#core.now() });
  }
  #catalogue(): string {
    const say = (name: string) => `${name} (${this.#access.titleOf(name)}${this.#core.actions.get(name) ? ", an action" : ""})`;
    const all = [...new Set(this.#core.roles.all().flatMap((r) => [...r.tools, ...r.actions]))].filter((name) => this.#access.serviceOf(name));
    return this.#core.roles.all().map((role) => {
      const has = [...role.tools, ...role.actions].filter((name) => this.#access.serviceOf(name));
      const could = all.filter((name) => !has.includes(name) && this.#access.couldHave(role.name, name));
      return `Role "${role.name}" (${role.title}) has: ${has.map(say).join("; ") || "nothing"}.${could.length ? `\n  The owner could also give it: ${could.map(say).join("; ")}.` : ""}`;
    }).join("\n");
  }

  /** The only thing a drafting run can call. */
  readonly tool = (): Tool =>
    tool({
      ...DRAFT, schema: Draft,
      run: async (draft, { runId }) => {
        const { db, now, roles } = this.#core;
        const row = db.get<Row>("SELECT * FROM abilities WHERE run_id=? AND status='drafting'", runId);
        if (!row) throw new Error("There is nothing to draft.");
        if (!roles.get(draft.role)) throw new Error(`There is no role "${draft.role}". There are: ${roles.all().map((r) => r.name).join(", ")}.`);
        const uses = draft.uses.filter((u) => !ALWAYS.includes(u.name));
        const strange = uses.find((u) => !this.#access.serviceOf(u.name) || !(this.#core.tools.get(u.name) ?? this.#core.actions.get(u.name)));
        if (strange) throw new Error(`There is no "${strange.name}". Use only what is on the list.`);
        const why = this.#jobs.canStart(draft.when as Schedule);
        if (why) throw new Error(why);
        const widget = draft.show === "widget" && draft.when.kind === "every" && !uses.some((u) => this.#core.actions.get(u.name));
        db.update("abilities", row.id, { status: "draft", draft: JSON.stringify({ ...draft, uses, show: widget ? "widget" : "now" }), off: "[]", updated_at: now() });
        db.run("UPDATE abilities SET tried_at=NULL, trial_id=NULL WHERE id=?", row.id);
        return "The owner has the draft. Stop here.";
      },
    });
  #ended(runId: string): void {
    const { db, now } = this.#core;
    const run = db.get<RunRow>("SELECT * FROM runs WHERE id=?", runId);
    if (!run || run.ended_at === null) return;
    if (run.kind === "grow") db.run("UPDATE abilities SET status='failed', updated_at=? WHERE run_id=? AND status='drafting'", now(), runId);
    if (run.kind === "try" && run.status === "done") db.run("UPDATE abilities SET tried_at=? WHERE trial_id=? AND tried_at IS NULL", run.ended_at, runId);
  }

  touch(id: string, off: string[]): AbilityView {
    const { draft } = this.#draft(id);
    this.#core.db.update("abilities", id, { off: JSON.stringify(draft.uses.map((u) => u.name).filter((name) => off.includes(name))), updated_at: this.#core.now() });
    return this.view(id);
  }

  /** Does everything but act. A second tap while it runs is the same trial. */
  try(id: string): AbilityView {
    const { db, now } = this.#core;
    const { row, draft } = this.#draft(id);
    const going = row.trial_id && db.get("SELECT 1 FROM runs WHERE id=? AND ended_at IS NULL", row.trial_id);
    if (!going)
      db.tx(() => {
        const role = this.#role(draft);
        const example = draft.when.kind === "mail" ? "\n\nThis is a try, so no mail has just come. Use the newest one that fits, if there is one, and otherwise say so." : "";
        const run = this.#runs.add({ kind: "try", role: role.name, work: role.work, prompt: words(draft) + example, title: draft.title });
        db.update("abilities", id, { trial_id: run, updated_at: now() });
        db.run("UPDATE abilities SET tried_at=NULL WHERE id=?", id);
      });
    return this.view(id);
  }
  /** What a trial may use. */
  usesOfTrial(runId: string): string[] {
    const row = this.#core.db.get<Row>("SELECT * FROM abilities WHERE trial_id=?", runId);
    return row?.draft ? this.#allowed(row, JSON.parse(row.draft)) : [];
  }
  #allowed(row: Row, draft: Draft): string[] {
    const off = JSON.parse(row.off) as string[];
    return draft.uses.map((u) => u.name).filter((name) => !off.includes(name));
  }

  keep(id: string): AbilityView {
    const { db, now } = this.#core;
    const { row, draft } = this.#draft(id);
    if (row.status === "kept") return this.view(id);
    const { needs, tried } = this.view(id);
    if (needs.length) throw new ServiceError(409, "needs_access", `${needs[0]!.role} doesn't have ${needs[0]!.title}. ${needs[0]!.possible ? "Give it that under Tools first, or switch it off here." : "It can't be given that, so switch it off here."}`, { needs });
    if (!tried) throw new ServiceError(409, "not_tried", "Try it once first. Nothing is changed or sent while you do.");
    db.tx(() => {
      const uses = this.#allowed(row, draft);
      const job = draft.when.kind === "request" ? null : this.#jobs.create({ title: draft.title, role: draft.role, prompt: words(draft), schedule: draft.when as Schedule, repeatable: true, uses }).id;
      const widget = job && draft.show === "widget" ? this.#widgets.keep(job, row.trial_id) : null;
      const skill = this.#skills.add({ title: draft.title, about: draft.about, text: draft.steps, role: draft.role, job });
      db.update("abilities", id, { status: "kept", job_id: job, skill_id: skill, widget_id: widget, updated_at: now() });
    });
    this.#changes.moved(new Set(["skills"]), []);
    return this.view(id);
  }

  /** All that came with it goes too, and undo brings all of it back. */
  drop(id: string): { result: null; change: ChangeView } {
    const { db, now } = this.#core;
    const row = this.#row(id);
    const title = row.draft ? (JSON.parse(row.draft) as Draft).title : "the draft";
    for (const run of [row.run_id, row.trial_id]) if (run) this.#runs.stop(run);
    return this.#changes.make(`Removed ${title}`, [["abilities", "id=?", id], ["jobs", "id=?", row.job_id], ["skills", "id=?", row.skill_id], ["widgets", "id=?", row.widget_id]], () => {
      if (row.widget_id) db.run("DELETE FROM widgets WHERE id=?", row.widget_id);
      if (row.skill_id) db.update("skills", row.skill_id, { deleted_at: now(), enabled: 0 });
      if (row.job_id && db.get("SELECT 1 FROM jobs WHERE id=? AND deleted_at IS NULL", row.job_id)) this.#jobs.remove(row.job_id);
      db.update("abilities", id, { status: "dropped", updated_at: now() });
      return null;
    });
  }

  list(): AbilityView[] {
    return this.#core.db.all<{ id: string }>("SELECT id FROM abilities WHERE status!='dropped' ORDER BY created_at DESC, rowid DESC LIMIT 30").map((row) => this.view(row.id));
  }
  view(id: string): AbilityView {
    const { db } = this.#core;
    const row = this.#row(id);
    const run = (of: string | null) => (of ? db.get<RunRow>("SELECT * FROM runs WHERE id=?", of) : undefined);
    const draft = row.draft ? (JSON.parse(row.draft) as Draft) : null;
    const off = JSON.parse(row.off) as string[];
    const drafting = run(row.run_id), trial = run(row.trial_id);
    const base = { id, request: row.request, status: row.status, run: row.run_id, why: row.status === "failed" ? (drafting?.reason ?? drafting?.result ?? "Pi couldn't work this one out. Say it another way.") : null, job: row.job_id, skill: row.skill_id };
    if (!draft) return { ...base, title: null, role: null, about: null, steps: null, when: null, show: "now", can: [], missing: [], needs: [], trial: null, tried: false, canKeep: false };
    const role = this.#role(draft);
    const can = draft.uses.map((u) => ({ name: u.name, title: this.#access.titleOf(u.name), for: u.for, on: !off.includes(u.name), changes: this.#core.actions.get(u.name) !== undefined, outside: !role.tools.includes(u.name) && !role.actions.includes(u.name) }));
    const needs = [...new Map(can.filter((c) => c.on && c.outside).map((c) => {
      const service = this.#access.serviceOf(c.name)!;
      return [service.id, { service: service.id, title: service.title, role: role.title, possible: this.#access.couldHave(role.name, c.name) }] as const;
    })).values()];
    const tried = row.tried_at !== null;
    return {
      ...base, title: draft.title, role: draft.role, about: draft.about, steps: draft.steps, when: inWords(draft.when as Schedule, this.#core.config.timeZone), show: draft.show, can,
      missing: can.filter((c) => !c.on).map((c) => `It can't ${c.for[0]!.toLowerCase()}${c.for.slice(1).replace(/\.$/, "")}.`), needs,
      trial: trial ? {
        run: trial.id, status: trial.status, said: trial.result, why: trial.reason, events: this.#widgets.shown(trial.id),
        would: db.all<{ action: string; level: Level; shown: string }>("SELECT * FROM trials WHERE run_id=? ORDER BY position", trial.id).map((t) => ({ ...(JSON.parse(t.shown) as Shown), action: t.action, level: t.level })),
      } : null,
      tried, canKeep: row.status === "draft" && tried && !needs.length,
    };
  }
  #role(draft: Draft): Role {
    return this.#core.roles.get(draft.role)!;
  }
  #row(id: string): Row {
    const row = this.#core.db.get<Row>("SELECT * FROM abilities WHERE id=?", id);
    if (!row) throw new ServiceError(404, "no_ability", "There is no such ability.");
    return row;
  }
  #draft(id: string): { row: Row; draft: Draft } {
    const row = this.#row(id);
    if (!row.draft || row.status === "drafting" || row.status === "dropped") throw new ServiceError(409, "no_draft", "Pi is still working on this one.");
    return { row, draft: JSON.parse(row.draft) as Draft };
  }
}

const words = (draft: Draft): string => (draft.show === "widget" ? asWidget([draft.steps]) : draft.steps);

/** A role with only what this work was given. Showing things is always allowed. */
export function limited(role: Role, uses: string[]): Role {
  const names = new Set([...ALWAYS, ...uses, ...(["read_with_tool", "tool.use", "read_api", "api.call"].some((name) => uses.includes(name)) ? ["find_tools"] : [])]);
  return { ...role, tools: role.tools.filter((name) => names.has(name)), actions: role.actions.filter((name) => names.has(name)), handsTo: [] };
}
