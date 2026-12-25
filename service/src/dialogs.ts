// Notices a macOS permission dialog that nobody answers. macOS asks one thing at a time, so until then other programs on
// this Mac can stand still. Privacy Prompt Watch follows the system's log; this only asks it. The answer has to be given at the Mac.
import { execFile } from "node:child_process";
import { existsSync } from "node:fs";
import { homedir } from "node:os";
import { basename, join } from "node:path";
import { z } from "zod";
import type { Core } from "./core.ts";
import type { Feed } from "./feed.ts";
import { short } from "./util.ts";

const PATIENCE = 60_000;
/** Some dialogs never get a recorded answer, because the program that asked was closed. */
const OLDEST = 86_400_000;
const PREFIX = "mac-dialog:";

export type Dialog = { app: string; service: string; at: number };
/** Null when the watcher can't say. */
export type Dialogs = () => Promise<Dialog[] | null>;

const Answer = z.object({ monitor: z.string(), events: z.array(z.object({ observed_at: z.string(), app: z.string(), service: z.string() })) });
export function parseDialogs(text: string): Dialog[] | null {
  try {
    const { monitor, events } = Answer.parse(JSON.parse(text));
    return monitor === "running" ? events.map((e) => ({ app: e.app, service: e.service, at: Date.parse(e.observed_at) })) : null;
  } catch {
    return null;
  }
}
/** The watcher on this Mac. */
export const watcher = (command = join(homedir(), ".local/bin/privacy-prompt-watch")): Dialogs => () =>
  existsSync(command) ? new Promise((done) => execFile(command, ["status"], { timeout: 10_000 }, (_error, out) => done(parseDialogs(out)))) : Promise.resolve(null);

const WANTS: Record<string, string> = {
  SystemPolicyRemovableVolumes: "files on an external drive", SystemPolicyNetworkVolumes: "files on a network drive", SystemPolicyDocumentsFolder: "your Documents folder",
  SystemPolicyDesktopFolder: "your Desktop folder", SystemPolicyDownloadsFolder: "your Downloads folder", SystemPolicyAppData: "data from other apps", SystemPolicyAllFiles: "all your files",
  SystemPolicyAppBundles: "to change other apps", FileProviderDomain: "files in iCloud Drive", AppleEvents: "to control another app", Accessibility: "to control the Mac", ScreenCapture: "to record the screen",
  Microphone: "the microphone", Camera: "the camera", Photos: "your photos", MediaLibrary: "your music and media", AddressBook: "your contacts", Calendar: "your calendar", Reminders: "your reminders",
};
/** A path becomes the program's name. */
const nameOf = (app: string) => short(app.startsWith("/") ? basename(app) : app, 60);

export class DialogWatch {
  readonly #core: Core;
  readonly #feed: Feed;
  readonly #read: Dialogs;
  #looking: Promise<void> | undefined;
  constructor(core: Core, feed: Feed, read: Dialogs) {
    this.#core = core;
    this.#feed = feed;
    this.#read = read;
  }
  tick(): void {
    this.#looking ??= this.look().catch(() => {}).finally(() => (this.#looking = undefined));
  }
  async look(): Promise<void> {
    const dialogs = await this.#read();
    if (!dialogs) return;
    const now = this.#core.now();
    const waiting = new Map(dialogs.filter((d) => now - d.at >= PATIENCE && now - d.at < OLDEST).map((d) => [`${PREFIX}${d.at}:${d.app}`, d]));
    for (const subject of this.#feed.needed(PREFIX)) if (!waiting.has(subject)) this.#feed.settled(subject);
    for (const [subject, { app, service, at }] of waiting) {
      const since = new Date(at).toLocaleTimeString("en-US", { hour: "numeric", minute: "2-digit", timeZone: this.#core.config.timeZone });
      this.#feed.need(subject, "A dialog is waiting on your Mac", `${nameOf(app)} wants ${WANTS[service.replace("kTCCService", "")] ?? "a permission"}, since ${since}. Other programs may be stuck until you answer. Open the Mac's screen to answer it.`);
    }
  }
  async close(): Promise<void> {
    await this.#looking;
  }
}
