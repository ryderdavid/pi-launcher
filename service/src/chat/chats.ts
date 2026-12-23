// The live conversation. What happens in a run is written down as numbered AG-UI events, and every
// screen follows from the last number it has. A run never depends on anyone watching.
import type { ServerResponse } from "node:http";
import { type AGUIEvent, EventType, PROTOCOL_VERSION } from "@ag-ui/core";
import { z } from "zod";
import { type Level, strictest } from "../actions/types.ts";
import type { Core } from "../core.ts";
import type { Why } from "../evidence.ts";
import { type FromPi, HAND_OVER, PROPOSE, SHOW_BLOCKS, SHOW_WHY } from "../pi/protocol.ts";
import { besideThem, inTheirBlocks, keep, without } from "../prompts.ts";
import type { Runs } from "../runs.ts";
import type { ChatRow, ConversationRow, ItemRow, RunRow, RunStatus } from "../store.ts";
import { newId, ServiceError, short } from "../util.ts";
import { type Block, surface } from "./blocks.ts";
import { route, workFor } from "./routing.ts";

const Id = z.string().regex(/^[\w-]{8,64}$/);
/** AG-UI's own input. What it can't do is said plainly: no tools, no approvals. */
export const RunInput = z.object({
  threadId: Id,
  runId: Id,
  messages: z.array(z.object({ id: z.string().optional(), role: z.string(), content: z.unknown() })).min(1),
  tools: z.array(z.unknown()).default([]),
  context: z.array(z.object({ description: z.string().max(400), value: z.string().max(4000) })).max(6).default([]),
  resume: z.array(z.unknown()).default([]),
  forwardedProps: z.object({
    role: z.string().optional(), keep: z.boolean().optional(),
    /** The web page beside the conversation, as the owner sees it. */
    page: z.object({ url: z.url({ protocol: /^https?$/ }).max(4000), title: z.string().max(500).default(""), text: z.string().max(100_000) }).optional(),
  }).default({}),
});
export type RunInput = z.infer<typeof RunInput>;

type Row = { seq: number; run_id: string; type: string; key: string | null; body: string };
export type Numbered = { seq: number; run: string; body: string };
type Follower = { /** The phone it goes to, if it is one. */ phone?: string | undefined; chat: string; send: (event: Numbered) => void; close: () => void };
/** A message being written: what is held back until its word is complete. */
type Writing = { id: string; held: string; timer: NodeJS.Timeout | undefined; at: number };
export type ChatView = { id: string; title: string; role: string; running: string | null; createdAt: number; updatedAt: number; last: string | null };

const ENDED: RunStatus[] = ["waiting", "done", "failed", "timed_out", "turn_limit", "capped", "interrupted", "stopped"];
const FLUSH_MS = 50;
/** Tools whose result shows for itself. */
const QUIET = new Set([PROPOSE, HAND_OVER, SHOW_BLOCKS, SHOW_WHY]);

export class Chats {
  readonly #core: Core;
  readonly #runs: Runs;
  readonly #followers = new Set<Follower>();
  readonly #writing = new Map<string, Writing>();
  /** A role that may be picked without the owner naming it. */
  awake: (name: string) => { work: RunRow["work"] } | undefined = (name) => this.#core.roles.get(name);
  /** Called when the first screen starts to follow a chat, and when the last one stops. */
  watchedChanged: (chatId: string) => void = () => {};

  constructor(core: Core, runs: Runs) {
    this.#core = core;
    this.#runs = runs;
    core.bus.on("run", (runId, event) => this.#heard(runId, event));
    core.bus.on("change", ({ kind, id }) => kind === "run" && this.#runChanged(id));
  }

  // ---- Speaking ----

  /** The owner says something. The same runId again is the same message, so a phone can safely retry. */
  say(input: RunInput): { chat: string; run: string; role: string } {
    const { db, now, roles } = this.#core;
    if (input.tools.length) throw new ServiceError(403, "no_client_tools", "A role's tools are set on the Mac. They can't be sent along.");
    if (input.resume.length) throw new ServiceError(403, "no_approvals_here", "Approvals don't go through the chat. Answer the card instead.");
    const last = input.messages.at(-1)!;
    const said = typeof last.content === "string" ? last.content.trim() : "";
    if (last.role !== "user" || !said) throw new ServiceError(400, "invalid", "The last message has to be the owner's, in words.");
    if (said.length > 50_000) throw new ServiceError(400, "too_long", "That is too long to send. Shorten it to 50,000 characters.");
    const before = db.get<RunRow & { chat_id: string }>("SELECT r.*, c.chat_id FROM runs r JOIN conversations c ON c.id=r.conversation_id WHERE r.id=?", input.runId);
    if (before) {
      if (before.chat_id !== input.threadId || before.said !== said) throw new ServiceError(409, "run_taken", "That message id was already used for something else.");
      return { chat: before.chat_id, run: before.id, role: before.role };
    }
    const wanted = input.forwardedProps.role;
    if (wanted && !roles.get(wanted)) throw new ServiceError(400, "no_role", `There is no role "${wanted}".`);

    let pageSource = 0;
    const role = db.tx(() => {
      const chat = db.get<ChatRow>("SELECT * FROM chats WHERE id=?", input.threadId);
      const { page } = input.forwardedProps;
      const found = route(said, this.awake);
      // The page is already here, so nobody has to go and find it.
      const guess = page && found.role === "scout" && roles.get("desk") ? { role: "desk", work: "quick" as const } : found;
      const name = wanted ?? chat?.role ?? guess.role;
      if (!chat) db.insert("chats", { id: input.threadId, title: short(said, 80), role: name, spoken: 1, created_at: now(), updated_at: now() });
      else db.update("chats", chat.id, { role: name, spoken: 1, updated_at: now() });
      const known = input.forwardedProps.keep ? undefined : this.#conversation(input.threadId, name);
      let beside = "";
      if (page) {
        // A page can be hostile, or show something of the owner's own.
        db.run("UPDATE chats SET floor='ask', private=1 WHERE id=?", input.threadId);
        this.#runs.see(input.threadId, page.url);
        const title = page.title.trim() || new URL(page.url).hostname;
        const { n } = this.#runs.evidence.put(input.threadId, input.runId, "page", undefined, { title, detail: new URL(page.url).hostname.replace(/^www\./, ""), url: page.url, text: page.text });
        const heard = known && db.get("SELECT 1 FROM heard WHERE conversation_id=? AND n=?", known.id, n);
        beside = `\n\n${besideThem(n, { title, url: page.url }, heard ? null : page.text)}`;
        pageSource = n;
      }
      this.#runs.add({
        id: input.runId, kind: input.forwardedProps.keep ? "keep" : "owner", lane: "talk", role: name, said, chatId: input.threadId, ...(known ? { conversationId: known.id } : {}),
        work: workFor(known?.work, wanted && wanted !== guess.role ? { role: wanted, work: roles.get(wanted)!.work } : guess, roles.get(name)!),
        prompt: input.forwardedProps.keep ? keep(said, name) : `${said}${input.context.length ? `\n\n${inTheirBlocks(input.context)}` : ""}${beside}`,
      });
      if (pageSource) db.run("INSERT OR IGNORE INTO heard(conversation_id,n) SELECT conversation_id,? FROM runs WHERE id=?", pageSource, input.runId);
      return name;
    });
    return { chat: input.threadId, run: input.runId, role };
  }

  /** Another role takes over what the owner last said. */
  giveTo(chatId: string, roleName: string): { chat: string; run: string; role: string } {
    const { db, now, roles } = this.#core;
    const chat = this.#chat(chatId);
    const role = roles.get(roleName);
    if (!role) throw new ServiceError(400, "no_role", `There is no role "${roleName}".`);
    const last = db.get<RunRow>("SELECT r.* FROM runs r JOIN conversations c ON c.id=r.conversation_id WHERE c.chat_id=? AND r.said IS NOT NULL ORDER BY r.queued_at DESC, r.rowid DESC", chat.id);
    if (!last) throw new ServiceError(409, "nothing_said", "There is nothing to hand over yet.");
    if (last.role === roleName) return { chat: chatId, run: last.id, role: roleName };
    this.stop(chatId);
    const known = this.#conversation(chatId, roleName);
    db.update("chats", chatId, { role: roleName, updated_at: now() });
    const run = this.#runs.add({ kind: "owner", lane: "talk", role: roleName, work: role.work, said: last.said, prompt: last.said!, chatId, ...(known ? { conversationId: known.id } : {}) });
    return { chat: chatId, run, role: roleName };
  }

  /** Works the last answer out again, without the sources the owner doesn't count. The list replaces the one before. */
  leaveOut(chatId: string, numbers: number[]): { chat: string; run: string; role: string } {
    const { db } = this.#core;
    const chat = this.#chat(chatId);
    const { evidence } = this.#runs;
    const all = evidence.of(chatId);
    const left = numbers.map((n) => all.find((row) => row.n === n)?.what);
    if (left.includes(undefined)) throw new ServiceError(404, "no_source", "There is no such source.");
    const what = [...new Set(left as string[])].sort();
    const last = db.get<RunRow & { without: string | null }>("SELECT r.*, c.without FROM runs r JOIN conversations c ON c.id=r.conversation_id WHERE c.chat_id=? AND r.kind!='keep' ORDER BY r.queued_at DESC, r.rowid DESC", chatId);
    const said = db.all<{ said: string }>("SELECT r.said FROM runs r JOIN conversations c ON c.id=r.conversation_id WHERE c.chat_id=? AND r.said IS NOT NULL AND r.kind!='keep' ORDER BY r.queued_at DESC, r.rowid DESC LIMIT 6", chatId).map((row) => row.said).reverse();
    if (!last || !said.length) throw new ServiceError(409, "nothing_said", "There is no answer to work out again.");
    if (JSON.stringify(what) === (last.without ?? "[]")) return { chat: chatId, run: last.id, role: last.role };
    this.stop(chatId);
    // Whoever read what changes here works it out again, from what was read by them. What another role read stays with that role:
    // private things never reach the one that reads the web, and web pages never reach one that may act by itself.
    const before = new Set(JSON.parse(last.without ?? "[]") as string[]);
    const moved = all.filter((row) => before.has(row.what) !== what.includes(row.what));
    const readers = new Set(moved.map((row) => db.get<{ role: string }>("SELECT role FROM runs WHERE id=?", row.run_id)?.role).filter((r) => r !== undefined));
    const role = readers.size && !readers.has(last.role) ? [...readers].at(-1)! : last.role;
    const its = db.get<RunRow>("SELECT r.* FROM runs r JOIN conversations c ON c.id=r.conversation_id WHERE c.chat_id=? AND r.role=? AND r.kind!='keep' ORDER BY r.queued_at DESC, r.rowid DESC", chatId, role) ?? last;
    const mine = evidence.standing(chatId, what, role);
    const floors = mine.map((row) => db.get<{ floor: Level }>("SELECT floor FROM runs WHERE id=?", row.run_id)?.floor);
    const run = this.#runs.add({ kind: "owner", lane: "talk", role, work: its.work, floor: strictest(its.floor, ...floors), prompt: without(said, mine.filter((row) => row.text !== null)), chatId, without: what });
    return { chat: chatId, run, role };
  }

  stop(chatId: string): void {
    for (const { id } of this.#active(chatId)) this.#runs.stop(id);
  }
  #active(chatId: string): { id: string }[] {
    return this.#core.db.all<{ id: string }>("SELECT r.id FROM runs r JOIN conversations c ON c.id=r.conversation_id WHERE c.chat_id=? AND r.status IN ('queued','running') ORDER BY r.queued_at DESC, r.rowid DESC", chatId);
  }
  /** This role's latest conversation in the chat, which a follow-up goes on with. */
  #conversation(chatId: string, role: string): (ConversationRow & { work: RunRow["work"] }) | undefined {
    return this.#core.db.get("SELECT c.*, (SELECT work FROM runs WHERE conversation_id=c.id ORDER BY queued_at DESC, rowid DESC) work FROM conversations c WHERE chat_id=? AND role=? AND EXISTS (SELECT 1 FROM runs WHERE conversation_id=c.id AND kind!='keep') AND coalesce(c.without,'')=(SELECT coalesce(without,'') FROM conversations WHERE chat_id=c.chat_id ORDER BY created_at DESC, rowid DESC) ORDER BY created_at DESC, rowid DESC", chatId, role);
  }

  // ---- Writing down what happens ----

  #emit(run: RunRow, event: AGUIEvent, key?: string): void {
    const { db } = this.#core;
    const chat = this.chatOf(run);
    const body = JSON.stringify({ ...event, timestamp: this.#core.now() });
    const seq = db.tx(() => {
      const { last_seq } = db.get<ChatRow>("UPDATE chats SET last_seq=last_seq+1, updated_at=? WHERE id=? RETURNING *", this.#core.now(), chat)!;
      db.insert("events", { chat_id: chat, seq: last_seq, run_id: run.id, type: event.type, key: key ?? null, body });
      return last_seq;
    });
    for (const follower of [...this.#followers]) if (follower.chat === chat) follower.send({ seq, run: run.id, body });
  }
  chatOf(run: Pick<RunRow, "conversation_id">): string {
    return this.#core.db.get<ConversationRow>("SELECT * FROM conversations WHERE id=?", run.conversation_id)!.chat_id!;
  }
  #row(runId: string): RunRow | undefined {
    return this.#core.db.get<RunRow>("SELECT * FROM runs WHERE id=?", runId);
  }
  #has(runId: string, ...types: string[]): boolean {
    return this.#core.db.get(`SELECT 1 FROM events WHERE run_id=? AND type IN (${types.map(() => "?").join()})`, runId, ...types) !== undefined;
  }

  #runChanged(id: string): void {
    const run = this.#row(id);
    if (!run || run.status === "queued") return;
    if (!this.#has(id, "RUN_STARTED")) this.#started(run);
    if (ENDED.includes(run.status) && !this.#has(id, "RUN_FINISHED", "RUN_ERROR")) this.#finished(run);
  }

  #started(run: RunRow): void {
    const thread = this.chatOf(run);
    this.#emit(run, {
      type: EventType.RUN_STARTED, threadId: thread, runId: run.id, protocolVersion: PROTOCOL_VERSION, ...(run.from_run ? { parentRunId: run.from_run } : {}),
      ...(run.said ? { input: { threadId: thread, runId: run.id, messages: [{ id: `said_${run.id}`, role: "user", content: run.said }], tools: [], context: [] } } : {}),
      metadata: { role: run.role, work: run.work, kind: run.kind },
    } as AGUIEvent);
    // The page it was asked about, and what the owner doesn't count.
    for (const { n } of this.#runs.evidence.of(thread).filter((row) => row.run_id === run.id)) this.found(run.id, n);
    if (run.kind === "owner" && !run.said) {
      const left = JSON.parse(this.#core.db.get<ConversationRow>("SELECT * FROM conversations WHERE id=?", run.conversation_id)?.without ?? "[]") as string[];
      this.#activity(run, `out_${run.id}`, "pi.without", { sources: this.#runs.evidence.of(thread).filter((row) => left.includes(row.what)).map(({ n, title }) => ({ n, title })) });
    }
  }

  #heard(runId: string, event: FromPi): void {
    const run = this.#row(runId);
    if (!run) return;
    switch (event.t) {
      case "delta": {
        if (event.kind !== "text" || !event.text) return;
        let writing = this.#writing.get(runId);
        if (!writing) {
          this.#writing.set(runId, (writing = { id: newId("msg"), held: "", timer: undefined, at: 0 }));
          this.#emit(run, { type: EventType.TEXT_MESSAGE_START, messageId: writing.id, role: "assistant" } as AGUIEvent, writing.id);
        }
        writing.held += event.text;
        writing.timer ??= setTimeout(() => this.#flush(runId, false), FLUSH_MS);
        return;
      }
      case "message":
        // One that broke off is followed by a new try, so the app drops it when that comes.
        return this.#closeMessage(run, event.stop === "error");
      case "tool_start":
        if (QUIET.has(event.name)) return;
        this.#emit(run, { type: EventType.TOOL_CALL_START, toolCallId: event.id, toolCallName: event.name, metadata: { label: this.#core.tools.label(event.name, event.args) } } as AGUIEvent, event.id);
        this.#emit(run, { type: EventType.TOOL_CALL_ARGS, toolCallId: event.id, delta: short(JSON.stringify(event.args ?? {}), 2000) } as AGUIEvent);
        return this.#emit(run, { type: EventType.TOOL_CALL_END, toolCallId: event.id } as AGUIEvent);
      case "tool_end":
        if (event.name === PROPOSE) return this.#doneAlone(run);
        if (QUIET.has(event.name)) return;
        // What it read stays on the Mac. The phone only shows how it went.
        return this.#emit(run, { type: EventType.TOOL_CALL_RESULT, messageId: `res_${event.id}`, toolCallId: event.id, role: "tool", content: event.failed ? short(event.text, 200) || "It didn't work." : "Done", metadata: { failed: event.failed } } as AGUIEvent);
    }
  }

  /** Whole words only, unless the message is complete. */
  #flush(runId: string, all: boolean): void {
    const writing = this.#writing.get(runId);
    const run = this.#row(runId);
    if (!writing || !run) return;
    clearTimeout(writing.timer);
    writing.timer = undefined;
    const upTo = all ? writing.held.length : writing.held.length > 80 ? writing.held.length : Math.max(writing.held.lastIndexOf(" "), writing.held.lastIndexOf("\n")) + 1;
    if (upTo === 0) return;
    const delta = writing.held.slice(0, upTo);
    writing.held = writing.held.slice(upTo);
    this.#emit(run, { type: EventType.TEXT_MESSAGE_CONTENT, messageId: writing.id, delta } as AGUIEvent);
  }
  #closeMessage(run: RunRow, broken: boolean): void {
    const writing = this.#writing.get(run.id);
    if (!writing) return;
    this.#flush(run.id, true);
    this.#writing.delete(run.id);
    this.#emit(run, { type: EventType.TEXT_MESSAGE_END, messageId: writing.id, ...(broken ? { metadata: { broken: true } } : {}) } as AGUIEvent, writing.id);
  }

  #activity(run: RunRow, id: string, activityType: string, content: Record<string, unknown>): void {
    if (this.#core.db.get("SELECT 1 FROM events WHERE run_id=? AND type='ACTIVITY_SNAPSHOT' AND key=?", run.id, id)) return;
    this.#emit(run, { type: EventType.ACTIVITY_SNAPSHOT, messageId: id, activityType, content, replace: true } as AGUIEvent, id);
  }
  /** Things done without asking, each with its way back. */
  #doneAlone(run: RunRow): void {
    for (const item of this.#core.db.all<ItemRow>("SELECT * FROM items WHERE run_id=? AND card_id IS NULL AND (status NOT IN ('approved','executing') OR not_before IS NOT NULL) ORDER BY position", run.id)) this.#activity(run, item.id, "pi.item", { item: item.id });
  }
  /** Called by the blocks tool, once the blocks are checked. */
  show(runId: string, blocks: Block[]): void {
    const run = this.#row(runId);
    if (!run) return;
    this.#flush(runId, true);
    const id = newId("srf");
    this.#activity(run, id, "a2ui-surface", { a2ui_operations: surface(id, blocks) });
  }

  /** Something was read. Only its name goes to the phone. */
  found(runId: string, n: number): void {
    const run = this.#row(runId);
    if (run) this.#activity(run, `src_${run.id}_${n}`, "pi.source", { ...this.#runs.evidence.view(this.chatOf(run), n) });
  }
  /** Called by show_why, once its quotes are looked up. */
  why(runId: string, why: Why): void {
    const run = this.#row(runId);
    if (!run) return;
    this.#flush(runId, true);
    this.#activity(run, newId("why"), "pi.why", { ...why });
  }

  #finished(run: RunRow): void {
    const { db } = this.#core;
    this.#closeOpen(run);
    this.#doneAlone(run);
    const card = db.get<{ id: string }>("SELECT id FROM cards WHERE run_id=? AND status!='collecting'", run.id);
    // It only says there is a card. The card itself, and the yes, go through the approvals API.
    if (card) this.#activity(run, card.id, "pi.card", { card: card.id });
    const passed = db.get<RunRow>("SELECT * FROM runs WHERE from_run=? AND kind='handover' AND NOT EXISTS (SELECT 1 FROM events e WHERE e.key='to_'||runs.id)", run.id);
    if (passed) this.#activity(run, `to_${passed.id}`, "pi.handover", { from: run.role, to: passed.role });
    const ids = { threadId: this.chatOf(run), runId: run.id };
    if (run.status === "waiting" || run.status === "done") this.#emit(run, { type: EventType.RUN_FINISHED, ...ids, outcome: { type: "success" } } as AGUIEvent);
    else if (run.status === "stopped") this.#emit(run, { type: EventType.RUN_FINISHED, ...ids, outcome: { type: "cancelled" } } as AGUIEvent);
    else this.#emit(run, { type: EventType.RUN_ERROR, message: plainly(run), code: run.status, metadata: { runId: run.id } } as AGUIEvent);
  }
  /** Also for a run that a crash cut off, when only the saved events know what was open. */
  #closeOpen(run: RunRow): void {
    if (this.#writing.has(run.id)) return this.#closeMessage(run, false);
    const open = this.#core.db.get<Row>("SELECT * FROM events s WHERE run_id=? AND type='TEXT_MESSAGE_START' AND NOT EXISTS (SELECT 1 FROM events e WHERE e.run_id=s.run_id AND e.type='TEXT_MESSAGE_END' AND e.key=s.key)", run.id);
    if (open) this.#emit(run, { type: EventType.TEXT_MESSAGE_END, messageId: open.key! } as AGUIEvent, open.key!);
  }

  /** After a restart: runs that ended while nobody could write it down. */
  recover(): void {
    for (const { id } of this.#core.db.all<{ id: string }>("SELECT DISTINCT s.run_id id FROM events s WHERE s.type='RUN_STARTED' AND NOT EXISTS (SELECT 1 FROM events e WHERE e.run_id=s.run_id AND e.type IN ('RUN_FINISHED','RUN_ERROR'))")) this.#runChanged(id);
  }

  // ---- Following ----

  watched(chatId: string): boolean {
    return [...this.#followers].some((f) => f.chat === chatId);
  }
  /** Sends what came after `after`, then everything new, until the screen goes away. */
  follow(chatId: string, after: number, response: ServerResponse, only?: string, phone?: string): void {
    this.#chat(chatId);
    response.writeHead(200, { "content-type": "text/event-stream", "cache-control": "no-store", "x-accel-buffering": "no" });
    response.write(": hello\n\n");
    const first = !this.watched(chatId);
    const beat = setInterval(() => response.write(": still here\n\n"), 15_000);
    const follower: Follower = {
      chat: chatId, phone,
      send: ({ seq, run, body }) => {
        if (only && run !== only) return;
        response.write(`id: ${seq}\ndata: ${body}\n\n`);
        if (only && /^\{"type":"RUN_(FINISHED|ERROR)"/.test(body)) follower.close();
      },
      close: () => {
        clearInterval(beat);
        if (!this.#followers.delete(follower)) return;
        response.end();
        if (!this.watched(chatId)) this.watchedChanged(chatId);
      },
    };
    this.#followers.add(follower);
    response.on("close", follower.close);
    for (const row of this.#core.db.all<Row>("SELECT * FROM events WHERE chat_id=? AND seq>? ORDER BY seq", chatId, after)) follower.send({ seq: row.seq, run: row.run_id, body: row.body });
    if (first) this.watchedChanged(chatId);
  }
  /** This phone no longer belongs here, so its open lines end now. */
  hangUp(phone: string): void {
    for (const follower of [...this.#followers]) if (follower.phone === phone) follower.close();
  }
  close(): void {
    for (const writing of this.#writing.values()) clearTimeout(writing.timer);
    for (const follower of [...this.#followers]) follower.close();
  }

  // ---- Reading ----

  view(id: string): ChatView {
    const chat = this.#chat(id);
    const last = this.#core.db.get<{ result: string }>("SELECT r.result FROM runs r JOIN conversations c ON c.id=r.conversation_id WHERE c.chat_id=? AND r.result IS NOT NULL ORDER BY r.queued_at DESC, r.rowid DESC", id);
    return { id, title: chat.title, role: chat.role, running: this.#active(id)[0]?.id ?? null, createdAt: chat.created_at, updatedAt: chat.updated_at, last: last ? short(last.result, 200) : null };
  }
  list(): ChatView[] {
    return this.#core.db.all<{ id: string }>("SELECT id FROM chats WHERE spoken=1 ORDER BY updated_at DESC LIMIT 100").map((row) => this.view(row.id));
  }
  #chat(id: string): ChatRow {
    const chat = this.#core.db.get<ChatRow>("SELECT * FROM chats WHERE id=?", id);
    if (!chat) throw new ServiceError(404, "no_chat", "There is no such conversation.");
    return chat;
  }
}

/** One sentence the owner can use. What the provider really said stays in the run. */
function plainly(run: RunRow): string {
  if (run.status !== "failed") return run.reason ?? "It stopped before it was finished.";
  const why = run.reason ?? "";
  if (/credit|balance|quota|billing|402/i.test(why)) return "The model's account is out of credit.";
  if (/didn't fit twice|tool it may not have/.test(why)) return why;
  return "The model couldn't be reached.";
}
