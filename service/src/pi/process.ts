// The Pi process. The service starts one for each run, and keeps one open for talking. It has only the tools it is given, and each of
// them is carried out by the service. It holds no files, no shell, no extensions and no skills.
import { createInterface } from "node:readline";
import {
  createAgentSession, createExtensionRuntime, type CreateModelRuntimeOptions, ModelRuntime, type ResourceLoader, SessionManager, SettingsManager, type ToolDefinition,
} from "@earendil-works/pi-coding-agent";
import { type FromPi, type Go, type Open, PROPOSE, type ToolAnswer, type ToPi } from "./protocol.ts";

const send = (event: FromPi): void => void process.stdout.write(`${JSON.stringify(event)}\n`);
const text = (error: unknown): string => (error instanceof Error ? error.message : String(error));

const png = (data: string) => ({ type: "image" as const, data, mimeType: "image/png" });

/** The host that answered, as OpenRouter names it in its stream. Pi doesn't pass it on. */
let answeredBy: string | null = null;
/** The key of the run that is going on, and the service it belongs to. */
let runKey = "";
let service = "";
const plainFetch = globalThis.fetch;
globalThis.fetch = async (input, init) => {
  // The model on the Mac is asked through the service, with the key of this run.
  const own = service && String(input instanceof Request ? input.url : input).startsWith(`${service}/run/`);
  const response = await plainFetch(input, own ? { ...init, headers: { ...Object.fromEntries(new Headers(init?.headers)), authorization: `Bearer ${runKey}` } } : init);
  if (!response.body || !response.headers.get("content-type")?.includes("event-stream")) return response;
  answeredBy = null;
  const decoder = new TextDecoder();
  let seen = "";
  const watch = new TransformStream<Uint8Array, Uint8Array>({
    transform(chunk, controller) {
      if (answeredBy === null && seen.length < 20_000) {
        seen += decoder.decode(chunk, { stream: true });
        answeredBy = /"provider"\s*:\s*"([^"]{1,60})"/.exec(seen)?.[1] ?? null;
      }
      controller.enqueue(chunk);
    },
  });
  return new Response(response.body.pipeThrough(watch), { status: response.status, statusText: response.statusText, headers: response.headers });
};

function resources(system: string): ResourceLoader {
  return {
    getExtensions: () => ({ extensions: [], errors: [], runtime: createExtensionRuntime() }),
    getSkills: () => ({ skills: [], diagnostics: [] }),
    getPrompts: () => ({ prompts: [], diagnostics: [] }),
    getThemes: () => ({ themes: [], diagnostics: [] }),
    getAgentsFiles: () => ({ agentsFiles: [] }),
    getSystemPrompt: () => system,
    getSystemPromptSource: () => undefined,
    getAppendSystemPrompt: () => [],
    getAppendSystemPromptSources: () => [],
    extendResources: () => {},
    reload: async () => {},
  };
}

/**
 * Keys come with "open" and stay in memory. Pi's usual store is a file with a lock on it, which every
 * process would share, and a killed one can leave the lock behind.
 */
const nothingSaved: CreateModelRuntimeOptions["credentials"] = {
  read: async () => undefined,
  list: async () => [],
  modify: async (_provider, change) => change(undefined),
  delete: async () => {},
};

/**
 * What a role has or is told can change between two runs of one conversation. Claude then refuses its own earlier thinking, and with it the
 * whole conversation, unless it is told to leave that out.
 */
const forgiving = (payload: any, api: string): any =>
  api === "anthropic-messages" && payload.thinking && payload.thinking.type !== "disabled" ? { ...payload, thinking: { ...payload.thinking, block_binding: { prefix_mismatch_behavior: "drop_block" } }, betas: [...new Set([...(payload.betas ?? []), "thinking-binding-controls-2026-08-01"])] } : payload;

/** A failure that another route could avoid: no credit, no connection, or a host in trouble. */
const isOurMistake = (error: string): boolean => /(?<!\d)(400|413|422)(?!\d)/.test(error) && !/credit|balance|quota|billing/i.test(error);

async function open(init: Open) {
  service = init.service;
  const runtime = await ModelRuntime.create({ credentials: nothingSaved, modelsPath: null, allowModelNetwork: false, refreshOnCreate: false });
  for (const provider of new Set(init.models.map((m) => m.provider))) {
    const models = init.models.filter((m) => m.provider === provider);
    runtime.registerProvider(provider, {
      baseUrl: models[0]!.baseUrl,
      api: models[0]!.api,
      apiKey: init.keys[provider] ?? "none",
      models: models.map((m) => ({
        id: m.id, name: m.name ?? m.id, api: m.api, baseUrl: m.baseUrl, reasoning: m.reasoning, input: m.input,
        cost: m.cost ?? { input: 0, output: 0, cacheRead: 0, cacheWrite: 0 }, contextWindow: m.contextWindow, maxTokens: m.maxTokens,
        ...(m.thinkingLevelMap ? { thinkingLevelMap: m.thinkingLevelMap } : {}),
        compat: { ...m.compat, ...(m.routing ? { openRouterRouting: m.routing } : {}) },
      })) as any,
    });
  }
  const routes = init.models.map((m) => {
    const model = runtime.getModel(m.provider, m.id);
    if (!model) throw new Error(`Model ${m.provider}:${m.id} could not be set up.`);
    return { model, name: `${m.provider}:${m.id}`, priced: m.free || m.cost !== undefined };
  });

  let asked = false;
  const call = async (path: string, body: unknown, signal: AbortSignal | undefined): Promise<ToolAnswer> => {
    const response = await plainFetch(`${init.service}/run/${path}`, {
      method: "POST", headers: { authorization: `Bearer ${runKey}`, "content-type": "application/json" }, body: JSON.stringify(body), signal: signal ?? null,
    });
    const answer: any = await response.json();
    if (!response.ok) throw new Error(answer.message ?? `The service answered ${response.status}.`);
    return answer;
  };
  const customTools: ToolDefinition[] = init.tools.map((spec) => ({
    name: spec.name,
    label: spec.name,
    description: spec.description,
    parameters: spec.parameters as any,
    async execute(callId, args, signal) {
      const answer = spec.name === PROPOSE ? await call("propose", { callId, args }, signal) : await call("tool", { callId, name: spec.name, args }, signal);
      if (answer.failed) throw new Error(answer.text);
      if (answer.asked) asked = true;
      return { content: [{ type: "text", text: answer.text }, ...(answer.picture ? [png(answer.picture)] : [])], details: undefined, terminate: answer.asked === true };
    },
  }));

  let manager: SessionManager;
  if (init.sessionFile) {
    manager = SessionManager.open(init.sessionFile, init.sessionDir, init.cwd);
    if (manager.buildSessionContext().messages.length === 0) throw new SessionLost("The saved conversation is empty.");
  } else manager = SessionManager.create(init.cwd, init.sessionDir);

  const { session } = await createAgentSession({
    cwd: init.cwd, agentDir: init.agentDir, modelRuntime: runtime, model: routes[0]!.model, thinkingLevel: init.thinking as any,
    resourceLoader: resources(init.system), tools: init.tools.map((tool) => tool.name), customTools, sessionManager: manager,
    settingsManager: SettingsManager.inMemory({
      compaction: { enabled: true },
      retry: { enabled: true, maxRetries: 2, baseDelayMs: 500, provider: { maxRetries: 0 } },
    }),
  });

  // Try the next route when one fails before it has said anything. Stay on the route that works.
  let current = 0;
  const inner = session.agent.streamFunction;
  session.agent.streamFunction = async (_model, context, options) => {
    for (;;) {
      const stream = await inner(routes[current]!.model, context, { ...options, onPayload: async (payload, model) => forgiving((await options?.onPayload?.(payload, model)) ?? payload, model.api) });
      const iterator = stream[Symbol.asyncIterator]();
      const held: any[] = [];
      let failed: string | null = null;
      for (;;) {
        const next = await iterator.next();
        if (next.done) break;
        held.push(next.value);
        if (next.value.type === "start") continue;
        if (next.value.type === "error" && next.value.reason !== "aborted") failed = next.value.error?.errorMessage ?? "failed";
        break;
      }
      if (failed !== null && current + 1 < routes.length && !isOurMistake(failed) && !options?.signal?.aborted) {
        send({ t: "route", from: routes[current]!.name, to: routes[current + 1]!.name });
        current++;
        continue;
      }
      return {
        async *[Symbol.asyncIterator]() {
          yield* held;
          for (;;) {
            const next = await iterator.next();
            if (next.done) return;
            yield next.value;
          }
        },
        result: () => stream.result(),
      } as any;
    }
  };

  let lastError: string | null = null;
  session.subscribe((event) => {
    switch (event.type) {
      case "message_update": {
        const update = event.assistantMessageEvent;
        if (update.type === "text_delta") send({ t: "delta", kind: "text", text: update.delta });
        else if (update.type === "thinking_delta") send({ t: "delta", kind: "thinking", text: update.delta });
        break;
      }
      case "message_end": {
        const message = event.message as any;
        if (message.role !== "assistant") break;
        const route = `${message.provider}:${message.model}`;
        const known = routes.find((r) => r.name === route)?.priced || message.usage?.cost?.totalFromProvider === true;
        lastError = message.stopReason === "error" ? (message.errorMessage ?? "The model failed.") : null;
        send({
          t: "message", route, host: answeredBy, stop: message.stopReason, error: lastError,
          text: message.content.filter((c: any) => c.type === "text").map((c: any) => c.text).join(""),
          cost: known ? (message.usage?.cost?.total ?? 0) : null,
        });
        break;
      }
      case "tool_execution_start":
        send({ t: "tool_start", id: event.toolCallId, name: event.toolName, args: event.args });
        break;
      case "tool_execution_end": {
        const content = (event.result as any)?.content;
        send({ t: "tool_end", id: event.toolCallId, name: event.toolName, failed: event.isError, text: Array.isArray(content) ? content.map((c: any) => c.text ?? "").join("") : "" });
        break;
      }
      case "turn_end":
        send({ t: "turn" });
        // Other calls in the same message have finished by now, so nothing is cut off.
        if (asked) void session.abort();
        break;
    }
  });

  return {
    session,
    async go({ prompt, picture, runKey: key }: Go) {
      asked = false;
      lastError = null;
      runKey = key;
      try {
        await session.prompt(prompt, picture ? { images: [png(picture)] } : {});
        await session.waitForIdle();
        const last = [...session.messages].reverse().find((m) => m.role === "assistant") as any;
        if (asked) send({ t: "end", outcome: "asked", error: null });
        else if (lastError) send({ t: "end", outcome: "error", error: lastError });
        else send({ t: "end", outcome: last?.stopReason === "aborted" ? "aborted" : "done", error: null });
      } catch (error) {
        send({ t: "end", outcome: "error", error: text(error) });
      }
    },
  };
}
class SessionLost extends Error {}

let opened: Awaited<ReturnType<typeof open>> | undefined;
const input = createInterface({ input: process.stdin, crlfDelay: Number.POSITIVE_INFINITY });
input.on("line", async (line) => {
  if (!line) return;
  const command = JSON.parse(line) as ToPi;
  if (command.t === "open") {
    try {
      opened = await open(command);
      send({
        t: "opened", active: opened.session.getActiveToolNames(), callable: opened.session.getCallableToolNames(),
        sessionFile: opened.session.sessionFile ?? null,
      });
    } catch (error) {
      send({ t: "open_failed", reason: command.sessionFile && !(error instanceof TypeError) ? "session" : "other", error: text(error) });
    }
  } else if (command.t === "go") {
    await opened!.go(command);
    if (!command.stay) process.stdout.write("", () => process.exit(0));
  } else if (command.t === "steer") await opened!.session.steer(command.text);
  else if (command.t === "abort") {
    // Stopped before it was ready: there is nothing to end tidily.
    if (!opened) process.exit(0);
    await opened.session.abort();
  }
});
// The service is gone: stop at once, so no Pi process outlives it.
input.on("close", () => process.exit(0));
