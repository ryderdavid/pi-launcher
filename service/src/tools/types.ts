// Read-only tools. A tool that changes anything is an action instead, and goes through propose_action.
// The one exception is show_on_now, which only writes a line on the owner's own screen.
import { z } from "zod";
import { short } from "../util.ts";

export type ToolContext = { runId: string; role: string; signal: AbortSignal };
export type Tool = { name: string; description: string; schema: z.ZodType; run: (args: any, context: ToolContext) => Promise<string>;
  /** What the owner sees it doing: "Read example.com". Empty when the result shows for itself. */
  label?: (args: any) => string;
  /** Reads something of the owner's own. From then on the conversation can't open addresses that Pi made up. */
  private?: boolean;
  /** The web address it would open, which could carry text out. */
  opens?: (args: any) => string;
};
export const tool = <S extends z.ZodType>(definition: { name: string; description: string; schema: S; run: (args: z.infer<S>, context: ToolContext) => Promise<string>; label?: (args: z.infer<S>) => string; private?: boolean; opens?: (args: z.infer<S>) => string }): Tool =>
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
