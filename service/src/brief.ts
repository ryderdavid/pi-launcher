// The morning brief. The shape of the day comes straight from the calendar, without a model. What can be cleared
// comes from Desk's look through the mail, as one card, so ticking four things is one decision.
import type { CardView } from "./approvals.ts";
import type { Approvals } from "./approvals.ts";
import type { Core } from "./core.ts";
import type { Jobs, JobView } from "./jobs.ts";
import type { Runs } from "./runs.ts";
import { fromLocal, toLocal } from "./schedule.ts";
import type { Event, Reader } from "./sources/fastmail.ts";
import { busy, dayAfter, gaps, MINUTE, sayTime } from "./sources/times.ts";
import type { Block } from "./chat/blocks.ts";
import { isTime } from "./chat/blocks.ts";
import type { RunRow } from "./store.ts";
import { message, ServiceError } from "./util.ts";

const JOB = "brief_job";
const REQUEST = `Prepare the owner's morning brief: find small things in their mail and calendar that they can clear with one tap.

1. Look at the mail from the last two days that is unread or not answered, and at today's calendar.
2. Pick at most five small things that really matter and are complete as they are: a short reply that is clearly right, a nudge for something promised that is late, an event to add, a clash to solve, newsletters to archive. Read a conversation before you answer it. Leave out anything you would have to guess about, and anything only advertising asks for.
3. If there are any, propose them all in one propose_action call. In "why", say in one sentence what is worth knowing.
4. If there is nothing, propose nothing and answer with one short sentence.

Don't describe the calendar: the owner sees it above this. Don't use show_blocks or show_on_now.`;

export type DayEvent = { id: string; title: string; start: number; end: number; allDay: boolean; where: string | null; about: string };
export type DaysView = { at: number; connected: boolean; /** Empty when they couldn't be read, with the reason in `problem`. */ days: { day: string; start: number; end: number; events: DayEvent[] }[]; problem: string | null };
export type BriefView = {
  day: string; at: number;
  /** One line about the shape of the day. */
  line: string; from: number; to: number; events: DayEvent[]; free: { start: number; end: number }[];
  unread: number | null;
  /** What couldn't be read, by name, with what to do. */
  missing: { source: string; why: string }[];
  looked: { run: string; status: string; at: number; said: string | null } | null; card: CardView | null;
  every: { id: string; on: boolean; when: string } | null;
};

export class Brief {
  readonly #core: Core;
  readonly #jobs: Jobs;
  readonly #runs: Runs;
  readonly #approvals: Approvals;
  readonly #source: Reader & { connected: boolean };
  constructor(core: Core, jobs: Jobs, runs: Runs, approvals: Approvals, source: Reader & { connected: boolean }) {
    this.#core = core;
    this.#jobs = jobs;
    this.#runs = runs;
    this.#approvals = approvals;
    this.#source = source;
  }

  /** Made once, when mail is first connected. If the owner removes it, it stays removed. */
  setUp(): void {
    const { db } = this.#core;
    if (!this.#source.connected || db.get("SELECT 1 FROM meta WHERE key=?", JOB)) return;
    db.tx(() => {
      const { id } = this.#jobs.create({ title: "Morning brief", role: "desk", prompt: REQUEST, schedule: { kind: "daily", time: "07:00" }, repeatable: true });
      db.run("INSERT INTO meta(key,value) VALUES(?,?)", JOB, id);
    });
  }
  get job(): string | undefined {
    return this.#core.db.get<{ value: string }>("SELECT value FROM meta WHERE key=?", JOB)?.value;
  }
  /** Looks through the mail now. A second tap finds the look that is under way. */
  look(): string {
    const id = this.job;
    if (!id || !this.#job()) throw new ServiceError(409, "no_brief", "The morning brief was removed on this Mac.");
    const going = this.#core.db.get<{ id: string }>("SELECT id FROM runs WHERE job_id=? AND status IN ('queued','running')", id);
    return going?.id ?? this.#jobs.runNow(id, { alone: true });
  }
  #job(): JobView | undefined {
    return this.job ? this.#jobs.list().find((job) => job.id === this.job) : undefined;
  }

  /** Today and the two days after it, for the owner's side of the open screen. */
  async days(): Promise<DaysView> {
    const { now, config } = this.#core;
    const { timeZone } = config;
    if (!this.#source.connected) return { at: now(), connected: false, days: [], problem: null };
    const today = toLocal(now(), timeZone).slice(0, 10);
    const names = [0, 1, 2].map((n) => dayAfter(today, n));
    const starts = [...names, dayAfter(today, 3)].map((day) => fromLocal(`${day}T00:00`, timeZone));
    try {
      const events = await this.#source.events(starts[0]!, starts[3]!);
      return { at: now(), connected: true, problem: null, days: names.map((day, i) => ({ day, start: starts[i]!, end: starts[i + 1]!, events: events.filter((e) => e.start < starts[i + 1]! && (e.end > starts[i]! || e.start >= starts[i]!)).map((e) => dayEvent(e, timeZone)) })) };
    } catch (error) {
      return { at: now(), connected: true, days: [], problem: message(error) };
    }
  }

  async view(): Promise<BriefView> {
    const { db, now, config } = this.#core;
    const { timeZone } = config;
    const day = toLocal(now(), timeZone).slice(0, 10);
    const [start, end] = [fromLocal(`${day}T00:00`, timeZone), fromLocal(`${dayAfter(day)}T00:00`, timeZone)];
    const missing: BriefView["missing"] = [];
    const or = async <T>(source: string, read: Promise<T>): Promise<T | null> => read.catch((error) => { missing.push({ source, why: message(error) }); return null; });
    const [events, unread] = this.#source.connected
      ? await Promise.all([or("Calendar", this.#source.events(start, end)), or("Mail", this.#source.search("in:inbox is:unread", 25).then((found) => found.length))])
      : (missing.push({ source: "Mail and calendar", why: "They aren't connected on your Mac yet." }), [null, null]);
    const last = this.job ? db.get<RunRow>("SELECT * FROM runs WHERE job_id=? AND kind='job' AND queued_at>=? ORDER BY queued_at DESC, rowid DESC", this.job, start) : undefined;
    const card = last && db.get<{ id: string }>("SELECT id FROM cards WHERE run_id=? AND status!='collecting'", last.id);
    const job = this.#job();
    const timed = busy(events ?? []);
    // From eight to six, or wider when the day itself is.
    const from = Math.min(fromLocal(`${day}T08:00`, timeZone), ...timed.map((e) => Math.max(e.start, start)));
    const to = Math.max(fromLocal(`${day}T18:00`, timeZone), ...timed.map((e) => Math.min(e.end, end)));
    const free = events ? gaps(from, to, events, 60 * MINUTE) : [];
    return {
      day, at: now(), line: events ? shape(events, free, to, now(), timeZone) : "Your calendar couldn't be read.", from, to, events: (events ?? []).map((e) => dayEvent(e, timeZone)), free, unread, missing,
      looked: last ? { run: last.id, status: last.status, at: last.ended_at ?? last.started_at ?? last.queued_at, said: last.status === "done" ? last.result : last.reason } : null,
      card: card ? this.#approvals.view(card.id) : null, every: job ? { id: job.id, on: job.enabled, when: job.when } : null,
    };
  }

  /** Puts times over the owner's real calendar. */
  async fill(block: Block): Promise<Block> {
    const slots = block.slots as string[] | undefined;
    if (block.component !== "Slots" || !this.#source.connected || !slots?.every(isTime)) return block;
    const { timeZone } = this.#core.config;
    const minutes = (block.minutes as number | undefined) ?? 60;
    const days = [...new Set(slots.map((slot) => slot.slice(0, 10)))].sort();
    try {
      const events = busy(await this.#source.events(fromLocal(`${days[0]}T00:00`, timeZone), fromLocal(`${dayAfter(days.at(-1)!)}T00:00`, timeZone)));
      return {
        ...block, slots: [...slots].sort(), minutes,
        days: days.map((day) => {
          const [start, end] = [fromLocal(`${day}T00:00`, timeZone), fromLocal(`${dayAfter(day)}T00:00`, timeZone)];
          const its = events.filter((e) => e.start < end && e.end > start);
          const clashes = slots.filter((slot) => slot.startsWith(day)).flatMap((slot) => { const at = fromLocal(slot, timeZone); const e = its.find((e) => e.start < at + minutes * MINUTE && e.end > at); return e ? [[slot, e.title]] : []; });
          return { day, busy: its.map((e) => ({ title: e.title, start: toLocal(Math.max(e.start, start), timeZone), end: toLocal(Math.min(e.end, end - MINUTE), timeZone) })), clashes: Object.fromEntries(clashes) };
        }),
      };
    } catch (error) {
      return { ...block, unchecked: `These weren't checked against your calendar. ${message(error)}` };
    }
  }
}

function shape(events: Event[], free: { start: number; end: number }[], to: number, now: number, timeZone: string): string {
  const timed = busy(events);
  const time = (at: number) => sayTime(at, timeZone);
  if (!timed.length) return events.length ? `Nothing at a set time today, and ${events[0]!.title}.` : "Nothing is planned today.";
  const left = timed.filter((e) => e.end > now);
  if (!left.length) return "Nothing more is planned today.";
  const first = left[0]!;
  const next = first.start > now ? `${left.length === 1 ? "One thing" : `${left.length} things`} ${left.length < timed.length ? "left " : ""}today, ${left.length === 1 ? "" : "the first "}at ${time(first.start)}` : `${first.title} until ${time(first.end)}`;
  const last = left.at(-1)!;
  const open = free.find((g) => g.start >= last.end && g.end >= to);
  return `${next}. ${open ? `Free after ${time(open.start)}.` : `The last ends at ${time(last.end)}.`}`;
}

const dayEvent = (e: Event, timeZone: string): DayEvent => ({ id: e.id, title: e.title, start: e.start, end: e.end, allDay: e.allDay, where: e.where, about: about(e, timeZone) });

function about(e: Event, timeZone: string): string {
  const guests = e.guests.map((g) => g.name ?? g.email);
  return `${e.title}${e.allDay ? ", all day" : `, ${sayTime(e.start, timeZone)} to ${sayTime(e.end, timeZone)}`}${e.where ? `, at ${e.where.length > 80 ? `${e.where.slice(0, 80)}…` : e.where}` : ""}.${guests.length ? ` With ${guests.length > 3 ? `${guests.slice(0, 2).join(", ")} and ${guests.length - 2} others` : guests.join(", ").replace(/, ([^,]*)$/, " and $1")}.` : ""}`;
}
