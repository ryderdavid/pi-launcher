import { z } from "zod";

export const LEVELS = ["direct", "ask", "fingerprint"] as const;
export type Level = (typeof LEVELS)[number];
export const strictest = (...levels: (Level | undefined)[]): Level =>
  LEVELS[Math.max(...levels.map((level) => (level ? LEVELS.indexOf(level) : 0)))]!;

/** What the owner sees. Written by the service from the real arguments, never by Pi. */
export type Shown = { title: string; lines: string[]; verb: string };

export type ActionContext = { itemId: string; now: number; dataDir: string };

export type Action<S extends z.ZodType = z.ZodType, R = any> = {
  name: string;
  /** For the owner, in Settings: "Add to a list". */
  label?: string;
  /** For Pi: what it does and when to use it. */
  description: string;
  schema: S;
  /** The usual level, and the lowest the owner can set. */
  level: Level;
  min: Level;
  /** Some arguments are more serious than others, such as unlocking. */
  levelFor?: (args: z.infer<S>) => Level | undefined;
  show: (args: z.infer<S>) => Shown;
  /** The text arguments the owner can correct on the card. */
  editable?: { key: string; label: string; long?: boolean }[];
  /** Looked at again just before acting. A sentence means: don't. */
  recheck?: (args: z.infer<S>, context: ActionContext) => string | undefined | Promise<string | undefined>;
  execute: (args: z.infer<S>, context: ActionContext) => R | Promise<R>;
  undo?: (args: z.infer<S>, result: R, context: ActionContext) => void | Promise<void>;
  /** Direct without an undo is refused at start-up unless it says why that is safe. */
  safeWithoutUndo?: string;
  /** The owner can stop it for this long after saying yes. */
  delayMs?: number;
  expiresMs?: number;
};

/** The action may or may not have happened, such as when a connection drops after sending. */
export class UnknownOutcome extends Error {}

export class Actions {
  readonly #all = new Map<string, Action>();
  constructor(actions: Action[]) {
    for (const action of actions) {
      if (action.level === "direct" || action.min === "direct") {
        if (!action.undo && !action.safeWithoutUndo) throw new Error(`Action ${action.name} can be direct but has no undo.`);
      }
      if (strictest(action.level, action.min) !== action.level) throw new Error(`Action ${action.name} starts below its own minimum.`);
      this.#all.set(action.name, action);
    }
  }
  get(name: string): Action | undefined {
    return this.#all.get(name);
  }
  all(): Action[] {
    return [...this.#all.values()];
  }
}

/** For defining actions with their argument types intact. */
export const action = <S extends z.ZodType, R>(definition: Action<S, R>): Action => definition as unknown as Action;
