// The service as the kill test runs it: the real one, but its two actions take a moment before and
// after they act, so that a kill often lands in the middle of one.
import { readFileSync } from "node:fs";
import { listAdd, outboxAppend } from "../src/actions/files.ts";
import type { Action } from "../src/actions/types.ts";
import { parseConfig } from "../src/config.ts";
import { Service } from "../src/service.ts";

const pause = () => new Promise((done) => setTimeout(done, 10 + Math.random() * 60));
const slowed = (action: Action): Action => ({
  ...action,
  async execute(args, context) {
    await pause();
    const result = await action.execute(args, context);
    await pause();
    return result;
  },
  ...(action.undo ? { async undo(args: any, result: any, context: any) { await pause(); await action.undo!(args, result, context); await pause(); } } : {}),
});
await new Service({ config: parseConfig(JSON.parse(readFileSync(process.argv[2]!, "utf8"))), keys: { openrouter: "k", anthropic: "k" }, actions: [slowed(outboxAppend), slowed(listAdd)], tickMs: 200 }).start();
