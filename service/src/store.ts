// Rows as the rest of the service sees them.
import type { Level } from "./actions/types.ts";
import type { Work } from "./models.ts";

export type RunStatus =
  | "queued" | "running"
  | "waiting" // it asked, and ended
  | "done" | "failed" | "timed_out" | "turn_limit" | "capped" | "interrupted" | "stopped";
export type RunKind =
  | "job" | "owner" | "followup" | "continue"
  | "keep" // turns a request into a job, and can do nothing else
  | "change" // changes one job as the owner said, and can do nothing else
  | "grow" // writes a new ability, and can do nothing else
  | "tile" // makes a tile: hands in drafts, and can do nothing else
  | "try" // tries an ability: what it proposes is only written down
  | "handover"; // work from another role
export type Lane = "owner" | "schedule" | "talk";
export type RunRow = {
  id: string; job_id: string | null; conversation_id: string; kind: RunKind; lane: Lane; role: string; work: Work;
  prompt: string; floor: Level; status: RunStatus; reason: string | null; minutes: number; turn_limit: number; queued_at: number;
  started_at: number | null; ended_at: number | null; pid: number | null; pid_started: string | null; route: string | null; host: string | null;
  cost: number; cost_unknown: number; turns: number; retries: number; result: string | null; card_id: string | null; continues: string | null; replaces: string | null;
  /** The owner's own words, when they started it. */
  said: string | null;
  /** The run of another role that handed this over. */
  from_run: string | null;
  /** The job that the owner wants changed. */
  about_job: string | null;
};
export type CardStatus = "collecting" | "pending" | "decided" | "declined" | "expired";
export type CardRow = {
  id: string; run_id: string; status: CardStatus; version: number; digest: string; why: string | null; next: string | null; note: string | null;
  created_at: number; expires_at: number; decided_at: number | null;
};
export type ItemStatus = "pending" | "approved" | "executing" | "done" | "failed" | "unknown" | "skipped" | "undoing" | "undone";
export type ItemRow = {
  id: string; run_id: string; card_id: string | null; position: number; action: string; args: string; level: Level; status: ItemStatus;
  facts: string | null; unknown_of: "do" | "undo" | null; reason: string | null; result: string | null; not_before: number | null; created_at: number; updated_at: number;
};
export type JobRow = {
  id: string; title: string; role: string; work: Work; prompt: string; schedule: string; repeatable: number; minutes: number | null; turns: number | null;
  enabled: number; next_due: number | null; created_at: number; deleted_at: number | null;
  alone: "look" | "ask" | "trust"; quiet: number; /** Events before this don't count. */ since: number; /** The only tools it may use, as JSON. */ uses: string | null;
};
export type ConversationRow = { id: string; role: string; title: string | null; session_file: string | null; created_at: number; chat_id: string | null; /** What the owner doesn't count, as JSON. */ without: string | null };
export type ChatRow = { id: string; title: string; role: string; spoken: number; last_seq: number; created_at: number; updated_at: number; /** Nothing proposed in it goes below this. */ floor: Level | null };

/** An item that needs nothing more, from the owner or from the service. */
export const settled = (status: ItemStatus): boolean => status === "done" || status === "failed" || status === "skipped" || status === "undone";
