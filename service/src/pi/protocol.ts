// What the service and a Pi process say to each other: one JSON object per line.
import type { ModelDefinition } from "../models.ts";

export type ToolSpec = { name: string; description: string; parameters: Record<string, unknown> };

/** First line to the process. Keys travel here, never in the environment or on disk. */
export type Open = {
  t: "open";
  cwd: string;
  agentDir: string;
  sessionDir: string;
  sessionFile: string | null;
  system: string;
  tools: ToolSpec[];
  models: ModelDefinition[];
  keys: Record<string, string>;
  thinking: string;
  /** Where tools are carried out. */
  service: string;
};
/** Starts a run with its own key. `stay` keeps the process for the next one. */
export type Go = { t: "go"; prompt: string; runKey: string; stay: boolean; /** A PNG in base64, to look at first. */ picture?: string };
export type ToPi = Open | Go | { t: "steer"; text: string } | { t: "abort" };

export type FromPi =
  | { t: "opened"; active: string[]; callable: string[]; sessionFile: string | null }
  | { t: "open_failed"; reason: "session" | "other"; error: string }
  | { t: "delta"; kind: "text" | "thinking"; text: string }
  | { t: "message"; text: string; cost: number | null; route: string; host: string | null; stop: string; error: string | null }
  | { t: "route"; from: string; to: string }
  | { t: "tool_start"; id: string; name: string; args: unknown }
  | { t: "tool_end"; id: string; name: string; failed: boolean; text: string }
  | { t: "turn" }
  | { t: "end"; outcome: "done" | "asked" | "aborted" | "error"; error: string | null };

/** What a tool call to the service returns. */
export type ToolAnswer = { text: string; failed?: boolean; asked?: boolean; /** A PNG in base64. */ picture?: string };
export const PROPOSE = "propose_action";
export const HAND_OVER = "hand_over";
export const SHOW_BLOCKS = "show_blocks";
export const SHOW_WHY = "show_why";
