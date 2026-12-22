// What the house will do by itself until morning, read from Home Assistant's own automations and Pi's timed work. Nothing here changes anything.
import type { Core } from "./core.ts";
import type { Jobs } from "./jobs.ts";
import { fromLocal, nextTime, toLocal } from "./schedule.ts";
import { type House, kindOf, type State } from "./sources/house.ts";

/** How a thing will be. What isn't known stays out. */
export type Change = { id: string; state?: string; brightness?: number; temperature?: number };
export type Planned = { at: number; title: string; from: "house" | "pi"; /** It depends on something, such as who is home. */ maybe: boolean; changes: Change[] };
export type Evening = { from: number; to: number; planned: Planned[] };

const MORNING = 8;
const list = <T>(value: T | T[] | undefined | null): T[] => (value === undefined || value === null ? [] : Array.isArray(value) ? value : [value]);
const DAYS = ["mon", "tue", "wed", "thu", "fri", "sat", "sun"];

export class Evenings {
  readonly #core: Core;
  readonly #house: House;
  readonly #jobs: Jobs;
  constructor(core: Core, house: House, jobs: Jobs) {
    this.#core = core;
    this.#house = house;
    this.#jobs = jobs;
  }

  async view(): Promise<Evening> {
    const { timeZone } = this.#core.config;
    const from = this.#core.now();
    const to = nextTime({ kind: "daily", time: `0${MORNING}:00`, days: [1, 2, 3, 4, 5, 6, 7] }, from, timeZone)!;
    const { things } = await this.#house.look();
    const states = await this.#house.states();
    const running = states.filter((s) => s.entity_id.startsWith("automation.") && s.state === "on");
    const configs = running.length ? await this.#house.questions(running.map((s) => ({ type: "automation/config", entity_id: s.entity_id }))) : [];
    const byId = new Map(states.map((s) => [s.entity_id, s]));
    const inRoom = (room: string, domain: string) => things.filter((t) => t.room === room && t.id.startsWith(`${domain}.`)).map((t) => t.id);
    const planned: Planned[] = [];
    for (const [i, automation] of running.entries()) {
      const config = configs[i]?.config;
      if (!config) continue;
      const triggers = list<any>(config.triggers ?? config.trigger), conditions = list<any>(config.conditions ?? config.condition);
      const { changes, maybe } = steps(list<any>(config.actions ?? config.action), byId, inRoom);
      for (const trigger of triggers)
        for (const at of this.#times(trigger, byId, from, to)) {
          const weekdays = [...conditions.filter((c) => c?.condition === "time" && c.weekday && !c.after && !c.before).flatMap((c) => list<string>(c.weekday)), ...list<string>(trigger.weekday)];
          if (weekdays.length && !weekdays.includes(DAYS[(new Date(`${toLocal(at, timeZone).slice(0, 10)}T12:00Z`).getUTCDay() + 6) % 7]!)) continue;
          const other = conditions.some((c) => !(c?.condition === "time" && c.weekday && !c.after && !c.before) && c?.enabled !== false);
          planned.push({ at, title: String(config.alias ?? automation.attributes.friendly_name ?? "Automation"), from: "house", maybe: maybe || other, changes });
        }
    }
    for (const job of this.#jobs.list()) if (job.enabled && job.role === "keeper" && job.schedule.kind !== "every" && job.nextDue && job.nextDue >= from && job.nextDue < to) planned.push({ at: job.nextDue, title: job.title, from: "pi", maybe: false, changes: [] });
    return { from, to, planned: planned.sort((a, b) => a.at - b.at) };
  }

  #times(trigger: any, states: Map<string, State>, from: number, to: number): number[] {
    const { timeZone } = this.#core.config;
    if (trigger?.enabled === false) return [];
    const kind = trigger?.trigger ?? trigger?.platform;
    const within = (at: number) => at >= from && at < to;
    if (kind === "time")
      return list<unknown>(trigger.at).flatMap((said) => {
        // A time that is kept in a helper, or a plain one. Anything written as a template can't be known.
        const text = String(typeof said === "string" && said.startsWith("input_datetime.") ? states.get(said)?.state : said);
        const time = /^(\d{1,2}):(\d{2})/.exec(text);
        if (!time) return [];
        return [from, to].map((day) => fromLocal(`${toLocal(day, timeZone).slice(0, 10)}T${time[1]!.padStart(2, "0")}:${time[2]}`, timeZone)).filter((at, i, all) => all.indexOf(at) === i && within(at));
      });
    if (kind === "sun") {
      const next = Date.parse(states.get("sun.sun")?.attributes[trigger.event === "sunrise" ? "next_rising" : "next_setting"]);
      return Number.isNaN(next) ? [] : [next + seconds(trigger.offset) * 1000].filter(within);
    }
    return [];
  }
}

function seconds(offset: unknown): number {
  if (typeof offset === "number") return offset;
  if (offset && typeof offset === "object") { const o = offset as Record<string, number>; return (o.hours ?? 0) * 3600 + (o.minutes ?? 0) * 60 + (o.seconds ?? 0); }
  const parts = /^([+-]?)(\d+):(\d+)(?::(\d+))?$/.exec(String(offset ?? ""));
  return parts ? (parts[1] === "-" ? -1 : 1) * (Number(parts[2]) * 3600 + Number(parts[3]) * 60 + Number(parts[4] ?? 0)) : 0;
}

/** What a list of steps does to things we can draw. A choice in it makes everything inside a maybe. */
function steps(actions: any[], states: Map<string, State>, inRoom: (room: string, domain: string) => string[]): { changes: Change[]; maybe: boolean } {
  const changes: Change[] = [];
  let maybe = false;
  const inner = (more: any[]) => { const got = steps(more, states, inRoom); changes.push(...got.changes); maybe = maybe || got.maybe; };
  for (const step of actions) {
    if (!step || typeof step !== "object" || step.enabled === false) continue;
    if (step.choose || step.if || step.condition) {
      maybe = true;
      for (const choice of list<any>(step.choose)) inner(list(choice.sequence));
      inner([...list<any>(step.default), ...list<any>(step.then), ...list<any>(step.else)]);
      continue;
    }
    for (const group of [step.parallel, step.sequence, step.repeat?.sequence]) if (group) inner(list(group));
    const called = step.action ?? step.service ?? (step.scene ? "scene.turn_on" : undefined);
    if (typeof called !== "string") continue;
    const [domain, service] = called.split(".") as [string, string];
    const at = { ...step.data, ...step.target, ...(step.scene ? { entity_id: step.scene } : {}) };
    const ids = [...list<string>(at.entity_id ?? step.entity_id), ...list<string>(at.area_id).flatMap((room) => inRoom(room, domain))].filter((id) => typeof id === "string" && states.has(id));
    const data = step.data ?? {};
    for (const id of ids) {
      const kind = kindOf(id, states.get(id)!.attributes);
      if (service === "turn_on" && kind !== "scene" && kind !== "script" && !id.startsWith("automation.")) changes.push({ id, state: "on", ...(typeof data.brightness_pct === "number" ? { brightness: data.brightness_pct } : typeof data.brightness === "number" ? { brightness: Math.round(data.brightness / 2.55) } : {}) });
      else if (service === "turn_off" && !id.startsWith("automation.")) changes.push({ id, state: "off" });
      else if (service === "lock" || service === "unlock") changes.push({ id, state: `${service}ed` });
      else if (service === "open_cover" || service === "close_cover") changes.push({ id, state: service === "open_cover" ? "open" : "closed" });
      else if (service === "set_temperature" && typeof data.temperature === "number") changes.push({ id, temperature: data.temperature });
      else if (kind === "scene") changes.push({ id });
    }
  }
  return { changes, maybe };
}
