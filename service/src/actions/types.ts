import { z } from "zod";

export const LEVELS = ["direct", "ask", "fingerprint"] as const;
export type Level = (typeof LEVELS)[number];
export const strictest = (...levels: (Level | undefined)[]): Level =>
  LEVELS[Math.max(...levels.map((level) => (level ? LEVELS.indexOf(level) : 0)))]!;

/** What the owner sees. Written by the service from the real arguments, never by Pi. */
export type Shown = { title: string; lines: string[]; verb: string; /** What the owner should notice before saying yes. */ warn?: string[] };

export type Place = { title: string; start: number; end: number; allDay: boolean; /** The event it moves. */ moves?: string };

/** Where a proposal comes from. `private`: mail or other private things were read there. `unseen`: the web addresses in a text that neither the owner nor anything read there gave. */
export type About = { private: boolean; unseen: (text: string) => string[] };
/** For an action that sets up work for later, which no longer knows what was read before. */
export type Told = { private: boolean; unseen: string[] };
/** Things read in private can't leave through work that runs in a conversation of its own. */
export const warnTold = (told: Told | null | undefined): string[] => [
  ...(told?.unseen ?? []).slice(0, 3).map((url) => `It would open ${new URL(url).hostname}, an address you didn't give`), ...(told?.private && !told.unseen.length ? ["Private things were read before this. Look that none of them is in it"] : []),
];

export type ActionContext = { itemId: string; now: number; dataDir: string; /** What `prepare` found. */ facts: unknown };

export type Action<S extends z.ZodType = z.ZodType, R = any, F = any> = {
  name: string;
  /** For the owner, in Settings: "Add to a list". */
  label?: string;
  /** For Pi: what it does and when to use it. */
  description: string;
  schema: S;
  /** The usual level, and the lowest the owner can set. */
  level: Level;
  min: Level;
  /** Whether this role may do it with these arguments. */
  mayUse?: (args: z.infer<S>, role: string) => boolean;
  /** Some arguments are more serious than others, such as unlocking. Without facts it must give the strictest they could mean. */
  levelFor?: (args: z.infer<S>, facts: F | null) => Level | undefined;
  /** What the service looks up itself when this is proposed or corrected, such as who is in a conversation. Shown to
   *  the owner and covered by their yes. Pi can't fill it in. An error means the proposal can't be made. */
  prepare?: (args: z.infer<S>, about: About) => Promise<F>;
  show: (args: z.infer<S>, facts: F | null) => Shown;
  /** Where it goes in the owner's day, so it can be shown and dropped there. */
  place?: (args: z.infer<S>, facts: F | null) => Place | null;
  /** The text arguments the owner can correct on the card. */
  editable?: { key: string; label: string; long?: boolean }[];
  /** Kinds of this action that stay as they are, whatever the owner sets. For the Tools screen. */
  fixed?: { title: string; detail: string; level: Level }[];
  /** Looked at again just before acting. A sentence means: don't. */
  recheck?: (args: z.infer<S>, context: ActionContext) => string | undefined | Promise<string | undefined>;
  execute: (args: z.infer<S>, context: ActionContext) => R | Promise<R>;
  undo?: (args: z.infer<S>, result: R, context: ActionContext) => void | Promise<void>;
  /** Some can't be undone with these arguments. */
  canUndo?: (args: z.infer<S>, facts: F | null) => boolean;
  /** Direct without an undo is refused at start-up unless it says why that is safe. */
  safeWithoutUndo?: string;
  /** The owner can stop it for this long after saying yes, or after it was proposed when it doesn't ask. */
  delayMs?: number | ((args: z.infer<S>, facts: F | null) => number);
  /** After it was stopped, such as to keep the words. What it returns is shown. */
  stopped?: (args: z.infer<S>, context: ActionContext) => string | Promise<string>;
  /** Asks when nobody is there, until the owner chooses "Always do this". */
  askUnattended?: boolean;
  expiresMs?: number;
};

/** The action may or may not have happened, such as when a connection drops after sending. */
export class UnknownOutcome extends Error {}

export class Actions {
  readonly #all = new Map<string, Action>();
  constructor(actions: Action[]) {
    for (const action of actions) {
      if (action.level === "direct" || action.min === "direct") {
        if (!action.undo && !(action.safeWithoutUndo && (action.delayMs || !action.askUnattended))) throw new Error(`Action ${action.name} can be direct but has no undo.`);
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
export const action = <S extends z.ZodType, R, F>(definition: Action<S, R, F>): Action => definition as unknown as Action;
