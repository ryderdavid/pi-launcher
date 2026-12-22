// Notices new mail for the jobs that wait for one. Nobody pushes mail to this Mac, so it looks now and then, and only while such a job is on.
import type { Core } from "./core.ts";
import type { Jobs } from "./jobs.ts";
import { becauseOfMail } from "./prompts.ts";
import type { Schedule } from "./schedule.ts";
import type { Mail, Reader } from "./sources/fastmail.ts";

const EVERY = 2 * 60_000;
type ForMail = Extract<Schedule, { kind: "mail" }>;

/** From that person, and with one of the words when there are any. */
export function fits(mail: Mail, { from, about }: ForMail): boolean {
  const sender = mail.from.map((p) => `${p.name ?? ""} ${p.email}`).join(" ").toLowerCase();
  const text = `${mail.subject} ${mail.preview} ${mail.text}`.toLowerCase();
  return !mail.draft && (!from || sender.includes(from.toLowerCase())) && (!about.length || about.some((words) => text.includes(words.toLowerCase())));
}

export class MailWatch {
  readonly #core: Core;
  readonly #jobs: Jobs;
  readonly #mail: Pick<Reader, "search">;
  #lookedAt = 0;
  #looking: Promise<void> | undefined;
  constructor(core: Core, jobs: Jobs, mail: Pick<Reader, "search">) {
    this.#core = core;
    this.#jobs = jobs;
    this.#mail = mail;
  }
  tick(): void {
    if (this.#core.now() - this.#lookedAt < EVERY || !this.#jobs.waiting("mail").length) return;
    this.#lookedAt = this.#core.now();
    this.#looking ??= this.look().catch(() => {}).finally(() => (this.#looking = undefined));
  }
  async look(): Promise<void> {
    const mails = (await this.#mail.search("in:inbox", 50)).sort((a, b) => Date.parse(a.at) - Date.parse(b.at));
    for (const job of this.#jobs.waiting("mail"))
      for (const mail of mails) if (Date.parse(mail.at) > job.since && fits(mail, JSON.parse(job.schedule) as ForMail)) this.#jobs.because(job.id, mail.id, becauseOfMail(mail));
  }
  async close(): Promise<void> {
    await this.#looking;
  }
}
