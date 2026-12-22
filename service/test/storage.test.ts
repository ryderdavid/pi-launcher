import assert from "node:assert/strict";
import { spawn } from "node:child_process";
import { join } from "node:path";
import { test } from "node:test";
import { Db } from "../src/db.ts";
import { createSandbox } from "./sandbox.ts";

test("data survives a kill during writes", async () => {
  const sandbox = createSandbox();
  const file = join(sandbox.data, "x.db");
  const writer = `const { Db } = await import(${JSON.stringify(new URL("../src/db.ts", import.meta.url).href)});
    const db = new Db(${JSON.stringify(file)});
    for (let i = 0; ; i++) { db.tx(() => { db.insert("levels", { action: "a" + i, level: "ask" }); db.insert("levels", { action: "b" + i, level: "ask" }); }); console.log(i); }`;
  for (let round = 0; round < 3; round++) {
    let last = -1;
    const child = spawn(process.execPath, ["--input-type=module", "-e", writer], { stdio: ["ignore", "pipe", "ignore"] });
    child.stdout.on("data", (chunk) => {
      const seen = String(chunk).trim().split("\n");
      last = Number(seen.at(-1));
      if (last > 20 + round * 7) child.kill("SIGKILL");
    });
    await new Promise((done) => child.on("close", done));
    const db = new Db(file);
    const { a, b } = db.get("SELECT sum(action LIKE 'a%') a, sum(action LIKE 'b%') b FROM levels")!;
    assert.equal(a, b, "half a transaction was kept");
    assert.ok(a > last, `lost writes: ${a} of ${last + 1}`);
    assert.equal(db.get("PRAGMA integrity_check")!.integrity_check, "ok");
    db.run("DELETE FROM levels");
    db.close();
  }
  sandbox.cleanup();
});
