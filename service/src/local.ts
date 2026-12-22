// The model that is already loaded on the Mac, for when no paid one answers. A Pi process reaches it only through the service, which looks
// each time which one is loaded: asking LM Studio for any other would make it load one, and the owner doesn't want that.
import { Readable } from "node:stream";
import type { FastifyReply } from "fastify";
import type { ModelDefinition, Work } from "./models.ts";

export const LOCAL = "local";
export type LocalConfig = { url: string; work: Work[] };
/** Stands in the list of routes. Which model it is turns out when it is asked. */
export const localRoute = (serviceUrl = "http://127.0.0.1"): ModelDefinition => ({
  provider: LOCAL, id: "loaded", name: "The model loaded on the Mac", api: "openai-completions", baseUrl: `${serviceUrl}/run/local`, free: true, contextWindow: 32_000, maxTokens: 4096, reasoning: false, input: ["text"],
});
export const NO_MODEL = "No model can answer right now: the paid ones can't be reached, and none is loaded on the Mac. Your own taps on the house still work.";

type Listed = { id: string; type: string; state: string; capabilities?: string[]; loaded_context_length?: number };
export class Local {
  readonly #url: string;
  constructor({ url }: LocalConfig) {
    this.#url = url.replace(/\/$/, "");
  }
  /** One that can use tools. A plain language model goes before one that also sees. */
  async loaded(): Promise<string | null> {
    try {
      const response = await fetch(`${this.#url}/api/v0/models`, { signal: AbortSignal.timeout(3000), redirect: "error" });
      const { data } = (await response.json()) as { data: Listed[] };
      const fit = data.filter((m) => m.state === "loaded" && (m.type === "llm" || m.type === "vlm") && m.capabilities?.includes("tool_use"));
      return fit.sort((a, b) => a.type.localeCompare(b.type) || (b.loaded_context_length ?? 0) - (a.loaded_context_length ?? 0))[0]?.id ?? null;
    } catch {
      return null;
    }
  }
  /** Passes one question on. Returns the model that got it, or null when there is none. */
  async pass(body: Record<string, unknown>, reply: FastifyReply, signal: AbortSignal): Promise<string | null> {
    const model = await this.loaded();
    if (!model) return null;
    const response = await fetch(`${this.#url}/v1/chat/completions`, { method: "POST", headers: { "content-type": "application/json" }, body: JSON.stringify({ ...body, model }), signal, redirect: "error" });
    reply.code(response.status).header("content-type", response.headers.get("content-type") ?? "application/json");
    reply.send(response.body ? Readable.fromWeb(response.body as any) : "");
    return model;
  }
}
