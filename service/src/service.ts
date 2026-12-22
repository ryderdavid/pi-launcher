// Puts the parts together, and starts and stops them in the right order.
import { mkdirSync } from "node:fs";
import { join } from "node:path";
import type { FastifyInstance } from "fastify";
import { Actions, type Action } from "./actions/types.ts";
import { listAdd, outboxAppend } from "./actions/files.ts";
import { jobCreate } from "./actions/jobs.ts";
import { buildApi } from "./api.ts";
import { showBlocks } from "./chat/blocks.ts";
import { Chats } from "./chat/chats.ts";
import { Approvals } from "./approvals.ts";
import type { Config, Keys } from "./config.ts";
import { type Core, newBus, type ProofCheck } from "./core.ts";
import { Db } from "./db.ts";
import { Jobs } from "./jobs.ts";
import { createLog, type Log } from "./log.ts";
import { Models } from "./models.ts";
import { showWhy } from "./evidence.ts";
import { Feed } from "./feed.ts";
import { Phones } from "./phones.ts";
import { firebaseSender, Push, type Sender } from "./push.ts";
import { type Role, Roles } from "./roles.ts";
import { NEED_FASTMAIL, NEED_SEARCH, ROLES } from "./roster.ts";
import { Brief } from "./brief.ts";
import { calendarActions } from "./actions/calendar.ts";
import { mailActions } from "./actions/mail.ts";
import { Reading, type Web } from "./reading.ts";
import { Fastmail } from "./sources/fastmail.ts";
import { Mcp } from "./sources/mcp.ts";
import { Vault } from "./sources/vault.ts";
import { mailTools } from "./tools/mail.ts";
import { Runs } from "./runs.ts";
import { type Tool, Tools } from "./tools/types.ts";
import { showOnNow } from "./tools/now.ts";
import { readPage, searchWeb } from "./tools/web.ts";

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
  /** Sends pushes. Tests use a fake; without one, Firebase is used when config names its file. */
  push?: Sender;
  pushWaits?: number[];
  /** True while nothing outside this Mac may be changed. */
  handsOff?: () => boolean;
  /** Fetches articles and their pictures. Tests use their own. */
  web?: Web;
};

export class Service {
  readonly core: Core;
  readonly runs: Runs;
  readonly approvals: Approvals;
  readonly jobs: Jobs;
  readonly phones: Phones;
  readonly feed: Feed;
  readonly chats: Chats;
  readonly brief: Brief;
  readonly reading: Reading;
  readonly handsOff: () => boolean;
  readonly api: FastifyInstance;
  readonly #tickMs: number;
  #tidied = 0;
  #timer: NodeJS.Timeout | undefined;
  #stopped: Promise<void> | undefined;
  url = "";

  constructor(options: Options) {
    const { config } = options;
    for (const dir of [config.dataDir, config.agentDir, join(config.dataDir, "sessions")]) mkdirSync(dir, { recursive: true, mode: 0o700 });
    const now = options.now ?? Date.now;
    this.handsOff = options.handsOff ?? (() => false);
    const { fastmail: mailKey } = options.keys ?? {};
    const fastmail = new Fastmail(mailKey ? new Mcp("Fastmail", config.fastmailUrl, mailKey, this.handsOff) : undefined, config.timeZone);
    const searchKey = options.keys?.openrouter;
    const search = config.search && searchKey ? [searchWeb(config.search.url, searchKey, config.search.model)] : [];
    const here = (name: string) => (fastmail.connected || !NEED_FASTMAIL.includes(name)) && (search.length > 0 || !NEED_SEARCH.includes(name));
    const roles = (options.roles ?? ROLES).map((role) => ({ ...role, tools: role.tools.filter(here), actions: role.actions.filter(here) }));
    this.core = {
      config, keys: options.keys ?? {}, models: new Models(config.models), actions: new Actions([...(options.actions ?? [outboxAppend, listAdd]), ...mailActions(fastmail), ...calendarActions(fastmail, config.timeZone), jobCreate(() => this.jobs, config.timeZone, roles.map((role) => role.name))]), tools: new Tools([...(options.tools ?? [readPage]), ...search, ...mailTools(fastmail, now, config.timeZone), showOnNow((role, news) => this.feed.tell(role, news)), showBlocks((run, blocks) => this.chats.show(run, blocks), (block) => this.brief.fill(block)), showWhy(() => this.runs.evidence, () => this.core, (run, why) => this.chats.why(run, why))]),
      roles: new Roles(roles), log: options.log ?? createLog(), bus: newBus(), now, checkProof: options.checkProof ?? ((proof, about) => this.phones.checkProof(proof, about)),
      db: new Db(join(config.dataDir, "launcher.db")),
    };
    this.core.bus.setMaxListeners(0);
    // A role with a name that doesn't exist would only show up when someone speaks to it.
    for (const role of this.core.roles.all()) {
      const missing = [...role.tools.filter((name) => !this.core.tools.get(name)), ...role.actions.filter((name) => !this.core.actions.get(name))];
      if (missing.length) throw new Error(`Role ${role.name} names something that doesn't exist: ${missing.join(", ")}.`);
    }
    this.runs = new Runs(this.core, options.processFile);
    this.approvals = new Approvals(this.core, ({ from, cardId, prompt }) => this.runs.followUp(from, cardId, prompt));
    this.runs.approvals = this.approvals;
    this.jobs = new Jobs(this.core, this.runs);
    this.phones = new Phones(this.core);
    this.chats = new Chats(this.core, this.runs);
    this.runs.found = (run, source) => this.chats.found(run, source.n);
    this.feed = new Feed(this.core, this.approvals, this.runs, (chat) => this.chats.watched(chat));
    this.brief = new Brief(this.core, this.jobs, this.runs, this.approvals, fastmail);
    this.reading = new Reading(this.core, config.vault ? new Vault(config.vault, this.handsOff) : undefined, options.web);
    this.chats.watchedChanged = (chat) => this.feed.watchedChanged(chat);
    const push = new Push(this.core, this.phones, options.push ?? (config.firebaseFile ? firebaseSender(config.firebaseFile) : undefined), options.pushWaits);
    this.feed.wake = (subject, loud) => push.wake(subject, loud);
    this.api = buildApi(this);
    this.#tickMs = options.tickMs ?? 30_000;
  }

  async start(): Promise<this> {
    this.runs.recover();
    this.approvals.recover();
    this.chats.recover();
    this.feed.recover();
    this.brief.setUp();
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
    this.approvals.due();
    this.jobs.tick();
    this.runs.pump();
    this.feed.tick();
    this.reading.tick();
    if (this.core.now() - this.#tidied > 3_600_000) {
      this.#tidied = this.core.now();
      this.runs.tidy();
    }
  }

  /** Safe to call twice. */
  stop(): Promise<void> {
    return (this.#stopped ??= this.#stop());
  }
  async #stop(): Promise<void> {
    clearInterval(this.#timer);
    await this.runs.close();
    await this.reading.close();
    await this.approvals.close();
    this.chats.close();
    this.feed.close();
    await this.api.close();
    this.core.db.close();
    this.core.log("stopped");
  }
}
