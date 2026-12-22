// Puts the parts together, and starts and stops them in the right order.
import { mkdirSync } from "node:fs";
import { join } from "node:path";
import type { FastifyInstance } from "fastify";
import { Actions, type Action } from "./actions/types.ts";
import { listAdd, outboxAppend } from "./actions/files.ts";
import { buildApi } from "./api.ts";
import { Approvals } from "./approvals.ts";
import type { Config, Keys } from "./config.ts";
import { type Core, newBus, type ProofCheck } from "./core.ts";
import { Db } from "./db.ts";
import { Jobs } from "./jobs.ts";
import { createLog, type Log } from "./log.ts";
import { Models } from "./models.ts";
import { type Role, Roles } from "./roles.ts";
import { ROLES } from "./roster.ts";
import { Runs } from "./runs.ts";
import { type Tool, Tools } from "./tools/types.ts";
import { readPage } from "./tools/web.ts";

export type Options = {
  config: Config;
  keys?: Keys;
  log?: Log;
  now?: () => number;
  roles?: Role[];
  actions?: Action[];
  tools?: Tool[];
  checkProof?: ProofCheck;
  processFile?: string;
  tickMs?: number;
};

export class Service {
  readonly core: Core;
  readonly runs: Runs;
  readonly approvals: Approvals;
  readonly jobs: Jobs;
  readonly api: FastifyInstance;
  readonly #tickMs: number;
  #timer: NodeJS.Timeout | undefined;
  url = "";

  constructor(options: Options) {
    const { config } = options;
    for (const dir of [config.dataDir, config.agentDir, join(config.dataDir, "sessions")]) mkdirSync(dir, { recursive: true, mode: 0o700 });
    this.core = {
      config, keys: options.keys ?? {}, models: new Models(config.models), actions: new Actions(options.actions ?? [outboxAppend, listAdd]), tools: new Tools(options.tools ?? [readPage]),
      roles: new Roles(options.roles ?? ROLES), log: options.log ?? createLog(), bus: newBus(), now: options.now ?? Date.now, checkProof: options.checkProof ?? (() => false),
      db: new Db(join(config.dataDir, "launcher.db")),
    };
    this.core.bus.setMaxListeners(0);
    this.runs = new Runs(this.core, options.processFile);
    this.approvals = new Approvals(this.core, ({ from, cardId, prompt }) => this.runs.followUp(from, cardId, prompt));
    this.runs.approvals = this.approvals;
    this.jobs = new Jobs(this.core, this.runs);
    this.api = buildApi(this);
    this.#tickMs = options.tickMs ?? 30_000;
  }

  async start(): Promise<this> {
    this.runs.recover();
    this.approvals.recover();
    this.url = await this.api.listen({ host: "127.0.0.1", port: this.core.config.port });
    this.runs.url = this.url;
    this.core.log("started", { port: Number(new URL(this.url).port) });
    this.tick();
    this.#timer = setInterval(() => this.tick(), this.#tickMs);
    return this;
  }

  tick(): void {
    this.core.db.run("DELETE FROM requests WHERE at<?", this.core.now() - 2 * 86_400_000);
    this.approvals.expireOld();
    this.jobs.tick();
    this.runs.pump();
  }

  async stop(): Promise<void> {
    clearInterval(this.#timer);
    await this.runs.close();
    await this.approvals.close();
    await this.api.close();
    this.core.db.close();
    this.core.log("stopped");
  }
}
