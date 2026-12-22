// The one action for the house. How serious it is depends on the thing and on what is asked of it.
import { z } from "zod";
import { type House, isGroup, type Kind, kindOf, nameOf, sayState, type State } from "../sources/house.ts";
import { action, type Action, type Level, strictest, UnknownOutcome } from "./types.ts";

const DO = ["on", "off", "lock", "unlock", "open", "close", "set", "run"] as const;
const CAN: Record<Kind, readonly (typeof DO)[number][]> = {
  light: ["on", "off", "set"], switch: ["on", "off"], fan: ["on", "off"], lock: ["lock", "unlock"], door: ["open", "close"], blind: ["open", "close", "set"], heat: ["set", "on", "off"], scene: ["run"], script: ["run"], sensor: [],
};
const Args = z.strictObject({
  thing: z.string().regex(/^[a-z_]+\.[a-z0-9_]+$/).describe("Its id from look_at_house, such as light.studio_lamp"),
  do: z.enum(DO).describe("on and off for lights, switches, fans and heating; lock and unlock; open and close for doors, garages and blinds; run for a scene or script; set with a value below"),
  brightness: z.number().int().min(1).max(100).optional().describe("Percent, for a light"), temperature: z.number().min(0).max(100).optional().describe("For heating, in the unit the house uses"), position: z.number().int().min(0).max(100).optional().describe("Percent open, for a blind"),
});
type Args = z.infer<typeof Args>;
export type HouseFacts = { name: string; room: string | null; kind: Kind; now: string; /** A switch that is known to be a light. */ light: boolean; /** What a scene touches. */ touches: Kind[]; /** Whether a script opens or unlocks something. "unsure" when that can't be read. */ opens?: "no" | "yes" | "unsure"; /** Heating: how it is set, and what is allowed without asking. */ heat: { set: number | null; min: number; max: number } | null };
type Before = { id: string; state: string; brightness: number | null; color_temp_kelvin: number | null; rgb: number[] | null; temperature: number | null; position: number | null };

/** What a switch, a scene or heating is allowed to do without asking comes from config. */
export type HouseRules = { lights: string[]; heat: { min: number; max: number } | undefined };

const before = ({ entity_id: id, state, attributes: a }: State): Before => ({ id, state, brightness: a.brightness ?? null, color_temp_kelvin: a.color_mode === "color_temp" ? (a.color_temp_kelvin ?? null) : null, rgb: a.color_mode && a.color_mode !== "color_temp" ? (a.rgb_color ?? null) : null, temperature: a.temperature ?? null, position: a.current_position ?? null });
/** Turning something light-like on or off, moving a blind, or heating within the owner's limits can all be taken back. */
const EASY = new Set<Kind>(["light", "fan", "blind"]);
/** What a scene moved that can be put back. */
const BACK = new Set<Kind>(["light", "fan", "blind", "switch", "heat"]);

export function levelOfHouse(args: Args, facts: HouseFacts | null): Level {
  // By the words alone first, so that nothing found out later can make opening easier.
  if (args.do === "unlock") return "fingerprint";
  if (!facts) return args.do === "open" ? "fingerprint" : "ask";
  if (facts.kind === "door") return args.do === "open" ? "fingerprint" : "ask";
  if (facts.kind === "lock") return "direct";
  if (EASY.has(facts.kind)) return "direct";
  if (facts.kind === "switch") return facts.light ? "direct" : "ask";
  if (facts.kind === "heat") return args.do === "set" && facts.heat && args.temperature !== undefined && args.temperature >= facts.heat.min && args.temperature <= facts.heat.max ? "direct" : "ask";
  if (facts.kind === "scene") return facts.touches.some((k) => k === "lock" || k === "door") ? "fingerprint" : facts.touches.length && facts.touches.every((k) => EASY.has(k)) ? "direct" : "ask";
  return facts.opens === "yes" ? "fingerprint" : "ask";
}

/** Whether a script opens or unlocks anything, read from the script itself. What it only passes on to can't be seen. */
export function opens(config: unknown, isDoor: (id: string) => boolean): "no" | "yes" | "unsure" {
  if (!config || typeof config !== "object") return "unsure";
  const text = JSON.stringify(config);
  if (/"lock\.(unlock|open)"/.test(text)) return "yes";
  const covers = [...new Set(text.match(/\bcover\.[a-z0-9_]+/g) ?? [])];
  const moves = covers.filter((c) => /^cover\.(open_cover|toggle|set_cover_position)$/.test(c));
  const things = covers.filter((c) => !/^cover\.(open|close|stop|toggle|set)(_|$)/.test(c));
  if (moves.length && (!things.length || things.some(isDoor))) return "yes";
  // By device, by a template, or through another script, scene or automation.
  return /"device_id"|\{\{|\{%|"(script|scene|automation)\.|"scene"|homeassistant\.(toggle|turn_on)|"(shell_command|rest_command|python_script|mqtt|button|input_button)\./.test(text) ? "unsure" : "no";
}

export function houseAction(house: House, rules: HouseRules): Action {
  const known = async (id: string): Promise<State> => {
    const state = await house.state(id);
    if (!state) throw new Error(`There is no ${id} in the house. Use the ids look_at_house gives.`);
    return state;
  };
  /** The service call for this, and how to tell that it worked. */
  const plan = (args: Args, kind: Kind): { service: [string, string]; data?: Record<string, unknown>; done?: (s: State) => boolean } => {
    const domain = args.thing.slice(0, args.thing.indexOf("."));
    switch (args.do) {
      case "on": case "off": {
        if (kind === "heat") return args.do === "off" ? { service: ["climate", "set_hvac_mode"], data: { hvac_mode: "off" }, done: (s) => s.state === "off" } : { service: ["climate", "turn_on"], done: (s) => s.state !== "off" };
        const data = args.do === "on" && args.brightness ? { brightness_pct: args.brightness } : undefined;
        return { service: [domain, `turn_${args.do}`], ...(data ? { data } : {}), done: (s) => s.state === args.do };
      }
      case "set":
        if (kind === "light") return { service: ["light", "turn_on"], data: { brightness_pct: args.brightness }, done: (s) => s.state === "on" };
        if (kind === "blind") return { service: ["cover", "set_cover_position"], data: { position: args.position }, done: (s) => Math.abs((s.attributes.current_position ?? -99) - args.position!) <= 5 };
        return { service: ["climate", "set_temperature"], data: { temperature: args.temperature }, done: (s) => s.attributes.temperature === args.temperature };
      case "lock": case "unlock": return { service: ["lock", args.do], done: (s) => s.state === `${args.do}ed` };
      case "open": case "close": return { service: ["cover", `${args.do}_cover`], done: (s) => s.state === (args.do === "open" ? "open" : "closed") };
      case "run": return { service: [domain, "turn_on"] };
    }
  };
  /** What a scene or a script would move, as it is now. */
  const reach = async (thing: string, kind: Kind, state: State): Promise<{ touches: Kind[]; does?: "no" | "yes" | "unsure" }> => {
    const inside = kind === "scene" ? await Promise.all(((state.attributes.entity_id as string[] | undefined) ?? []).map((id) => house.state(id).then((s) => (kindOf(id, s?.attributes ?? {}) === "switch" && rules.lights.includes(id) ? "light" : (kindOf(id, s?.attributes ?? {}) ?? "script"))))) : [];
    if (kind !== "script") return { touches: [...new Set(inside)] };
    const [[read], states] = await Promise.all([house.questions([{ type: "script/config", entity_id: thing }]).catch(() => []), house.states()]);
    const blinds = new Set(states.filter((s) => kindOf(s.entity_id, s.attributes) === "blind").map((s) => s.entity_id));
    return { touches: [], does: opens(read?.config, (id) => !blinds.has(id)) };
  };
  const slow = (kind: Kind) => (kind === "door" || kind === "blind" ? 40_000 : kind === "lock" ? 15_000 : 5000);

  return action({
    name: "house.do", label: "Change something in the house",
    description: "Switch, dim, lock, unlock, open, close, heat, or run a scene in the owner's house. One thing at a time, by the id look_at_house gives. Lights and locking happen at once. Unlocking and opening need the owner's fingerprint.",
    schema: Args, level: "direct", min: "direct", safeWithoutUndo: "Everything direct has its earlier state as undo, except locking, which is the safe direction.",
    fixed: [{ title: "Open or unlock doors and the garage", detail: "Always your fingerprint", level: "fingerprint" }, { title: "Plain switches, scripts, and closing a garage", detail: "Always asks", level: "ask" }],
    levelFor: (args: Args, facts: HouseFacts | null) => levelOfHouse(args, facts),
    async prepare(args): Promise<HouseFacts> {
      const state = await known(args.thing);
      const kind = kindOf(args.thing, state.attributes);
      if (!kind || !CAN[kind].includes(args.do)) throw new Error(`${nameOf(state)} can't do "${args.do}".`);
      if (args.do === "set" && (kind === "light" ? args.brightness : kind === "heat" ? args.temperature : args.position) === undefined) throw new Error(`Say what to set ${nameOf(state)} to.`);
      if (state.state === "unavailable") throw new Error(`${nameOf(state)} isn't answering right now.`);
      const { touches, does } = await reach(args.thing, kind, state);
      const { attributes: a } = state;
      const span = (a.max_temp ?? 0) > 50 ? 5 : 3;
      return {
        name: nameOf(state), room: (await house.roomOf(args.thing).catch(() => null))?.name ?? null, kind, now: sayState({ kind, state }), light: rules.lights.includes(args.thing), touches, ...(does ? { opens: does } : {}),
        heat: kind === "heat" ? { set: a.temperature ?? null, ...(rules.heat ?? (typeof a.temperature === "number" ? { min: a.temperature - span, max: a.temperature + span } : { min: 1, max: 0 })) } : null,
      };
    },
    /** A scene or a script can be changed in the house after it was proposed. The yes was for what it did then. */
    async recheck(args, { facts }) {
      const was = facts as HouseFacts;
      if (was.kind !== "scene" && was.kind !== "script") return;
      const { touches, does } = await reach(args.thing, was.kind, await known(args.thing));
      const fresh: HouseFacts = { ...was, touches, ...(does ? { opens: does } : {}) };
      const level = levelOfHouse(args, fresh);
      if (strictest(level, levelOfHouse(args, was)) !== levelOfHouse(args, was) || (does === "unsure" && was.opens === "no")) return `${was.name} was changed in your house since this was proposed, and does more now. Ask again.`;
    },
    show(args, facts: HouseFacts | null) {
      const name = facts?.name ?? args.thing;
      const [title, verb] = ({
        on: [`Turn on ${name}`, "Turn on"], off: [`Turn off ${name}`, "Turn off"], lock: [`Lock ${name}`, "Lock"], unlock: [`Unlock ${name}`, "Unlock"], open: [`Open ${name}`, "Open"], close: [`Close ${name}`, "Close"], run: [`Run ${name}`, "Run"],
        set: [args.temperature !== undefined ? `Set ${name} to ${args.temperature}°` : `Set ${name} to ${args.brightness ?? args.position}%`, "Set"],
      } as const)[args.do];
      const ask = facts && levelOfHouse(args, facts) !== "direct";
      return {
        title, verb, lines: [[facts?.room, facts ? `now ${facts.now}` : null].filter(Boolean).join(", "), ...(ask ? [args.thing] : [])].filter(Boolean),
        ...(facts?.kind === "switch" && !facts.light ? { warn: ["This is a plain switch. Something that has to stay on may be behind it."] } : facts?.opens === "yes" ? { warn: ["This script also opens or unlocks something."] } : facts?.opens === "unsure" ? { warn: ["A script can also open or unlock things. Your Mac can't see everything this one does."] } : facts?.kind === "scene" && facts.touches.some((k) => k === "lock" || k === "door") ? { warn: ["This scene also moves a lock or a door."] } : {}),
      };
    },
    async execute(args, { facts }) {
      const { kind, name } = facts as HouseFacts;
      const state = await known(args.thing);
      const ids = kind === "scene" ? ((state.attributes.entity_id as string[]) ?? []) : [args.thing];
      const was = kind === "scene" ? (await Promise.all(ids.map((id) => house.state(id)))).filter((s) => s !== undefined).map(before) : [before(state)];
      const { service, data, done } = plan(args, kind);
      await house.call(...service, [args.thing], data);
      if (done && !(await house.settles(args.thing, done, slow(kind)))) {
        if (kind === "lock" || kind === "door") throw new UnknownOutcome(`${name} was told to ${args.do}, and hasn't said that it did.`);
        throw new Error(`${name} didn't answer.`);
      }
      return { was };
    },
    // Nothing is opened or unlocked by taking something back.
    canUndo: (args, facts: HouseFacts | null) => args.do !== "lock" && !["script", "sensor"].includes(facts?.kind ?? "") && !(facts?.kind === "door" && args.do === "close") && !(facts?.kind === "scene" && (!facts.touches.length || facts.touches.some((k) => !BACK.has(k)))),
    async undo(args, { was }: { was: Before[] }, { facts }) {
      const { kind } = (facts ?? { kind: "light" }) as HouseFacts;
      if (kind === "lock") return house.call("lock", "lock", [args.thing]);
      for (const old of was) {
        const domain = old.id.slice(0, old.id.indexOf("."));
        if (domain === "climate") {
          if (args.do !== "set") await house.call("climate", "set_hvac_mode", [old.id], { hvac_mode: old.state });
          else if (old.temperature !== null) await house.call("climate", "set_temperature", [old.id], { temperature: old.temperature });
        } else if (domain === "cover") await (old.position !== null && old.position > 0 && old.position < 100 ? house.call("cover", "set_cover_position", [old.id], { position: old.position }) : house.call("cover", old.state === "closed" ? "close_cover" : "open_cover", [old.id]));
        else if (domain === "light" && old.state === "on") await house.call("light", "turn_on", [old.id], { ...(old.brightness ? { brightness: old.brightness } : {}), ...(old.color_temp_kelvin ? { color_temp_kelvin: old.color_temp_kelvin } : old.rgb ? { rgb_color: old.rgb } : {}) });
        else if (old.state === "on" || old.state === "off") await house.call(domain, `turn_${old.state}`, [old.id]);
      }
    },
  });
}

/** For scenes made of lights only, groups are left to the lights in them. */
export const lightsIn = (states: State[]): State[] => states.filter((s) => kindOf(s.entity_id, s.attributes) === "light" && !isGroup(s.attributes));
