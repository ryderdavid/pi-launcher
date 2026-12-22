// Turning a request into something Pi keeps doing. Undo removes it again.
import { z } from "zod";
import type { Jobs } from "../jobs.ts";
import { inWords } from "../schedule.ts";
import { action, type Action } from "./types.ts";

const Time = z.string().regex(/^([01]\d|2[0-3]):[0-5]\d$/, "Write the time as 07:10");
/** What Pi can suggest. The odd hours of "every" stay whole hours, so nothing runs every minute by mistake. */
const When = z.discriminatedUnion("kind", [
  z.strictObject({ kind: z.literal("daily"), time: Time.describe("Owner's local time, 24 hours, like 07:10"), days: z.array(z.number().int().min(1).max(7)).min(1).max(7).describe("1 is Monday, 7 is Sunday") }),
  z.strictObject({ kind: z.literal("every"), minutes: z.number().int().min(15).max(43_200) }),
]);

export const jobCreate = (jobs: () => Jobs, timeZone: string, roles: string[]): Action =>
  action({
    name: "job.create", label: "Keep doing something",
    description: "Set up something to be done regularly by one of the assistants, such as a morning summary or watching a price. Suggest a sensible time yourself when the owner gave none.",
    schema: z.strictObject({
      title: z.string().trim().min(1).max(60).describe("A few words, like: Morning weather"), role: z.enum(roles as [string, ...string[]]).describe("Who does it"),
      request: z.string().trim().min(1).max(2000).describe("What to do each time, complete in itself: whoever does it sees only this."), when: When.describe('Either {"kind":"daily","time":"07:10","days":[1,2,3,4,5]} or {"kind":"every","minutes":60}'),
    }),
    level: "ask",
    min: "direct",
    show: ({ title, request, when }) => ({ title, lines: [inWords(when, timeZone), request], verb: "Set up" }),
    editable: [{ key: "title", label: "Name" }, { key: "request", label: "What to do", long: true }],
    execute: ({ title, role, request, when }) => ({ job: jobs().create({ title, role, prompt: request, schedule: when, repeatable: true }).id }),
    undo: (_args, { job }: { job: string }) => jobs().remove(job),
  });
