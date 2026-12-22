// What the owner can set from the phone. Kept in the database, so config.json stays theirs.
import { z } from "zod";
import type { Core } from "./core.ts";

const Time = z.string().regex(/^([01]\d|2[0-3]):[0-5]\d$/, "Use a time such as 22:30.");
const isZone = (name: string): boolean => {
  try {
    return Boolean(new Intl.DateTimeFormat("en", { timeZone: name }));
  } catch {
    return false;
  }
};
export const Settings = z.strictObject({
  quiet: z.strictObject({ on: z.boolean(), from: Time, to: Time }).default({ on: true, from: "22:30", to: "07:00" }),
  /** Kinds of action that may make a sound during quiet hours. */
  urgent: z.array(z.string()).max(100).default([]),
  /** Since when nothing starts by itself. */
  paused: z.number().int().nullable().default(null),
  /** Roles whose jobs rest, and that nobody passes work to. */
  rolesOff: z.array(z.string()).max(20).default([]),
  /** Whether the next model steps in when the usual one doesn't answer. */
  backup: z.boolean().default(true),
  /** Where the phone is. Times of day are meant there. */
  timeZone: z.string().max(80).refine(isZone, "There is no such time zone.").nullable().default(null),
  /** Where home is, for sunrise and sunset. Read from Home Assistant. */
  home: z.strictObject({ lat: z.number(), lon: z.number() }).nullable().default(null),
});
export type Settings = z.infer<typeof Settings>;
/** What a phone may send here directly. The rest has an operation of its own, with undo. */
export const Plain = z.strictObject({ quiet: Settings.shape.quiet.unwrap().optional(), urgent: Settings.shape.urgent.unwrap().optional() });

/** Where a phone says it is. */
export const Zone = z.strictObject({ timeZone: Settings.shape.timeZone.unwrap().unwrap() });

export function settings(core: Pick<Core, "db">): Settings {
  const saved = core.db.get<{ value: string }>("SELECT value FROM meta WHERE key='settings'")?.value;
  return Settings.parse(saved ? JSON.parse(saved) : {});
}
export function changeSettings(core: Pick<Core, "db">, change: Partial<Settings>): Settings {
  const next = Settings.parse({ ...settings(core), ...change });
  core.db.run("INSERT INTO meta(key,value) VALUES('settings',?) ON CONFLICT(key) DO UPDATE SET value=excluded.value", JSON.stringify(next));
  return next;
}

/** Quiet hours usually run over midnight. */
export function isQuiet(core: Core): boolean {
  const { on, from, to } = settings(core).quiet;
  if (!on || from === to) return false;
  const time = new Date(core.now()).toLocaleTimeString("en-GB", { timeZone: core.config.timeZone, hour: "2-digit", minute: "2-digit" });
  return from < to ? time >= from && time < to : time >= from || time < to;
}
