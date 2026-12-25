// Puts the parts together, and starts and stops them in the right order.
import { mkdirSync } from "node:fs";
import { join } from "node:path";
import type { FastifyInstance } from "fastify";
import { Actions, type Action } from "./actions/types.ts";
import { listAdd, outboxAppend } from "./actions/files.ts";
import { Access, assertAllListed } from "./access.ts";
import { jobChange, jobCreate, seeJobs } from "./actions/jobs.ts";
import { Changes, type Moved } from "./changes.ts";
import { Engine, Health, type Line, nameOfKey } from "./engine.ts";
import { DRAFT, Grow } from "./grow.ts";
import { changeSettings, settings } from "./settings.ts";
import { Skills } from "./skills.ts";
import { MailWatch } from "./watch.ts";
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
import { DialogWatch, type Dialogs } from "./dialogs.ts";
import { firebaseSender, Push, type Sender } from "./push.ts";
import { adviceWithout, type Role, Roles } from "./roles.ts";
import { NEED_FASTMAIL, NEED_HOUSE, NEED_SEARCH, NEED_SERVERS, ROLES } from "./roster.ts";
import { Brief } from "./brief.ts";
import { calendarActions } from "./actions/calendar.ts";
import { mailActions } from "./actions/mail.ts";
import { Reading, type Web } from "./reading.ts";
import { Fastmail } from "./sources/fastmail.ts";
import { House } from "./sources/house.ts";
import { Mcp } from "./sources/mcp.ts";
import { Apis } from "./apis.ts";
import { Connected } from "./connected.ts";
import { Connections } from "./connections.ts";
import { route } from "./chat/routing.ts";
import { Checks } from "./checks.ts";
import { Readings } from "./readings.ts";
import { feedTool, Scripts } from "./scripts.ts";
import { TILE_HELP, Tiles, TRY_TILE } from "./tiles.ts";
import { Widgets } from "./widgets.ts";
import { Evenings } from "./evening.ts";
import { houseAction } from "./actions/house.ts";
import { houseTools } from "./tools/house.ts";
import { Local } from "./local.ts";
import { ServiceError } from "./util.ts";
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
  /** The longest a script may take. */
  scriptMs?: number;
  /** How long to wait for a phone to try a draft of a tile. */
  checkMs?: number;
  /** Sends pushes. Tests use a fake; without one, Firebase is used when config names its file. */
  push?: Sender;
  pushWaits?: number[];
  /** True while nothing outside this Mac may be changed. */
  handsOff?: () => boolean;
  /** Which permission dialogs wait on this Mac. Without it nobody looks. */
  dialogs?: Dialogs;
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
  readonly house: House;
  readonly evenings: Evenings;
  readonly connected: Connected;
  readonly widgets: Widgets;
  /** What feeds tiles from this Mac. */
  readonly scripts: Scripts;
  /** Drafts of tiles that a phone tries. */
  readonly checks: Checks;
  /** The owner's tiles, and those being made. */
  readonly tiles: Tiles;
  readonly changes: Changes;
  readonly connections: Connections;
  /** What tiles read from connections. */
  readonly readings: Readings;
  readonly access: Access;
  readonly skills: Skills;
  readonly grow: Grow;
  readonly engine: Engine;
  readonly #mails: MailWatch;
  readonly #dialogs: DialogWatch | undefined;
  readonly #health: Health;
  readonly #zone: string;
  readonly handsOff: () => boolean;
  readonly api: FastifyInstance;
  readonly #tickMs: number;
  #tidied = 0;
  #timer: NodeJS.Timeout | undefined;
  #stopped: Promise<void> | undefined;
  url = "";

  constructor(options: Options) {
    // The time zone follows the phone, so this one is our own copy.
    const config: Config = { ...options.config };
    this.#zone = config.timeZone;
    for (const dir of [config.dataDir, config.agentDir, join(config.dataDir, "sessions")]) mkdirSync(dir, { recursive: true, mode: 0o700 });
    const now = options.now ?? Date.now;
    this.handsOff = options.handsOff ?? (() => false);
    const { fastmail: mailKey } = options.keys ?? {};
    const health = (this.#health = new Health(() => this.core));
    const mailMcp = mailKey ? new Mcp("Fastmail", config.fastmailUrl, mailKey, this.handsOff, undefined, health.on("mail")) : undefined;
    const fastmail = new Fastmail(mailMcp, config);
    const searchKey = options.keys?.openrouter;
    const search = config.search && searchKey ? [searchWeb(config.search.url, searchKey, config.search.model)] : [];
    const { homeAssistant, localModels } = config;
    this.house = new House(homeAssistant?.url, options.keys?.homeassistant, this.handsOff, undefined, health.on("house"));
    this.connections = new Connections({ core: () => this.core, changes: () => this.changes, handsOff: this.handsOff, report: (id) => health.on(id) });
    this.connected = new Connected(() => this.core, this.connections);
    const apis = new Apis(this.connections, this.handsOff, (id) => health.on(id));
    this.skills = new Skills(() => this.core, () => this.changes, () => this.jobs, () => this.runs);
    const here = (name: string) => (this.house.connected || !NEED_HOUSE.includes(name)) && (!NEED_SERVERS.includes(name) || this.connections.any) && (fastmail.connected || !NEED_FASTMAIL.includes(name)) && (search.length > 0 || !NEED_SEARCH.includes(name));
    // Connections come and go, so Access takes those away each time instead.
    const always = (name: string) => NEED_SERVERS.includes(name) || here(name);
    const missing = [...NEED_HOUSE, ...NEED_FASTMAIL, ...NEED_SEARCH].filter((name) => !here(name));
    const roles = (options.roles ?? ROLES).map((role) => ({ ...role, tools: role.tools.filter(always), actions: role.actions.filter(always), about: adviceWithout(role.about, missing) }));
    this.core = {
      config, keys: options.keys ?? {}, models: new Models(config.models, localModels?.work), local: localModels ? new Local(localModels) : undefined, actions: new Actions([...(options.actions ?? [outboxAppend, listAdd]), ...mailActions(fastmail), ...calendarActions(fastmail, config), houseAction(this.house, { lights: homeAssistant?.lights ?? [], heat: homeAssistant?.heat }), this.connected.action(), apis.action(), jobCreate(() => this.jobs, config, roles.map((role) => role.name)), jobChange(() => this.jobs, () => this.changes, config)]), tools: new Tools([...(options.tools ?? [readPage]), ...search, ...mailTools(fastmail, now, config), ...houseTools(this.house), ...this.connected.tools(), apis.tool(), feedTool(() => this.scripts), seeJobs(() => this.jobs), this.skills.tool(), { ...DRAFT, run: (args, context) => this.grow.tool().run(args, context) }, ...[TRY_TILE, TILE_HELP].map((made, i) => ({ ...made, run: (args: any, context: any) => this.tiles.tools()[i]!.run(args, context) }) as Tool), showOnNow((role, news) => this.feed.tell(role, news)), showBlocks((run, blocks) => this.chats.show(run, blocks), (block) => this.brief.fill(block)), showWhy(() => this.runs.evidence, () => this.core, (run, why) => this.chats.why(run, why))]),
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
    this.approvals.seen = this.runs.seen;
    this.approvals.stopping = this.runs.stopping;
    this.changes = new Changes(this.core);
    this.jobs = new Jobs(this.core, this.runs, this.changes);
    this.jobs.canStart = (schedule) => (schedule.kind === "mail" && !fastmail.connected ? "Mail isn't connected on your Mac, so a mail can't start this." : schedule.kind === "sun" && !settings(this.core).home ? "Pi doesn't know where home is, so it can't tell sunset. Connect Home Assistant on your Mac first." : undefined);
    this.access = new Access(this.core, this.changes, this.connected, this.skills, here, this.connections, apis, () => this.scripts);
    if (!options.actions) assertAllListed(this.core.actions);
    this.core.roles.now = (role) => this.access.role(role);
    this.core.models.backup = () => settings(this.core).backup;
    this.changes.moved = (tables, rows) => this.#moved(tables, rows);
    this.#mails = new MailWatch(this.core, this.jobs, fastmail);
    this.core.config.timeZone = settings(this.core).timeZone ?? this.#zone;
    this.widgets = new Widgets(this.core, this.jobs, this.runs);
    this.scripts = new Scripts(this.core, options.scriptMs);
    this.scripts.may = (role, name) => this.access.mayFeed(role, name);
    this.readings = new Readings({ core: this.core, connections: this.connections, connected: this.connected, reads: (api) => this.access.reads(api) });
    this.checks = new Checks(this.core, options.checkMs);
    this.tiles = new Tiles({ core: this.core, runs: this.runs, changes: this.changes, checks: this.checks, scripts: this.scripts, house: this.house, readings: this.readings });
    this.widgets.route = (question) => route(question, (name) => this.awake(name));
    this.grow = new Grow({ core: this.core, access: this.access, changes: this.changes, jobs: this.jobs, runs: this.runs, skills: this.skills, widgets: this.widgets });
    this.runs.usesOfTrial = (run) => this.grow.usesOfTrial(run);
    this.runs.report = (provider) => (problem) => health.on(`model:${provider}`)(problem === null ? null : problem === "key" ? `${nameOfKey(provider)} no longer accepts the key on the Mac.` : `${nameOfKey(provider)} didn't answer the last time.`, problem === "key");
    const lines = (): Line[] => [
      ...(mailMcp ? [{ id: "mail", title: "Mail and calendar", key: "fastmail", page: "https://app.fastmail.com/settings/security", check: () => mailMcp.tools() }] : []),
      ...(this.house.connected ? [{ id: "house", title: "Home Assistant", key: "homeassistant", page: homeAssistant!.phoneUrl ? `${homeAssistant!.phoneUrl.replace(/\/$/, "")}/profile/security` : null, check: () => this.house.states() }] : []),
      ...this.connections.list().map(({ id, name, kind }) => ({ id, title: name, key: this.connections.row(name).key, page: null, check: () => (kind === "mcp" ? this.connected.look(name) : this.connections.check(name)) })),
    ];
    this.engine = new Engine({ core: this.core, runs: this.runs, changes: this.changes, health, lines, ofKey: (key) => this.connections.ofKey(key), handsOff: this.handsOff });
    this.access.problem = (service) => this.engine.problem(service === "calendar" ? "mail" : service);
    this.evenings = new Evenings(this.core, this.house, this.jobs);
    this.phones = new Phones(this.core);
    this.chats = new Chats(this.core, this.runs);
    this.chats.awake = (name) => this.awake(name);
    this.runs.found = (run, source) => this.chats.found(run, source.n);
    this.feed = new Feed(this.core, this.approvals, this.runs, (chat) => this.chats.watched(chat));
    this.#dialogs = options.dialogs && new DialogWatch(this.core, this.feed, options.dialogs);
    this.brief = new Brief(this.core, this.jobs, this.runs, this.approvals, fastmail);
    this.reading = new Reading(this.core, config.vault ? new Vault(config.vault, this.handsOff) : undefined, options.web);
    this.chats.watchedChanged = (chat) => this.feed.watchedChanged(chat);
    const push = new Push(this.core, this.phones, options.push ?? (config.firebaseFile ? firebaseSender(config.firebaseFile) : undefined), options.pushWaits);
    this.feed.wake = (subject, loud) => push.wake(subject, loud);
    this.checks.nudge = (phone) => push.nudge(phone);
    this.api = buildApi(this);
    this.#tickMs = options.tickMs ?? 30_000;
  }

  /** A role that Pi may pick by itself. One that is switched off still answers when the owner asks it by name. */
  awake(name: string): Role | undefined {
    return settings(this.core).rolesOff.includes(name) ? undefined : this.core.roles.get(name);
  }
  /** What follows from a change, or from taking one back. */
  #moved(tables: Set<string>, rows: Moved[]): void {
    const jobs = rows.filter((r) => r.table === "jobs").map((r) => r.row.id as string);
    if (jobs.length) {
      // Other changes leave its rhythm alone.
      this.jobs.retime(rows.filter((r) => r.table === "jobs" && r.columns.some((c) => ["schedule", "enabled", "deleted_at"].includes(c))).map((r) => r.row.id as string));
      for (const id of jobs) this.core.bus.emit("change", { kind: "job", id });
    }
    if (tables.has("tiles")) this.tiles.settle();
    if (["access", "levels", "skills", "connected_tools", "connections", "meta"].some((table) => tables.has(table))) this.runs.renew();
    if (tables.has("meta")) queueMicrotask(() => this.runs.pump());
  }
  /** Times of day are meant where the phone is. */
  setZone(timeZone: string): void {
    if (this.core.config.timeZone === timeZone) return;
    this.core.config.timeZone = changeSettings(this.core, { timeZone }).timeZone ?? this.#zone;
    this.jobs.retime();
  }
  /** Where home is, for sunset. It hardly ever changes. */
  async #findHome(): Promise<void> {
    if (!this.house.connected) return;
    const zone = (await this.house.state("zone.home").catch(() => undefined))?.attributes;
    if (this.#stopped) return;
    if (typeof zone?.latitude !== "number" || typeof zone.longitude !== "number") return;
    const [lat, lon] = [Math.round(zone.latitude * 100) / 100, Math.round(zone.longitude * 100) / 100];
    const { home } = settings(this.core);
    if (home?.lat === lat && home.lon === lon) return;
    changeSettings(this.core, { home: { lat, lon } });
    this.jobs.retime();
  }

  /** What a phone needs to reach the house by itself, so lights and locks work with this Mac off. */
  houseAccess(): { url: string; key: string; lookOnly: boolean; lights: string[]; plan: object[] } {
    const { homeAssistant } = this.core.config;
    const key = this.core.keys.homeassistant_phone ?? this.core.keys.homeassistant;
    if (!homeAssistant?.phoneUrl || !key) throw new ServiceError(404, "no_house", "Home Assistant isn't connected on the Mac.");
    return { url: homeAssistant.phoneUrl.replace(/\/$/, ""), key, lookOnly: this.handsOff(), lights: homeAssistant.lights, plan: homeAssistant.plan };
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
    this.skills.sync();
    void this.#findHome();
    this.tiles.recover();
    this.tick();
    this.#timer = setInterval(() => this.tick(), this.#tickMs);
    return this;
  }

  tick(): void {
    this.core.db.run("DELETE FROM requests WHERE at<?", this.core.now() - 2 * 86_400_000);
    this.approvals.expireOld();
    this.approvals.due();
    this.jobs.tick();
    this.#mails.tick();
    this.#dialogs?.tick();
    this.runs.pump();
    this.feed.tick();
    this.reading.tick();
    this.connected.tick();
    this.connections.tick();
    if (this.core.now() - this.#tidied > 3_600_000) {
      this.#tidied = this.core.now();
      this.runs.tidy();
      this.skills.sync();
      void this.#findHome();
      this.core.db.run("DELETE FROM changes WHERE at<?", this.core.now() - 30 * 86_400_000);
    }
  }

  /** Safe to call twice. */
  stop(): Promise<void> {
    return (this.#stopped ??= this.#stop());
  }
  async #stop(): Promise<void> {
    clearInterval(this.#timer);
    await this.runs.close();
    await this.scripts.close();
    await this.reading.close();
    await this.#mails.close();
    await this.#dialogs?.close();
    await this.approvals.close();
    this.chats.close();
    this.feed.close();
    await this.api.close();
    this.#health.closed = true;
    this.core.db.close();
    this.core.log("stopped");
  }
}
