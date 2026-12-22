// What the owner can set from the phone. Kept in the database, so config.json stays theirs.
import { z } from "zod";
import type { Core } from "./core.ts";

const Time = z.string().regex(/^([01]\d|2[0-3]):[0-5]\d$/, "Use a time such as 22:30.");
export const Settings = z.strictObject({
  quiet: z.strictObject({ on: z.boolean(), from: Time, to: Time }).default({ on: true, from: "22:30", to: "07:00" }),
  /** Kinds of action that may make a sound during quiet hours. */
  urgent: z.array(z.string()).max(100).default([]),
});
export type Settings = z.infer<typeof Settings>;

export function settings(core: Core): Settings {
  const saved = core.db.get<{ value: string }>("SELECT value FROM meta WHERE key='settings'")?.value;
  return Settings.parse(saved ? JSON.parse(saved) : {});
}
export function changeSettings(core: Core, change: Partial<Settings>): Settings {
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
