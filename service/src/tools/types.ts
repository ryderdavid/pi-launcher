// Read-only tools. A tool that changes anything is an action instead, and goes through propose_action.
// The one exception is show_on_now, which only writes a line on the owner's own screen.
import { z } from "zod";

export type ToolContext = { runId: string; role: string; signal: AbortSignal };
export type Tool = { name: string; description: string; schema: z.ZodType; run: (args: any, context: ToolContext) => Promise<string> };
export const tool = <S extends z.ZodType>(definition: { name: string; description: string; schema: S; run: (args: z.infer<S>, context: ToolContext) => Promise<string> }): Tool =>
  definition as unknown as Tool;

export class Tools {
  readonly #all = new Map<string, Tool>();
  constructor(tools: Tool[]) {
    for (const t of tools) this.#all.set(t.name, t);
  }
  get(name: string): Tool | undefined {
    return this.#all.get(name);
  }
}

/** The shape a provider is sent. */
export function jsonSchema(schema: z.ZodType): Record<string, unknown> {
  const { $schema: _, ...rest } = z.toJSONSchema(schema, { io: "input" }) as Record<string, unknown>;
  return rest;
}
