// Starts one Pi process for each run, watches its limits and records how it ended.
import { type ChildProcess, execFileSync, spawn } from "node:child_process";
import { existsSync, readFileSync, realpathSync } from "node:fs";
import { join } from "node:path";
import { createInterface } from "node:readline";
import type { Approvals } from "./approvals.ts";
import type { Level } from "./actions/types.ts";
import { type Core, dayOf } from "./core.ts";
import { type ModelDefinition, routeName, type Work } from "./models.ts";
import type { FromPi, Open, ToolAnswer, ToolSpec, ToPi } from "./pi/protocol.ts";
import { PROPOSE } from "./pi/protocol.ts";
import { CARRY_ON, outcomes, startAgain } from "./prompts.ts";
import { type Role, systemPrompt } from "./roles.ts";
import type { CardRow, ConversationRow, ItemRow, JobRow, RunKind, RunRow, RunStatus } from "./store.ts";
import { jsonSchema } from "./tools/types.ts";
import { message, newId, newSecret, ServiceError } from "./util.ts";

const PROCESS = new URL("./pi/process.ts", import.meta.url).pathname;
const PACKAGE = realpathSync(new URL("..", import.meta.url).pathname);
/** Everything a Pi process gets from the service's own environment. */
const PASSED_ON = ["PATH", "LANG", "TZ", "TMPDIR"];

type NewRun = {
  kind: RunKind; role: string; work: Work; prompt: string; jobId?: string | null; conversationId?: string; floor?: Level;
  minutes?: number | null; turns?: number | null; cardId?: string; continues?: string; replaces?: string;
};
type Live = {
  run: RunRow; role: Role; child: ChildProcess; key: string; tools: Set<string>; stop: { status: RunStatus; reason: string } | null;
  end: Extract<FromPi, { t: "end" }> | null; text: string; lastStop: string; misfits: number; heard: Set<string>; abort: AbortController; done: Promise<void>;
};

export type RunView = {
  id: string; job: string | null; conversation: string; kind: RunKind; role: string; work: Work; status: RunStatus; reason: string | null; result: string | null;
  queuedAt: number; startedAt: number | null; endedAt: number | null; model: string | null; host: string | null; cost: number; costUnknown: boolean;
  turns: number; retries: number; card: string | null; canContinue: boolean;
};

const CAN_CONTINUE: RunStatus[] = ["timed_out", "turn_limit", "capped", "interrupted", "stopped", "failed"];

export class Runs {
  readonly #core: Core;
  approvals!: Approvals;
  /** Where Pi processes reach the service. Set once it is listening. */
  url = "";
  readonly #live = new Map<string, Live>();
  readonly #processFile: string;
  #closed = false;

  constructor(core: Core, processFile = PROCESS) {
    this.#core = core;
    this.#processFile = processFile;
  }

  // ---- Queueing ----

  /** Only writes the row, so it can be part of a larger transaction. Call pump() afterwards. */
  add(input: NewRun): string {
    const { db, config, now } = this.#core;
    const role = this.#core.roles.get(input.role);
    if (!role) throw new ServiceError(400, "no_role", `There is no role "${input.role}".`);
    const { limits } = config;
    const id = newId("run");
    db.tx(() => {
      let conversationId = input.conversationId;
      if (!conversationId) db.insert("conversations", { id: (conversationId = newId("conv")), role: role.name, created_at: now() });
      db.insert("runs", {
        id, job_id: input.jobId ?? null, conversation_id: conversationId, kind: input.kind, lane: input.kind === "job" ? "schedule" : "owner", role: role.name, work: input.work,
        prompt: input.prompt, floor: input.floor ?? role.floor, status: "queued", minutes: Math.min(input.minutes ?? limits.minutes, limits.maxMinutes),
        turn_limit: Math.min(input.turns ?? limits.turns, limits.maxTurns), queued_at: now(), card_id: input.cardId, continues: input.continues, replaces: input.replaces,
      });
    });
    this.#core.bus.emit("change", { kind: "run", id });
    queueMicrotask(() => this.pump());
    return id;
  }

  /** Used by approvals, inside the transaction that settles a card. */
  followUp(from: RunRow, cardId: string, prompt: string): string {
    return this.add({ kind: "followup", role: from.role, work: from.work, prompt, jobId: from.job_id, conversationId: from.conversation_id, floor: from.floor, minutes: from.minutes, turns: from.turn_limit, cardId });
  }

  /** Carries on a run that was cut off, with fresh limits. A second tap returns the same run. */
  continue(runId: string): string {
    const { db } = this.#core;
    const run = this.#run(runId);
    const already = db.get<{ id: string }>("SELECT id FROM runs WHERE continues=?", runId);
    if (already) return already.id;
    if (!CAN_CONTINUE.includes(run.status)) throw new ServiceError(409, "not_stopped", "This run wasn't cut off, so there is nothing to continue.");
    return this.add({ kind: "continue", role: run.role, work: run.work, prompt: this.#wasHeard(run) ? CARRY_ON : run.prompt, jobId: run.job_id, conversationId: run.conversation_id, floor: run.floor, minutes: run.minutes, turns: run.turn_limit, continues: runId });
  }

  /** Whether this run's message is in the saved conversation. If not, Pi must be told it again. */
  #wasHeard(run: RunRow): boolean {
    const file = this.#core.db.get<ConversationRow>("SELECT * FROM conversations WHERE id=?", run.conversation_id)?.session_file;
    return !!file && existsSync(file) && readFileSync(file, "utf8").includes(JSON.stringify(run.prompt).slice(1, -1));
  }

  stop(runId: string): void {
    const { db, now } = this.#core;
    const live = this.#live.get(runId);
    if (live) this.#stop(live, "stopped", "You stopped it.");
    else if (db.run("UPDATE runs SET status='stopped', reason='You stopped it.', ended_at=? WHERE id=? AND status='queued'", now(), runId)) this.#core.bus.emit("change", { kind: "run", id: runId });
  }

  steer(runId: string, text: string): boolean {
    const live = this.#live.get(runId);
    if (!live || live.stop || live.end) return false;
    this.#send(live.child, { t: "steer", text });
    return true;
  }

  // ---- Starting ----

  /** Starts whatever may start now. One place is kept for the owner's own runs. */
  pump(): void {
    if (this.#closed || !this.url) return;
    const { db, config } = this.#core;
    for (const run of db.all<RunRow>("SELECT * FROM runs WHERE status='queued' ORDER BY lane='schedule', queued_at, rowid")) {
      const live = [...this.#live.values()];
      if (live.length >= config.workers) return;
      if (run.lane === "schedule" && live.filter((l) => l.run.lane === "schedule").length >= Math.max(1, config.workers - 1)) continue;
      if (live.some((l) => l.run.conversation_id === run.conversation_id)) continue;
      const routes = this.#affordable(run.work);
      if (routes.length === 0) {
        const reason = `Today's spending limit of $${config.dailyCapUsd} is reached.`;
        if (run.reason !== reason) {
          db.update("runs", run.id, { reason });
          this.#core.bus.emit("change", { kind: "run", id: run.id });
        }
        continue;
      }
      this.#start(run, routes);
    }
  }

  spentToday(): number {
    const { db, now, config } = this.#core;
    return db.get<{ s: number | null }>("SELECT sum(cost) s FROM spending WHERE day=?", dayOf(now(), config.timeZone))!.s ?? 0;
  }
  #affordable(work: Work): ModelDefinition[] {
    const routes = this.#core.models.routes(work);
    return this.spentToday() >= this.#core.config.dailyCapUsd ? routes.filter((route) => route.free) : routes;
  }

  #start(run: RunRow, routes: ModelDefinition[]): void {
    const { db, config, now, log } = this.#core;
    const role = this.#core.roles.get(run.role)!;
    const env: NodeJS.ProcessEnv = { HOME: config.agentDir, PI_OFFLINE: "1" };
    for (const name of PASSED_ON) if (process.env[name] !== undefined) env[name] = process.env[name];
    const sessions = join(config.dataDir, "sessions");
    // Node's own limits, on top of having no file or shell tools: it can read its code and its conversations, and nothing else.
    const limits = ["--permission", "--allow-net", ...[PACKAGE, config.agentDir, sessions].map((d) => `--allow-fs-read=${d}`), ...[config.agentDir, sessions].map((d) => `--allow-fs-write=${d}`)];
    const child = spawn(process.execPath, ["--disable-warning=SecurityWarning", ...limits, this.#processFile], { cwd: config.agentDir, env, stdio: ["pipe", "pipe", "pipe"] });
    const live: Live = {
      run, role, child, key: newSecret(), tools: new Set(role.tools), stop: null, end: null, text: "", lastStop: "", misfits: 0, heard: new Set(), abort: new AbortController(),
      done: undefined as unknown as Promise<void>,
    };
    this.#live.set(run.id, live);
    db.update("runs", run.id, { status: "running", reason: null, started_at: now(), pid: child.pid ?? null, pid_started: child.pid ? startedAt(child.pid) : null });
    log("run_start", { run: run.id, kind: run.kind, role: run.role, work: run.work });
    this.#core.bus.emit("change", { kind: "run", id: run.id });

    const conversation = db.get<ConversationRow>("SELECT * FROM conversations WHERE id=?", run.conversation_id)!;
    const saved = conversation.session_file;
    const isNew = run.kind === "job" || (run.kind === "owner" && !db.get("SELECT 1 FROM runs WHERE conversation_id=? AND id!=? AND started_at IS NOT NULL", conversation.id, run.id));
    const reopen = !isNew && saved !== null && existsSync(saved);
    let prompt = isNew || reopen ? run.prompt : this.#startAgain(run);
    const specs: ToolSpec[] = role.tools.map((name) => {
      const tool = this.#core.tools.get(name);
      if (!tool) throw new Error(`Role ${role.name} lists the tool ${name}, which does not exist.`);
      return { name, description: tool.description, parameters: jsonSchema(tool.schema) };
    });
    if (role.actions.length) specs.push(this.approvals.toolFor(role));
    const keys: Record<string, string> = {};
    for (const route of routes) if (route.key && this.#core.keys[route.key]) keys[route.provider] = this.#core.keys[route.key]!;
    const open: Open = {
      t: "open", cwd: config.agentDir, agentDir: config.agentDir, sessionDir: sessions, sessionFile: reopen ? saved : null, system: systemPrompt(role, config.rolesDir, new Date(now()), config.timeZone),
      tools: specs, models: routes, keys, thinking: this.#core.models.thinking(run.work), service: this.url, runKey: live.key,
    };
    child.stdin!.on("error", () => {});
    this.#send(child, open);

    // A stream can hold model text, so its content stays out of the log.
    let complaint = "";
    child.stderr!.on("data", (chunk) => (complaint = (complaint + chunk).slice(-4000)));
    const timer = setTimeout(() => this.#stop(live, "timed_out", `It reached its limit of ${run.minutes} minutes.`), run.minutes * 60_000);
    createInterface({ input: child.stdout! }).on("line", (line) => {
      let event: FromPi;
      try {
        event = JSON.parse(line);
      } catch {
        return;
      }
      if (event.t === "open_failed" && event.reason === "session" && open.sessionFile) {
        log("conversation_lost", { run: run.id });
        prompt = this.#startAgain(run);
        this.#send(child, Object.assign(open, { sessionFile: null }));
        return;
      }
      this.#heard(live, event, () => this.#send(child, { t: "go", prompt }));
      this.#core.bus.emit("run", run.id, event);
    });
    live.done = new Promise((done) => {
      child.on("error", (error) => {
        live.stop ??= { status: "failed", reason: `Pi could not start: ${message(error)}` };
        if (child.pid === undefined) child.emit("close", null);
      });
      child.on("close", (code) => {
        clearTimeout(timer);
        this.#ended(live, code, complaint);
        done();
      });
    });
  }

  /** For a conversation that is gone: the original request and everything that is on record. */
  #startAgain(run: RunRow): string {
    const { db } = this.#core;
    const first = db.get<RunRow>("SELECT * FROM runs WHERE conversation_id=? ORDER BY queued_at, rowid", run.conversation_id)!;
    const cards = db.all<CardRow>("SELECT c.* FROM cards c JOIN runs r ON r.id=c.run_id WHERE r.conversation_id=? AND c.id IS NOT ? ORDER BY c.created_at", run.conversation_id, run.card_id);
    const history = cards.map((card) => outcomes(db.all<ItemRow>("SELECT * FROM items WHERE card_id=? ORDER BY position", card.id)) + (card.note ? `\nThe owner's words: "${card.note}"` : ""));
    const direct = db.all<ItemRow>("SELECT i.* FROM items i JOIN runs r ON r.id=i.run_id WHERE r.conversation_id=? AND i.card_id IS NULL ORDER BY i.created_at", run.conversation_id);
    if (direct.length) history.push(outcomes(direct));
    return first.prompt === run.prompt && history.length === 0 ? run.prompt : startAgain(first.prompt, history.join("\n"), run.prompt);
  }

  // ---- Listening ----

  #heard(live: Live, event: FromPi, go: () => void): void {
    const { db, log, now, config } = this.#core;
    const { run } = live;
    switch (event.t) {
      case "opened": {
        const allowed = new Set([...live.tools, ...(live.role.actions.length ? [PROPOSE] : [])]);
        const extra = [...event.active, ...event.callable].find((name) => !allowed.has(name));
        if (extra) return this.#stop(live, "failed", `Pi was offered a tool it may not have: ${extra}. Nothing was sent to the model.`);
        if (event.sessionFile) db.update("conversations", run.conversation_id, { session_file: event.sessionFile });
        return go();
      }
      case "open_failed":
        return this.#stop(live, "failed", event.error);
      case "message": {
        live.lastStop = event.stop;
        if (event.text) live.text = event.text;
        db.tx(() => {
          db.insert("spending", { run_id: run.id, day: dayOf(now(), config.timeZone), route: event.route, cost: event.cost, at: now() });
          db.run("UPDATE runs SET cost=cost+?, cost_unknown=max(cost_unknown,?), route=?, host=? WHERE id=?", event.cost ?? 0, event.cost === null && !event.error ? 1 : 0, event.route, event.host, run.id);
        });
        const free = this.#core.models.routes(run.work).some((route) => route.free && routeName(route) === event.route);
        if (!free && this.spentToday() >= config.dailyCapUsd) this.#stop(live, "capped", `Today's spending limit of $${config.dailyCapUsd} was reached.`);
        return;
      }
      case "route":
        return log("backup_route", { run: run.id, to: event.to });
      case "tool_end":
        // Pi checks arguments against the schema first, and answers a bad call without us.
        if (event.failed && event.name === PROPOSE && !live.heard.has(event.id)) this.#misfit(live);
        return;
      case "turn": {
        if (live.stop) return;
        const { turns } = db.get<RunRow>("UPDATE runs SET turns=turns+1 WHERE id=? RETURNING *", run.id)!;
        if (turns >= run.turn_limit && live.lastStop === "toolUse") this.#stop(live, "turn_limit", `It reached its limit of ${run.turn_limit} turns.`);
        return;
      }
      case "end":
        live.end = event;
    }
  }

  /** One answer that doesn't fit may be corrected. Two in a row end the run. */
  #misfit(live: Live): void {
    this.#core.db.run("UPDATE runs SET retries=retries+1 WHERE id=?", live.run.id);
    if (++live.misfits >= 2) this.#stop(live, "failed", "Pi's answer didn't fit twice in a row, so nothing was done.");
  }

  #stop(live: Live, status: RunStatus, reason: string): void {
    if (live.stop || live.end) return;
    live.stop = { status, reason };
    live.abort.abort();
    this.#send(live.child, { t: "abort" });
    setTimeout(() => live.child.kill("SIGKILL"), 2000).unref();
  }
  #send(child: ChildProcess, line: ToPi): void {
    child.stdin!.write(`${JSON.stringify(line)}\n`);
  }

  #ended(live: Live, code: number | null, complaint: string): void {
    const { db, now, log, bus } = this.#core;
    const { run } = live;
    live.abort.abort();
    this.#live.delete(run.id);
    // When the service itself is stopping, the next start sorts these out.
    if (this.#closed) return;
    const [status, reason]: [RunStatus, string | null] = live.stop
      ? [live.stop.status, live.stop.reason]
      : live.end?.outcome === "done" ? ["done", null]
      : live.end?.outcome === "asked" ? ["waiting", null]
      : live.end?.outcome === "aborted" ? ["stopped", "It was stopped."]
      : ["failed", live.end?.error ?? `Pi stopped without an answer (code ${code}). ${complaint.split("\n").find((l) => /Error/.test(l)) ?? ""}`.trim()];
    let card: string | undefined;
    db.tx(() => {
      card = this.approvals.publish(run.id);
      db.update("runs", run.id, { status: card ? "waiting" : status, reason: card ? null : reason, result: live.text || null, ended_at: now(), pid: null });
    });
    log("run_end", { run: run.id, status: card ? "waiting" : status, code });
    bus.emit("change", { kind: "run", id: run.id });
    if (card) bus.emit("change", { kind: "card", id: card });
    this.pump();
  }

  // ---- What a Pi process may ask for ----

  /** Finds the run a key belongs to. The key dies with the run. */
  byKey(key: string): string | undefined {
    for (const live of this.#live.values()) if (live.key === key && !live.stop && !live.end) return live.run.id;
    return undefined;
  }
  /** Only tests need to hold a run's key outside its process. */
  keyForTest(runId: string): string {
    return this.#live.get(runId)!.key;
  }
  async propose(runId: string, callId: string, args: unknown): Promise<ToolAnswer> {
    const live = this.#live.get(runId)!;
    live.heard.add(callId);
    const { misfit, ...answer } = await this.approvals.propose(live.run, live.role, callId, args);
    if (misfit) this.#misfit(live);
    else live.misfits = 0;
    return answer;
  }
  async read(runId: string, name: string, args: unknown): Promise<ToolAnswer> {
    const live = this.#live.get(runId)!;
    const tool = live.tools.has(name) ? this.#core.tools.get(name) : undefined;
    if (!tool) throw new ServiceError(403, "no_tool", "This run doesn't have that tool.");
    const parsed = tool.schema.safeParse(args);
    if (!parsed.success) return { text: `That doesn't fit: ${parsed.error.issues[0]!.message}`, failed: true };
    try {
      return { text: await tool.run(parsed.data, { runId, role: live.role.name, signal: live.abort.signal }) };
    } catch (error) {
      return { text: message(error), failed: true };
    }
  }

  // ---- Restart ----

  recover(): void {
    const { db, now, log } = this.#core;
    for (const run of db.all<RunRow>("SELECT * FROM runs WHERE status='running'")) {
      if (run.pid && run.pid_started && startedAt(run.pid) === run.pid_started) {
        try {
          process.kill(run.pid, "SIGKILL");
        } catch {}
      }
      db.tx(() => {
        const card = this.approvals.publish(run.id);
        db.update("runs", run.id, { status: card ? "waiting" : "interrupted", reason: card ? null : "The service stopped while it was running.", ended_at: now(), pid: null });
        const job = run.job_id ? db.get<JobRow>("SELECT * FROM jobs WHERE id=? AND deleted_at IS NULL", run.job_id) : undefined;
        if (!card && job?.repeatable && run.kind === "job" && !db.get("SELECT 1 FROM runs WHERE replaces=?", run.id))
          this.add({ kind: "job", role: run.role, work: run.work, prompt: run.prompt, jobId: job.id, floor: run.floor, minutes: run.minutes, turns: run.turn_limit, replaces: run.id });
      });
      log("run_interrupted", { run: run.id });
    }
  }

  async close(): Promise<void> {
    this.#closed = true;
    const live = [...this.#live.values()];
    for (const l of live) l.child.kill("SIGKILL");
    await Promise.all(live.map((l) => l.done));
  }

  // ---- Reading ----

  view(id: string): RunView {
    const run = this.#run(id);
    return {
      id: run.id, job: run.job_id, conversation: run.conversation_id, kind: run.kind, role: run.role, work: run.work, status: run.status, reason: run.reason, result: run.result,
      queuedAt: run.queued_at, startedAt: run.started_at, endedAt: run.ended_at, model: run.route, host: run.host, cost: run.cost, costUnknown: run.cost_unknown === 1,
      turns: run.turns, retries: run.retries, card: this.#core.db.get<{ id: string }>("SELECT id FROM cards WHERE run_id=? AND status!='collecting'", id)?.id ?? null,
      canContinue: CAN_CONTINUE.includes(run.status) && !this.#core.db.get("SELECT 1 FROM runs WHERE continues=?", id),
    };
  }
  list(filter: { job?: string | undefined; limit?: number } = {}): RunView[] {
    const rows = filter.job
      ? this.#core.db.all<{ id: string }>("SELECT id FROM runs WHERE job_id=? ORDER BY queued_at DESC, rowid DESC LIMIT ?", filter.job, filter.limit ?? 50)
      : this.#core.db.all<{ id: string }>("SELECT id FROM runs ORDER BY queued_at DESC, rowid DESC LIMIT ?", filter.limit ?? 50);
    return rows.map((row) => this.view(row.id));
  }
  #run(id: string): RunRow {
    const run = this.#core.db.get<RunRow>("SELECT * FROM runs WHERE id=?", id);
    if (!run) throw new ServiceError(404, "no_run", "There is no such run.");
    return run;
  }
}

/** When a process started, or null when it is gone. Tells a leftover process from a reused number. */
function startedAt(pid: number): string | null {
  try {
    return execFileSync("/bin/ps", ["-o", "lstart=", "-p", String(pid)], { encoding: "utf8", stdio: ["ignore", "pipe", "ignore"] }).trim() || null;
  } catch {
    return null;
  }
}
