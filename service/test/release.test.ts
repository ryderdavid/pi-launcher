import assert from "node:assert/strict";
import { readdirSync, readFileSync } from "node:fs";
import { join } from "node:path";
import { describe, test } from "node:test";

const root = new URL("../..", import.meta.url).pathname;
const read = (path: string) => readFileSync(join(root, path), "utf8");
const files = (folder: string, end: string): string[] => readdirSync(join(root, folder), { recursive: true, encoding: "utf8" }).filter((f) => f.endsWith(end)).map((f) => join(folder, f));

describe("release", () => {
  test("Unfinished feature", () => {
    const report = read("docs/RELEASE-REPORT.md");
    for (const part of ["What works", "What was tested where", "What was not tested", "Not finished, or simpler than planned", "What needs you"]) assert.ok(report.includes(`## ${part}`), `the report has no part "${part}"`);
    // Each of the ten changes is in it by name, finished or not.
    const archived = readdirSync(join(root, "openspec/changes/archive")).filter((name) => /^\d/.test(name)).map((name) => name.replace(/^\d{4}-\d\d-\d\d-/, ""));
    for (const change of new Set([...archived, "finish-and-release"])) assert.ok(report.includes(`\`${change}\``), `${change} is not in the report`);
    // The app doesn't promise what it can't do.
    for (const file of files("app/src/main/java", ".kt")) assert.doesNotMatch(read(file), /\b(TODO|FIXME)\b|not implemented|[Cc]oming soon|not available yet/, file);
    for (const file of files("service/src", ".ts")) assert.doesNotMatch(read(file), /\b(TODO|FIXME)\b|not implemented|[Cc]oming soon/, file);
    // The one part that isn't connected says so where it is shown.
    if (/telescope software/i.test(report)) assert.ok(files("app/src/main/java", ".kt").some((file) => /No telescope is connected/.test(read(file))));
  });

  test("the measured numbers in the report are the ones that were measured", () => {
    const { numbers } = JSON.parse(read("docs/speed.json"));
    const report = read("docs/RELEASE-REPORT.md");
    for (const [name, n] of Object.entries<any>(numbers)) assert.ok(report.includes(`| ${name} | ${n.median} ${n.unit} |`), `${name}: ${n.median} ${n.unit} is not in the report`);
  });
});
