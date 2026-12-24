// A small client for one MCP server over HTTP. It knows the difference between "didn't happen" and "can't tell".
import { UnknownOutcome } from "../actions/types.ts";
import type { Report } from "../engine.ts";
import { Moved, type Place, send, sign, USUAL, without } from "./address.ts";

/** The service may look but not touch, while it is being set up. */
export class HandsOff extends Error {
  constructor() {
    super("Nothing was changed. This Mac is set to look only. Run \"pi-launcher hands-off off\" on it when you are ready.");
  }
}

/** The other side couldn't be asked at all. */
export class Unreachable extends Error {
  /** The key isn't accepted any more. */
  expired = false;
}
export const expired = (name: string): Unreachable => Object.assign(new Unreachable(`${name} no longer accepts the key on the Mac.`), { expired: true });

const NEVER_LEFT = new Set(["ECONNREFUSED", "ENOTFOUND", "EAI_AGAIN", "EHOSTUNREACH", "ENETUNREACH", "UND_ERR_CONNECT_TIMEOUT"]);
type Answer = { result?: any; error?: { code: number; message: string } };

export class Mcp {
  readonly #url: string;
  readonly #key: string | undefined;
  readonly #name: string;
  readonly #timeoutMs: number;
  readonly #handsOff: () => boolean;
  readonly #report: Report;
  readonly #place: Place;
  #session: Promise<string | null> | undefined;
  #id = 0;
  constructor(name: string, url: string, key: string | undefined, handsOff: () => boolean = () => false, timeoutMs = 25_000, report: Report = () => {}, place: Place = USUAL) {
    this.#place = place;
    this.#name = name;
    this.#url = url;
    this.#key = key;
    this.#timeoutMs = timeoutMs;
    this.#handsOff = handsOff;
    this.#report = report;
  }

  read(tool: string, args: object, signal?: AbortSignal): Promise<any> {
    return this.#call(tool, args, false, signal);
  }
  /** When the line drops after this was sent, nobody knows whether it happened, and it says so. */
  async write(tool: string, args: object): Promise<any> {
    if (this.#handsOff()) throw new HandsOff();
    return this.#call(tool, args, true);
  }

  /** Everything the server offers now, over as many pages as it needs. */
  async tools(): Promise<any[]> {
    const all: any[] = [];
    let cursor: string | undefined;
    for (let page = 0; page < 20; page++) {
      const ask = async () => this.#post({ jsonrpc: "2.0", id: ++this.#id, method: "tools/list", params: cursor ? { cursor } : {} }, await this.#open(), false);
      let sent = await ask();
      if (sent.status === 404) { this.#session = undefined; sent = await ask(); }
      const { result, error } = this.#good(sent, false);
      if (error) throw new Unreachable(`${this.#name} doesn't say what it can do.`);
      all.push(...(result?.tools ?? []));
      if (!(cursor = result?.nextCursor)) break;
    }
    return all;
  }

  async #call(tool: string, args: object, writes: boolean, signal?: AbortSignal, again = true): Promise<any> {
    const session = await this.#open();
    const sent = await this.#post({ jsonrpc: "2.0", id: ++this.#id, method: "tools/call", params: { name: tool, arguments: this.#key && this.#place.in === "body" ? { ...args, [this.#place.name]: this.#key } : args } }, session, writes, signal);
    if (sent.status === 404 && session && again) {
      // The session ran out before the call was looked at, so asking again is safe.
      this.#session = undefined;
      return this.#call(tool, args, writes, signal, false);
    }
    const { result, error } = this.#good(sent, writes);
    if (error) {
      if (writes && error.code === -32603) throw this.#unsure();
      throw new Error(`${this.#name} said no: ${error.message.slice(0, 300)}`);
    }
    const text = (result?.content ?? []).filter((part: any) => part.type === "text").map((part: any) => part.text).join("\n");
    if (result?.isError) throw new Error(`${this.#name} said no: ${text.slice(0, 300)}`);
    // Many tools answer in plain words.
    const found = result?.structuredContent ?? parse(text) ?? (text || undefined);
    // Lists come wrapped in one place and bare in the other.
    return found && Array.isArray(found.items) && Object.keys(found).length === 1 ? found.items : found;
  }

  #open(): Promise<string | null> {
    this.#session ??= (async () => {
      const hello = await this.#post({ jsonrpc: "2.0", id: ++this.#id, method: "initialize", params: { protocolVersion: "2025-06-18", capabilities: {}, clientInfo: { name: "mcp-client", version: "1" } } }, null, false);
      this.#good(hello, false);
      if (hello.session) await this.#post({ jsonrpc: "2.0", method: "notifications/initialized" }, hello.session, false);
      return hello.session;
    })().catch((error) => {
      this.#session = undefined;
      throw error;
    });
    return this.#session;
  }

  async #post(body: { id?: number; [key: string]: unknown }, session: string | null, writes: boolean, signal?: AbortSignal): Promise<{ status: number; session: string | null; text: string; id: number | undefined }> {
    try {
      // A key in what is sent is an argument of the tool, and was put there.
      const { url, headers } = sign(this.#url, this.#key, this.#place.in === "body" ? USUAL : this.#place);
      const response = await send(url, {
        method: "POST", body: JSON.stringify(body), signal: AbortSignal.any([AbortSignal.timeout(this.#timeoutMs), ...(signal ? [signal] : [])]),
        headers: { ...(this.#place.in === "body" ? {} : headers), "content-type": "application/json", accept: "application/json, text/event-stream", ...(session ? { "mcp-session-id": session } : {}) },
      });
      if (response.status < 400) this.#report(null);
      return { status: response.status, session: response.headers.get("mcp-session-id"), text: without(await response.text(), this.#key), id: body.id };
    } catch (error: any) {
      if (signal?.aborted) throw new Error("Stopped.");
      if (error instanceof Moved) {
        this.#report(error.message);
        throw new Unreachable(error.message);
      }
      if (writes && !NEVER_LEFT.has(error?.cause?.code)) throw this.#unsure();
      this.#report(`${this.#name} can't be reached.`);
      throw new Unreachable(`${this.#name} can't be reached.`);
    }
  }
  #good({ status, text, id }: { status: number; text: string; id: number | undefined }, writes: boolean): Answer {
    if (status === 401 || status === 403) {
      this.#report(`${this.#name} no longer accepts the key on the Mac.`, true);
      throw expired(this.#name);
    }
    if (status >= 500) this.#report(`${this.#name} isn't working right now.`);
    if (status === 429) throw new Unreachable(`${this.#name} is busy. Try again in a few minutes.`);
    if (status >= 500) throw writes ? this.#unsure() : new Unreachable(`${this.#name} isn't working right now.`);
    if (status >= 400) throw new Error(`${this.#name} refused this (${status}).`);
    const answer = answerIn(text, id);
    if (!answer) throw writes ? this.#unsure() : new Unreachable(`${this.#name} gave an answer that can't be read.`);
    return answer;
  }
  #unsure(): UnknownOutcome {
    return new UnknownOutcome(`The line to ${this.#name} dropped partway.`);
  }
}

/** The answer to this one call. A stream may say other things first, such as how far it is. */
function answerIn(text: string, id: number | undefined): Answer | undefined {
  const told = /^(event|data|id|retry|:)/m.test(text) && !/^\s*[{[]/.test(text)
    ? text.split(/\r?\n\r?\n/).map((event) => parse(event.split(/\r?\n/).filter((line) => line.startsWith("data:")).map((line) => line.slice(5).trimStart()).join("\n")))
    : [parse(text)];
  return told.flat().find((one) => one && typeof one === "object" && !("method" in one) && ("result" in one || "error" in one) && (one.id === id || (one.id == null && "error" in one)));
}
function parse(text: string): any {
  try {
    return JSON.parse(text);
  } catch {
    return undefined;
  }
}
