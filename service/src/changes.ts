// Every change to what Pi does goes through here: it says what was before and what is now, and can be taken back.
import type { SQLInputValue } from "node:sqlite";
import type { Core } from "./core.ts";
import type { Row } from "./db.ts";
import { canonical, newId, ServiceError } from "./util.ts";

/** Rows a change may touch, by what tells them apart. */
const KEYS = { jobs: ["id"], meta: ["key"], levels: ["action"], access: ["role", "name"], connected_tools: ["server", "tool"], skills: ["id"], abilities: ["id"], widgets: ["id"], tiles: ["id"], connections: ["name"] } as const;
type Table = keyof typeof KEYS;
/** Worked out by the service, so they may move on by themselves. */
const MOVES: Partial<Record<Table, string[]>> = { jobs: ["next_due", "since"], skills: ["used", "used_at"], widgets: ["run_id", "at", "seen_at"], abilities: ["updated_at"] };
export type Touch = [table: Table, where: string, ...args: SQLInputValue[]];
export type Moved = { table: string; row: Row; /** What is different now. */ columns: string[] };
type Pair = { table: Table; before: Row | null; after: Row | null };
export type ChangeView = { id: string; at: number; title: string; /** In plain words. */ before: string | null; after: string | null; undone: boolean };

export class Changes {
  readonly #core: Core;
  /** Told which kinds of rows moved, so that what follows from them is worked out again. */
  moved: (tables: Set<string>, rows: Moved[]) => void = () => {};
  constructor(core: Core) {
    this.#core = core;
  }

  make<T>(title: string, touches: Touch[], change: () => T, say: () => { before?: string | null; after?: string | null } = () => ({})): { result: T; change: ChangeView } {
    const { db, now } = this.#core;
    const id = newId("chg");
    const read = () => new Map(touches.flatMap(([table, where, ...args]) => db.all(`SELECT * FROM ${table} WHERE ${where}`, ...args).map((row) => [keyOf(table, row), { table, row }] as const)));
    let pairs: Pair[] = [];
    const result = db.tx(() => {
      const before = read();
      const made = change();
      const after = read();
      pairs = [...new Set([...before.keys(), ...after.keys()])]
        .map((key) => ({ table: (before.get(key) ?? after.get(key))!.table, before: before.get(key)?.row ?? null, after: after.get(key)?.row ?? null }))
        .filter((p) => canonical(p.before) !== canonical(p.after));
      const { before: was = null, after: is = null } = say();
      db.insert("changes", { id, at: now(), title, lines: JSON.stringify([was, is]), rows: JSON.stringify(pairs) });
      return made;
    });
    this.#tell(pairs);
    this.#core.log("changed", { change: id });
    return { result, change: this.view(id) };
  }

  /** Puts back what this change altered, and nothing else. When that has been changed again since, it says so. */
  undo(id: string): ChangeView {
    const { db, now } = this.#core;
    let pairs: Pair[] = [];
    db.tx(() => {
      const row = db.get<{ rows: string; undone_at: number | null }>("SELECT * FROM changes WHERE id=?", id);
      if (!row) throw new ServiceError(404, "no_change", "There is nothing to undo.");
      if (row.undone_at !== null) return;
      pairs = JSON.parse(row.rows) as Pair[];
      for (const { table, before, after } of [...pairs].reverse()) {
        const own = (before ?? after)!;
        const where = KEYS[table].map((key) => `${key}=?`).join(" AND "), args = KEYS[table].map((key) => own[key]);
        const present = db.get(`SELECT * FROM ${table} WHERE ${where}`, ...args) ?? null;
        const columns = altered({ table, before, after });
        if (!present !== !after || (present && columns.some((column) => present[column] !== after![column]))) throw new ServiceError(409, "changed_again", "This has been changed again since, so it can't be undone from here.");
        if (!before) db.run(`DELETE FROM ${table} WHERE ${where}`, ...args);
        else if (!present) db.insert(table, before);
        else if (columns.length) db.run(`UPDATE ${table} SET ${columns.map((column) => `${column}=?`).join(", ")} WHERE ${where}`, ...columns.map((column) => before[column]), ...args);
      }
      db.run("UPDATE changes SET undone_at=? WHERE id=?", now(), id);
    });
    this.#tell(pairs);
    return this.view(id);
  }

  view(id: string): ChangeView {
    const row = this.#core.db.get<{ id: string; at: number; title: string; lines: string; undone_at: number | null }>("SELECT * FROM changes WHERE id=?", id);
    if (!row) throw new ServiceError(404, "no_change", "There is nothing to undo.");
    const [before, after] = JSON.parse(row.lines) as [string | null, string | null];
    return { id, at: row.at, title: row.title, before, after, undone: row.undone_at !== null };
  }
  #tell(pairs: Pair[]): void {
    if (pairs.length) this.moved(new Set(pairs.map((p) => p.table)), pairs.map((p) => ({ table: p.table, row: (p.after ?? p.before)!, columns: altered(p) })));
  }
}
const altered = ({ table, before, after }: Pair): string[] => Object.keys((before ?? after)!).filter((column) => !MOVES[table]?.includes(column) && before?.[column] !== after?.[column]);
const keyOf = (table: Table, row: Row): string => `${table}:${KEYS[table].map((key) => row[key]).join("\u0000")}`;
