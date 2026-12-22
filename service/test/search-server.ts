import { createServer, type Server } from "node:http";
import type { AddressInfo } from "node:net";

/** Stands in for the search: gives whatever pages it was told to. */
export class Search {
  readonly asked: any[] = [];
  pages: { url: string; title: string; content: string }[] = [];
  #server: Server = createServer(async (request, response) => {
    let raw = "";
    for await (const chunk of request) raw += chunk;
    this.asked.push({ key: request.headers.authorization, ...JSON.parse(raw) });
    response.writeHead(200, { "content-type": "application/json" }).end(JSON.stringify({ usage: { cost: 0.012 }, choices: [{ message: { content: "…", annotations: this.pages.map((page) => ({ type: "url_citation", url_citation: page })) } }] }));
  });
  async start(): Promise<this> {
    await new Promise<void>((done) => this.#server.listen(0, "127.0.0.1", done));
    return this;
  }
  get url(): string {
    return `http://127.0.0.1:${(this.#server.address() as AddressInfo).port}`;
  }
  async stop(): Promise<void> {
    this.#server.closeAllConnections();
    await new Promise((done) => this.#server.close(done));
  }
}
