// A scripted model behind the real wire formats (OpenAI-style and Anthropic). Tests see exactly
// what a provider would be sent, with no network, credentials or cost.
import { createServer, type IncomingMessage, type Server, type ServerResponse } from "node:http";
import type { AddressInfo } from "node:net";

export type Reply = {
  text?: string;
  tools?: { name: string; args: unknown }[];
  /** Dollars, as OpenRouter reports them. */
  cost?: number;
  /** An HTTP failure instead of an answer. */
  status?: number;
  error?: string;
  /** Wait before answering. */
  delayMs?: number;
  /** Text arrives in this many pieces, with pieceMs between them. */
  pieces?: number;
  pieceMs?: number;
  host?: string;
};
export type Asked = { path: string; body: any; headers: IncomingMessage["headers"] };
type Script = string | Reply | ((asked: Asked) => string | Reply | Promise<string | Reply>);

export class ModelServer {
  readonly asked: Asked[] = [];
  readonly #server: Server;
  #script: Script[] = [];
  #always: Script | undefined;
  #call = 0;
  constructor() {
    this.#server = createServer((request, response) => void this.#answer(request, response).catch(() => response.destroy()));
  }
  async start(): Promise<this> {
    await new Promise<void>((done) => this.#server.listen(0, "127.0.0.1", done));
    return this;
  }
  get url(): string {
    return `http://127.0.0.1:${(this.#server.address() as AddressInfo).port}`;
  }
  /** Answers in order. After the last one, the model says "Done." */
  script(...replies: Script[]): void {
    this.#script.push(...replies);
  }
  /** Forgets what is left of an earlier script. */
  clear(): void {
    this.#script = [];
    this.#always = undefined;
  }
  always(reply: Script): void {
    this.#always = reply;
  }
  async stop(): Promise<void> {
    this.#server.closeAllConnections();
    await new Promise((done) => this.#server.close(done));
  }
  /** Everything the model was sent, as text. */
  seen(): string {
    return JSON.stringify(this.asked.map((a) => a.body));
  }

  async #answer(request: IncomingMessage, response: ServerResponse): Promise<void> {
    let raw = "";
    for await (const chunk of request) raw += chunk;
    const asked: Asked = { path: request.url ?? "", body: JSON.parse(raw || "{}"), headers: request.headers };
    this.asked.push(asked);
    const next = this.#script.shift() ?? this.#always ?? "Done.";
    const made = typeof next === "function" ? await next(asked) : next;
    const reply: Reply = typeof made === "string" ? { text: made } : made;
    if (reply.delayMs) await new Promise((done) => setTimeout(done, reply.delayMs).unref());
    if (response.destroyed) return;
    if (reply.status) {
      response.writeHead(reply.status, { "content-type": "application/json" });
      response.end(JSON.stringify({ error: { message: reply.error ?? "scripted failure", code: reply.status } }));
      return;
    }
    response.writeHead(200, { "content-type": "text/event-stream" });
    const count = reply.pieces ?? 1;
    const size = Math.ceil((reply.text ?? "").length / count) || 1;
    const pieces: string[] = [];
    for (let at = 0; at < (reply.text ?? "").length; at += size) pieces.push(reply.text!.slice(at, at + size));
    const write = asked.path.includes("/messages") ? this.#anthropic : this.#openai;
    await write.call(this, response, asked, reply, pieces);
    response.end();
  }

  async #openai(response: ServerResponse, asked: Asked, reply: Reply, pieces: string[]): Promise<void> {
    const base = { id: `gen-${++this.#call}`, object: "chat.completion.chunk", created: 1, model: asked.body.model, provider: reply.host ?? "Scripted Host" };
    const send = (delta: unknown, finish: string | null = null, extra: object = {}) =>
      response.write(`data: ${JSON.stringify({ ...base, choices: [{ index: 0, delta, finish_reason: finish }], ...extra })}\n\n`);
    send({ role: "assistant", content: "" });
    for (const piece of pieces) {
      send({ content: piece });
      if (reply.pieceMs) await new Promise((done) => setTimeout(done, reply.pieceMs));
      if (response.destroyed) return;
    }
    (reply.tools ?? []).forEach((tool, index) =>
      send({ tool_calls: [{ index, id: `call_${this.#call}_${index}`, type: "function", function: { name: tool.name, arguments: JSON.stringify(tool.args) } }] }));
    send({}, reply.tools?.length ? "tool_calls" : "stop");
    const usage = { prompt_tokens: 100, completion_tokens: 20, total_tokens: 120, ...(reply.cost === undefined ? {} : { cost: reply.cost, is_byok: false }) };
    response.write(`data: ${JSON.stringify({ ...base, choices: [], usage })}\n\ndata: [DONE]\n\n`);
  }

  async #anthropic(response: ServerResponse, asked: Asked, reply: Reply, pieces: string[]): Promise<void> {
    const send = (type: string, data: object) => response.write(`event: ${type}\ndata: ${JSON.stringify({ type, ...data })}\n\n`);
    const id = ++this.#call;
    send("message_start", { message: { id: `msg_${id}`, type: "message", role: "assistant", model: asked.body.model, content: [], stop_reason: null, usage: { input_tokens: 100, output_tokens: 1 } } });
    let index = 0;
    if (pieces.length) {
      send("content_block_start", { index, content_block: { type: "text", text: "" } });
      for (const piece of pieces) {
        send("content_block_delta", { index, delta: { type: "text_delta", text: piece } });
        if (reply.pieceMs) await new Promise((done) => setTimeout(done, reply.pieceMs));
      }
      send("content_block_stop", { index: index++ });
    }
    for (const tool of reply.tools ?? []) {
      send("content_block_start", { index, content_block: { type: "tool_use", id: `toolu_${id}_${index}`, name: tool.name, input: {} } });
      send("content_block_delta", { index, delta: { type: "input_json_delta", partial_json: JSON.stringify(tool.args) } });
      send("content_block_stop", { index: index++ });
    }
    send("message_delta", { delta: { stop_reason: reply.tools?.length ? "tool_use" : "end_turn" }, usage: { output_tokens: 20 } });
    send("message_stop", {});
  }
}
