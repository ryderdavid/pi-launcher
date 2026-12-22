// Home Assistant, from the Mac: what is in the house, how it is now, and one way to change something in it.
import { UnknownOutcome } from "../actions/types.ts";
import type { Report } from "../engine.ts";
import { expired, HandsOff, Unreachable } from "./mcp.ts";

export type State = { entity_id: string; state: string; attributes: Record<string, any>; last_changed?: string };
export const KINDS = ["light", "switch", "fan", "lock", "door", "blind", "heat", "scene", "script", "sensor"] as const;
export type Kind = (typeof KINDS)[number];
export type Thing = { id: string; name: string; kind: Kind; room: string | null; state: State };
export type Room = { id: string; name: string; floor: string | null };

const DOORS = new Set(["garage", "gate", "door"]);
/** What is worth reading out. A house has hundreds of other numbers. */
const TELLING = new Set(["temperature", "humidity", "power", "door", "window", "garage_door", "opening", "motion", "presence", "occupancy", "moisture", "smoke", "gas", "carbon_monoxide"]);

/** What kind of thing this is. The phone has the same list, in House.kt. */
export function kindOf(id: string, attributes: Record<string, any>): Kind | null {
  switch (id.slice(0, id.indexOf("."))) {
    case "light": return "light";
    case "switch": case "input_boolean": return "switch";
    case "fan": return "fan";
    case "lock": return "lock";
    case "cover": return DOORS.has(attributes.device_class) ? "door" : attributes.device_class ? "blind" : "door"; // One that doesn't say may be a door.
    case "climate": return "heat";
    case "scene": return "scene";
    case "script": return "script";
    case "sensor": case "binary_sensor": return TELLING.has(attributes.device_class) ? "sensor" : null;
    default: return null;
  }
}
export const nameOf = (s: State): string => String(s.attributes.friendly_name ?? s.entity_id);
/** A light that only stands for other lights. */
export const isGroup = (attributes: Record<string, any>): boolean => Array.isArray(attributes.entity_id) || attributes.is_hue_group === true;

type Registry = { rooms: Room[]; roomOf: Map<string, string>; left: Set<string>; at: number };
const NEVER_LEFT = new Set(["ECONNREFUSED", "ENOTFOUND", "EAI_AGAIN", "EHOSTUNREACH", "ENETUNREACH", "UND_ERR_CONNECT_TIMEOUT"]);
const FRESH = 5 * 60_000;

export class House {
  readonly #url: string | undefined;
  readonly #key: string;
  readonly #handsOff: () => boolean;
  readonly #timeoutMs: number;
  readonly #report: Report;
  #registry: Promise<Registry> | undefined;
  #registryAt = 0;
  constructor(url: string | undefined, key = "", handsOff: () => boolean = () => false, timeoutMs = 10_000, report: Report = () => {}) {
    this.#url = url?.replace(/\/$/, "");
    this.#key = key;
    this.#handsOff = handsOff;
    this.#timeoutMs = timeoutMs;
    this.#report = report;
  }
  get connected(): boolean {
    return this.#url !== undefined && this.#key !== "";
  }

  async #ask(method: string, path: string, body?: object): Promise<any> {
    if (!this.connected) throw new Unreachable("Home Assistant isn't connected on the Mac.");
    const writes = method !== "GET";
    let status: number, text: string;
    try {
      const response = await fetch(this.#url + path, { method, redirect: "error", signal: AbortSignal.timeout(this.#timeoutMs), headers: { authorization: `Bearer ${this.#key}`, "content-type": "application/json" }, ...(body ? { body: JSON.stringify(body) } : {}) });
      [status, text] = [response.status, await response.text()];
    } catch (error: any) {
      if (writes && !NEVER_LEFT.has(error?.cause?.code)) throw new UnknownOutcome("The line to Home Assistant dropped partway.");
      this.#report("Home Assistant can't be reached.");
      throw new Unreachable("Home Assistant can't be reached.");
    }
    if (status === 401 || status === 403) {
      this.#report("Home Assistant no longer accepts the key on the Mac.", true);
      throw expired("Home Assistant");
    }
    if (status < 500) this.#report(null);
    if (status === 404) return undefined;
    if (status >= 400) throw writes ? new Error("Home Assistant says the device didn't accept this.") : new Unreachable("Home Assistant isn't working right now.");
    return JSON.parse(text);
  }

  async states(): Promise<State[]> {
    return (await this.#ask("GET", "/api/states")) ?? [];
  }
  state(id: string): Promise<State | undefined> {
    return this.#ask("GET", `/api/states/${encodeURIComponent(id)}`);
  }
  /** The only way anything in the house is changed from here. */
  async call(domain: string, service: string, ids: string[], data: Record<string, unknown> = {}): Promise<void> {
    if (this.#handsOff()) throw new HandsOff();
    await this.#ask("POST", `/api/services/${domain}/${service}`, { entity_id: ids, ...data });
  }
  /** Waits until the thing is as wanted. False when it doesn't get there in time. */
  async settles(id: string, wanted: (state: State) => boolean, ms: number): Promise<boolean> {
    for (const end = Date.now() + ms; ; await new Promise((done) => setTimeout(done, 250))) {
      const state = await this.state(id).catch(() => undefined);
      if (state && wanted(state)) return true;
      if (Date.now() >= end) return false;
    }
  }

  /** The rooms and what is in them now, without what the owner hid and without settings of devices. */
  async look(): Promise<{ rooms: Room[]; things: Thing[] }> {
    const [states, registry] = await Promise.all([this.states(), this.#rooms()]);
    const things = states.flatMap((state): Thing[] => {
      const kind = kindOf(state.entity_id, state.attributes);
      return kind && !registry.left.has(state.entity_id) ? [{ id: state.entity_id, name: nameOf(state), kind, room: registry.roomOf.get(state.entity_id) ?? null, state }] : [];
    });
    return { rooms: registry.rooms, things };
  }
  roomOf = async (id: string): Promise<Room | null> => {
    const { rooms, roomOf } = await this.#rooms();
    return rooms.find((room) => room.id === roomOf.get(id)) ?? null;
  };

  #rooms(): Promise<Registry> {
    if (!this.#registry || Date.now() - this.#registryAt > FRESH) {
      this.#registryAt = Date.now();
      this.#registry = this.#readRooms().catch((error) => {
        this.#registry = undefined;
        throw error;
      });
    }
    return this.#registry;
  }
  async #readRooms(): Promise<Registry> {
    const [areas, floors, devices, listed] = await this.questions([{ type: "config/area_registry/list" }, { type: "config/floor_registry/list" }, { type: "config/device_registry/list" }, { type: "config/entity_registry/list_for_display" }]);
    const floorOf = new Map<string, any>((floors ?? []).map((f: any) => [f.floor_id, f]));
    const deviceRoom = new Map<string, string>((devices ?? []).filter((d: any) => d.area_id).map((d: any) => [d.id, d.area_id]));
    const rooms = (areas ?? []).map((a: any) => ({ id: a.area_id, name: a.name, floor: floorOf.get(a.floor_id)?.name ?? null, level: floorOf.get(a.floor_id)?.level ?? 99 })).sort((a: any, b: any) => a.level - b.level).map(({ level: _, ...room }: any) => room);
    const roomOf = new Map<string, string>();
    const left = new Set<string>();
    for (const e of listed?.entities ?? []) {
      const room = e.ai ?? deviceRoom.get(e.di);
      if (room) roomOf.set(e.ei, room);
      if (e.hb || e.ec !== undefined) left.add(e.ei);
    }
    return { rooms, roomOf, left, at: Date.now() };
  }

  /** Asks several things over one line. What Home Assistant refuses comes back as undefined. */
  questions(messages: Record<string, unknown>[]): Promise<any[]> {
    if (!this.connected) return Promise.reject(new Unreachable("Home Assistant isn't connected on the Mac."));
    return new Promise((done, fail) => {
      const socket = new WebSocket(`${this.#url!.replace(/^http/, "ws")}/api/websocket`);
      const answers = new Map<number, any>();
      const end = (then: () => void) => {
        clearTimeout(timer);
        socket.onclose = socket.onerror = null;
        socket.close();
        then();
      };
      const lost = () => end(() => fail(new Unreachable("Home Assistant can't be reached.")));
      const timer = setTimeout(lost, this.#timeoutMs);
      socket.onclose = socket.onerror = lost;
      socket.onmessage = ({ data }) => {
        const said = JSON.parse(String(data));
        if (said.type === "auth_required") socket.send(JSON.stringify({ type: "auth", access_token: this.#key }));
        else if (said.type === "auth_invalid") end(() => fail(expired("Home Assistant")));
        else if (said.type === "auth_ok") messages.forEach((message, i) => socket.send(JSON.stringify({ id: i + 1, ...message })));
        else if (said.type === "result") {
          answers.set(said.id, said.success ? said.result : undefined);
          if (answers.size === messages.length) end(() => done(messages.map((_, i) => answers.get(i + 1))));
        }
      };
      if (!messages.length) end(() => done([]));
    });
  }
}

const degrees = (n: unknown): string => `${n}°`;
/** How it is now, in a few words. */
export function sayState({ kind, state: { state, attributes } }: Pick<Thing, "kind" | "state">): string {
  if (state === "unavailable" || state === "unknown") return kind === "scene" ? "ready" : "not answering";
  switch (kind) {
    case "light": return state === "on" && attributes.brightness ? `on, ${Math.round(attributes.brightness / 2.55)}%` : state;
    case "heat": return [state === "off" ? "off" : `set to ${degrees(attributes.temperature ?? "?")}`, attributes.current_temperature === undefined ? null : `now ${degrees(attributes.current_temperature)}`, attributes.hvac_action ?? null].filter(Boolean).join(", ");
    case "blind": return attributes.current_position === undefined || attributes.current_position === 0 || attributes.current_position === 100 ? state : `open ${attributes.current_position}%`;
    case "scene": return "ready";
    case "sensor": return ["door", "window", "garage_door", "opening"].includes(attributes.device_class) ? (state === "on" ? "open" : "closed") : `${state}${attributes.unit_of_measurement ? ` ${attributes.unit_of_measurement}` : ""}`;
    default: return state;
  }
}
