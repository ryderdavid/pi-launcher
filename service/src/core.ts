// What every part of the service shares.
import { EventEmitter } from "node:events";
import type { Actions, Level } from "./actions/types.ts";
import type { Config, Keys } from "./config.ts";
import type { Db } from "./db.ts";
import type { Log } from "./log.ts";
import type { Local } from "./local.ts";
import type { Models } from "./models.ts";
import type { FromPi } from "./pi/protocol.ts";
import type { Roles } from "./roles.ts";
import type { Tools } from "./tools/types.ts";

export type Changed = { kind: "card" | "item" | "run" | "job"; id: string };
export type Bus = EventEmitter<{ change: [Changed]; run: [runId: string, event: FromPi]; feed: [version: number] }>;

/** Proof that the owner's fingerprint was used for exactly this decision. */
export type ProofCheck = (proof: unknown, about: { digest: string; items: string[] }) => boolean;

export type Core = {
  db: Db;
  config: Config;
  keys: Keys;
  models: Models;
  /** The model loaded on the Mac, when that is set up. */
  local?: Local | undefined;
  actions: Actions;
  tools: Tools;
  roles: Roles;
  log: Log;
  bus: Bus;
  now: () => number;
  checkProof: ProofCheck;
};

export const newBus = (): Bus => new EventEmitter();
export type { Level };

/** The day in the owner's time zone, as 2026-12-22. */
export const dayOf = (now: number, timeZone: string): string => new Date(now).toLocaleDateString("sv-SE", { timeZone });
