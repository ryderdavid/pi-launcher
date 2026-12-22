import { createHash, randomBytes } from "node:crypto";
import { readFileSync } from "node:fs";

/** An error with an HTTP status and a stable code. The message is safe to show the owner. */
export class ServiceError extends Error {
  readonly status: number;
  readonly code: string;
  readonly detail: Record<string, unknown> | undefined;
  constructor(status: number, code: string, message: string, detail?: Record<string, unknown>) {
    super(message);
    this.status = status;
    this.code = code;
    this.detail = detail;
  }
}

const ALPHABET = "0123456789abcdefghjkmnpqrstvwxyz";
export function newId(prefix: string): string {
  let out = "";
  for (const byte of randomBytes(14)) out += ALPHABET[byte & 31];
  return `${prefix}_${out}`;
}

/** JSON with sorted keys, so the same content always gives the same digest. */
export function canonical(value: unknown): string {
  if (Array.isArray(value)) return `[${value.map(canonical).join(",")}]`;
  if (value && typeof value === "object") {
    const entries = Object.entries(value).filter(([, v]) => v !== undefined).sort(([a], [b]) => (a < b ? -1 : a > b ? 1 : 0));
    return `{${entries.map(([k, v]) => `${JSON.stringify(k)}:${canonical(v)}`).join(",")}}`;
  }
  return JSON.stringify(value) ?? "null";
}

export const sha256 = (text: string): string => createHash("sha256").update(text).digest("hex");
export const newSecret = (): string => randomBytes(32).toString("base64url");
export const message = (error: unknown): string => (error instanceof Error ? error.message : String(error));
export const sleep = (ms: number): Promise<void> => new Promise((done) => setTimeout(done, ms));

/** One line, cut at a length. */
export const short = (text: string, most: number): string => {
  const line = text.replace(/\s+/g, " ").trim();
  return line.length <= most ? line : `${line.slice(0, most - 1).trimEnd()}…`;
};

/** Written by the installer. Straight from the repository there is none. */
export const VERSION = (() => {
  try {
    return readFileSync(new URL("../VERSION", import.meta.url), "utf8").trim();
  } catch {
    return "dev";
  }
})();
