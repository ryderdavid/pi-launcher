// Walks the whole path 50 times and kills the service at a random moment each time:
// a direct action, a card with three items, one of them edited, a follow-up and an undo.
import assert from "node:assert/strict";
import { type ChildProcess, spawn } from "node:child_process";
import { randomUUID } from "node:crypto";
import { existsSync, readFileSync, writeFileSync } from "node:fs";
import { join } from "node:path";
import { createInterface } from "node:readline";
import { test } from "node:test";
import { readLists } from "../src/actions/files.ts";
import type { CardView, ItemView } from "../src/approvals.ts";
import type { RunView } from "../src/runs.ts";
import { ModelServer } from "./model-server.ts";
import { createSandbox } from "./sandbox.ts";
import { list, modelsFor, outbox, propose, TOKEN, until } from "./world.ts";

const KILLS = Number(process.env.KILLS ?? 50);
const SIDE_BY_SIDE = 5;
const totals = { kills: 0, unknown: 0, interrupted: 0, during: {} as Record<string, number> };

async function lane(kills: number): Promise<void> {
  const sandbox = createSandbox();
  const model = await new ModelServer().start();
  model.always(({ body }) =>
    JSON.stringify(body.messages).includes("The owner has decided")
      ? { text: "Finished." }
      : { text: "Asking.", tools: [propose([list("milk"), outbox("one"), outbox("two"), outbox("three")], { next: "Say it is finished" })] });
  const config = join(sandbox.root, "config.json");
  writeFileSync(config, JSON.stringify({ port: 0, token: TOKEN, dataDir: sandbox.data, agentDir: sandbox.agent, dailyCapUsd: 1000, models: modelsFor(model.url) }), { mode: 0o600 });

  let child: ChildProcess;
  let port = 0;
  const start = async () => {
    port = 0;
    child = spawn(process.execPath, ["--disable-warning=ExperimentalWarning", new URL("kill-target.ts", import.meta.url).pathname, config], { stdio: ["ignore", "pipe", "inherit"] });
    createInterface({ input: child.stdout! }).on("line", (line) => {
      const { event, port: p } = JSON.parse(line);
      if (event === "started") port = p;
    });
    await until(() => port, "the service to start");
  };
  const kill = async () => {
    const gone = new Promise((done) => child.once("exit", done));
    child.kill("SIGKILL");
    await gone;
  };
  /** As a phone would: keep trying until the service is back. */
  const call = (method: string, path: string, body?: unknown): Promise<any> => {
    const tap = randomUUID();
    return until(async () => {
      if (!port) return undefined;
      try {
        const response = await fetch(`http://127.0.0.1:${port}${path}`, { method, headers: { authorization: `Bearer ${TOKEN}`, "idempotency-key": tap, ...(body ? { "content-type": "application/json" } : {}) }, ...(body ? { body: JSON.stringify(body) } : {}) });
        const answer = (await response.json()) as any;
        return response.status < 500 ? { status: response.status, ...(Array.isArray(answer) ? { list: answer } : answer) } : undefined;
      } catch {
        return undefined;
      }
    }, `${method} ${path}`, 30_000);
  };
  const sent = () => (existsSync(join(sandbox.data, "outbox.jsonl")) ? readFileSync(join(sandbox.data, "outbox.jsonl"), "utf8").trim().split("\n").map((l) => JSON.parse(l) as { item: string; text: string }) : []);

  let step = "";
  const walk = async (): Promise<void> => {
    step = "run";
    const job = await call("POST", "/v1/jobs", { title: "Path", role: "desk", prompt: "go" });
    let id = (await call("POST", `/v1/jobs/${job.id}/run`)).id;
    const ended = (runId: string): Promise<RunView & { items: ItemView[] }> =>
      until(async () => {
        const run = await call("GET", `/v1/runs/${runId}`);
        return !["queued", "running"].includes(run.status) && run;
      }, `run ${runId}`, 30_000);
    let run = await ended(id);
    while (run.status === "interrupted") {
      totals.interrupted++;
      id = (await call("POST", `/v1/runs/${id}/continue`)).id;
      run = await ended(id);
    }
    assert.equal(run.status, "waiting", JSON.stringify(run));

    step = "edit";
    let card: CardView = await call("GET", `/v1/approvals/${run.card}`);
    assert.equal(card.items.length, 3);
    const second = card.items[1]!;
    await call("POST", `/v1/approvals/${card.id}/edit`, { digest: card.digest, item: second.id, args: { text: "two, corrected" } });
    card = await call("GET", `/v1/approvals/${card.id}`);
    assert.equal((card.items[1]!.args as any).text, "two, corrected");

    step = "approve";
    await call("POST", `/v1/approvals/${card.id}/decide`, { digest: card.digest, approve: card.items.map((i) => i.id) });
    const settle = async (item: ItemView, happened: boolean) => {
      totals.unknown++;
      await call("POST", `/v1/items/${item.id}/settle`, { answer: happened ? "happened" : "didnt" });
    };
    card = await until(async () => {
      const now: CardView = await call("GET", `/v1/approvals/${card.id}`);
      for (const item of now.items) if (item.status === "unknown") await settle(item, sent().some((line) => line.item === item.id));
      return now.followUp !== null && now;
    }, "the follow-up", 30_000);

    step = "follow-up";
    let next = await ended(card.followUp!);
    while (next.status === "interrupted") {
      totals.interrupted++;
      next = await ended((await call("POST", `/v1/runs/${next.id}/continue`)).id);
    }

    step = "undo";
    const milk = (await call("GET", `/v1/runs/${id}`)).items.find((i: ItemView) => i.action === "list.add") as ItemView;
    for (;;) {
      const now = (await call("GET", `/v1/runs/${id}`)).items.find((i: ItemView) => i.id === milk.id) as ItemView;
      if (now.status === "unknown") {
        const there = readLists(sandbox.data).some((line) => line.id === now.id);
        await settle(now, now.unknownOf === "undo" ? !there : there);
      } else if (now.status === "done") await call("POST", `/v1/items/${now.id}/undo`);
      else if (now.status !== "undoing" && now.status !== "executing") break;
    }
    step = "after";

    // What must hold, whenever the kill came.
    const final: CardView = await call("GET", `/v1/approvals/${card.id}`);
    for (const item of final.items) {
      const count = sent().filter((line) => line.item === item.id).length;
      assert.equal(count, item.status === "done" ? 1 : 0, `${item.status} but sent ${count} times`);
      assert.ok(["done", "failed"].includes(item.status), item.status);
    }
    const runs: RunView[] = (await call("GET", `/v1/jobs/${job.id}`)).runs;
    assert.equal(runs.filter((r) => r.kind === "followup").length, 1, "one follow-up");
    assert.equal(runs.filter((r) => r.card !== null).length, 1, `one card: ${JSON.stringify(runs.map(({ id, kind, status, reason, card, retries, result }) => ({ id, kind, status, reason, card, retries, result })))}`);
    assert.ok(!readLists(sandbox.data).some((line) => line.id === milk.id), "the undone line is still there");
  };

  try {
    await start();
    for (let i = 0; i < kills; i++) {
      const path = walk();
      path.catch(() => {});
      await new Promise((done) => setTimeout(done, Math.random() * 2600));
      totals.during[step] = (totals.during[step] ?? 0) + 1;
      await kill();
      totals.kills++;
      await start();
      await path;
    }
    const lines = sent();
    assert.equal(new Set(lines.map((l) => l.item)).size, lines.length, "something was sent twice");
  } finally {
    await kill();
    await model.stop();
    sandbox.cleanup();
  }
}

test(`${KILLS} kills at random moments: nothing lost, nothing done twice`, async () => {
  const each = Array.from({ length: SIDE_BY_SIDE }, (_, i) => Math.floor(KILLS / SIDE_BY_SIDE) + (i < KILLS % SIDE_BY_SIDE ? 1 : 0));
  await Promise.all(each.filter(Boolean).map(lane));
  console.log(`kills ${totals.kills}, landed during ${JSON.stringify(totals.during)}, cut-off actions reported ${totals.unknown}, runs continued ${totals.interrupted}`);
  assert.equal(totals.kills, KILLS);
});
