// Working with the owner's day: what is busy, what is free, and how to say it.
import { fromLocal, toLocal } from "../schedule.ts";
import type { Event } from "./fastmail.ts";

export const MINUTE = 60_000;
export const dayAfter = (day: string, days = 1): string => new Date(Date.parse(`${day}T12:00:00Z`) + days * 86_400_000).toISOString().slice(0, 10);
export type Span = { start: number; end: number };

/** Only what has a time of day keeps the owner busy. A birthday doesn't. */
export const busy = (events: Event[]): Event[] => events.filter((e) => !e.allDay && e.end > e.start);
export const clash = (span: Span, events: Event[]): Event | undefined => busy(events).find((e) => e.start < span.end && e.end > span.start);

/** The gaps of at least `least` between two moments. */
export function gaps(from: number, to: number, events: Event[], least: number): Span[] {
  const out: Span[] = [];
  let at = from;
  for (const e of busy(events)) {
    if (e.end <= from || e.start >= to) continue; // Another day's.
    if (e.start - at >= least) out.push({ start: at, end: e.start });
    at = Math.max(at, e.end);
  }
  if (to - at >= least) out.push({ start: at, end: to });
  return out;
}

/** Openings on whole and half hours, spread over the days instead of all on the first one. */
export function openings(days: string[], hours: { from: string; to: string }, minutes: number, events: Event[], now: number, timeZone: string, most = 8): Span[] {
  const long = minutes * MINUTE;
  const perDay = days.map((day) => {
    const out: Span[] = [];
    for (const gap of gaps(Math.max(fromLocal(`${day}T${hours.from}`, timeZone), now), fromLocal(`${day}T${hours.to}`, timeZone), events, long)) {
      const first = Math.ceil(gap.start / (30 * MINUTE)) * 30 * MINUTE;
      // The start of a gap, and then one every two hours: enough to choose from.
      for (let start = first; start + long <= gap.end; start += Math.max(long, 120 * MINUTE)) out.push({ start, end: start + long });
    }
    return out;
  });
  const chosen: Span[] = [];
  for (let round = 0; chosen.length < most && perDay.some((d) => d.length > round); round++) for (const day of perDay) if (day[round] && chosen.length < most) chosen.push(day[round]!);
  return chosen.sort((a, b) => a.start - b.start);
}

const tidy = (text: string): string => text.replace(/:00(?=\s?[AP]M)/g, "").replace(/\s?([AP])M/g, (_, h) => ` ${h.toLowerCase()}m`).replace(/[\u2009\u202f]/g, " ");
export const sayTime = (at: number, timeZone: string): string => tidy(new Date(at).toLocaleTimeString("en-US", { timeZone, hour: "numeric", minute: "2-digit" }));
export const sayDay = (at: number, timeZone: string): string => new Date(at).toLocaleDateString("en-US", { timeZone, weekday: "long", month: "long", day: "numeric" });
/** "Friday, December 26, 9 am to 10:30 am". */
export function sayWhen({ start, end, allDay }: Span & { allDay: boolean }, timeZone: string): string {
  if (allDay) {
    const last = end - 1;
    return toLocal(start, timeZone).slice(0, 10) === toLocal(last, timeZone).slice(0, 10) ? `${sayDay(start, timeZone)}, all day` : `${sayDay(start, timeZone)} to ${sayDay(last, timeZone)}`;
  }
  const sameDay = toLocal(start, timeZone).slice(0, 10) === toLocal(end, timeZone).slice(0, 10);
  return `${sayDay(start, timeZone)}, ${sayTime(start, timeZone)} to ${sameDay ? "" : `${sayDay(end, timeZone)}, `}${sayTime(end, timeZone)}`;
}
