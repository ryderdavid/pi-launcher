// Who should answer. Plain word rules, so it costs no time and the owner is never asked. A wrong
// guess is cheap: the role can pass the work on, and one tap changes it.
import type { Work } from "../models.ts";

const RULES: { role: string; work: Work; words: RegExp }[] = [
  { role: "scout", work: "research", words: /https?:\/\/|\b(research|look up|search (for|the web)|find out|read this|compare|reviews?|which .{0,60}\b(buy|get|choose)|best .{0,40}\b(for|under)|news about|summari[sz]e (this|the) (page|article|site))\b/i },
  { role: "keeper", work: "house", words: /\b(lights?|lamps?|heat(ing|er)?|thermostat|locks?|unlock|doors?|garage|blinds|curtains|fan|temperature (in|at)|at home|in the house|parcels?|package|deliver(y|ies)|appointments?|dentist|doctor|haircut)\b/i },
  { role: "desk", work: "desk", words: /\b(e-?mails?|mails?|inbox|repl(y|ies)|draft|write to|calendar|meetings?|agenda|schedule|my (day|week|morning|afternoon)|plan|remind|to-?do|lists?|invite)\b/i },
];

export type Route = { role: string; work: Work };

export function route(text: string, roles: (name: string) => { work: Work } | undefined): Route {
  const scored = RULES.filter((rule) => roles(rule.role)).map((rule) => ({ rule, hits: text.match(new RegExp(rule.words, "gi"))?.length ?? 0, at: text.search(rule.words) })).filter((s) => s.hits > 0);
  // Most words wins. On a tie, what was said first: "read that email and add the appointment" starts with the mail.
  scored.sort((a, b) => b.hits - a.hits || a.at - b.at);
  const best = scored[0]?.rule;
  return best ? { role: best.role, work: best.work } : { role: "desk", work: "quick" };
}
/** A conversation may move from quick answers to its role's own model, and never back. */
export const workFor = (before: Work | undefined, asked: Route, role: { work: Work }): Work => (before && before !== "quick" ? before : asked.work === "quick" ? (before ?? "quick") : role.work);
