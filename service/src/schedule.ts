// When a job runs. Times of day are the owner's own, so nine o'clock stays nine when the clocks change.
import { z } from "zod";

const DAYS = ["Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday"];
export const Schedule = z.discriminatedUnion("kind", [
  z.strictObject({ kind: z.literal("once"), at: z.number().int().positive() }),
  z.strictObject({ kind: z.literal("every"), minutes: z.number().int().min(1).max(525_600) }),
  z.strictObject({ kind: z.literal("daily"), time: z.string().regex(/^([01]\d|2[0-3]):[0-5]\d$/, "Write the time as 07:10"), days: z.array(z.number().int().min(1).max(7)).min(1).max(7).default([1, 2, 3, 4, 5, 6, 7]) }),
  z.strictObject({ kind: z.literal("request") }),
  /** By the sun over the owner's home, some minutes before (-) or after. */
  z.strictObject({ kind: z.literal("sun"), event: z.enum(["sunrise", "sunset"]), offset: z.number().int().min(-720).max(720).default(0), days: z.array(z.number().int().min(1).max(7)).min(1).max(7).default([1, 2, 3, 4, 5, 6, 7]) }),
  /** For each new mail in the inbox from someone, or with one of these in it. */
  z.strictObject({ kind: z.literal("mail"), from: z.string().trim().min(2).max(120).optional(), about: z.array(z.string().trim().min(2).max(80)).max(20).default([]) }).refine((s) => s.from || s.about.length, "Say who the mail is from, or what is in it."),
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

export type Place = { lat: number; lon: number };
/** When the sun rises or sets on a day, to the minute. Null where it doesn't that day. After the NOAA's formulas. */
export function sunAt(day: string, { lat, lon }: Place, event: "sunrise" | "sunset"): number | null {
  const rad = Math.PI / 180, { sin, cos } = Math;
  const midday = Date.parse(`${day}T12:00Z`) - lon * 240_000;
  let at = midday;
  for (let again = 0; again < 3; again++) {
    const n = at / 86_400_000 - 10_957.5, g = rad * (357.529 + 0.98560028 * n), q = 280.459 + 0.98564736 * n;
    const l = rad * (q + 1.915 * sin(g) + 0.02 * sin(2 * g)), tilt = rad * (23.439 - 3.6e-7 * n);
    const declination = Math.asin(sin(tilt) * sin(l));
    const ahead = ((((q - Math.atan2(cos(tilt) * sin(l), cos(l)) / rad) % 360) + 540) % 360) - 180;
    const angle = (sin(-0.833 * rad) - sin(lat * rad) * sin(declination)) / (cos(lat * rad) * cos(declination));
    if (Math.abs(angle) > 1) return null;
    at = midday - ahead * 240_000 + (event === "sunset" ? 1 : -1) * (Math.acos(angle) / rad) * 240_000;
  }
  return Math.round(at / 60_000) * 60_000;
}

/** The first time after `now`. For "every", counted from the time it was due, so it keeps its rhythm. */
export function nextTime(schedule: Schedule, now: number, timeZone: string, due?: number, place?: Place | null): number | null {
  if (schedule.kind === "once") return due === undefined ? schedule.at : null;
  if (schedule.kind === "every") {
    const step = schedule.minutes * 60_000;
    return due === undefined ? now + step : due + (Math.floor((now - due) / step) + 1) * step;
  }
  if (schedule.kind === "request" || schedule.kind === "mail" || (schedule.kind === "sun" && !place)) return null;
  const [hour, minute] = (schedule.kind === "daily" ? schedule.time : "12:00").split(":").map(Number) as [number, number];
  const today = wall(now, timeZone);
  for (let ahead = schedule.kind === "sun" ? -1 : 0; ahead <= 8; ahead++) {
    const date = new Date(Date.UTC(today.year, today.month - 1, today.day + ahead));
    if (!schedule.days.includes(date.getUTCDay() || 7)) continue;
    const at = schedule.kind === "sun" ? sunAt(date.toISOString().slice(0, 10), place!, schedule.event) : instant({ year: date.getUTCFullYear(), month: date.getUTCMonth() + 1, day: date.getUTCDate(), hour, minute }, timeZone);
    if (at !== null && at + (schedule.kind === "sun" ? schedule.offset * 60_000 : 0) > now) return at + (schedule.kind === "sun" ? schedule.offset * 60_000 : 0);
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
      const [hour, minute] = schedule.time.split(":").map(Number) as [number, number];
      const time = `${hour % 12 || 12}:${String(minute).padStart(2, "0")} ${hour < 12 ? "am" : "pm"}`;
      return `${which(schedule.days)} at ${time}`;
    }
    case "sun": {
      const { offset, event } = schedule, n = Math.abs(offset);
      const long = n % 60 === 0 ? `${n / 60} hour${n === 60 ? "" : "s"}` : `${n} minutes`;
      return `${which(schedule.days)} ${offset === 0 ? `at ${event}` : `${long} ${offset < 0 ? "before" : "after"} ${event}`}`;
    }
    case "mail":
      return `When mail comes${schedule.from ? ` from ${schedule.from}` : ""}${schedule.about.length ? ` with ${schedule.about.slice(0, 3).map((w) => `“${w}”`).join(" or ")}${schedule.about.length > 3 ? " and the like" : ""}` : ""}`;
  }
}

function which(of: number[]): string {
  const days = [...new Set(of)].sort();
  return days.length === 7 ? "Every day" : days.join() === "1,2,3,4,5" ? "Every weekday" : days.join() === "6,7" ? "Weekends" : `Every ${days.map((d) => DAYS[d - 1]).join(", ").replace(/, ([^,]*)$/, " and $1")}`;
}
