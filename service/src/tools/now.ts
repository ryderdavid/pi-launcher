import { z } from "zod";
import type { News } from "../feed.ts";
import { tool, type Tool } from "./types.ts";

/** Lets Pi keep one live line on the owner's screen. It asks for nothing and does nothing. */
export const showOnNow = (tell: (role: string, news: News) => void): Tool =>
  tool({
    name: "show_on_now",
    description: "Put one live line on the owner's home screen for something they are waiting for right now, such as a parcel on its way. Use the same subject again to change that line. Not for answers, summaries or reminders: the owner sees your answer anyway.",
    schema: z.strictObject({
      subject: z.string().trim().min(1).max(80).describe("A short, stable name for the thing, such as an order number."),
      title: z.string().trim().min(1).max(100), detail: z.string().trim().max(200).optional(),
      state: z.enum(["live", "done"]).describe("done when there is nothing more to wait for"), progress: z.number().min(0).max(1).optional(),
    }),
    label: ({ title }) => `On Now: ${title}`,
    run: async (news, { role }) => {
      tell(role, news);
      return "Shown.";
    },
  });
