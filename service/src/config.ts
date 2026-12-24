import { chmodSync, existsSync, readFileSync, realpathSync, renameSync, statSync, writeFileSync } from "node:fs";
import { homedir } from "node:os";
import { dirname, isAbsolute, join, relative, resolve } from "node:path";
import { z } from "zod";
import { ModelsConfig, WORK } from "./models.ts";
import { ServiceError } from "./util.ts";

const Path = z.string().min(1).transform((path) => (path === "~" || path.startsWith("~/") ? join(homedir(), path.slice(1)) : resolve(path)));

export const Config = z.strictObject({
  port: z.number().int().min(0).max(65535).default(4310),
  token: z.string().min(32),
  dataDir: Path,
  agentDir: Path,
  rolesDir: Path.optional(),
  keysFile: Path.optional(),
  /** Where phones reach the service, such as https://mac.example.ts.net:8460. It goes into the pairing code. */
  publicUrl: z.url().optional(),
  /** Lets the service wake phones through Firebase. Without it they catch up when opened. */
  firebaseFile: Path.optional(),
  /** Where Fastmail answers. The key named "fastmail" in the keys file turns mail and calendar on. */
  fastmailUrl: z.url().default("https://api.fastmail.com/mcp"),
  /** Where web searches go, with the key named "openrouter". Null turns searching off. */
  search: z.strictObject({ url: z.url(), model: z.string() }).nullable().default({ url: "https://openrouter.ai/api/v1", model: "google/gemini-helium" }),
  /** The owner's Obsidian vault, for the reading list. Without a list there, reading is off. Paths are inside the vault. */
  vault: z.strictObject({ dir: Path, list: z.string().default("Resources/Reading List.md"), clippings: z.string().default("Resources/Clippings"), marks: z.string().default("Resources/Reading Highlights.md") }).nullable().default(null),
  /** The owner's house, with the key named "homeassistant". `phoneUrl` is where phones reach it: https, or an address inside Tailscale. */
  homeAssistant: z.strictObject({
    url: z.url(), phoneUrl: z.url().optional(),
    /** Plain switches that are really lights, so Pi needn't ask. */ lights: z.array(z.string()).default([]),
    /** Heating Pi may set without asking. Otherwise a few degrees around what is set. */ heat: z.strictObject({ min: z.number(), max: z.number() }).optional(),
    /** The floor plan: where each room is, by its id in Home Assistant, in squares of any size. Without it the rooms are drawn as a grid. */
    plan: z.array(z.strictObject({ room: z.string(), x: z.number().min(0), y: z.number().min(0), w: z.number().positive(), h: z.number().positive() })).default([]),
  }).nullable().default(null),
  /** LM Studio on this Mac. Its loaded model answers these kinds of work when no paid one does. It is never made to load another. */
  localModels: z.strictObject({ url: z.url().default("http://127.0.0.1:1234"), work: z.array(z.enum(WORK)).default(["house"]) }).nullable().default(null),
  /** Other MCP servers over HTTP. Pi gets none of their tools until the owner ticks them. `key` names one in the keys file. */
  servers: z.record(z.string().regex(/^[\w .-]{1,60}$/), z.strictObject({ url: z.url(), key: z.string().optional() })).default({}),
  timeZone: z.string().default(() => Intl.DateTimeFormat().resolvedOptions().timeZone),
  /** Pi processes at once. One place is kept for the owner. */
  workers: z.number().int().min(1).max(4).default(2),
  dailyCapUsd: z.number().positive().default(25),
  limits: z
    .strictObject({
      minutes: z.number().positive().default(10),
      turns: z.number().int().positive().default(30),
      maxMinutes: z.number().positive().default(120),
      maxTurns: z.number().int().positive().default(300),
      directPerRun: z.number().int().positive().default(20),
      approvalDays: z.number().positive().default(7),
    })
    .prefault({}),
  models: ModelsConfig,
});
export type Config = z.infer<typeof Config>;
export type ConfigInput = z.input<typeof Config>;

/** Resolves links in the part of the path that exists, so a link into ~/.pi is caught too. */
export function realPath(path: string): string {
  let existing = resolve(path);
  const rest: string[] = [];
  while (!existsSync(existing)) {
    rest.unshift(existing.slice(dirname(existing).length).replace(/^\//, ""));
    existing = dirname(existing);
  }
  return join(realpathSync(existing), ...rest);
}

const inside = (child: string, parent: string): boolean => {
  const rel = relative(parent, child);
  return rel === "" || (!rel.startsWith("..") && !isAbsolute(rel));
};

export function assertApartFromStudio(paths: string[], home = homedir()): void {
  const studio = realPath(join(home, ".pi"));
  for (const path of paths) {
    const real = realPath(path);
    if (inside(real, studio) || inside(studio, real))
      throw new ServiceError(500, "studio_path", `${path} is inside or around ${studio}, which belongs to Pi Studio. Choose another folder.`);
  }
}

export function assertPrivate(file: string): void {
  if ((statSync(file).mode & 0o077) !== 0)
    throw new ServiceError(500, "file_open", `${file} can be read by other users. Run: chmod 600 ${file}`);
}

export function parseConfig(input: unknown, home = homedir()): Config {
  const parsed = Config.safeParse(input);
  if (!parsed.success) {
    const issue = parsed.error.issues[0]!;
    throw new ServiceError(500, "config", `Config: ${issue.path.join(".") || "file"}: ${issue.message}`);
  }
  const config = parsed.data;
  assertApartFromStudio([config.dataDir, config.agentDir], home);
  // Without links, so that what a Pi process is allowed to read matches what it opens.
  return { ...config, dataDir: realPath(config.dataDir), agentDir: realPath(config.agentDir) };
}

export function loadConfig(file: string): Config {
  assertPrivate(file);
  // The real vault is only ever the default of a service started from the owner's own config, never of a test.
  // What is connected has a file of its own, so an older version of the service can still read the main one.
  const more = join(dirname(file), "connections.json");
  if (existsSync(more)) assertPrivate(more);
  return parseConfig({ vault: { dir: "~/ObsidianVault" }, localModels: {}, ...JSON.parse(readFileSync(file, "utf8")), ...(existsSync(more) ? JSON.parse(readFileSync(more, "utf8")) : {}) });
}

export type Keys = Record<string, string>;
export function loadKeys(file: string | undefined): Keys {
  if (!file || !existsSync(file)) return {};
  assertPrivate(file);
  return z.record(z.string(), z.string()).parse(JSON.parse(readFileSync(file, "utf8")));
}

/** While this file is there, nothing outside this Mac is changed. A file of its own, so every version can read the config. */
export const handsOffFile = (): string => join(dirname(defaultConfigFile()), "hands-off");
export const defaultConfigFile = (): string => process.env.PI_LAUNCHER_CONFIG ?? join(homedir(), ".config", "pi-launcher", "config.json");

/** Takes keys out, such as that of a connection that is gone. */
export function dropKeys(file: string, names: string[]): void {
  const left = Object.fromEntries(Object.entries(loadKeys(file)).filter(([name]) => !names.includes(name)));
  writeKeys(file, left);
}
function writeKeys(file: string, keys: Keys): void {
  const next = `${file}.new`;
  writeFileSync(next, `${JSON.stringify(keys, null, 2)}\n`, { mode: 0o600 });
  chmodSync(next, 0o600);
  renameSync(next, file);
}
/** Puts in one key and leaves the others. The file is whole at any moment, and only its owner can read it. */
export function saveKey(file: string, name: string, value: string): void {
  const key = value.trim();
  if (!key || /\s/.test(key)) throw new Error("That doesn't look like a key. Nothing was changed.");
  writeKeys(file, { ...loadKeys(file), [name]: key });
}
