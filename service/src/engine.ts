// What the Engine screen shows: whether each part works, what thinks about what, what it costs, and which keys there are, by name only.
import type { Changes, ChangeView } from "./changes.ts";
import type { Core } from "./core.ts";
import { LOCAL } from "./local.ts";
import { type ModelDefinition, routeName, type Work, WORK } from "./models.ts";
import type { Runs } from "./runs.ts";
import { changeSettings, settings } from "./settings.ts";
import { VERSION } from "./util.ts";

/** Called after every answer, or lack of one. */
export type Report = (problem: string | null, expired?: boolean) => void;
type Row = { name: string; ok_at: number | null; bad_at: number | null; why: string | null; expired: number };
export type Fix = { /** What the one button says and opens. */ label: string; url: string | null; then: string; /** The connection whose page helps. */ open?: string };
export type Connection = { id: string; title: string; state: "ok" | "expired" | "away" | "unknown"; problem: string | null; okAt: number | null; fix: Fix | null };
/** Something outside this Mac that a key opens. `check` costs nothing. */
export type Line = { id: string; title: string; key: string | null; page: string | null; check: () => Promise<unknown> };

const WORDS: Record<Work, [string, string]> = {
  quick: ["Quick questions", "From the bar"], desk: ["Mail, plans and longer work", "Reads, compares and writes"], research: ["Finding things out", "Reads the web"], checks: ["Regular checks", "Looks, and tells you when it matters"], house: ["Anything about the house", "Lights, locks and heating"],
};
const NAMES: Record<string, string> = { openrouter: "OpenRouter", anthropic: "Anthropic", google: "Google", openai: "OpenAI", fastmail: "Fastmail", homeassistant: "Home Assistant", homeassistant_phone: "Home Assistant, for the phone" };
const PAGES: Record<string, string> = { openrouter: "https://openrouter.ai/settings/keys", anthropic: "https://console.anthropic.com/settings/keys", google: "https://aistudio.google.com/apikey", openai: "https://platform.openai.com/api-keys", fastmail: "https://app.fastmail.com/settings/security" };
export const KEYS = Object.keys(NAMES);
export const nameOfKey = (key: string): string => NAMES[key] ?? key.replaceAll("_", " ").replace(/^./, (c) => c.toUpperCase());

export class Health {
  readonly #core: () => Core;
  readonly #last = new Map<string, { at: number; problem: string | null }>();
  /** An answer may still come after the service has stopped and closed its database. */
  closed = false;
  constructor(core: () => Core) {
    this.#core = core;
  }
  /** Written at most once a minute while nothing changes. */
  readonly on = (name: string): Report => (problem, expired = false) => {
    if (this.closed) return;
    const { db, now } = this.#core();
    const last = this.#last.get(name);
    if (last && last.problem === problem && now() - last.at < 60_000) return;
    this.#last.set(name, { at: now(), problem });
    if (problem === null) db.run("INSERT INTO health(name,ok_at) VALUES(?,?) ON CONFLICT(name) DO UPDATE SET ok_at=excluded.ok_at, why=NULL, expired=0", name, now());
    else db.run("INSERT INTO health(name,bad_at,why,expired) VALUES(?,?,?,?) ON CONFLICT(name) DO UPDATE SET bad_at=excluded.bad_at, why=excluded.why, expired=excluded.expired", name, now(), problem, expired ? 1 : 0);
  };
  of(name: string): Row | undefined {
    return this.#core().db.get<Row>("SELECT * FROM health WHERE name=?", name);
  }
}

export class Engine {
  readonly #core: Core;
  readonly #runs: Runs;
  readonly #changes: Changes;
  readonly #health: Health;
  readonly #own: () => Line[];
  readonly #models: Line[];
  readonly #ofKey: (key: string) => string | undefined;
  readonly #handsOff: () => boolean;
  readonly #startedAt: number;
  constructor(parts: { core: Core; runs: Runs; changes: Changes; health: Health; /** They come and go while the service runs. */ lines: () => Line[]; ofKey: (key: string) => string | undefined; handsOff: () => boolean }) {
    this.#core = parts.core;
    this.#runs = parts.runs;
    this.#changes = parts.changes;
    this.#health = parts.health;
    this.#own = parts.lines;
    this.#ofKey = parts.ofKey;
    this.#models = this.#modelLines();
    this.#handsOff = parts.handsOff;
    this.#startedAt = parts.core.now();
  }

  get #lines(): Line[] {
    return [...this.#own(), ...this.#models];
  }
  #definitions(): ModelDefinition[] {
    return [...new Map(WORK.flatMap((work) => this.#core.models.all(work)).map((m) => [routeName(m), m])).values()];
  }
  /** One for each place that answers with a key. Asking who the key belongs to, or which models there are, is free. */
  #modelLines(): Line[] {
    const { keys, local } = this.#core;
    const paid = new Map(this.#definitions().filter((m) => m.provider !== LOCAL).map((m) => [m.provider, m]));
    const lines = [...paid.values()].map((m): Line => ({
      id: `model:${m.provider}`, title: nameOfKey(m.provider), key: m.key ?? null, page: PAGES[m.provider] ?? null,
      check: async () => {
        const key = (m.key && keys[m.key]) || "";
        const base = m.baseUrl.replace(/\/$/, "");
        const url = m.provider === "openrouter" ? `${base}/key` : `${base}${m.api === "anthropic-messages" && !base.endsWith("/v1") ? "/v1" : ""}/models`;
        const headers: Record<string, string> = m.api === "anthropic-messages" ? { "x-api-key": key, "anthropic-version": "2023-06-01" } : m.api === "google-generative-ai" ? { "x-goog-api-key": key } : { authorization: `Bearer ${key}` };
        const report = this.#health.on(`model:${m.provider}`);
        const answer = await fetch(url, { headers, redirect: "error", signal: AbortSignal.timeout(10_000) }).catch(() => null);
        if (!answer) return report(`${nameOfKey(m.provider)} can't be reached.`);
        await answer.body?.cancel();
        report(answer.status === 401 || answer.status === 403 ? `${nameOfKey(m.provider)} no longer accepts the key on the Mac.` : answer.ok ? null : `${nameOfKey(m.provider)} isn't working right now.`, answer.status === 401 || answer.status === 403);
      },
    }));
    if (local) lines.push({ id: "model:local", title: "The model on your Mac", key: null, page: null, check: async () => this.#health.on("model:local")((await local.loaded()) ? null : "No model is loaded in LM Studio.") });
    return lines;
  }

  /** Asks every connection now. */
  async check(): Promise<void> {
    // One that throws has reported its trouble already.
    await Promise.all(this.#lines.map((line) => line.check().catch(() => {})));
  }
  connections(): Connection[] {
    return this.#lines.map((line) => {
      const row = this.#health.of(line.id);
      const state = !row ? "unknown" : row.why === null ? "ok" : row.expired ? "expired" : "away";
      return {
        id: line.id, title: line.title, state, problem: row?.why ?? null, okAt: row?.ok_at ?? null,
        fix: state === "expired" && line.key?.startsWith("connection_") ? { label: "Put in a new key", url: null, then: "", open: line.id } : state === "expired" ? { label: "Get a new key", url: line.page, then: `Then run this on your Mac, and paste the key there: pi-launcher key ${line.key ?? line.id}` } : state === "away" ? { label: "Look again", url: null, then: "" } : null,
      };
    });
  }
  problem(id: string): string | null {
    return this.connections().find((c) => c.id === id)?.problem ?? null;
  }

  view(): object {
    const { db, keys, models, config } = this.#core;
    const { backup } = settings(this.#core);
    const used = (key: string): number | null => {
      const ids = this.#lines.filter((l) => l.key === key).map((l) => l.id);
      const providers = this.#definitions().filter((m) => m.key === key).map((m) => m.provider);
      const spent = providers.length ? db.get<{ at: number | null }>(`SELECT max(at) at FROM spending WHERE cost IS NOT NULL AND (${providers.map(() => "route LIKE ?").join(" OR ")})`, ...providers.map((p) => `${p}:%`))?.at : null;
      return Math.max(0, spent ?? 0, ...ids.filter((id) => !id.startsWith("model:")).map((id) => this.#health.of(id)?.ok_at ?? 0)) || null;
    };
    const connections = this.connections();
    const bad = connections.filter((c) => c.problem && c.id !== "model:local");
    const running = db.get<{ n: number }>("SELECT count(*) n FROM runs WHERE status='running'")!.n;
    return {
      version: VERSION, handsOff: this.#handsOff(), startedAt: this.#startedAt, running, ok: bad.length === 0, connections, backup,
      spentToday: this.#runs.spentToday(), dailyCap: config.dailyCapUsd,
      week: db.all<{ day: string; cost: number }>("SELECT day, coalesce(sum(cost),0) cost FROM spending WHERE at>? GROUP BY day ORDER BY day", this.#core.now() - 7 * 86_400_000),
      work: WORK.map((work) => ({ work, title: WORDS[work][0], detail: WORDS[work][1], models: models.all(work).map((m, i) => ({ name: m.name ?? short(m.id), where: m.provider === LOCAL ? "Your Mac" : nameOfKey(m.provider), free: m.free, on: i === 0 || backup })) })),
      // Never the key itself, nor a part of it.
      keys: Object.keys(keys).filter((key) => keys[key]).map((key) => ({ name: key.startsWith("connection_") ? this.#ofKey(key) : nameOfKey(key), lastUsed: used(key) })).filter((key) => key.name).sort((a, b) => a.name!.localeCompare(b.name!)),
    };
  }
  setBackup(on: boolean): { result: null; change: ChangeView } {
    return this.#changes.make(on ? "The next model steps in when one doesn't answer" : "Only the usual model answers", [["meta", "key='settings'"]], () => (changeSettings(this.#core, { backup: on }), null));
  }
}
/** "anthropic/claude-haiku-5.5" as people say it. */
const short = (id: string): string => id.split("/").at(-1)!.split("-").map((w) => (/^\d/.test(w) ? w : w[0]!.toUpperCase() + w.slice(1))).join(" ").replace(/(\d) (\d)/g, "$1.$2");
