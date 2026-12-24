// Who may use what. Rows are services, and a role has a service or not. Within a service each thing is Yes, Ask or Off. Some things never
// move: every action keeps its minimum, and what reads the open web never gets the owner's private things.
import type { Action, Actions, Level } from "./actions/types.ts";
import { strictest } from "./actions/types.ts";
import type { Changes, ChangeView } from "./changes.ts";
import type { Apis } from "./apis.ts";
import type { Connected } from "./connected.ts";
import type { Connections, ConnectionView } from "./connections.ts";
import type { Core } from "./core.ts";
import { adviceWithout, type Role } from "./roles.ts";
import type { Scripts } from "./scripts.ts";
import type { Skills } from "./skills.ts";
import { ServiceError, short } from "./util.ts";

type Service = { id: string; title: string; tools: string[]; actions: string[]; /** Only this role may have it. */ only?: string; /** Holds something of the owner's own, or can act on it. */ own?: boolean };
export const SERVICES: Service[] = [
  { id: "mail", title: "Mail", tools: ["search_mail", "read_mail"], actions: ["mail.send", "mail.draft", "mail.archive", "mail.mark"], own: true },
  { id: "calendar", title: "Calendar", tools: ["read_calendar", "find_times", "find_contact"], actions: ["event.add", "event.invite", "event.change"], own: true },
  { id: "house", title: "House", tools: ["look_at_house"], actions: ["house.do"], own: true },
  { id: "web", title: "The web", tools: ["search_web", "read_page"], actions: [], only: "scout" },
  { id: "lists", title: "Lists", tools: [], actions: ["list.add", "outbox.append"] },
  { id: "jobs", title: "Always on", tools: ["see_jobs"], actions: ["job.create", "job.change"] },
];
const SERVER_TOOLS = ["find_tools", "read_with_tool"], SERVER_ACTION = "tool.use", API_TOOL = "read_api", API_ACTION = "api.call";
const LINKED = [...SERVER_TOOLS, SERVER_ACTION, API_TOOL, API_ACTION];
/** The owner's standing scripts, as one row. */
const MAC = "mac", FEED_TOOL = "read_feed";
const isLinked = (id: string): boolean => /^(server|api):/.test(id);
/** The two things an API can be used for. */
const USES = { read: ["Read from it", "What it knows. It changes nothing"], change: ["Change something with it", "You see what goes there, and decide each time"] } as const;
/** The role that opens web pages anyone may have written. */
const OUTSIDE = "scout";
const TITLES: Record<string, [title: string, detail: string]> = {
  read_feed: ["Read your own scripts", "What they last said, and how old that is"], search_mail: ["Search mail", "Subjects, people and first lines"], read_mail: ["Read mail", "Whole conversations"], read_calendar: ["Read your calendar", "What is planned, and with whom"], find_times: ["Find free times", "Only when you are free"], find_contact: ["Look up people", "Names, addresses and numbers"],
  look_at_house: ["See the house", "Lights, locks, sensors and heating"], search_web: ["Search the web", "A small cost for each search"], read_page: ["Open web pages", "Only reads them"], see_jobs: ["See what is always on", "Names and times"],
};
const DETAIL: Record<string, string> = {
  "mail.send": "Stoppable for 10 seconds", "mail.draft": "Stays in your drafts", "mail.archive": "Waits a minute first", "mail.mark": "Can be undone", "event.add": "Without guests", "event.invite": "Mails the guests", "event.change": "Can be undone, and guests are told",
  "house.do": "Lights, blinds, heating and locking", "list.add": "Can be undone", "outbox.append": "A file on your Mac", "job.create": "You see it first", "job.change": "You see it first",
};
/** What each preset makes of things that change something. */
export const PRESETS = ["look", "ask", "trust", "off"] as const;
export type Preset = (typeof PRESETS)[number];
export type Setting = "yes" | "ask" | "off";
export type Part = { name: string; title: string; detail: string; group: "look" | "change" | "hard"; set: Setting; /** The settings it can have. One means it is fixed. */ can: Setting[]; /** Why it can't go further. */ fixed: string | null; /** Its server doesn't say whether it changes anything. */ silent?: boolean; fingerprint: boolean };
export type ServiceView = {
  id: string; title: string; connected: boolean; problem: string | null; says: string; preset: Preset | null;
  roles: { role: string; title: string; on: boolean; /** Why this can't be changed. */ locked: string | null }[];
};

export class Access {
  readonly #core: Core;
  readonly #changes: Changes;
  readonly #connected: Connected;
  readonly #skills: Skills;
  readonly #connections: Connections;
  readonly #apis: Apis;
  readonly #scripts: () => Scripts;
  /** Whether what a tool or action needs is connected. */
  readonly #here: (name: string) => boolean;
  /** What is wrong with a connection now, if anything. */
  problem: (service: string) => string | null = () => null;
  constructor(core: Core, changes: Changes, connected: Connected, skills: Skills, here: (name: string) => boolean, connections: Connections, apis: Apis, scripts: () => Scripts) {
    this.#scripts = scripts;
    this.#connections = connections;
    apis.may = (role, name, part) => this.#has(role, `api:${name}`) && this.#set("*", `api:${name}/${part}`) === true;
    connected.also = (role, find) => apis.found(role, find);
    this.#apis = apis;
    this.#core = core;
    this.#changes = changes;
    this.#connected = connected;
    this.#skills = skills;
    this.#here = here;
    connected.may = (role, server) => this.#has(role, `server:${server}`);
  }

  #services(): Service[] {
    return [...SERVICES, ...this.#connected.names().map((name) => ({ id: `server:${name}`, title: name, tools: [], actions: [], own: true })), ...this.#connections.apis().map(({ name }) => ({ id: `api:${name}`, title: name, tools: [], actions: [], own: true })), ...(this.#scripts().standing().length ? [{ id: MAC, title: "From your Mac", tools: [FEED_TOOL], actions: [], own: true }] : [])];
  }
  /** Whether the owner switched reading on for this API. */
  reads(api: string): boolean {
    return this.#set("*", `api:${api}/read`) === true;
  }
  /** Whether a role may read this standing script. */
  mayFeed(role: string, name: string): boolean {
    return this.#has(role, MAC) && this.#set("*", `${MAC}/${name}`) !== false;
  }
  #service(id: string): Service {
    const service = this.#services().find((s) => s.id === id);
    if (!service) throw new ServiceError(404, "no_service", "There is no such service.");
    return service;
  }
  #set(role: string, name: string): boolean | undefined {
    const row = this.#core.db.get<{ allowed: number }>("SELECT allowed FROM access WHERE role=? AND name=?", role, name);
    return row && row.allowed === 1;
  }
  /** Why a role can never have a service. */
  #locked(role: string, service: Service): string | null {
    if (service.only && service.only !== role) return "Only Scout opens the web, so no page can reach your mail or your house.";
    if (service.own && role === OUTSIDE) return "Scout reads pages that anyone can write, so it never gets your own things.";
    return null;
  }
  #has(role: string, id: string): boolean {
    const service = this.#services().find((s) => s.id === id);
    if (!service || this.#locked(role, service)) return false;
    const set = this.#set(role, id);
    if (set !== undefined) return set;
    const made = this.#core.roles.made(role);
    if (!made) return false;
    if (id.startsWith("api:") || id === MAC) return false;
    if (id.startsWith("server:")) return made.actions.includes(SERVER_ACTION);
    return [...service.tools, ...service.actions].some((name) => made.tools.includes(name) || made.actions.includes(name));
  }

  /** A role as the owner has it now. */
  role(made: Role): Role {
    const { db } = this.#core;
    const off = new Set(db.all<{ name: string }>("SELECT name FROM access WHERE role='*' AND allowed=0").map((row) => row.name));
    const set = new Map(db.all<{ name: string; allowed: number }>("SELECT name, allowed FROM access WHERE role=?", made.name).map((row) => [row.name, row.allowed === 1]));
    let tools = made.tools, actions = made.actions;
    for (const service of SERVICES) {
      const gave = set.get(service.id);
      if (gave === undefined) continue;
      const without = (names: string[], of: string[]) => names.filter((name) => !of.includes(name));
      tools = without(tools, service.tools);
      actions = without(actions, service.actions);
      if (gave && !this.#locked(made.name, service)) {
        tools = [...tools, ...service.tools.filter(this.#here)];
        actions = [...actions, ...service.actions.filter(this.#here)];
      }
    }
    const servers = this.#connected.names().some((name) => this.#has(made.name, `server:${name}`));
    const apis = this.#connections.apis().map((row) => row.name), reads = apis.some((name) => this.#apis.may(made.name, name, "read")), changes = apis.some((name) => this.#apis.may(made.name, name, "change"));
    const feeds = this.#scripts().standing().filter((s) => this.mayFeed(made.name, s.name));
    const has: Record<string, boolean> = { find_tools: servers || reads || changes, read_with_tool: servers, [SERVER_ACTION]: servers, [FEED_TOOL]: feeds.length > 0, [API_TOOL]: reads, [API_ACTION]: changes };
    const keep = (name: string) => !off.has(name) && (has[name] ?? true);
    tools = tools.filter(keep);
    actions = actions.filter(keep);
    const lost = [...made.tools, ...made.actions].filter((name) => !tools.includes(name) && !actions.includes(name));
    const linked = [
      ...this.#connected.names().filter((name) => this.#has(made.name, `server:${name}`)).map((name) => [name, this.#connected.known(name).filter((t) => t.state === "on").map((t) => t.title)] as const).filter(([, on]) => on.length).map(([name, on]) => `- ${name} (find_tools): ${short(on.join(", "), 300)}`),
      ...this.#connections.apis().filter((row) => ["read", "change"].some((use) => this.#apis.may(made.name, row.name, use as "read"))).map((row) => `- ${row.name} (find_tools): ${short(row.about, 300)}`),
      ...feeds.map((s) => `- ${s.name} (${FEED_TOOL}): ${short(s.about, 300)}`),
    ];
    const role = { ...made, linked, tools, actions, about: lost.length ? adviceWithout(made.about, lost) : made.about, handsTo: (made.handsTo ?? []).filter((name) => !this.#off(name)) };
    return this.#skills.addTo(role);
  }
  #off(role: string): boolean {
    return this.#core.db.get("SELECT 1 FROM meta, json_each(meta.value, '$.rolesOff') e WHERE meta.key='settings' AND e.value=?", role) !== undefined;
  }

  /** Every tool and action there is, and which service it belongs to. For Grow and the checks at the start. */
  serviceOf(name: string): Service | undefined {
    if (name === FEED_TOOL) return { id: MAC, title: "From your Mac", tools: [FEED_TOOL], actions: [], own: true };
    return SERVICES.find((s) => s.tools.includes(name) || s.actions.includes(name)) ?? (LINKED.includes(name) ? { id: "servers", title: "Connected tools", tools: [...SERVER_TOOLS, API_TOOL], actions: [SERVER_ACTION, API_ACTION], own: true } : undefined);
  }
  titleOf(name: string): string {
    return TITLES[name]?.[0] ?? this.#core.actions.get(name)?.label ?? (SERVER_TOOLS.includes(name) || name === API_TOOL ? "Read with connected tools" : name.replaceAll("_", " "));
  }
  /** Whether a role could be given this at all. */
  couldHave(role: string, name: string): boolean {
    const service = this.serviceOf(name);
    return service !== undefined && !this.#locked(role, service) && this.#here(name);
  }

  // ---- What the owner sees ----

  list(): ServiceView[] {
    return this.#services().map((service) => this.#view(service));
  }
  #view(service: Service): ServiceView {
    const connected = isLinked(service.id) || [...service.tools, ...service.actions].some(this.#here);
    const parts = this.parts(service.id), problem = this.problem(service.id);
    const asks = parts.filter((p) => p.group !== "look" && p.set === "ask"), acts = parts.filter((p) => p.group !== "look" && p.set !== "off");
    const on = parts.filter((p) => p.set !== "off"), linked = `${service.id.startsWith("api:") ? "" : `${on.length} of ${parts.length} tools, `}${asks.length ? "asks first" : "look only"}`;
    const says = service.id === MAC ? (on.length ? `${on.length === parts.length ? "" : `${on.length} of `}${parts.length} ${parts.length === 1 ? "script" : "scripts"} of your own` : "Nothing is on") : connected && !problem && isLinked(service.id) ? (on.length ? linked.replace(/^./, (c) => c.toUpperCase()) : "Nothing is on yet") : !connected ? "Not connected on your Mac" : (problem ?? (!acts.length ? "Look only" : asks.length ? `Asks to ${asks[0]!.title[0]?.toLowerCase() ?? ""}${asks[0]!.title.slice(1)}${asks.length > 1 ? ", and more" : ""}` : "Doesn't ask"));
    return {
      id: service.id, title: service.title, connected, problem: connected ? problem : null, says, preset: this.#preset(parts, isLinked(service.id)),
      roles: this.#core.roles.all().map((role) => ({ role: role.name, title: role.title, on: connected && this.#has(role.name, service.id), locked: this.#locked(role.name, service) })),
    };
  }
  view(id: string): ServiceView & { parts: Part[]; connection: ConnectionView | null } {
    const service = this.#service(id);
    return { ...this.#view(service), parts: this.parts(id), connection: isLinked(id) ? this.#connections.view(service.title) : null };
  }

  parts(id: string): Part[] {
    const service = this.#service(id);
    if (id.startsWith("server:"))
      return this.#connected.known(service.title).map((tool) => ({
        name: tool.tool, title: tool.title, detail: tool.state === "changed" ? "Changed since you allowed it. Look again" : tool.state === "gone" ? "No longer there" : tool.state === "new" ? `New. ${short(tool.about, 90)}` : short(tool.about, 100), group: tool.reads ? "look" : "hard", silent: tool.silent,
        set: tool.state !== "on" ? "off" : tool.reads ? "yes" : "ask", can: tool.silent ? ["yes", "ask", "off"] : tool.reads ? ["yes", "off"] : ["ask", "off"],
        fixed: tool.reads || tool.silent ? null : "Pi can't undo it, so it always asks", fingerprint: false,
      }));
    if (id === MAC)
      return this.#scripts().standing().map((s) => ({ name: s.name, title: s.name.replaceAll("-", " ").replace(/^./, (c) => c.toUpperCase()), detail: short(s.about, 100), group: "look", set: this.#set("*", `${MAC}/${s.name}`) === false ? "off" : "yes", can: ["yes", "off"], fixed: null, fingerprint: false }));
    if (id.startsWith("api:"))
      return (["read", "change"] as const).map((name) => {
        const on = this.#set("*", `${id}/${name}`) === true, looks = name === "read";
        return { name, title: USES[name][0], detail: USES[name][1], group: looks ? "look" : "hard", set: !on ? "off" : looks ? "yes" : "ask", can: looks ? ["yes", "off"] : ["ask", "off"], fixed: looks ? null : "Pi can't undo it, so it always asks", fingerprint: false };
      });
    const { actions } = this.#core;
    const off = (name: string) => this.#set("*", name) === false;
    return [
      ...service.tools.filter(this.#here).map((name): Part => ({ name, title: TITLES[name]?.[0] ?? name, detail: TITLES[name]?.[1] ?? "", group: "look", set: off(name) ? "off" : "yes", can: ["yes", "off"], fixed: null, fingerprint: false })),
      ...service.actions.filter(this.#here).flatMap((name): Part[] => {
        const action = actions.get(name);
        if (!action) return [];
        const level = this.level(action);
        const free = action.min === "direct";
        return [
          { name, title: action.label ?? name, detail: DETAIL[name] ?? "", group: free ? "change" : "hard", set: off(name) ? "off" : level === "direct" ? "yes" : "ask", can: free ? ["yes", "ask", "off"] : ["ask", "off"], fixed: free ? null : action.min === "fingerprint" ? "Always your fingerprint" : "Always asks", fingerprint: level === "fingerprint" },
          ...(action.fixed ?? []).map((f, i): Part => ({ name: `${name}#${i}`, title: f.title, detail: f.detail, group: "hard", set: off(name) ? "off" : "ask", can: [], fixed: f.detail, fingerprint: f.level === "fingerprint" })),
        ];
      }),
    ];
  }
  level(action: Action): Level {
    return strictest(this.#core.db.get<{ level: Level }>("SELECT level FROM levels WHERE action=?", action.name)?.level ?? action.level, action.min);
  }
  /** Which preset this is, if any. */
  #preset(parts: Part[], linked = false): Preset | null {
    const movable = parts.filter((p) => p.can.length);
    if (linked && movable.every((p) => p.set === "off")) return "off";
    if (!movable.length || movable.some((p) => p.group === "look" && p.set === "off")) return null;
    return PRESETS.find((preset) => preset !== "off" && movable.every((p) => p.set === wanted(preset, p))) ?? null;
  }

  // ---- What the owner changes ----

  give(id: string, role: string, on: boolean): { result: ServiceView; change: ChangeView } {
    const service = this.#service(id);
    const known = this.#core.roles.made(role);
    if (!known) throw new ServiceError(404, "no_role", `There is no role "${role}".`);
    const locked = this.#locked(role, service);
    if (locked) throw new ServiceError(403, "locked", locked);
    return this.#changes.make(on ? `${known.title} can use ${service.title}` : `${known.title} no longer has ${service.title}`, [["access", "role=? AND name=?", role, id]], () => {
      this.#put(role, id, on);
      return this.#view(service);
    });
  }
  #put(role: string, name: string, on: boolean): void {
    this.#core.db.run("INSERT INTO access(role,name,allowed) VALUES(?,?,?) ON CONFLICT(role,name) DO UPDATE SET allowed=excluded.allowed", role, name, on ? 1 : 0);
  }

  set(id: string, name: string, to: Setting): { result: ServiceView & { parts: Part[] }; change: ChangeView } {
    const service = this.#service(id);
    const part = this.parts(id).find((p) => p.name === name);
    if (!part) throw new ServiceError(404, "no_part", "There is no such tool.");
    if (!part.can.includes(to)) throw new ServiceError(403, "below_minimum", `${part.title}: ${part.fixed ?? "this can't be set"}.`);
    const words = { yes: "Yes", ask: "Ask", off: "Off" };
    return this.#changes.make(`${part.title}: ${words[to]}`, this.#touches(service), () => (this.#first(service, to !== "off"), this.#apply(service, part, to), this.view(id)), () => ({ before: words[part.set], after: words[to] }));
  }
  /** The owner knows what a server doesn't say: whether its tools only look things up. */
  say(id: string, looks: boolean): { result: ServiceView & { parts: Part[] }; change: ChangeView } {
    const service = this.#service(id);
    return this.#changes.make(looks ? `${service.title} only looks things up` : `${service.title} may change things`, this.#touches(service), () => (this.#connected.say(service.title, looks), this.view(id)));
  }
  /** All of a service at once. What has a fixed minimum stays there, and the view marks it. */
  preset(id: string, preset: Preset): { result: ServiceView & { parts: Part[] }; change: ChangeView } {
    const service = this.#service(id);
    const words = { look: "Look only", ask: "Ask first", trust: "Trust it", off: "Off" };
    if (preset === "off" && !isLinked(id)) throw new ServiceError(400, "invalid", "Take it from each role instead.");
    return this.#changes.make(`${service.title}: ${words[preset]}`, this.#touches(service), () => {
      this.#first(service, this.parts(id).some((part) => part.can.length && wanted(preset, part) !== "off"));
      for (const part of this.parts(id)) if (part.can.length) this.#apply(service, part, wanted(preset, part));
      return this.view(id);
    });
  }
  /** Something that is on for nobody does nothing, so the first time it goes to Desk. The owner sees the tick, and undo takes it back too. */
  #first(service: Service, on: boolean): void {
    if (on && isLinked(service.id) && !this.#core.roles.all().some((role) => this.#has(role.name, service.id)) && this.#core.roles.made("desk")) this.#put("desk", service.id, true);
  }
  #touches(service: Service): Parameters<Changes["make"]>[1] {
    if (service.id.startsWith("server:")) return [["connected_tools", "server=?", service.title], ["access", "name=?", service.id]];
    if (service.id.startsWith("api:")) return [["access", "name IN (?,?,?)", service.id, `${service.id}/read`, `${service.id}/change`]];
    if (service.id === MAC) return [["access", "role='*' AND name LIKE 'mac/%'"]];
    const names = [...service.tools, ...service.actions], marks = names.map(() => "?").join();
    return [["access", `role='*' AND name IN (${marks})`, ...names], ["levels", `action IN (${marks})`, ...names]];
  }
  #apply(service: Service, part: Part, to: Setting): void {
    const { db, actions } = this.#core;
    if (service.id.startsWith("server:")) {
      const tool = this.#connected.known(service.title).find((t) => t.tool === part.name)!;
      if (tool.silent && to !== "off") this.#connected.say(service.title, to === "yes", { [tool.tool]: tool.shape });
      if (tool.state !== "gone") this.#connected.set(service.title, tool.tool, to !== "off", tool.shape);
      return;
    }
    if (service.id === MAC || service.id.startsWith("api:")) return this.#put("*", `${service.id}/${part.name}`, to !== "off");
    if (to === "off") return this.#put("*", part.name, false);
    db.run("DELETE FROM access WHERE role='*' AND name=?", part.name);
    const action = actions.get(part.name);
    if (action) db.run("INSERT INTO levels(action,level) VALUES(?,?) ON CONFLICT(action) DO UPDATE SET level=excluded.level", part.name, to === "yes" ? "direct" : strictest("ask", action.min));
  }
}

const wanted = (preset: Preset, part: Part): Setting => (preset === "off" ? "off" : part.group === "look" ? "yes" : preset === "look" ? "off" : preset === "trust" && !part.silent && part.can.includes("yes") ? "yes" : "ask");

/** At the start: something nobody can see or switch off would be a hole in the Tools screen. */
export function assertAllListed(actions: Actions): void {
  const known = new Set([...SERVICES.flatMap((s) => s.actions), SERVER_ACTION, API_ACTION]);
  const lost = actions.all().filter((a) => a.label && !known.has(a.name)).map((a) => a.name);
  if (lost.length) throw new Error(`Tools doesn't show ${lost.join(", ")}.`);
}
