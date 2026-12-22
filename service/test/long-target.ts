// The Mac for scripts/long-run.py: the real service as a program of its own, which can be killed at any moment and
// comes back with the same data, and a made-up model. It prints one line of JSON for each command:
//   link | kill | card N | ran | state
import { type ChildProcess, spawn } from "node:child_process";
import { existsSync, readFileSync, writeFileSync } from "node:fs";
import { join } from "node:path";
import { createInterface } from "node:readline";
import { ModelServer } from "./model-server.ts";
import { createSandbox } from "./sandbox.ts";
import { modelsFor, outbox, propose, TOKEN, until } from "./world.ts";

const port = Number(process.argv[2] ?? 4598);
const sandbox = createSandbox();
const model = await new ModelServer().start();
/** The last number the owner mentioned decides what the model says. */
model.always(({ body }) => {
  const said = JSON.stringify(body.messages);
  if (said.includes("The owner has decided")) return { text: "Finished." };
  const [, what, n] = [...said.matchAll(/(question|note) (\d+)/gi)].at(-1) ?? [];
  if (what?.toLowerCase() === "note") return { text: "Asking.", tools: [propose([outbox(`note ${n}`)], { why: `Note ${n} is ready.` })] };
  return { text: `The answer to number ${n} is ${Number(n) * 7}, and here are a few more words so that it takes a moment to say all of it.`, pieces: 20, pieceMs: 60 };
});
const config = join(sandbox.root, "config.json");
writeFileSync(config, JSON.stringify({ port, token: TOKEN, dataDir: sandbox.data, agentDir: sandbox.agent, dailyCapUsd: 100000, models: modelsFor(model.url) }), { mode: 0o600 });

let child!: ChildProcess, up = false, kills = 0, closing = false;
/** Like the Mac does for the real one: when it is gone, it is started again. */
const start = () => {
  child = spawn(process.execPath, ["--disable-warning=ExperimentalWarning", new URL("kill-target.ts", import.meta.url).pathname, config], { stdio: ["ignore", "pipe", "inherit"] });
  createInterface({ input: child.stdout! }).on("line", (line) => { try { if (JSON.parse(line).event === "started") up = true; } catch { /* not ours */ } });
  child.once("exit", () => { up = false; if (!closing) setTimeout(start, 500 + Math.random() * 2500); });
};
start();
const call = (method: string, path: string, body?: unknown, key = crypto.randomUUID()): Promise<any> => until(async () => {
  try {
    const answer = await fetch(`http://127.0.0.1:${port}${path}`, { method, headers: { authorization: `Bearer ${TOKEN}`, "idempotency-key": key, ...(body ? { "content-type": "application/json" } : {}) }, ...(body ? { body: JSON.stringify(body) } : {}) });
    return answer.status < 500 ? { value: answer.status === 204 ? null : await answer.json() } : undefined;
  } catch { return undefined; }
}, `${method} ${path}`, 30_000).then((r: any) => r.value);
const sent = (): string[] => existsSync(join(sandbox.data, "outbox.jsonl")) ? readFileSync(join(sandbox.data, "outbox.jsonl"), "utf8").trim().split("\n").filter(Boolean).map((l) => JSON.parse(l).text) : [];
const say = (value: unknown) => console.log(JSON.stringify(value));

await until(() => up, "the service to start", 30_000);
let job = "";
for await (const line of createInterface({ input: process.stdin })) {
  const [command, n] = line.trim().split(" ");
  try {
    if (command === "link") say({ link: (await call("POST", "/v1/pair/code", { url: `http://127.0.0.1:${port}` })).link });
    else if (command === "kill") { kills += up ? 1 : 0; child.kill("SIGKILL"); say({ kills }); }
    else if (command === "card") {
      job = (await call("POST", "/v1/jobs", { title: `Note ${n}`, role: "desk", prompt: `Write note ${n}` })).id;
      say({ run: (await call("POST", `/v1/jobs/${job}/run`)).id });
    }
    else if (command === "state") say({ kills, up, sent: sent(), cards: (await call("GET", "/v1/approvals")).map((c: any) => [c.items[0].args.text, c.status, c.items[0].status, c.items[0].id]) });
    // Cut off in the middle of an action, Pi asks whether it happened. The owner looks, and says how it is.
    else if (command === "settle") {
      let settled = 0;
      for (const card of await call("GET", "/v1/approvals")) for (const item of card.items) if (item.status === "unknown") { settled++; await call("POST", `/v1/items/${item.id}/settle`, { answer: sent().includes(item.args.text) ? "happened" : "didnt" }); }
      say({ settled });
    }
    // A job that was cut off waits for a tap on "Carry on".
    else if (command === "carry") {
      let carried = 0;
      for (const e of (await call("GET", "/v1/feed")).entries) if (e.run && e.section === "needs") { const run = await call("GET", `/v1/runs/${e.run}`); if (run.status === "interrupted") { carried++; await call("POST", `/v1/runs/${run.id}/continue`); } }
      say({ carried });
    }
    else if (command === "quit") { closing = true; child.kill("SIGKILL"); await model.stop(); sandbox.cleanup(); process.exit(0); }
    else say({ error: `what is ${command}?` });
  } catch (error) { say({ error: String(error) }); }
}
