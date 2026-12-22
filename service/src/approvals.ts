// Pi proposes, the owner decides, the service acts. An action starts at most once.
import { z } from "zod";
import { type About, type Action, LEVELS, type Level, type Place, strictest, type Told, UnknownOutcome } from "./actions/types.ts";
import type { Core } from "./core.ts";
import { jsonSchema } from "./tools/types.ts";
import { addresses } from "./addresses.ts";
import type { ToolAnswer, ToolSpec } from "./pi/protocol.ts";
import { PROPOSE } from "./pi/protocol.ts";
import { followUp, trialNote } from "./prompts.ts";
import type { Role } from "./roles.ts";
import { type CardRow, type ItemRow, type ItemStatus, type RunRow, settled } from "./store.ts";
import { canonical, message, newId, ServiceError, sha256 } from "./util.ts";

const MAX_ITEMS = 20;
const Proposal = z.strictObject({
  items: z.array(z.strictObject({ action: z.string(), args: z.unknown() })).min(1).max(MAX_ITEMS),
  why: z.string().max(1000).optional(),
  next: z.string().max(1000).nullish(),
});

export const Decision = z.strictObject({
  digest: z.string(),
  /** The items to do. The rest are skipped. An empty list means no. */
  approve: z.array(z.string()),
  note: z.string().trim().max(2000).optional(),
  /** Kinds of action on this card to do without asking from now on. */
  always: z.array(z.string()).max(MAX_ITEMS).optional(),
  proof: z.unknown().optional(),
});
export type Decision = z.infer<typeof Decision>;

export type ItemView = {
  id: string; run: string; card: string | null; action: string; args: unknown; level: Level; status: ItemStatus; unknownOf: string | null; reason: string | null;
  title: string; lines: string[]; warn: string[]; verb: string; canUndo: boolean; canStopUntil: number | null; edited: boolean; at: number;
  /** Where it goes in their day, if it has a time. */
  place: Place | null;
  /** What the owner can correct, and whether this kind may stop asking. */
  fields: { key: string; label: string; long: boolean; value: string }[]; canAlways: boolean;
  /** What a fingerprint must sign before this is tried again. */
  againDigest: string | null;
};
const againDigest = (item: ItemRow): string => sha256(`${item.id}:again:${item.updated_at}`);
export type CardView = {
  id: string; run: string; role: string; chat: string; status: string; digest: string;
  /** The role that passed this on, whose reading may have led to it. */
  askedBy: string | null;
  items: ItemView[]; needsFingerprint: boolean;
  /** Pi's words, not checked by the service. */
  fromPi: { why: string | null; next: string | null };
  note: string | null; createdAt: number; expiresAt: number; decidedAt: number | null; followUp: string | null;
};

type Enqueue = (run: { kind: "followup"; from: RunRow; cardId: string; prompt: string }) => string;

export class Approvals {
  readonly #core: Core;
  readonly #enqueue: Enqueue;
  /** One proposal at a time for each run, so calls sent together end up on one card. */
  readonly #turns = new Map<string, Promise<unknown>>();
  readonly #timers = new Set<NodeJS.Timeout>();
  readonly #working = new Map<string, Promise<void>>();
  readonly #active = new Set<Promise<unknown>>();
  #closed = false;

  constructor(core: Core, enqueue: Enqueue) {
    this.#core = core;
    this.#enqueue = enqueue;
  }

  // ---- What Pi is offered ----

  toolFor(names: string[]): ToolSpec {
    const actions = names.map((name) => this.#action(name));
    return {
      name: PROPOSE,
      description: `Ask the service to do one or more things. This is the only way to do anything. The actions you can propose:\n${actions.map((a) => `- ${a.name}: ${a.description}`).join("\n")}`,
      parameters: {
        type: "object",
        additionalProperties: false,
        required: ["items"],
        properties: {
          items: {
            type: "array", minItems: 1, maxItems: MAX_ITEMS,
            items: {
              anyOf: actions.map((a) => ({
                type: "object", additionalProperties: false, required: ["action", "args"],
                properties: { action: { type: "string", enum: [a.name] }, args: jsonSchema(a.schema) },
              })),
            },
          },
          why: { type: "string", description: "One short sentence for the owner: the reason." },
          next: { type: "string", description: "What you will do after the owner says yes, in one short sentence. Leave out if nothing." },
        },
      },
    };
  }

  // ---- Proposing ----

  /** `misfit` means the call didn't fit and nothing was done. The caller counts those. */
  propose(run: RunRow, role: Role, callId: string, input: unknown): Promise<ToolAnswer & { misfit?: boolean }> {
    const turn = (this.#turns.get(run.id) ?? Promise.resolve()).catch(() => {}).then(() => this.#propose(run, role, callId, input));
    this.#turns.set(run.id, turn);
    return turn;
  }

  async #propose(run: RunRow, role: Role, callId: string, input: unknown): Promise<ToolAnswer & { misfit?: boolean }> {
    const { db, now, config } = this.#core;
    const before = db.get<{ answer: string }>("SELECT answer FROM proposals WHERE run_id=? AND call_id=?", run.id, callId);
    if (before) return JSON.parse(before.answer) as ToolAnswer;

    const misfit = (why: string) => ({ text: `Nothing was done. ${why} Correct it and call ${PROPOSE} once more.`, failed: true, misfit: true });
    const parsed = Proposal.safeParse(input);
    if (!parsed.success) return misfit(`The call doesn't fit: ${firstIssue(parsed.error)}.`);
    const may = run.kind === "keep" ? ["job.create"] : run.kind === "change" ? ["job.change"] : role.actions;
    const checked: { action: Action; args: unknown; facts: unknown }[] = [];
    for (const [i, item] of parsed.data.items.entries()) {
      const action = may.includes(item.action) ? this.#core.actions.get(item.action) : undefined;
      if (!action) return misfit(`Item ${i + 1}: "${item.action.slice(0, 60)}" is not an action you can propose. You can propose: ${may.join(", ") || "none"}.`);
      const args = action.schema.safeParse(item.args);
      if (!args.success) return misfit(`Item ${i + 1} (${action.name}): ${firstIssue(args.error)}.`);
      if (action.mayUse && !action.mayUse(args.data, role.name)) return misfit(`Item ${i + 1}: you can't use that. Look at what you have first.`);
      if (run.kind === "change" && (args.data as { job: string }).job !== run.about_job) return misfit(`Item ${i + 1}: only the job the owner is looking at can be changed here.`);
      checked.push({ action, args: args.data, facts: null });
    }
    // Looked up by the service, never taken from Pi.
    for (const [i, item] of checked.entries())
      try {
        item.facts = (await item.action.prepare?.(item.args, this.#about(run))) ?? null;
      } catch (error) {
        return { text: `Nothing was done. Item ${i + 1} (${item.action.name}): ${message(error)}`, failed: true };
      }

    // That can take a while. A run that was stopped meanwhile starts nothing any more, and asks for nothing.
    const over = () => this.stopping(run.id) || db.get<{ status: string }>("SELECT status FROM runs WHERE id=?", run.id)?.status !== "running";
    const stopped: ToolAnswer = { text: "Nothing was done. This was stopped.", failed: true };
    if (over()) return stopped;

    // A trial only writes down what it would do. There is no item, so nothing can ever carry it out.
    if (run.kind === "try") {
      db.tx(() => {
        let position = db.get<{ n: number }>("SELECT count(*) n FROM trials WHERE run_id=?", run.id)!.n;
        for (const { action, args, facts } of checked) db.insert("trials", { run_id: run.id, position: position++, action: action.name, level: this.levelOf(action, args, facts, run.floor, true), shown: JSON.stringify(action.show(args, facts)) });
        db.insert("proposals", { run_id: run.id, call_id: callId, answer: JSON.stringify({ text: trialNote }) });
      });
      return { text: trialNote };
    }

    const trusted = run.job_id !== null && db.get("SELECT 1 FROM jobs WHERE id=? AND alone='trust'", run.job_id) !== undefined;
    const saved = db.tx(() => {
      let direct = db.get<{ n: number }>("SELECT count(*) n FROM items WHERE run_id=? AND card_id IS NULL", run.id)!.n;
      let position = db.get<{ n: number }>("SELECT count(*) n FROM items WHERE run_id=?", run.id)!.n;
      const items = checked.map(({ action, args, facts }) => {
        // The owner's tap on "Keep doing it", or their words on a job's own page, were the yes for that one job, made from their words alone.
        let level = (run.kind === "keep" || run.kind === "change") && position === 0 && !(facts as Told | null)?.unseen?.length ? "direct" : this.levelOf(action, args, facts, run.floor, unattended(run) && !trusted);
        if (level === "direct" && ++direct > config.limits.directPerRun) level = "ask";
        const id = newId("it");
        const delay = delayOf(action, args, facts);
        const cardId = level === "direct" ? null : this.#collect(run, parsed.data.why, parsed.data.next ?? undefined, action);
        const row = { id, run_id: run.id, card_id: cardId, position: position++, action: action.name, args: canonical(args), facts: facts === null ? null : canonical(facts), level, status: cardId ? "pending" : "approved", not_before: cardId || !delay ? null : now() + delay, created_at: now(), updated_at: now() };
        db.insert("items", row);
        return { id, action, args, level, cardId, delay };
      });
      for (const cardId of new Set(items.map((i) => i.cardId))) if (cardId) this.#sign(cardId);
      return items;
    });

    const lines: string[] = [];
    for (const item of saved) {
      if (item.cardId) {
        lines.push(`${item.action.name}: waiting for the owner.`);
        continue;
      }
      if (item.delay) {
        this.#later(item.delay, item.id);
        this.#changed("item", item.id);
        lines.push(`${item.action.name}: it will be done in ${Math.round(item.delay / 1000)} seconds, unless the owner stops it. There is nothing more to do.`);
        continue;
      }
      if (over()) db.run("UPDATE items SET status='skipped', reason='You stopped it.', updated_at=? WHERE id=? AND status='approved'", now(), item.id);
      else await this.#carryOut(item.id);
      const row = this.#item(item.id);
      lines.push(`${item.action.name}: ${row.status}${row.status === "done" ? "" : `. ${row.reason ?? ""}`}${row.result && row.result !== "null" ? ` ${row.result.slice(0, 2000)}` : ""}`);
    }
    const asked = saved.some((item) => item.cardId);
    const answer: ToolAnswer = { text: asked ? `${lines.join("\n")}\nStop here. You will be told what the owner decides.` : lines.join("\n"), ...(asked ? { asked: true } : {}) };
    db.insert("proposals", { run_id: run.id, call_id: callId, answer: JSON.stringify(answer) });
    this.#core.log("proposed", { run: run.id, items: saved.length, asking: saved.filter((i) => i.cardId).length });
    return answer;
  }

  /** The one card of this run, made on first use. */
  #collect(run: RunRow, why: string | undefined, next: string | undefined, action: Action): string {
    const { db, now, config } = this.#core;
    const expires = now() + Math.min(action.expiresMs ?? Number.POSITIVE_INFINITY, config.limits.approvalDays * 86_400_000);
    const card = db.get<CardRow>("SELECT * FROM cards WHERE run_id=?", run.id);
    if (!card) {
      const id = newId("card");
      db.insert("cards", { id, run_id: run.id, status: "collecting", digest: "", why: why ?? null, next: next ?? null, created_at: now(), expires_at: expires });
      return id;
    }
    const join = (a: string | null, b: string | undefined): string | null => (!b || a === b || a?.includes(b) ? a : a ? `${a} ${b}` : b);
    db.update("cards", card.id, { why: join(card.why, why), next: join(card.next, next), expires_at: Math.min(card.expires_at, expires) });
    return card.id;
  }

  /** The run has ended: show the card. Returns its id. Call inside the transaction that ends the run. */
  publish(runId: string): string | undefined {
    const { db } = this.#core;
    this.#turns.delete(runId);
    const card = db.get<CardRow>("SELECT * FROM cards WHERE run_id=?", runId);
    if (card?.status === "collecting") db.run("UPDATE cards SET status='pending' WHERE id=?", card.id);
    return card?.id;
  }

  // ---- Levels ----

  levelOf(action: Action, args: unknown, facts: unknown, floor: Level, alone = false): Level {
    const set = this.#core.db.get<{ level: Level }>("SELECT level FROM levels WHERE action=?", action.name)?.level;
    return strictest(set ?? (alone && action.askUnattended ? strictest("ask", action.level) : action.level), action.min, action.levelFor?.(args, facts), floor);
  }
  levels(): { action: string; label: string; description: string; level: Level; usual: Level; min: Level }[] {
    const set = new Map(this.#core.db.all<{ action: string; level: Level }>("SELECT * FROM levels").map((row) => [row.action, row.level]));
    return this.#core.actions.all().map((a) => ({ action: a.name, label: a.label ?? a.name, description: a.description, level: strictest(set.get(a.name) ?? a.level, a.min), usual: a.level, min: a.min }));
  }
  setLevel(name: string, level: Level): void {
    const action = this.#core.actions.get(name);
    if (!action) throw new ServiceError(404, "no_action", "There is no such action.");
    if (LEVELS.indexOf(level) < LEVELS.indexOf(action.min)) throw new ServiceError(403, "below_minimum", `${name} can't go below "${action.min}".`);
    // "Direct" is kept for one that asks when nobody is there: the owner chose it.
    if (level === action.level && !action.askUnattended) this.#core.db.run("DELETE FROM levels WHERE action=?", name);
    else this.#core.db.run("INSERT INTO levels(action,level) VALUES(?,?) ON CONFLICT(action) DO UPDATE SET level=excluded.level", name, level);
    this.#core.log("level_set", { action: name, level });
  }

  // ---- Deciding ----

  async decide(cardId: string, decision: Decision): Promise<CardView> {
    const { db, now } = this.#core;
    db.tx(() => {
      const card = this.#card(cardId);
      if (card.digest !== decision.digest) throw new ServiceError(409, "card_changed", "This card has changed since you saw it.", { card: this.view(cardId) });
      // A second tap, or a retry after a lost answer: show what the first one did.
      if (card.status === "decided" || card.status === "declined") return;
      if (card.status !== "pending" || now() >= card.expires_at) {
        if (card.status === "pending") this.#expire(card);
        return;
      }
      const items = this.#items(cardId);
      const chosen = new Set(decision.approve);
      for (const id of chosen) if (!items.some((item) => item.id === id)) throw new ServiceError(400, "no_item", "That item is not on this card.");
      const strict = items.filter((item) => chosen.has(item.id) && item.level === "fingerprint").map((item) => item.id);
      if (strict.length && !this.#core.checkProof(decision.proof, { digest: card.digest, items: [...chosen].sort() }))
        throw new ServiceError(403, "fingerprint", "This needs your fingerprint.", { items: strict });
      for (const name of new Set(decision.always)) {
        if (!items.some((item) => item.action === name && chosen.has(item.id) && this.itemView(item).canAlways)) throw new ServiceError(403, "below_minimum", "Pi has to keep asking about this one.");
        this.setLevel(name, "direct");
      }
      for (const item of items) {
        const yes = chosen.has(item.id);
        const delay = delayOf(this.#action(item.action), JSON.parse(item.args), factsOf(item));
        db.update("items", item.id, { status: yes ? "approved" : "skipped", not_before: yes && delay ? now() + delay : null, updated_at: now() });
      }
      db.update("cards", cardId, { status: chosen.size ? "decided" : "declined", note: decision.note || null, decided_at: now() });
      this.#afterItems(cardId);
    });
    const card = this.#card(cardId);
    if (card.status === "expired") throw new ServiceError(409, "expired", "This request is too old to approve. Ask Pi again if you still want it.", { card: this.view(cardId) });
    this.#changed("card", cardId);
    this.#core.log("decided", { card: cardId, status: card.status });
    // Usually quick. If not, the answer goes out now and the outcome follows.
    let timer: NodeJS.Timeout | undefined;
    await Promise.race([this.#work(cardId), new Promise((done) => (timer = setTimeout(done, 8000)))]);
    clearTimeout(timer);
    return this.view(cardId);
  }

  async edit(cardId: string, input: { digest: string; item: string; args: unknown }): Promise<CardView> {
    const { db, now } = this.#core;
    const before = this.#items(cardId).find((i) => i.id === input.item);
    const its = before && this.#action(before.action);
    const fits = its?.prepare ? its.schema.safeParse(input.args) : undefined;
    let facts: unknown = null;
    if (fits?.success)
      try {
        const about = this.#about(db.get<RunRow>("SELECT * FROM runs WHERE id=?", before!.run_id)!);
        // What the owner types here themselves is given by them.
        const theirs = addresses(before!.args);
        facts = (await its!.prepare!(fits.data, { ...about, unseen: (text) => about.unseen(text).filter((url) => theirs.includes(url)) })) ?? null;
      } catch (error) {
        throw new ServiceError(502, "not_checked", `${message(error)} Your words are still here, so try again in a moment.`);
      }
    db.tx(() => {
      const card = this.#card(cardId);
      if (card.digest !== input.digest) throw new ServiceError(409, "card_changed", "This card has changed since you saw it.", { card: this.view(cardId) });
      if (card.status !== "pending") throw new ServiceError(409, "decided", "This has been decided already.", { card: this.view(cardId) });
      const item = this.#items(cardId).find((i) => i.id === input.item);
      if (!item) throw new ServiceError(400, "no_item", "That item is not on this card.");
      const action = this.#action(item.action);
      const args = action.schema.safeParse(input.args);
      if (!args.success) throw new ServiceError(400, "invalid", firstIssue(args.error), { field: args.error.issues[0]?.path.join(".") ?? "" });
      const run = db.get<RunRow>("SELECT * FROM runs WHERE id=?", card.run_id)!;
      const version = db.get<{ n: number }>("SELECT count(*) n FROM item_versions WHERE item_id=?", item.id)!.n + 1;
      db.insert("item_versions", { item_id: item.id, version, args: item.args, level: item.level, digest: card.digest, at: now() });
      // An item on a card asks, whatever its action's usual level is.
      db.update("items", item.id, { args: canonical(args.data), facts: facts === null ? null : canonical(facts), level: strictest("ask", this.levelOf(action, args.data, facts, run.floor, unattended(run))), updated_at: now() });
      db.run("UPDATE cards SET version=version+1 WHERE id=?", cardId);
      this.#sign(cardId);
    });
    this.#changed("card", cardId);
    return this.view(cardId);
  }

  /** Stops an approved item that is still in its delay, such as a mail about to go. */
  async stop(itemId: string): Promise<ItemView> {
    const { db, now } = this.#core;
    const first = db.tx(() => {
      const item = this.#item(itemId);
      const stopped = db.run("UPDATE items SET status='skipped', reason='Stopped in time.', updated_at=? WHERE id=? AND status='approved' AND not_before>?", now(), itemId, now());
      if (!stopped && !(item.status === "skipped")) throw new ServiceError(409, "too_late", "It has already started.");
      if (stopped && item.card_id) this.#afterItems(item.card_id);
      return stopped === 1;
    });
    this.#changed("item", itemId);
    const item = this.#item(itemId);
    const action = this.#action(item.action);
    if (first && action.stopped) {
      const after = (async () => {
        const reason = await Promise.resolve(action.stopped!(JSON.parse(item.args), this.#context(item))).catch(() => "Stopped in time. The words couldn't be saved as a draft, but they are still here.");
        db.run("UPDATE items SET reason=?, updated_at=? WHERE id=? AND status='skipped'", reason, now(), itemId);
        this.#changed("item", itemId);
      })();
      let timer: NodeJS.Timeout | undefined;
      await Promise.race([this.#track(after), new Promise((done) => (timer = setTimeout(done, 5000)))]);
      clearTimeout(timer);
    }
    return this.itemView(this.#item(itemId));
  }

  async undo(itemId: string): Promise<ItemView> {
    const { db, now } = this.#core;
    const item = this.#item(itemId);
    const action = this.#action(item.action);
    if (!action.undo || action.canUndo?.(JSON.parse(item.args), factsOf(item)) === false) throw new ServiceError(409, "no_undo", "This can't be undone.");
    if (item.status === "done" && db.run("UPDATE items SET status='undoing', updated_at=? WHERE id=? AND status='done'", now(), itemId)) {
      await this.#track(this.#attempt(item, "undo", () => action.undo!(JSON.parse(item.args), item.result === null ? null : JSON.parse(item.result), this.#context(item))));
    } else if (item.status !== "undone" && item.status !== "undoing") throw new ServiceError(409, "not_done", "There is nothing to undo.");
    return this.itemView(this.#item(itemId));
  }

  async settle(itemId: string, answer: "happened" | "didnt" | "again", proof?: unknown): Promise<ItemView> {
    const { db, now } = this.#core;
    const item = this.#item(itemId);
    if (item.status !== "unknown") return this.itemView(item);
    const wasUndo = item.unknown_of === "undo";
    if (answer === "again" && item.level === "fingerprint" && !wasUndo && !this.#core.checkProof(proof, { digest: againDigest(item), items: [itemId] }))
      throw new ServiceError(403, "fingerprint", "This needs your fingerprint.", { items: [itemId], digest: againDigest(item) });
    const status: ItemStatus = wasUndo ? (answer === "happened" ? "undone" : "done") : answer === "happened" ? "done" : answer === "again" ? "approved" : "failed";
    const claimed = db.tx(() => {
      const changed = db.run("UPDATE items SET status=?, unknown_of=NULL, not_before=NULL, reason=?, updated_at=? WHERE id=? AND status='unknown'",
        status, status === "failed" ? "You said it didn't happen." : null, now(), itemId);
      if (changed && item.card_id) this.#afterItems(item.card_id);
      return changed === 1;
    });
    this.#core.log("settled", { item: itemId, answer });
    if (claimed && answer === "again") {
      if (wasUndo) return this.undo(itemId);
      await this.#carryOut(itemId);
    }
    this.#changed("item", itemId);
    return this.itemView(this.#item(itemId));
  }

  // ---- Acting ----

  /** Carries out what is approved on a card, one item after another. Safe to call again at any time. */
  #work(cardId: string): Promise<void> {
    const running = this.#working.get(cardId);
    if (running) return running;
    const work = (async () => {
      for (const item of this.#items(cardId)) {
        if (item.status !== "approved" || this.#closed) continue;
        const wait = (item.not_before ?? 0) - this.#core.now();
        if (wait > 0) this.#later(wait, item.id);
        else await this.#carryOut(item.id);
      }
    })().finally(() => this.#working.delete(cardId));
    this.#working.set(cardId, work);
    return work;
  }

  #later(wait: number, itemId: string): void {
    const timer = setTimeout(() => {
      this.#timers.delete(timer);
      if (!this.#closed) void this.#carryOut(itemId);
    }, wait);
    this.#timers.add(timer);
  }

  /** Never fails: what couldn't be written down is looked at again after the next start. */
  #carryOut(itemId: string): Promise<void> {
    return this.#track(this.#start(itemId)).catch((error) => this.#core.log("item_not_written", { item: itemId, why: message(error) }));
  }
  /** Actions under way, so that a normal stop can wait for them. */
  #track<T>(work: Promise<T>): Promise<T> {
    this.#active.add(work);
    return work.finally(() => this.#active.delete(work));
  }

  async #start(itemId: string): Promise<void> {
    const { db, now } = this.#core;
    const item = this.#item(itemId);
    const action = this.#action(item.action);
    const args = JSON.parse(item.args);
    let stop: string | undefined;
    try {
      stop = await action.recheck?.(args, this.#context(item));
    } catch (error) {
      stop = message(error);
    }
    if (stop !== undefined) {
      this.#finish(item, "approved", { status: "failed", reason: stop });
      return;
    }
    // Written and flushed first. Whoever changes this row owns the one attempt.
    if (!db.run("UPDATE items SET status='executing', updated_at=? WHERE id=? AND status='approved'", now(), itemId)) return;
    await this.#attempt(item, "do", () => action.execute(args, this.#context(item)));
  }

  async #attempt(item: ItemRow, what: "do" | "undo", act: () => unknown): Promise<void> {
    const from = what === "do" ? "executing" : "undoing";
    let result: unknown;
    try {
      result = await act();
    } catch (error) {
      if (error instanceof UnknownOutcome) this.#finish(item, from, { status: "unknown", unknown_of: what, reason: message(error) });
      else this.#finish(item, from, { status: what === "do" ? "failed" : "done", reason: message(error) });
      return;
    }
    // From here on it has happened. Trouble with writing that down must never read as "it didn't".
    try {
      this.#finish(item, from, what === "do" ? { status: "done", result: JSON.stringify(result ?? null), reason: null } : { status: "undone", reason: null });
    } catch (error) {
      this.#core.log("item_not_written", { item: item.id, why: message(error) });
      this.#finish(item, from, { status: "unknown", unknown_of: what, reason: "It was carried out, but your Mac couldn't write that down. Please check." });
    }
  }

  #finish(item: ItemRow, from: ItemStatus, to: { status: ItemStatus; reason?: string | null; result?: string; unknown_of?: string }): void {
    const { db, now, log } = this.#core;
    db.tx(() => {
      if (this.#item(item.id).status !== from) return;
      db.update("items", item.id, { ...to, updated_at: now() });
      if (item.card_id) this.#afterItems(item.card_id);
    });
    log("item", { item: item.id, status: to.status });
    this.#changed("item", item.id);
  }

  /** In the same transaction as the last outcome: queue the follow-up, if there is anything to say. */
  #afterItems(cardId: string): void {
    const { db } = this.#core;
    const card = this.#card(cardId);
    if (card.status !== "decided" && card.status !== "declined") return;
    const items = this.#items(cardId);
    if (!items.every((item) => settled(item.status))) return;
    const something = card.note || items.some((i) => i.status === "failed") || (card.next && items.some((i) => i.status === "done"));
    if (!something || db.get("SELECT 1 FROM runs WHERE card_id=? AND kind='followup'", cardId)) return;
    const from = db.get<RunRow>("SELECT * FROM runs WHERE id=?", card.run_id)!;
    this.#enqueue({ kind: "followup", from, cardId, prompt: followUp(card, items) });
  }

  // ---- Restart and time ----

  /** Call once at start-up, after the runs have been looked at. */
  recover(): void {
    const { db, now, log } = this.#core;
    db.tx(() => {
      const reason = "The service stopped partway, so it may or may not have happened.";
      const unknown =
        db.run("UPDATE items SET status='unknown', unknown_of='do', reason=?, updated_at=? WHERE status='executing'", reason, now()) +
        db.run("UPDATE items SET status='unknown', unknown_of='undo', reason=?, updated_at=? WHERE status='undoing'", reason, now());
      // Pi never heard about these, so it will ask again if they still matter.
      db.run("UPDATE items SET status='skipped', reason='The service stopped before it began.', updated_at=? WHERE status='approved' AND card_id IS NULL AND not_before IS NULL", now());
      if (unknown) log("unknown_after_restart", { items: unknown });
    });
    for (const { card_id } of db.all<{ card_id: string }>("SELECT DISTINCT card_id FROM items WHERE status='approved' AND card_id IS NOT NULL")) void this.#work(card_id);
    // These were only waiting for their time, and Pi was told they would be done.
    for (const { id, not_before } of db.all<{ id: string; not_before: number }>("SELECT id, not_before FROM items WHERE status='approved' AND card_id IS NULL")) this.#later(Math.max(0, not_before - now()), id);
  }

  /** Whose time came while the Mac was asleep and its timers stood still. */
  due(): void {
    for (const { id } of this.#core.db.all<{ id: string }>("SELECT id FROM items WHERE status='approved' AND not_before<=?", this.#core.now())) void this.#carryOut(id);
  }
  expireOld(): void {
    const { db, now } = this.#core;
    for (const card of db.all<CardRow>("SELECT * FROM cards WHERE status='pending' AND expires_at<=?", now())) {
      this.#expire(card);
      this.#changed("card", card.id);
    }
  }
  #expire(card: CardRow): void {
    const { db, now } = this.#core;
    db.tx(() => {
      db.update("cards", card.id, { status: "expired" });
      db.run("UPDATE items SET status='skipped', reason='It expired.', updated_at=? WHERE card_id=? AND status='pending'", now(), card.id);
    });
  }

  async close(): Promise<void> {
    this.#closed = true;
    for (const timer of this.#timers) clearTimeout(timer);
    await Promise.allSettled([...this.#working.values(), ...this.#active]);
  }

  // ---- Reading ----

  list(filter: "pending" | "unknown" | "recent" = "pending"): CardView[] {
    const { db } = this.#core;
    const rows =
      filter === "pending" ? db.all<CardRow>("SELECT * FROM cards WHERE status='pending' ORDER BY created_at")
      : filter === "unknown" ? db.all<CardRow>("SELECT DISTINCT c.* FROM cards c JOIN items i ON i.card_id=c.id WHERE i.status='unknown' ORDER BY c.created_at")
      : db.all<CardRow>("SELECT * FROM cards WHERE status!='collecting' ORDER BY created_at DESC LIMIT 100");
    return rows.map((row) => this.view(row.id));
  }
  view(cardId: string): CardView {
    const card = this.#card(cardId);
    const run = this.#core.db.get<RunRow>("SELECT * FROM runs WHERE id=?", card.run_id)!;
    const items = this.#items(cardId);
    return {
      id: card.id, run: card.run_id, role: run.role, chat: this.#core.db.get<{ chat_id: string }>("SELECT chat_id FROM conversations WHERE id=?", run.conversation_id)!.chat_id,
      askedBy: run.from_run ? this.#core.db.get<RunRow>("SELECT * FROM runs WHERE id=?", run.from_run)!.role : null, status: card.status, digest: card.digest, items: items.map((item) => this.itemView(item)),
      needsFingerprint: items.some((item) => item.level === "fingerprint"), fromPi: { why: card.why, next: card.next }, note: card.note,
      createdAt: card.created_at, expiresAt: card.expires_at, decidedAt: card.decided_at,
      followUp: this.#core.db.get<{ id: string }>("SELECT id FROM runs WHERE card_id=? AND kind='followup'", cardId)?.id ?? null,
    };
  }
  itemView(item: ItemRow): ItemView {
    const action = this.#action(item.action);
    const args = JSON.parse(item.args);
    const facts = factsOf(item);
    const run = this.#core.db.get<RunRow>("SELECT * FROM runs WHERE id=?", item.run_id)!;
    const { floor } = run;
    const asksByChoice = this.levelOf(action, args, facts, "direct", unattended(run)) !== "direct";
    const { warn = [], ...shown } = action.show(args, facts);
    return {
      id: item.id, run: item.run_id, card: item.card_id, action: item.action, args, level: item.level, status: item.status, unknownOf: item.unknown_of, reason: item.reason, ...shown, warn,
      canUndo: item.status === "done" && action.undo !== undefined && action.canUndo?.(args, facts) !== false, canStopUntil: item.status === "approved" ? item.not_before : null,
      edited: this.#core.db.get("SELECT 1 FROM item_versions WHERE item_id=?", item.id) !== undefined, at: item.updated_at, place: action.place?.(args, facts) ?? null,
      fields: (action.editable ?? []).filter((field) => typeof args[field.key] === "string").map((field) => ({ ...field, long: field.long ?? false, value: args[field.key] })),
      canAlways: action.min === "direct" && asksByChoice && strictest(action.levelFor?.(args, facts), floor) === "direct",
      againDigest: item.status === "unknown" && item.unknown_of === "do" && item.level === "fingerprint" ? againDigest(item) : null,
    };
  }
  item(itemId: string): ItemView {
    return this.itemView(this.#item(itemId));
  }
  itemsOfRun(runId: string): ItemView[] {
    return this.#core.db.all<ItemRow>("SELECT * FROM items WHERE run_id=? ORDER BY position", runId).map((item) => this.itemView(item));
  }

  #action(name: string): Action {
    const action = this.#core.actions.get(name);
    if (!action) throw new ServiceError(500, "no_action", `Action ${name} is no longer known.`);
    return action;
  }
  #card(id: string): CardRow {
    const card = this.#core.db.get<CardRow>("SELECT * FROM cards WHERE id=?", id);
    if (!card) throw new ServiceError(404, "no_card", "There is no such card.");
    return card;
  }
  #item(id: string): ItemRow {
    const item = this.#core.db.get<ItemRow>("SELECT * FROM items WHERE id=?", id);
    if (!item) throw new ServiceError(404, "no_item", "There is no such item.");
    return item;
  }
  #items(cardId: string): ItemRow[] {
    return this.#core.db.all<ItemRow>("SELECT * FROM items WHERE card_id=? ORDER BY position", cardId);
  }
  /** The digest covers what the owner is shown: every action, its exact arguments, its level, and the next step. */
  #sign(cardId: string): void {
    const card = this.#card(cardId);
    const items = this.#items(cardId).map(({ id, action, args, level, facts }) => ({ id, action, args, level, ...(facts ? { facts } : {}) }));
    this.#core.db.update("cards", cardId, { digest: sha256(canonical({ id: cardId, version: card.version, next: card.next, items })) });
  }
  #context(item: ItemRow) {
    return { itemId: item.id, now: this.#core.now(), dataDir: this.#core.config.dataDir, facts: factsOf(item) };
  }
  /** What the service knows of the conversation a proposal comes from. */
  #about(run: RunRow): About {
    const { db } = this.#core;
    const chat = db.get<{ id: string; private: number }>("SELECT c.id, c.private FROM chats c JOIN conversations v ON v.chat_id=c.id WHERE v.id=?", run.conversation_id);
    return { private: chat?.private === 1, unseen: (text) => (chat ? addresses(text).filter((url) => !this.seen(chat.id, url)) : []) };
  }
  /** Set by the runs: whether one was told to stop, which is written down only when its process has ended. */
  stopping: (runId: string) => boolean = () => false;
  /** Set by the runs, which keep the addresses. */
  seen: (chatId: string, address: string) => boolean = () => true;
  #changed(kind: "card" | "item", id: string): void {
    this.#core.bus.emit("change", { kind, id });
  }
}

const factsOf = (item: ItemRow): unknown => (item.facts ? JSON.parse(item.facts) : null);
const delayOf = (action: Action, args: unknown, facts: unknown): number => (typeof action.delayMs === "function" ? action.delayMs(args, facts) : (action.delayMs ?? 0));
/** Started by the clock, or by what came of that. Nobody was there to ask for it. */
export const unattended = (run: RunRow): boolean => run.job_id !== null && run.kind !== "owner";

export function firstIssue(error: z.ZodError): string {
  const issue = error.issues[0]!;
  return `${issue.path.length ? `"${issue.path.join(".")}": ` : ""}${issue.message}`;
}
