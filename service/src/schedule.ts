// When a job runs. Times of day are the owner's own, so nine o'clock stays nine when the clocks change.
import { z } from "zod";

const DAYS = ["Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday"];
export const Schedule = z.discriminatedUnion("kind", [
  z.strictObject({ kind: z.literal("once"), at: z.number().int().positive() }),
  z.strictObject({ kind: z.literal("every"), minutes: z.number().int().min(1).max(525_600) }),
  z.strictObject({ kind: z.literal("daily"), time: z.string().regex(/^([01]\d|2[0-3]):[0-5]\d$/, "Write the time as 07:10"), days: z.array(z.number().int().min(1).max(7)).min(1).max(7).default([1, 2, 3, 4, 5, 6, 7]) }),
  z.strictObject({ kind: z.literal("request") }),
]);
export type Schedule = z.infer<typeof Schedule>;

type Wall = { year: number; month: number; day: number; hour: number; minute: number };
const formats = new Map<string, Intl.DateTimeFormat>();
function wall(at: number, timeZone: string): Wall {
  let format = formats.get(timeZone);
  if (!format) formats.set(timeZone, (format = new Intl.DateTimeFormat("en-GB", { timeZone, hourCycle: "h23", year: "numeric", month: "numeric", day: "numeric", hour: "numeric", minute: "numeric" })));
  return Object.fromEntries(format.formatToParts(at).filter((p) => p.type !== "literal").map((p) => [p.type, Number(p.value)])) as Wall;
}
/** The moment a clock on the wall shows this. A time that the spring change skips moves on by the hour it skipped. */
export function instant({ year, month, day, hour, minute }: Wall, timeZone: string): number {
  const asUtc = Date.UTC(year, month - 1, day, hour, minute);
  const offset = (at: number) => {
    const w = wall(at, timeZone);
    return Date.UTC(w.year, w.month - 1, w.day, w.hour, w.minute) - Math.floor(at / 60_000) * 60_000;
  };
  const early = asUtc - offset(asUtc - 86_400_000);
  if (early + offset(early) === asUtc) return early;
  const late = asUtc - offset(asUtc + 86_400_000);
  return late + offset(late) === asUtc ? late : early;
}

/** "2026-12-22T21:40" on the owner's clock, and back. */
export function fromLocal(text: string, timeZone: string): number {
  const [year, month, day, hour, minute] = text.split(/[-T:]/).map(Number) as [number, number, number, number, number];
  return instant({ year, month, day, hour, minute }, timeZone);
}
export const toLocal = (at: number, timeZone: string): string => new Date(at).toLocaleString("sv-SE", { timeZone }).slice(0, 16).replace(" ", "T");

/** The first time after `now`. For "every", counted from the time it was due, so it keeps its rhythm. */
export function nextTime(schedule: Schedule, now: number, timeZone: string, due?: number): number | null {
  if (schedule.kind === "once") return due === undefined ? schedule.at : null;
  if (schedule.kind === "every") {
    const step = schedule.minutes * 60_000;
    return due === undefined ? now + step : due + (Math.floor((now - due) / step) + 1) * step;
  }
  if (schedule.kind === "request") return null;
  const [hour, minute] = schedule.time.split(":").map(Number) as [number, number];
  const today = wall(now, timeZone);
  for (let ahead = 0; ahead <= 8; ahead++) {
    const date = new Date(Date.UTC(today.year, today.month - 1, today.day + ahead));
    if (!schedule.days.includes(date.getUTCDay() || 7)) continue;
    const at = instant({ year: date.getUTCFullYear(), month: date.getUTCMonth() + 1, day: date.getUTCDate(), hour, minute }, timeZone);
    if (at > now) return at;
  }
  return null;
}

export function inWords(schedule: Schedule, timeZone: string): string {
  switch (schedule.kind) {
    case "request": return "When you ask";
    case "once": return new Date(schedule.at).toLocaleString("en-US", { timeZone, weekday: "long", month: "long", day: "numeric", hour: "numeric", minute: "2-digit" });
    case "every": {
      const { minutes } = schedule;
      const [n, unit] = minutes % 1440 === 0 ? [minutes / 1440, "day"] : minutes % 60 === 0 ? [minutes / 60, "hour"] : [minutes, "minute"];
      return n === 1 ? `Every ${unit}` : `Every ${n} ${unit}s`;
    }
    case "daily": {
      const days = [...new Set(schedule.days)].sort();
      const [hour, minute] = schedule.time.split(":").map(Number) as [number, number];
      const time = `${hour % 12 || 12}:${String(minute).padStart(2, "0")} ${hour < 12 ? "am" : "pm"}`;
      const which = days.length === 7 ? "Every day" : days.join() === "1,2,3,4,5" ? "Every weekday" : days.join() === "6,7" ? "Weekends" : `Every ${days.map((d) => DAYS[d - 1]).join(", ").replace(/, ([^,]*)$/, " and $1")}`;
      return `${which} at ${time}`;
    }
  }
}
