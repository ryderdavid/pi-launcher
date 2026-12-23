// A whole service in a temporary folder, with real Pi processes and the scripted model.
import { existsSync, readFileSync } from "node:fs";
import { join } from "node:path";
import type { CardView, ItemView } from "../src/approvals.ts";
import { type ConfigInput, parseConfig } from "../src/config.ts";
import { createLog } from "../src/log.ts";
import type { ModelsConfig } from "../src/models.ts";
import type { RunView } from "../src/runs.ts";
import { type Options, Service } from "../src/service.ts";
import { ModelServer, type Reply } from "./model-server.ts";
import { createSandbox, type Sandbox } from "./sandbox.ts";

export const TOKEN = "test-token-test-token-test-token-0001";
export const HOUR = 3_600_000;

export function modelsFor(url: string): ModelsConfig {
  const router = (id: string) => ({ provider: "openrouter", id, api: "openai-completions" as const, baseUrl: url, key: "openrouter", cost: { input: 1, output: 2, cacheRead: 0, cacheWrite: 0 }, routing: { require_parameters: true }, free: false, contextWindow: 100_000, maxTokens: 1000, reasoning: false, input: ["text" as const, "image" as const] });
  const { routing: _, ...plain } = router("claude-sonnet-5-6");
  const direct = { ...plain, provider: "anthropic", api: "anthropic-messages" as const, key: "anthropic" };
  return {
    definitions: [router("google/gemini-helium"), router("google/gemini-4-neon"), router("anthropic/claude-haiku-5.5"), router("anthropic/claude-sonnet-5.6"), direct],
    work: {
      quick: ["openrouter:google/gemini-helium"], desk: ["anthropic:claude-sonnet-5-6", "openrouter:anthropic/claude-sonnet-5.6"], research: ["openrouter:google/gemini-4-neon"],
      checks: ["openrouter:anthropic/claude-haiku-5.5"], house: ["openrouter:anthropic/claude-haiku-5.5"],
    },
    thinking: {},
  };
}

export class World {
  readonly sandbox: Sandbox;
  readonly model: ModelServer;
  readonly log: string[] = [];
  service!: Service;
  offset = 0;
  readonly now = (): number => Date.now() + this.offset;
  #options: Partial<Options> = {};
  #config: Partial<ConfigInput> = {};

  constructor(sandbox: Sandbox, model: ModelServer) {
    this.sandbox = sandbox;
    this.model = model;
  }
  static async create(config: Partial<ConfigInput> = {}, options: Partial<Options> = {}): Promise<World> {
    const world = new World(createSandbox(), await new ModelServer().start());
    await world.start(config, options);
    return world;
  }
  async start(config: Partial<ConfigInput> = this.#config, options: Partial<Options> = this.#options): Promise<void> {
    this.#config = config;
    this.#options = options;
    const parsed = parseConfig({ port: 0, token: TOKEN, dataDir: this.sandbox.data, agentDir: this.sandbox.agent, timeZone: "Europe/London", models: modelsFor(this.model.url), search: null, ...config });
    this.service = await new Service({ config: parsed, keys: { openrouter: "k1", anthropic: "k2" }, now: this.now, log: createLog((line) => this.log.push(line)), tickMs: 1e6, ...options }).start();
  }
  async restart(config = this.#config, options = this.#options): Promise<void> {
    await this.service.stop();
    await this.start(config, options);
  }
  async close(): Promise<void> {
    await this.service.stop();
    await this.model.stop();
    this.sandbox.cleanup();
  }
  /** Moves the clock and looks at what is due. */
  pass(ms: number): void {
    this.offset += ms;
    this.service.tick();
  }

  async raw(method: string, path: string, body?: unknown, token: string | null = TOKEN): Promise<{ status: number; body: any }> {
    const response = await fetch(this.service.url + path, {
      method, headers: { ...(token ? { authorization: `Bearer ${token}` } : {}), ...(body === undefined ? {} : { "content-type": "application/json" }) }, ...(body === undefined ? {} : { body: JSON.stringify(body) }),
    });
    const text = await response.text();
    return { status: response.status, body: text ? JSON.parse(text) : null };
  }
  async call(method: string, path: string, body?: unknown): Promise<any> {
    const answer = await this.raw(method, path, body);
    if (answer.status >= 300) throw new Error(`${method} ${path}: ${answer.status} ${JSON.stringify(answer.body)}`);
    return answer.body;
  }

  /** Runs a job at once and waits for it to end. */
  async run(prompt: string, job: Record<string, unknown> = {}): Promise<RunView & { items: ItemView[] }> {
    const { id } = await this.call("POST", "/v1/jobs", { title: "Test", role: "desk", prompt, ...job });
    const run = await this.call("POST", `/v1/jobs/${id}/run`);
    return this.ended(run.id);
  }
  async ended(id: string): Promise<RunView & { items: ItemView[] }> {
    return until(async () => {
      const run = await this.call("GET", `/v1/runs/${id}`);
      return ["queued", "running"].includes(run.status) ? undefined : run;
    }, `run ${id} to end`);
  }
  /** Runs until Pi has asked, and returns the card. */
  async ask(reply: Reply, prompt = "please"): Promise<CardView> {
    this.model.script(reply);
    const run = await this.run(prompt);
    if (!run.card) throw new Error(`No card: ${JSON.stringify(run)}`);
    return this.call("GET", `/v1/approvals/${run.card}`);
  }
  approve(card: CardView, extra: Record<string, unknown> = {}): Promise<{ status: number; body: any }> {
    return this.raw("POST", `/v1/approvals/${card.id}/decide`, { digest: card.digest, approve: card.items.map((i) => i.id), ...extra });
  }
  runs(): Promise<RunView[]> {
    return this.call("GET", "/v1/runs");
  }
  outbox(): string[] {
    const file = join(this.sandbox.data, "outbox.jsonl");
    return existsSync(file) ? readFileSync(file, "utf8").trim().split("\n").map((line) => JSON.parse(line).text) : [];
  }
}

export async function until<T>(check: () => T | undefined | false | null | Promise<T | undefined | false | null>, what = "something", ms = 15_000): Promise<T> {
  const end = Date.now() + ms;
  for (;;) {
    const value = await check();
    if (value) return value;
    if (Date.now() > end) throw new Error(`Waited too long for ${what}`);
    await new Promise((done) => setTimeout(done, 20));
  }
}

export const propose = (items: { action: string; args: unknown }[], extra: Record<string, unknown> = {}) => ({ name: "propose_action", args: { items, ...extra } });
export const outbox = (text: string) => ({ action: "outbox.append", args: { text } });
export const list = (text: string) => ({ action: "list.add", args: { list: "shopping", text } });
