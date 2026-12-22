// An invented MCP server whose tools can appear and change, and an invented LM Studio. Both over real HTTP.
import { createServer, type Server } from "node:http";
import type { AddressInfo } from "node:net";

class Http {
  protected readonly server: Server;
  constructor(answer: (path: string, body: any, say: (status: number, body: unknown) => void) => void) {
    this.server = createServer((request, response) => {
      let raw = "";
      request.on("data", (part) => (raw += part)).on("end", () => answer(request.url ?? "", raw ? JSON.parse(raw) : null, (status, body) => response.writeHead(status, { "content-type": "application/json" }).end(body === null ? "" : JSON.stringify(body))));
    });
  }
  async start(): Promise<this> {
    await new Promise<void>((done) => this.server.listen(0, "127.0.0.1", done));
    return this;
  }
  get url(): string {
    return `http://127.0.0.1:${(this.server.address() as AddressInfo).port}`;
  }
  async stop(): Promise<void> {
    this.server.closeAllConnections();
    await new Promise((done) => this.server.close(done));
  }
}

export class ToolServer extends Http {
  readonly calls: { tool: string; args: any }[] = [];
  tools: any[] = [{ name: "get_forecast", title: "Sky forecast", description: "How clear the sky will be.", inputSchema: { type: "object", properties: { nights: { type: "integer" } } }, annotations: { readOnlyHint: true } }];
  constructor() {
    super((_path, { id, method, params }, say) => {
      if (id === undefined) return say(202, null);
      if (method === "initialize") return say(200, { jsonrpc: "2.0", id, result: { protocolVersion: "2025-06-18", capabilities: {} } });
      if (method === "tools/list") {
        // Two pages, as a big server has.
        const at = Number(params?.cursor ?? 0);
        return say(200, { jsonrpc: "2.0", id, result: { tools: this.tools.slice(at, at + 1), ...(at + 1 < this.tools.length ? { nextCursor: String(at + 1) } : {}) } });
      }
      this.calls.push({ tool: params.name, args: params.arguments });
      say(200, { jsonrpc: "2.0", id, result: { content: [{ type: "text", text: `${params.name} did it.` }] } });
    });
  }
}

/** Lists models as LM Studio does. Asked for one that isn't loaded, it would load it, and that is counted. */
export class Studio extends Http {
  models: { id: string; type: string; state: string; capabilities?: string[]; loaded_context_length?: number }[] = [];
  madeToLoad = 0;
  /** Says yes, and then this, as LM Studio does. */
  trouble: string | undefined;
  /** `answers` is where a loaded model's answer comes from. */
  constructor(answers: () => string) {
    super(async (path, body, say) => {
      if (path === "/api/v0/models") return say(200, { data: this.models });
      if (this.models.find((m) => m.id === body.model)?.state !== "loaded") this.madeToLoad++;
      if (this.trouble) return this.reply!("text/event-stream", `event: error\ndata: ${JSON.stringify({ error: { message: this.trouble } })}\n\n`);
      const got = await fetch(`${answers()}/chat/completions`, { method: "POST", body: JSON.stringify(body) });
      this.reply!(got.headers.get("content-type")!, await got.text());
    });
    this.server.prependListener("request", (_request, response) => (this.reply = (type, text) => response.writeHead(200, { "content-type": type }).end(text)));
  }
  reply: ((type: string, text: string) => void) | undefined;
}
