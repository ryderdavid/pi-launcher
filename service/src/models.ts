// Which model does which kind of work. The choices are data in config; this file only checks them.
import { z } from "zod";
import { localRoute } from "./local.ts";
import { ServiceError } from "./util.ts";

export const WORK = ["quick", "desk", "research", "checks", "house"] as const;
export type Work = (typeof WORK)[number];

/** Pi sends OpenRouter's routing rules in this format only. Others drop them without a warning. */
const FORMAT_THAT_SENDS_RULES = "openai-completions";

export const ModelDefinition = z.strictObject({
  provider: z.string().min(1),
  id: z.string().min(1),
  name: z.string().optional(),
  api: z.enum(["openai-completions", "anthropic-messages", "google-generative-ai", "openai-responses"]),
  baseUrl: z.url(),
  /** Name of the key in keys.json. Leave out for a local model. */
  key: z.string().optional(),
  /** Dollars per million tokens. Without it, spending is unknown. */
  cost: z.strictObject({ input: z.number(), output: z.number(), cacheRead: z.number().default(0), cacheWrite: z.number().default(0),
    tiers: z.array(z.strictObject({ inputTokensAbove: z.number(), input: z.number(), output: z.number(), cacheRead: z.number(), cacheWrite: z.number() })).optional() }).optional(),
  free: z.boolean().default(false),
  contextWindow: z.number().int().positive().default(128_000),
  maxTokens: z.number().int().positive().default(16_384),
  reasoning: z.boolean().default(false),
  input: z.array(z.enum(["text", "image"])).default(["text"]),
  /** OpenRouter routing rules, such as { "require_parameters": true }. */
  routing: z.record(z.string(), z.unknown()).optional(),
  compat: z.record(z.string(), z.unknown()).optional(),
  /** Which thinking levels it has. null means it doesn't. */
  thinkingLevelMap: z.record(z.string(), z.string().nullable()).optional(),
});
export type ModelDefinition = z.infer<typeof ModelDefinition>;

export const ModelsConfig = z.strictObject({
  definitions: z.array(ModelDefinition),
  /** For each kind of work, routes in the order to try them: "provider:id". */
  work: z.record(z.enum(WORK), z.array(z.string()).min(1)),
  thinking: z.partialRecord(z.enum(WORK), z.enum(["off", "minimal", "low", "medium", "high"])).default({}),
});
export type ModelsConfig = z.infer<typeof ModelsConfig>;

export const routeName = (model: Pick<ModelDefinition, "provider" | "id">): string => `${model.provider}:${model.id}`;

export class Models {
  readonly #byRoute = new Map<string, ModelDefinition>();
  readonly #config: ModelsConfig;
  readonly #local: readonly Work[];
  /** `local` is the work that the model loaded on the Mac may do, after every other route. */
  constructor(config: ModelsConfig, local: readonly Work[] = []) {
    this.#config = config;
    this.#local = local;
    for (const model of config.definitions) {
      const route = routeName(model);
      if (/(^|[^a-z])latest$/i.test(model.id)) throw new ServiceError(500, "model_alias", `Model ${route} is an alias. Use an exact id.`);
      if (model.routing && model.api !== FORMAT_THAT_SENDS_RULES)
        throw new ServiceError(500, "rules_dropped", `Model ${route} has routing rules, but the ${model.api} format would not send them. Use ${FORMAT_THAT_SENDS_RULES}.`);
      if (this.#byRoute.has(route)) throw new ServiceError(500, "model_twice", `Model ${route} is defined twice.`);
      this.#byRoute.set(route, model);
    }
    for (const work of WORK)
      for (const route of config.work[work]) {
        if (/(^|[^a-z])latest$/i.test(route)) throw new ServiceError(500, "model_alias", `Work "${work}" names ${route}, which is an alias. Use an exact id.`);
        if (!this.#byRoute.has(route)) throw new ServiceError(500, "model_unknown", `Work "${work}" names ${route}, which has no definition.`);
      }
  }
  /** Whether the next one steps in when the usual one doesn't answer. The owner's choice. */
  backup: () => boolean = () => true;
  /** Routes for a kind of work, usual one first. */
  routes(work: Work): ModelDefinition[] {
    const all = this.all(work);
    return this.backup() ? all : all.slice(0, 1);
  }
  all(work: Work): ModelDefinition[] {
    return [...this.#config.work[work].map((route) => this.#byRoute.get(route)!), ...(this.#local.includes(work) ? [localRoute()] : [])];
  }
  thinking(work: Work): string {
    return this.#config.thinking[work] ?? "off";
  }
  /** For the Engine screen: names only, never keys. */
  describe(): { work: Work; routes: { route: string; name: string; free: boolean }[] }[] {
    return WORK.map((work) => ({ work, routes: this.routes(work).map((m) => ({ route: routeName(m), name: m.name ?? m.id, free: m.free })) }));
  }
}
