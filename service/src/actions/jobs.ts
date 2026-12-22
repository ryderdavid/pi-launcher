// Turning a request into something Pi keeps doing. Undo removes it again.
import { z } from "zod";
import type { Changes } from "../changes.ts";
import type { Jobs, JobView } from "../jobs.ts";
import { inWords, type Schedule } from "../schedule.ts";
import { tool, type Tool } from "../tools/types.ts";
import { type About, action, type Action, type Told, warnTold } from "./types.ts";

const Time = z.string().regex(/^([01]\d|2[0-3]):[0-5]\d$/, "Write the time as 07:10");
/** What Pi can suggest. The odd hours of "every" stay whole hours, so nothing runs every minute by mistake. */
const Days = z.array(z.number().int().min(1).max(7)).min(1).max(7).describe("1 is Monday, 7 is Sunday");
export const When = z.discriminatedUnion("kind", [
  z.strictObject({ kind: z.literal("daily"), time: Time.describe("Owner's local time, 24 hours, like 07:10"), days: Days }),
  z.strictObject({ kind: z.literal("every"), minutes: z.number().int().min(15).max(43_200) }),
  z.strictObject({ kind: z.literal("sun"), event: z.enum(["sunrise", "sunset"]), offset: z.number().int().min(-720).max(720).default(0).describe("Minutes after it, or before it when negative"), days: Days.default([1, 2, 3, 4, 5, 6, 7]) }),
  z.strictObject({ kind: z.literal("mail"), from: z.string().trim().min(2).max(120).optional().describe("Part of a name or address"), about: z.array(z.string().trim().min(2).max(80)).max(20).default([]).describe('Any of these in the mail, such as "out for delivery"') }).describe("Once for each new mail that fits"),
]);
const WHEN = `One of {"kind":"daily","time":"07:10","days":[1,2,3,4,5]}, {"kind":"every","minutes":60}, {"kind":"sun","event":"sunset","offset":-30} or {"kind":"mail","about":["out for delivery","has shipped"]}`;

export const jobCreate = (jobs: () => Jobs, zone: { timeZone: string }, roles: string[]): Action =>
  action({
    name: "job.create", label: "Keep doing something",
    description: "Set up something to be done regularly by one of the assistants, such as a morning summary or watching a price. Suggest a sensible time yourself when the owner gave none.",
    schema: z.strictObject({
      title: z.string().trim().min(1).max(60).describe("A few words, like: Morning weather"), role: z.enum(roles as [string, ...string[]]).describe("Who does it"),
      request: z.string().trim().min(1).max(2000).describe("What to do each time, complete in itself: whoever does it sees only this."), when: When.describe(WHEN),
    }),
    level: "ask",
    min: "direct",
    prepare: async ({ request }, about): Promise<Told> => told(request, about),
    // The rule about web addresses belongs to one conversation, and a job has its own. So this is where the owner looks.
    levelFor: (_args, facts: Told | null) => (facts?.private || facts?.unseen.length ? "ask" : undefined),
    show: ({ title, request, when }, facts: Told | null) => ({ title, lines: [inWords(when as Schedule, zone.timeZone), request], warn: warnTold(facts), verb: "Set up" }),
    editable: [{ key: "title", label: "Name" }, { key: "request", label: "What to do", long: true }],
    execute: ({ title, role, request, when }) => ({ job: jobs().create({ title, role, prompt: request, schedule: when as Schedule, repeatable: true }).id }),
    undo: (_args, { job }: { job: string }) => jobs().remove(job),
  });

const told = (request: string | undefined, about: About): Told => (about.private && request ? { private: true, unseen: about.unseen(request) } : { private: false, unseen: [] });

type Known = Told & { was: { title: string; when: string; request: string } };
/** One job, changed as the owner said. From the job's own page their words are the yes. Anywhere else it asks. */
export const jobChange = (jobs: () => Jobs, changes: () => Changes, zone: { timeZone: string }): Action =>
  action({
    name: "job.change", label: "Change what Pi keeps doing",
    description: "Change, pause or resume something that is done regularly. Find its id with see_jobs. Give only what changes.",
    schema: z.strictObject({
      job: z.string().min(1).max(60), title: z.string().trim().min(1).max(60).optional(), request: z.string().trim().min(1).max(4000).optional().describe("What to do each time, written out whole"), when: When.optional().describe(WHEN),
      quiet: z.boolean().optional().describe("True: it waits until quiet hours are over"), on: z.boolean().optional().describe("False pauses it"),
    }),
    level: "ask", min: "direct",
    prepare: async ({ job, request }, about): Promise<Known> => {
      const { title, when, prompt } = jobs().view(job);
      return { ...told(request, about), was: { title, when, request: prompt } };
    },
    levelFor: (_change, facts: Known | null) => (facts?.private || facts?.unseen?.length ? "ask" : undefined),
    show: (change, facts: Known | null) => {
      const was = facts?.was;
      return {
        title: `${change.on === false ? "Pause" : change.on ? "Resume" : "Change"} ${was?.title ?? "a job"}`, verb: "Change", warn: warnTold(facts),
        lines: [
          ...(change.title ? [`New name: ${change.title}`] : []), ...(change.when ? [`Before: ${was?.when ?? "unknown"}`, `Now: ${inWords(change.when as Schedule, zone.timeZone)}`] : []),
          ...(change.quiet === undefined ? [] : [change.quiet ? "Keeps quiet hours" : "Also in quiet hours"]), ...(change.request ? [`Before: ${was?.request ?? "unknown"}`, `Now: ${change.request}`] : []),
        ],
      };
    },
    execute: ({ job, title, request, when, quiet, on }) => ({ change: jobs().change(job, { title, prompt: request, schedule: when as Schedule | undefined, quiet, enabled: on } as Parameters<Jobs["change"]>[1]).change.id }),
    undo: (_args, { change }: { change: string }) => void changes().undo(change),
  });

export const seeJobs = (jobs: () => Jobs): Tool =>
  tool({
    name: "see_jobs", description: "See what is done for the owner regularly, with ids, times and whether it is on.", schema: z.strictObject({}), label: () => "Look at what is always on",
    run: async () => jobs().list().map((j: JobView) => `- ${j.id}: ${j.title} (${j.role}), ${j.when}${j.enabled ? "" : ", paused"}\n  ${j.prompt.slice(0, 300)}`).join("\n") || "Nothing is done regularly.",
  });
