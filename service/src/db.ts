// All use of SQLite sits behind this file. node:sqlite is still marked experimental.
import { DatabaseSync, type SQLInputValue, type StatementSync } from "node:sqlite";
import { MIGRATIONS } from "./migrations.ts";

export type Row = Record<string, any>;

export class Db {
  readonly #db: DatabaseSync;
  readonly #statements = new Map<string, StatementSync>();
  #depth = 0;

  constructor(path: string) {
    this.#db = new DatabaseSync(path);
    // Full sync: a yes, and the note that an action is starting, must survive a power cut.
    this.#db.exec("PRAGMA journal_mode=WAL; PRAGMA synchronous=FULL; PRAGMA foreign_keys=ON; PRAGMA busy_timeout=5000;");
    this.#migrate();
  }

  #migrate(): void {
    const { user_version: from } = this.#db.prepare("PRAGMA user_version").get() as { user_version: number };
    if (from > MIGRATIONS.length) throw new Error(`The database is newer (${from}) than this service (${MIGRATIONS.length}).`);
    for (let version = from; version < MIGRATIONS.length; version++) {
      this.#db.exec("BEGIN IMMEDIATE");
      try {
        this.#db.exec(MIGRATIONS[version]!);
        this.#db.exec(`PRAGMA user_version=${version + 1}`);
        this.#db.exec("COMMIT");
      } catch (error) {
        this.#db.exec("ROLLBACK");
        throw error;
      }
    }
  }

  #prepare(sql: string): StatementSync {
    let statement = this.#statements.get(sql);
    if (!statement) this.#statements.set(sql, (statement = this.#db.prepare(sql)));
    return statement;
  }

  get<T = Row>(sql: string, ...args: SQLInputValue[]): T | undefined {
    return this.#prepare(sql).get(...args) as T | undefined;
  }
  all<T = Row>(sql: string, ...args: SQLInputValue[]): T[] {
    return this.#prepare(sql).all(...args) as T[];
  }
  run(sql: string, ...args: SQLInputValue[]): number {
    return Number(this.#prepare(sql).run(...args).changes);
  }
  insert(table: string, row: Record<string, SQLInputValue | undefined>): void {
    const keys = Object.keys(row).filter((key) => row[key] !== undefined);
    this.run(`INSERT INTO ${table} (${keys.join(",")}) VALUES (${keys.map(() => "?").join(",")})`, ...keys.map((key) => row[key]!));
  }
  update(table: string, id: string, row: Record<string, SQLInputValue | undefined>): number {
    const keys = Object.keys(row).filter((key) => row[key] !== undefined);
    return this.run(`UPDATE ${table} SET ${keys.map((key) => `${key}=?`).join(",")} WHERE id=?`, ...keys.map((key) => row[key]!), id);
  }

  /** Runs fn in one transaction. A nested call joins the outer one. fn must not await. */
  tx<T>(fn: () => T): T {
    if (this.#depth > 0) return fn();
    this.#db.exec("BEGIN IMMEDIATE");
    this.#depth++;
    try {
      const result = fn();
      this.#db.exec("COMMIT");
      return result;
    } catch (error) {
      this.#db.exec("ROLLBACK");
      throw error;
    } finally {
      this.#depth--;
    }
  }
  /** A safe copy of the whole database, while it is in use. */
  backup(path: string): void {
    this.#prepare("VACUUM INTO ?").run(path);
  }
  close(): void {
    this.#statements.clear();
    this.#db.close();
  }
}
