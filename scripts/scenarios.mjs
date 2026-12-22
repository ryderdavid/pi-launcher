#!/usr/bin/env node
// Counts the scenarios in the specs that have a test which ran and passed.
// A test counts for a scenario when it has the scenario's exact name and its suite names the capability.
// Usage: scenarios.mjs [--only change,change] result.xml ...
import { existsSync, readdirSync, readFileSync } from "node:fs";
import { join } from "node:path";

const root = new URL("..", import.meta.url).pathname;
const args = process.argv.slice(2);
const only = args[0] === "--only" ? args.splice(0, 2)[1].split(",") : null;

const unescape = (s) => s.replace(/&quot;/g, '"').replace(/&apos;|&#39;/g, "'").replace(/&lt;/g, "<").replace(/&gt;/g, ">").replace(/&amp;/g, "&");
const key = (s) => unescape(s).toLowerCase().replace(/[^a-z0-9]+/g, " ").trim();
const passed = new Set();
let tests = 0, failed = 0, skipped = 0;
for (const file of args) {
  // Node nests suites; Android names a class. Both are walked as a stack of names.
  const stack = [];
  for (const [, close, tag, attributes, self] of readFileSync(file, "utf8").matchAll(/<(\/?)(testsuite|testcase|failure|error|skipped)\b((?:[^>"]|"[^"]*")*?)(\/?)>/g)) {
    if (tag === "testsuite" || tag === "testcase") {
      if (close) {
        const top = stack.pop();
        if (top.tag === "testcase") finish(top, stack);
        continue;
      }
      const name = /\bname="([^"]*)"/.exec(attributes)?.[1] ?? "";
      const entry = { tag, name, suite: /\bclassname="([^"]*)"/.exec(attributes)?.[1] ?? "", bad: false, skip: false };
      if (self) tag === "testcase" && finish(entry, stack);
      else stack.push(entry);
    } else if (!close && stack.length) stack.at(-1)[tag === "skipped" ? "skip" : "bad"] = true;
  }
}
function finish(test, stack) {
  tests++;
  if (test.skip) return void skipped++;
  if (test.bad) return void failed++;
  for (const suite of [...stack.map((s) => s.name), test.suite]) passed.add(`${key(suite.split(".").at(-1).replace(/([a-z])([A-Z])/g, "$1 $2").replace(/Test$/, ""))}|${key(test.name.replace(/\[.*\]$/, ""))}`);
}

let total = 0;
const missing = [];
const changes = join(root, "openspec/changes");
const places = [];
const look = (dir, change) => existsSync(join(dir, "specs")) && places.push([join(dir, "specs"), change]);
for (const name of readdirSync(changes)) if (name !== "archive") look(join(changes, name), name);
if (existsSync(join(changes, "archive"))) for (const name of readdirSync(join(changes, "archive"))) look(join(changes, "archive", name), name.replace(/^\d{4}-\d\d-\d\d-/, ""));
for (const [dir, change] of places) {
  if (only && !only.includes(change)) continue;
  for (const capability of readdirSync(dir))
    for (const [, name] of readFileSync(join(dir, capability, "spec.md"), "utf8").matchAll(/^#### Scenario: (.+)$/gm)) {
      total++;
      if (!passed.has(`${key(capability)}|${key(name)}`)) missing.push(`${change} / ${capability}: ${name}`);
    }
}
console.log(`tests ${tests}, failed ${failed}, skipped ${skipped}; scenarios with a passing test: ${total - missing.length} of ${total}`);
for (const line of missing) console.log(`  missing: ${line}`);
process.exit(missing.length || failed ? 1 : 0);
