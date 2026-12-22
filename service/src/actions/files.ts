// Two harmless actions, limited to the service's own data folder.
import { appendFileSync, existsSync, readFileSync, renameSync, writeFileSync } from "node:fs";
import { join } from "node:path";
import { z } from "zod";
import { action, type Action, type ActionContext } from "./types.ts";

export type ListLine = { id: string; list: string; text: string; at: number };
const listFile = (context: Pick<ActionContext, "dataDir">): string => join(context.dataDir, "lists.json");
export function readLists(dataDir: string): ListLine[] {
  const file = listFile({ dataDir });
  return existsSync(file) ? (JSON.parse(readFileSync(file, "utf8")) as ListLine[]) : [];
}
function writeLists(context: ActionContext, lines: ListLine[]): void {
  const file = listFile(context);
  writeFileSync(`${file}.new`, JSON.stringify(lines, null, 1), { mode: 0o600 });
  renameSync(`${file}.new`, file);
}

export const outboxAppend: Action = action({
  name: "outbox.append", label: "Add to the outbox",
  description: "Put a short note in the outbox file on the Mac.",
  schema: z.strictObject({ text: z.string().trim().min(1).max(4000) }),
  level: "ask",
  min: "ask",
  show: ({ text }) => ({ title: "Add to the outbox", lines: [text], verb: "Add" }),
  editable: [{ key: "text", label: "Text", long: true }],
  execute({ text }, { itemId, now, dataDir }) {
    appendFileSync(join(dataDir, "outbox.jsonl"), `${JSON.stringify({ item: itemId, at: now, text })}\n`, { mode: 0o600 });
    return { added: true };
  },
});

export const listAdd: Action = action({
  name: "list.add", label: "Add to a list",
  description: 'Add one line to one of the owner\'s own lists, such as "shopping" or "to do".',
  schema: z.strictObject({ list: z.string().trim().min(1).max(40).default("to do"), text: z.string().trim().min(1).max(300) }),
  level: "direct",
  min: "direct",
  show: ({ list, text }) => ({ title: `Add to ${list}`, lines: [text], verb: "Add" }),
  editable: [{ key: "text", label: "What to add" }],
  execute({ list, text }, context) {
    writeLists(context, [...readLists(context.dataDir), { id: context.itemId, list, text, at: context.now }]);
    return { line: context.itemId };
  },
  undo(_args, _result, context) {
    writeLists(context, readLists(context.dataDir).filter((line) => line.id !== context.itemId));
  },
});
