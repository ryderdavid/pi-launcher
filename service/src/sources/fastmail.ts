// The owner's mail, calendar and contacts. Reading and changing are apart: tools get a Reader, only actions get the rest.
import { Mcp } from "./mcp.ts";
import { fromLocal, toLocal } from "../schedule.ts";

export type Person = { name?: string | undefined; email: string };
export type Mail = { id: string; thread: string; subject: string; from: Person[]; to: Person[]; cc: Person[]; replyTo: Person[]; at: string; preview: string; text: string; read: boolean; flagged: boolean; draft: boolean; labels: { name: string; role: string | null }[] };
export type Event = { id: string; title: string; start: number; end: number; allDay: boolean; where: string | null; link: string | null; /** Everyone but the owner. */ guests: Person[]; note: string };

/** What the reading tools and the brief can use. Nothing in it changes anything. */
export type Reader = Pick<Fastmail, "search" | "thread" | "mail" | "events" | "contacts" | "own">;

const people = (list: any): Person[] => (Array.isArray(list) ? list : []).filter((p) => p?.email).map((p) => ({ ...(p.name ? { name: String(p.name) } : {}), email: String(p.email) }));
const asMail = (m: any): Mail => ({
  id: m.id, thread: m.threadId, subject: m.subject || "(no subject)", from: people(m.from), to: people(m.to), cc: people(m.cc), replyTo: people(m.replyTo), at: m.receivedAt, preview: m.preview ?? "", text: m.bodyText ?? "",
  read: m.isRead === true, flagged: m.isFlagged === true, draft: m.isDraft === true, labels: (m.labels ?? (m.folder ? [m.folder] : [])).map((l: any) => ({ name: l.name, role: l.role ?? null })),
});

/** "PT1H30M", "P2D" in milliseconds. */
export function duration(text: string | null | undefined): number {
  const m = /^P(?:(\d+)W)?(?:(\d+)D)?(?:T(?:(\d+)H)?(?:(\d+)M)?(?:(\d+)S)?)?$/.exec(text ?? "");
  return m ? ((+(m[1] ?? 0) * 7 + +(m[2] ?? 0)) * 24 * 60 + +(m[3] ?? 0) * 60 + +(m[4] ?? 0)) * 60_000 + +(m[5] ?? 0) * 1000 : 0;
}
const DAY = 86_400_000;
const PAGE = 50;

export class Fastmail {
  readonly #mcp: Mcp | undefined;
  readonly #zone: { timeZone: string };
  constructor(mcp: Mcp | undefined, zone: { timeZone: string }) {
    this.#mcp = mcp;
    this.#zone = zone;
  }
  get connected(): boolean {
    return this.#mcp !== undefined;
  }
  get #line(): Mcp {
    if (!this.#mcp) throw new Error("Mail and calendar aren't connected on the Mac yet.");
    return this.#mcp;
  }

  // ---- Reading ----

  async search(query: string, limit: number, signal?: AbortSignal): Promise<Mail[]> {
    return ((await this.#line.read("search_email", { query, limit }, signal))?.results ?? []).map(asMail);
  }
  async thread(id: string, signal?: AbortSignal): Promise<Mail[]> {
    return ((await this.#line.read("read_thread", { threadId: id }, signal)) ?? []).map(asMail);
  }
  async mail(id: string, signal?: AbortSignal): Promise<Mail> {
    return asMail(await this.#line.read("read_email", { id }, signal));
  }
  async contacts(query: string, signal?: AbortSignal): Promise<{ name: string; emails: string[]; phones: string[] }[]> {
    const list = (await this.#line.read("search_contacts", { query, limit: 10 }, signal))?.results ?? [];
    const plain = (v: any, key: string): string[] => (Array.isArray(v) ? v : []).map((x) => (typeof x === "string" ? x : (x?.[key] ?? x?.value ?? ""))).filter(Boolean);
    return list.map((c: any) => ({ name: c.name ?? "", emails: plain(c.emails, "email"), phones: plain(c.phones, "number") }));
  }
  /** The owner's own addresses. They don't change often. */
  #own: Promise<string[]> | undefined;
  own(): Promise<string[]> {
    return (this.#own ??= (async () => (await this.#line.read("list_identities", {})).map((i: any) => String(i.email).toLowerCase()))().catch((error) => {
      this.#own = undefined;
      throw error;
    }));
  }
  /** Everything that touches this stretch of time, in order, on every calendar. */
  async events(from: number, to: number, signal?: AbortSignal): Promise<Event[]> {
    const own = await this.own();
    const found = new Map<string, Event>();
    // Asked from earlier on, because the server only looks at when something starts.
    let after = toLocal(from - 14 * DAY, this.#zone.timeZone);
    const before = toLocal(to, this.#zone.timeZone);
    for (let page = 0; page < 20; page++) {
      const raw: any[] = (await this.#line.read("search_events", { after: `${after}:00`, before: `${before}:00`, limit: PAGE }, signal)) ?? [];
      // What the owner said no to is not in their day.
      for (const e of raw) if (!(e.participants ?? []).some((p: any) => p.status === "declined" && own.includes(String(p.email).toLowerCase()))) found.set(e.id, this.#event(e, own));
      const last = raw.length < PAGE ? undefined : raw.map((e) => toLocal(this.#event(e, own).start, this.#zone.timeZone)).sort().at(-1);
      if (!last || last <= after) break;
      after = last;
    }
    return [...found.values()].filter((e) => e.start < to && (e.end > from || (e.end === e.start && e.start >= from))).sort((a, b) => a.start - b.start || a.end - b.end);
  }
  #event(e: any, own: string[]): Event {
    const allDay = e.isAllDay === true;
    // An all-day event has no time zone: it is the owner's own day.
    const start = fromLocal(allDay ? `${String(e.start).slice(0, 10)}T00:00` : String(e.start).slice(0, 16), allDay ? this.#zone.timeZone : e.timeZone || this.#zone.timeZone);
    const place = (e.locations ?? [])[0];
    const link = (e.virtualLocations ?? [])[0];
    const long = duration(e.duration);
    return {
      id: e.id, title: e.title || "(no title)", start, end: allDay ? fromLocal(`${toLocal(start + (long || DAY) + DAY / 4, this.#zone.timeZone).slice(0, 10)}T00:00`, this.#zone.timeZone) : start + long, allDay,
      where: (typeof place === "string" ? place : place?.name) || null, link: (typeof link === "string" ? link : link?.uri) || null, guests: people(e.participants).filter((p) => !own.includes(p.email.toLowerCase())), note: e.description ?? "",
    };
  }

  // ---- Changing. Only actions call these. ----

  async send(mail: Outgoing): Promise<{ id: string | null }> {
    return { id: idOf(await this.#line.write("send_email", outgoing(mail))) };
  }
  async draft(mail: Outgoing): Promise<{ id: string | null }> {
    return { id: idOf(await this.#line.write("draft_email", outgoing(mail))) };
  }
  async trash(ids: string[]): Promise<void> {
    await this.#line.write("delete_email", { ids });
  }
  async archive(ids: string[]): Promise<void> {
    await this.#line.write("archive_email", { ids });
  }
  async update(ids: string[], change: { isRead?: boolean; isFlagged?: boolean; addLabels?: string[]; removeLabels?: string[] }): Promise<void> {
    await this.#line.write("update_email", { ids, ...change });
  }
  async addEvent(event: { title: string; start: string; minutes: number; allDay: boolean; where?: string | undefined; note?: string | undefined; guests?: Person[] | undefined }, timeZone = this.#zone.timeZone): Promise<{ id: string | null }> {
    const { title, start, minutes, allDay, where, note, guests } = event;
    return { id: idOf(await this.#line.write("create_event", { title, ...times(start, minutes, allDay, timeZone), ...(where ? { location: where } : {}), ...(note ? { description: note } : {}), ...(guests?.length ? { participants: guests } : {}) })) };
  }
  async changeEvent(id: string, change: { title?: string | undefined; start: string; minutes: number; allDay: boolean; where?: string | undefined }, timeZone = this.#zone.timeZone): Promise<void> {
    await this.#line.write("update_event", { id, ...times(change.start, change.minutes, change.allDay, timeZone), ...(change.title ? { title: change.title } : {}), ...(change.where !== undefined ? { location: change.where } : {}) });
  }
  async removeEvent(id: string): Promise<void> {
    await this.#line.write("delete_event", { id });
  }
}

export type Outgoing = { to: Person[]; cc: Person[]; subject?: string | undefined; text: string; replyTo?: string | undefined };
/** Exactly these people and these words: no "reply to all", and no Markdown that could change how it reads. */
const outgoing = ({ to, cc, subject, text, replyTo }: Outgoing) => ({ to, ...(cc.length ? { cc } : {}), ...(replyTo ? { mode: "reply", emailId: replyTo, replyAll: false, ...(subject ? { subject } : {}) } : { mode: "new", subject }), body: text, format: "text" });
const times = (start: string, minutes: number, allDay: boolean, timeZone: string) =>
  allDay ? { isAllDay: true, start: start.slice(0, 10), duration: `P${Math.max(1, Math.round(minutes / 1440))}D` } : { isAllDay: false, start: `${start}:00`, timeZone, duration: `PT${minutes}M` };
const idOf = (answer: any): string | null => answer?.id ?? answer?.emailId ?? answer?.draftId ?? answer?.eventId ?? null;
