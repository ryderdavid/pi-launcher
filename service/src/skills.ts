// Skills: words Pi follows for a certain kind of work. They give no tools and no permission. One the owner put in the service's own folder
// is off until they have opened it here, and again when its file changes.
import { existsSync, readdirSync, readFileSync, statSync } from "node:fs";
import { join } from "node:path";
import { z } from "zod";
import type { Changes, ChangeView } from "./changes.ts";
import type { Core } from "./core.ts";
import type { Jobs } from "./jobs.ts";
import { useSkill } from "./prompts.ts";
import type { Role } from "./roles.ts";
import type { Runs } from "./runs.ts";
import { tool, type Tool } from "./tools/types.ts";
import { newId, ServiceError, sha256, short } from "./util.ts";

type Row = { id: string; title: string; about: string; text: string; role: string | null; made_by: "owner" | "pi" | "file"; file: string | null; shape: string; opened: string | null; enabled: number; job_id: string | null; used: number; used_at: number | null; created_at: number; deleted_at: number | null };
export type SkillView = { id: string; title: string; about: string; role: string | null; from: "pi" | "file"; on: boolean; /** Has to be read before it can be turned on. */ unread: boolean; when: string; job: string | null; used: number; usedAt: number | null; text?: string };
const MOST = 40_000;

export class Skills {
  readonly #core: () => Core;
  readonly #changes: () => Changes;
  readonly #jobs: () => Jobs;
  readonly #runs: () => Runs;
  constructor(core: () => Core, changes: () => Changes, jobs: () => Jobs, runs: () => Runs) {
    this.#core = core;
    this.#changes = changes;
    this.#jobs = jobs;
    this.#runs = runs;
  }
  get folder(): string {
    return join(this.#core().config.dataDir, "skills");
  }

  /** Reads the folder: a file of words, or a folder with SKILL.md in it. */
  sync(): void {
    const { db, now } = this.#core();
    const seen: string[] = [];
    if (existsSync(this.folder))
      for (const name of readdirSync(this.folder).filter((n) => !n.startsWith("."))) {
        const file = [join(this.folder, name, "SKILL.md"), join(this.folder, name)].find((f) => f.endsWith(".md") && existsSync(f) && statSync(f).isFile() && statSync(f).size <= MOST);
        if (!file) continue;
        seen.push(name);
        const whole = readFileSync(file, "utf8"), shape = sha256(whole);
        const head = /^---\n([\s\S]*?)\n---\n?/.exec(whole), said = (key: string) => new RegExp(`^${key}:\\s*(.+)$`, "m").exec(head?.[1] ?? "")?.[1]?.trim().replace(/^["']|["']$/g, "");
        const words = { title: short(said("title") ?? (said("name") ?? name.replace(/\.md$/, "")).replaceAll(/[-_]/g, " ").replace(/^./, (c) => c.toUpperCase()), 80), about: short(said("description") ?? "", 400), text: (head ? whole.slice(head[0].length) : whole).trim(), shape };
        const known = db.get<Row>("SELECT * FROM skills WHERE file=?", name);
        if (!known) db.insert("skills", { id: newId("skill"), ...words, made_by: "file", file: name, created_at: now() });
        else if (known.shape !== shape || known.deleted_at !== null) db.update("skills", known.id, { ...words, deleted_at: null, enabled: known.deleted_at === null ? known.enabled : 0 });
      }
    for (const row of db.all<Row>("SELECT * FROM skills WHERE file IS NOT NULL AND deleted_at IS NULL")) if (!seen.includes(row.file!)) db.update("skills", row.id, { deleted_at: now(), enabled: 0 });
  }

  list(): SkillView[] {
    this.sync();
    return this.#core().db.all<Row>("SELECT * FROM skills WHERE deleted_at IS NULL ORDER BY created_at, rowid").map((row) => this.#view(row));
  }
  /** Reading it here is what allows turning it on. */
  open(id: string): SkillView {
    this.sync();
    const row = this.#row(id);
    if (row.opened !== row.shape) this.#core().db.update("skills", id, { opened: row.shape });
    return { ...this.#view(this.#row(id)), text: row.text };
  }
  set(id: string, on: boolean): { result: SkillView; change: ChangeView } {
    this.sync();
    const row = this.#row(id);
    if (on && row.opened !== row.shape) throw new ServiceError(409, "read_first", "You didn't write this one. Read it first, then turn it on.");
    return this.#changes().make(`${row.title}: ${on ? "On" : "Off"}`, [["skills", "id=?", id], ...(row.job_id ? [["jobs", "id=?", row.job_id] as ["jobs", string, string]] : [])], () => {
      this.#core().db.update("skills", id, { enabled: on ? 1 : 0 });
      if (row.job_id) this.#jobs().change(row.job_id, { enabled: on });
      return this.#view(this.#row(id));
    });
  }
  /** Now, because the owner asked. Returns the run, so the phone can follow it. */
  use(id: string): string {
    const row = this.#row(id);
    if (!this.#on(row)) throw new ServiceError(409, "skill_off", "Turn it on first.");
    if (row.job_id) return this.#jobs().runNow(row.job_id);
    const role = this.#core().roles.get(row.role ?? "desk")!;
    return this.#runs().add({ kind: "owner", role: role.name, work: role.work, prompt: useSkill(row.title), said: `Use “${row.title}”`, title: row.title, lane: "talk" });
  }

  /** What a kept ability leaves for Pi to use when asked. */
  add(input: { title: string; about: string; text: string; role: string; job: string | null }): string {
    const { db, now } = this.#core();
    const id = newId("skill"), shape = sha256(input.text);
    db.insert("skills", { id, title: input.title, about: input.about, text: input.text, role: input.role, made_by: "pi", shape, opened: shape, enabled: 1, job_id: input.job, created_at: now() });
    return id;
  }

  /** A role with the skills it can use now. */
  addTo(role: Role): Role {
    const rows = this.#for(role.name);
    if (!rows.length) return role;
    return { ...role, tools: [...role.tools, "use_skill"], about: `${role.about}\n\nSkills the owner gave you. When one fits what they ask, read it with use_skill first and follow it:\n${rows.map((r) => `- "${r.title}": ${r.about || "no description"}`).join("\n")}` };
  }
  #for(role: string): Row[] {
    return this.#core().db.all<Row>("SELECT * FROM skills WHERE deleted_at IS NULL AND enabled=1 AND opened=shape AND (role IS NULL OR role=?) ORDER BY title LIMIT 40", role);
  }
  readonly tool = (): Tool =>
    tool({
      name: "use_skill", description: "Read one of the skills the owner gave you, by its title.", schema: z.strictObject({ title: z.string().max(100) }), label: ({ title }) => `Use ${title}`,
      run: async ({ title }, { role }) => {
        const row = this.#for(role).find((r) => r.title.toLowerCase() === title.trim().toLowerCase());
        if (!row) throw new Error("There is no such skill for you.");
        this.#core().db.run("UPDATE skills SET used=used+1, used_at=? WHERE id=?", this.#core().now(), row.id);
        return row.text;
      },
    });

  #on(row: Row): boolean {
    return row.enabled === 1 && row.opened === row.shape;
  }
  #row(id: string): Row {
    const row = this.#core().db.get<Row>("SELECT * FROM skills WHERE id=? AND deleted_at IS NULL", id);
    if (!row) throw new ServiceError(404, "no_skill", "There is no such skill.");
    return row;
  }
  #view(row: Row): SkillView {
    const job = row.job_id ? this.#jobs().list().find((j) => j.id === row.job_id) : undefined;
    return { id: row.id, title: row.title, about: row.about, role: row.role, from: row.made_by === "file" ? "file" : "pi", on: this.#on(row) && (!job || job.enabled), unread: row.opened !== row.shape, when: job ? job.when : "When you ask", job: job?.id ?? null, used: row.used, usedAt: row.used_at };
  }
}
