// Stands in for Fastmail's MCP server, with the same shapes and rules as the real one, over real HTTP.
// Everybody and everything in it is invented.
import { createServer, type Server } from "node:http";
import type { AddressInfo } from "node:net";

type P = { name?: string | null; email: string };
type M = { id: string; threadId: string; from: P[]; to: P[]; cc: P[]; subject: string; text: string; at: string; read: boolean; flagged: boolean; labels: string[]; draft?: boolean };
type E = { id: string; title: string; start: string; duration: string; isAllDay: boolean; timeZone: string | null; participants: (P & { status?: string })[]; locations: string[]; description: string };

export const OWNER = "sam@home.test";
const CHANGING = /^(send|draft|archive|update|delete|create|add|set|rsvp|upload)_/;

export class MailServer {
  readonly calls: { tool: string; args: any }[] = [];
  mails: M[] = [];
  events: E[] = [];
  contacts: { name: string; emails: string[]; phones: string[] }[] = [{ name: "Priya Nair", emails: ["priya@work.test"], phones: ["+1 555 0101"] }];
  /** "down": refuses everything. "drop": does it, and then hangs up before it says so. */
  mood: "well" | "down" | "drop" | "key" = "well";
  onlyDown: RegExp | null = null;
  #server: Server;
  #n = 0;
  #sessions = new Set<string>();
  constructor() {
    this.#server = createServer((request, response) => {
      let raw = "";
      request.on("data", (d) => (raw += d));
      request.on("end", () => {
        const { id, method, params } = JSON.parse(raw);
        const json = (body: unknown, status = 200, headers = {}) => void response.writeHead(status, { "content-type": "application/json", ...headers }).end(body === null ? "" : JSON.stringify(body));
        if (this.mood === "down" || (this.onlyDown && method === "tools/call" && this.onlyDown.test(params.name))) return json({}, 503);
        if (this.mood === "key" || request.headers.authorization !== "Bearer mail-key") return json({}, 401);
        if (method === "initialize") {
          const session = `s${++this.#n}`;
          this.#sessions.add(session);
          return json({ jsonrpc: "2.0", id, result: { protocolVersion: "2025-06-18", capabilities: {} } }, 200, { "mcp-session-id": session });
        }
        if (!this.#sessions.has(String(request.headers["mcp-session-id"]))) return json({}, 404);
        if (id === undefined) return json(null, 202);
        this.calls.push({ tool: params.name, args: params.arguments });
        let result: any;
        try {
          const value = this.#tool(params.name, params.arguments);
          result = { structuredContent: Array.isArray(value) ? { items: value } : value, content: [{ type: "text", text: JSON.stringify(value) }] };
        } catch (error: any) {
          result = { isError: true, content: [{ type: "text", text: error.message }] };
        }
        if (this.mood === "drop" && CHANGING.test(params.name)) return void request.socket.destroy();
        json({ jsonrpc: "2.0", id, result });
      });
    });
  }
  async start(): Promise<this> {
    await new Promise<void>((done) => this.#server.listen(0, "127.0.0.1", done));
    return this;
  }
  async stop(): Promise<void> {
    this.#server.closeAllConnections();
    await new Promise((done) => this.#server.close(done));
  }
  get url(): string {
    return `http://127.0.0.1:${(this.#server.address() as AddressInfo).port}/mcp`;
  }
  /** As after a restart at their end. */
  forget(): void {
    this.#sessions.clear();
  }
  get changes(): { tool: string; args: any }[] {
    return this.calls.filter((call) => CHANGING.test(call.tool));
  }
  get sent(): M[] {
    return this.mails.filter((m) => m.labels.includes("Sent"));
  }
  get drafts(): M[] {
    return this.mails.filter((m) => m.draft && !m.labels.includes("Trash"));
  }

  mail(from: P, subject: string, text: string, more: Partial<M> = {}): M {
    const id = `M${++this.#n}`;
    const mail: M = { id, threadId: `T${id}`, from: [from], to: [{ email: OWNER }], cc: [], subject, text, at: new Date(Date.now() - 3_600_000 + this.#n * 1000).toISOString(), read: false, flagged: false, labels: ["Inbox"], ...more };
    this.mails.push(mail);
    return mail;
  }
  event(title: string, start: string, duration = "PT1H", more: Partial<E> = {}): E {
    const event: E = { id: `E${++this.#n}`, title, start: `${start}:00`, duration, isAllDay: false, timeZone: "Europe/London", participants: [], locations: [], description: "", ...more };
    this.events.push(event);
    return event;
  }

  #show(m: M, whole: boolean) {
    return {
      id: m.id, threadId: m.threadId, messageId: [`${m.id}@test`], subject: m.subject, from: m.from, to: m.to, cc: m.cc.length ? m.cc : null, bcc: null, replyTo: null, receivedAt: m.at, isRead: m.read, isFlagged: m.flagged, isAnswered: false, isForwarded: false, isDraft: m.draft === true,
      labels: m.labels.map((name) => ({ id: name, name, path: name, role: { Inbox: "inbox", Sent: "sent", Trash: "trash", Drafts: "drafts" }[name] ?? null })), ...(whole ? { bodyText: m.text } : { preview: m.text.slice(0, 200) }),
    };
  }
  #mail(id: string): M {
    const mail = this.mails.find((m) => m.id === id);
    if (!mail) throw new Error("Email not found");
    return mail;
  }
  #event(id: string): E {
    const event = this.events.find((e) => e.id === id);
    if (!event) throw new Error("Event not found");
    return event;
  }
  #compose(a: any, draft: boolean) {
    const old = a.mode === "reply" ? this.#mail(a.emailId) : undefined;
    if (!old && !a.to?.length) throw new Error("Recipients are required");
    const mail = this.mail({ email: OWNER }, a.subject ?? (old ? `Re: ${old.subject}` : ""), a.body, { ...(old ? { threadId: old.threadId } : {}), to: a.to ?? old!.from, cc: a.cc ?? [], read: true, labels: [draft ? "Drafts" : "Sent"], draft });
    return mail.id;
  }
  #tool(name: string, a: any): any {
    switch (name) {
      case "search_email": {
        const words = String(a.query ?? "").toLowerCase().split(/\s+/).filter(Boolean);
        const fits = (m: M) => words.every((w) => (w === "in:inbox" ? m.labels.includes("Inbox") : w === "is:unread" ? !m.read : w.startsWith("from:") ? JSON.stringify(m.from).toLowerCase().includes(w.slice(5)) : /^\w+:/.test(w) ? true : `${m.subject} ${m.text}`.toLowerCase().includes(w)));
        return { results: this.mails.filter(fits).reverse().slice(0, a.limit ?? 10).map((m) => this.#show(m, false)), hasMore: false, nextCursor: null };
      }
      case "read_email": return this.#show(this.#mail(a.id), true);
      case "read_thread": return this.mails.filter((m) => m.threadId === a.threadId).map((m) => this.#show(m, true));
      case "list_identities": return [{ email: OWNER, name: "Sam", isDefault: true }];
      case "search_contacts": return { results: this.contacts.filter((c) => JSON.stringify(c).toLowerCase().includes(String(a.query).toLowerCase())).map((c) => ({ kind: "individual", id: c.name, ...c })), hasMore: false, nextCursor: null };
      case "search_events": return this.events.filter((e) => e.start >= a.after && e.start < a.before).sort((x, y) => x.start.localeCompare(y.start)).slice(0, a.limit).map((e) => ({ ...e, virtualLocations: null }));
      case "send_email": return { emailId: this.#compose(a, false), submissionId: "S1" };
      case "draft_email": return { id: this.#compose(a, true) };
      case "archive_email": for (const id of a.ids) this.#mail(id).labels = this.#mail(id).labels.filter((l) => l !== "Inbox"); return { archived: a.ids };
      case "delete_email": for (const id of a.ids) this.#mail(id).labels = ["Trash"]; return { trashed: a.ids };
      case "update_email": {
        for (const label of [...(a.addLabels ?? []), ...(a.removeLabels ?? [])]) if (/^(inbox|sent|drafts|trash|spam|archive)$/i.test(label)) throw new Error("System labels can't be changed here");
        for (const id of a.ids) {
          const m = this.#mail(id);
          if (a.isRead !== undefined) m.read = a.isRead;
          if (a.isFlagged !== undefined) m.flagged = a.isFlagged;
          m.labels = [...new Set([...m.labels, ...(a.addLabels ?? [])])].filter((l) => !(a.removeLabels ?? []).includes(l));
        }
        return { updated: a.ids };
      }
      case "create_event": return { id: this.event(a.title, a.start.slice(0, 16), a.duration, { isAllDay: a.isAllDay, timeZone: a.timeZone ?? null, participants: a.participants ?? [], locations: a.location ? [a.location] : [], description: a.description ?? "" }).id };
      case "update_event": {
        const e = this.#event(a.id);
        Object.assign(e, { ...(a.start ? { start: a.start } : {}), ...(a.duration ? { duration: a.duration } : {}), ...(a.title ? { title: a.title } : {}), ...(a.location !== undefined ? { locations: a.location ? [a.location] : [] } : {}) });
        return { id: e.id };
      }
      case "delete_event": this.#event(a.id); this.events = this.events.filter((e) => e.id !== a.id); return { id: a.id, deleted: true };
      default: throw new Error(`Unknown tool ${name}`);
    }
  }
}
