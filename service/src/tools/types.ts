// Read-only tools. A tool that changes anything is an action instead, and goes through propose_action.
// The one exception is show_on_now, which only writes a line on the owner's own screen.
import { z } from "zod";
import { short } from "../util.ts";

export type ToolContext = { runId: string; role: string; signal: AbortSignal; /** For a tool that costs something. */ spend: (route: string, cost: number) => void };
/** Something read, kept so the owner can look at it beside the answer. `more` adds to what was read before. */
export type Found = { title: string; detail?: string | undefined; url?: string | undefined; text: string; more?: boolean };
/** Plain words, or what was found with an optional note above it. */
export type Read = string | { note?: string; found: Found[] } | Seen;
/** Words with a picture. Only the draft of a tile comes back like this. `stop` ends the run here. */
export type Seen = { say: string; picture?: Uint8Array | null; stop?: boolean };
export type Tool = { name: string; description: string; schema: z.ZodType; run: (args: any, context: ToolContext) => Promise<Read>;
  /** What the owner sees it doing: "Read example.com". Empty when the result shows for itself. */
  label?: (args: any) => string;
  /** Reads something of the owner's own. From then on the conversation can't open addresses that Pi made up. */
  private?: boolean;
  /** What it reads, by a name that stays the same, so the owner can leave it out. */
  subject?: (args: any) => string;
  /** The web address it would open, which could carry text out. */
  opens?: (args: any) => string;
};
export const tool = <S extends z.ZodType>(definition: { name: string; description: string; schema: S; run: (args: z.infer<S>, context: ToolContext) => Promise<Read>; subject?: (args: z.infer<S>) => string; label?: (args: z.infer<S>) => string; private?: boolean; opens?: (args: z.infer<S>) => string }): Tool =>
  definition as unknown as Tool;

export class Tools {
  readonly #all = new Map<string, Tool>();
  constructor(tools: Tool[]) {
    for (const t of tools) this.#all.set(t.name, t);
  }
  get(name: string): Tool | undefined {
    return this.#all.get(name);
  }
  /** Arguments come from a model and may not fit, so a label never fails. */
  label(name: string, args: unknown): string {
    const found = this.#all.get(name);
    try {
      if (found?.label) return short(found.label(args), 100);
    } catch {}
    return name.replaceAll("_", " ").replace(/^./, (c) => c.toUpperCase());
  }
}

/** The shape a provider is sent. */
export function jsonSchema(schema: z.ZodType): Record<string, unknown> {
  const { $schema: _, ...rest } = z.toJSONSchema(schema, { io: "input" }) as Record<string, unknown>;
  return rest;
}
