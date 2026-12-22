// Every test gets its own temporary folders, and refuses to run anywhere near the real Pi folders.
import { mkdirSync, mkdtempSync, realpathSync, rmSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { assertApartFromStudio } from "../src/config.ts";

export type Sandbox = { root: string; data: string; agent: string; cleanup(): void };

export function createSandbox(root = realpathSync(mkdtempSync(join(tmpdir(), "pi-launcher-")))): Sandbox {
  assertApartFromStudio([root]);
  const sandbox = { root, data: join(root, "data"), agent: join(root, "agent"), cleanup: () => rmSync(root, { recursive: true, force: true }) };
  for (const dir of [sandbox.data, sandbox.agent]) mkdirSync(dir, { recursive: true });
  return sandbox;
}
