// What can be done with the calendar. An event without guests is only the owner's. With guests it reaches others.
import { z } from "zod";
import { fromLocal, toLocal } from "../schedule.ts";
import type { Event, Fastmail } from "../sources/fastmail.ts";
import { clash, MINUTE, sayWhen } from "../sources/times.ts";
import { sayPerson, Someone, TO_STOP } from "./mail.ts";
import { action, type Action } from "./types.ts";

const Start = z.string().regex(/^\d{4}-\d\d-\d\dT\d\d:\d\d$/, "Write times as 2026-12-22T09:00").describe("On the owner's clock, like 2026-12-22T09:00");
const Minutes = z.number().int().min(5).max(43_200);
const Title = z.string().trim().min(1).max(200);
const Where = z.string().trim().max(300);
const New = z.strictObject({ title: Title, start: Start, minutes: Minutes.default(60), allDay: z.boolean().default(false).describe("For whole days, with minutes as 1440 for each day"), where: Where.optional(), note: z.string().trim().max(2000).optional() });
/** `zone`: where the owner was when this was proposed. The times on the card are meant there, wherever they are when they say yes. */
type AddFacts = { clash: string | null; zone?: string };
type Was = Pick<Event, "id" | "title" | "start" | "end" | "allDay" | "where" | "guests">;

type ChangeFacts = Was & AddFacts;

export function calendarActions(source: Fastmail, zone: { timeZone: string }): Action[] {
  const there = (facts: { zone?: string } | null | undefined) => facts?.zone ?? zone.timeZone;
  const span = (e: { start: string; minutes: number; allDay: boolean }, tz = zone.timeZone) => ({ start: fromLocal(e.start, tz), end: fromLocal(e.start, tz) + e.minutes * MINUTE, allDay: e.allDay });
  /** In another zone than the owner is in now, it says which one is meant. */
  const say = (at: { start: number; end: number; allDay: boolean }, tz: string) => sayWhen(at, tz) + (tz === zone.timeZone || at.allDay ? "" : ` (${tz.split("/").at(-1)!.replaceAll("_", " ")} time)`);
  const when = (e: { start: string; minutes: number; allDay: boolean }, tz: string) => say(span(e, tz), tz);
  const inTheWay = async (e: { start: string; minutes: number; allDay: boolean }, not?: string): Promise<string | null> => {
    if (e.allDay) return null;
    const { start, end } = span(e);
    return clash({ start, end }, (await source.events(start, end)).filter((other) => other.id !== not))?.title ?? null;
  };
  const warn = (title: string | null | undefined) => (title ? [`At the same time as ${title}`] : []);
  const find = async (id: string, was: string, tz = zone.timeZone): Promise<Event | undefined> => {
    const at = fromLocal(was, tz);
    const near = (await source.events(at - 86_400_000, at + 2 * 86_400_000)).find((e) => e.id === id);
    // Moved further than a day: look wider before saying that it is gone.
    return near ?? (await source.events(at - 31 * 86_400_000, at + 92 * 86_400_000)).find((e) => e.id === id);
  };
  const same = (a: Was, b: Was) => a.start === b.start && a.end === b.end && a.title === b.title;

  return [
    action({
      name: "event.add", label: "Add to the calendar", description: "Put something in the owner's calendar. For meetings with other people use event.invite.",
      schema: New, level: "direct", min: "direct",
      prepare: async (e): Promise<AddFacts> => ({ clash: await inTheWay(e), zone: zone.timeZone }),
      show: (e, facts) => ({ title: `Add ${e.title}`, lines: [when(e, there(facts)), ...(e.where ? [e.where] : []), ...(e.note ? [e.note] : [])], warn: warn(facts?.clash), verb: "Add" }),
      place: (e, facts) => ({ title: e.title, ...span(e, there(facts)) }),
      editable: [{ key: "title", label: "Title" }, { key: "where", label: "Where" }],
      execute: (e, { facts }) => source.addEvent(e, there(facts as AddFacts | null)),
      undo: (_e, made: { id: string | null }) => { if (!made.id) throw new Error("Fastmail didn't say which event it is. You can delete it in your calendar."); return source.removeEvent(made.id); },
    }),
    action({
      name: "event.invite", label: "Invite people", description: "Put a meeting in the calendar and invite other people to it. They get an invitation by mail.",
      schema: New.extend({ guests: z.array(Someone).min(1).max(30) }), level: "ask", min: "ask", delayMs: TO_STOP,
      prepare: async (e): Promise<AddFacts> => ({ clash: await inTheWay(e), zone: zone.timeZone }),
      show: (e, facts) => ({ title: `Invite people to ${e.title}`, lines: [when(e, there(facts)), `Goes to: ${e.guests.map(sayPerson).join(", ")}`, ...(e.where ? [e.where] : []), ...(e.note ? [e.note] : [])], warn: warn(facts?.clash), verb: "Invite" }),
      place: (e, facts) => ({ title: e.title, ...span(e, there(facts)) }),
      editable: [{ key: "title", label: "Title" }, { key: "where", label: "Where" }, { key: "note", label: "Note", long: true }],
      execute: (e, { facts }) => source.addEvent(e, there(facts as AddFacts | null)),
    }),
    action({
      name: "event.change", label: "Move or change an event", description: "Move an event in the owner's calendar, or change its length, title or place. Give the id and the present start as read_calendar shows them. Other people in it are told.",
      schema: z.strictObject({ event: z.string().min(1).max(300), was: Start.describe("When it starts now"), start: Start.optional().describe("The new start"), minutes: Minutes.optional(), title: Title.optional(), where: Where.optional() }).refine((c) => c.start || c.minutes || c.title || c.where !== undefined, "Say what to change"),
      level: "ask", min: "ask", delayMs: (_c, was: ChangeFacts | null) => (was?.guests.length ? TO_STOP : 0),
      prepare: async (c): Promise<ChangeFacts> => {
        const found = await find(c.event, c.was);
        if (!found) throw new Error("That event isn't in the calendar. Read the calendar again.");
        const { id, title, start, end, allDay, where, guests } = found;
        return { id, title, start, end, allDay, where, guests, clash: await inTheWay(to(c, found), id), zone: zone.timeZone };
      },
      show: (c, was: ChangeFacts | null) => {
        if (!was) return { title: "Change an event", lines: [], verb: "Change" };
        const tz = there(was), next = to(c, was, tz);
        const moved = span(next, tz).start !== was.start || span(next, tz).end !== was.end;
        return {
          title: `${moved ? "Move" : "Change"} ${was.title}`, verb: moved ? "Move" : "Change", warn: warn(was.clash),
          lines: [...(moved ? [`From ${say(was, tz)}`, `To ${when(next, tz)}`] : [when(next, tz)]), ...(c.title ? [`New title: ${c.title}`] : []), ...(c.where !== undefined ? [`Where: ${c.where || "nowhere"}`] : []), ...(was.guests.length ? [`They will be told: ${was.guests.map(sayPerson).join(", ")}`] : [])],
        };
      },
      place: (c, was: ChangeFacts | null) => (was ? { title: c.title ?? was.title, ...span(to(c, was, there(was)), there(was)), moves: was.id } : null),
      recheck: async (c, { facts }) => {
        const was = facts as ChangeFacts;
        const present = await find(c.event, c.was, there(was));
        if (!present) return "This event is no longer in your calendar, so nothing was changed.";
        if (!same(present, was)) return `This event was changed in the meantime. It is now ${present.title}, ${sayWhen(present, zone.timeZone)}. Nothing was changed.`;
        // Someone who joined since would be told without having been on the card.
        if (present.guests.some((g) => !was.guests.some((w) => w.email === g.email))) return `Someone joined ${present.title} since you were asked, and would be told about this. Nothing was changed.`;
        return undefined;
      },
      execute: async (c, { facts }) => {
        const tz = there(facts as ChangeFacts), next = to(c, facts as Was, tz);
        await source.changeEvent(c.event, { ...next, title: c.title, where: c.where }, tz);
        return { now: next.start };
      },
      // Putting it back would send everyone another mail, so that is asked for like any other change.
      canUndo: (_c, was: ChangeFacts | null) => !was?.guests.length,
      undo: async (c, _result, { facts }) => {
        const was = facts as Was;
        await source.changeEvent(c.event, { ...to({}, was), title: c.title ? was.title : undefined, where: c.where !== undefined ? (was.where ?? "") : undefined });
      },
    }),
  ];

  /** The event as it will be: what isn't named stays as it was. */
  function to(c: { start?: string | undefined; minutes?: number | undefined }, was: Pick<Was, "start" | "end" | "allDay">, tz = zone.timeZone) {
    return { start: c.start ?? toLocal(was.start, tz), minutes: c.minutes ?? Math.round((was.end - was.start) / MINUTE), allDay: was.allDay };
  }
}
