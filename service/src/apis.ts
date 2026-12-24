// APIs the owner connected, as Pi uses them. It gives a path and values. The address and the key are put to it here, and Pi never sees the key.
import { z } from "zod";
import { action, type Action, UnknownOutcome } from "./actions/types.ts";
import type { Connections } from "./connections.ts";
import type { Report } from "./engine.ts";
import { Moved } from "./sources/address.ts";
import { HandsOff, Unreachable } from "./sources/mcp.ts";
import { type Tool, tool } from "./tools/types.ts";
import { ServiceError, short } from "./util.ts";

const NEVER_LEFT = new Set(["ECONNREFUSED", "ENOTFOUND", "EAI_AGAIN", "EHOSTUNREACH", "ENETUNREACH", "UND_ERR_CONNECT_TIMEOUT"]);
const Path = z.string().max(2000).describe("The path with its query, such as /items?limit=5. Never a whole address");
const Values = z.record(z.string(), z.unknown());

export class Apis {
  readonly #connections: Connections;
  readonly #handsOff: () => boolean;
  readonly #report: (id: string) => Report;
  /** Whether a role may read from this one, or change something with it. */
  may: (role: string, name: string, part: "read" | "change") => boolean = () => false;
  constructor(connections: Connections, handsOff: () => boolean, report: (id: string) => Report) {
    this.#connections = connections;
    this.#handsOff = handsOff;
    this.#report = report;
  }

  /** For Pi, beside the tools of servers. */
  found(role: string, find: string | undefined): string[] {
    return this.#connections.apis().filter((row) => (this.may(role, row.name, "read") || this.may(role, row.name, "change")) && (!find || `${row.name} ${row.about}`.toLowerCase().includes(find.toLowerCase()))).map((row) => {
      const ways = [this.may(role, row.name, "read") && `read_api${row.post_reads ? ", with GET or POST" : ""}`, this.may(role, row.name, "change") && "to change something propose api.call"].filter(Boolean).join("; ");
      return `- api "${row.name}" (${ways})\n  ${short(row.about, 1000)}${row.probe ? `\n  This path works: ${row.probe}` : ""}`;
    });
  }

  readonly tool = (): Tool =>
    tool({
      name: "read_api", description: "Read from an API the owner connected. Find it and what it is for with find_tools first.", private: true,
      schema: z.strictObject({ api: z.string().max(60), path: Path, method: z.enum(["GET", "POST"]).default("GET"), body: Values.optional().describe("Only for POST") }), label: ({ api }) => `Read from ${api}`,
      run: async ({ api, path, method, body }, { signal, role }) => {
        const row = this.#connections.apis().find((r) => r.name === api);
        if (!row || !this.may(role, api, "read")) throw new Error(`There is no ${api} that you may read from. Look with find_tools.`);
        if (method === "POST" && !row.post_reads) throw new Error(`With ${api}, POST may change something, so propose it with api.call.`);
        const report = this.#report(`api:${api}`);
        const { status, text } = await this.#connections.fetch(this.#connections.aim(row), method, path, body, signal).catch((error) => {
          if (signal.aborted) throw new Error("Stopped.");
          if (error instanceof ServiceError || error instanceof Moved) throw new Error(error.message);
          report(`${api} can't be reached.`);
          throw new Unreachable(`${api} can't be reached.`);
        });
        if (status === 401 || status === 403) report(`${api} no longer accepts the key on the Mac.`, true);
        else report(status >= 500 ? `${api} isn't working right now.` : null);
        if (status >= 400) throw new Error(`${api} refused this (${status}). It said: ${short(text, 600)}`);
        return { found: [{ title: api, detail: short(`${method} ${path}`, 200), text: text.slice(0, 40_000) }] };
      },
    });

  readonly action = (): Action =>
    action({
      name: "api.call", label: "Change something through an API", description: "Send something to an API the owner connected that changes something there. The owner sees the path and the values, and decides. To only read, use read_api.",
      schema: z.strictObject({ api: z.string().min(1).max(60), method: z.enum(["POST", "PUT", "PATCH", "DELETE"]), path: Path, body: Values.optional() }), level: "ask", min: "ask",
      mayUse: ({ api }, role) => this.may(role, api, "change"),
      prepare: async ({ api, path }) => ({ to: this.#aimed(api, path) }),
      show: ({ api, method, path, body }, facts: { to: string } | null) => ({
        title: method === "DELETE" ? `Delete something at ${api}` : `Send something to ${api}`, verb: method === "DELETE" ? "Delete it" : "Send it",
        lines: [`${method} ${facts?.to ?? path}`, ...Object.entries(body ?? {}).map(([key, value]) => `${key}: ${typeof value === "string" ? value : JSON.stringify(value)}`)], warn: ["Pi can't undo this one."],
      }),
      execute: async ({ api, method, path, body }, { facts }) => {
        if (this.#handsOff()) throw new HandsOff();
        // What the owner said yes to is this address and no other.
        if (this.#aimed(api, path) !== (facts as { to: string }).to) throw new Error("This connection has changed since you were asked, so nothing was done.");
        const row = this.#connections.apis().find((r) => r.name === api)!;
        const { status, text } = await this.#connections.fetch(this.#connections.aim(row), method, path, body).catch((error) => {
          if (error instanceof ServiceError) throw error;
          if (NEVER_LEFT.has(error?.cause?.code)) throw new Unreachable(`${api} can't be reached.`);
          throw new UnknownOutcome(`The line to ${api} dropped partway.`);
        });
        if (status === 401 || status === 403) this.#report(`api:${api}`)(`${api} no longer accepts the key on the Mac.`, true);
        if (status >= 500) throw new UnknownOutcome(`${api} had trouble (${status}).`);
        if (status >= 400) throw new Error(`${api} said no (${status}): ${short(text, 300)}`);
        return { said: text.slice(0, 4000) };
      },
    });
  #aimed(api: string, path: string): string {
    const row = this.#connections.apis().find((r) => r.name === api);
    if (!row) throw new Error(`${api} isn't connected any more.`);
    return this.#connections.aimed(row, path);
  }
}
