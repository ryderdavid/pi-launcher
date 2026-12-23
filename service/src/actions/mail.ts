// What can be done with mail. Anything another person would get always asks, and waits ten seconds so it can be stopped.
import { z } from "zod";
import type { Fastmail, Mail, Person } from "../sources/fastmail.ts";
import { short } from "../util.ts";
import { action, type Action } from "./types.ts";

export const TO_STOP = 10_000;
/** Mail can't be put back in the inbox through Fastmail's connection, so there is a minute in which it hasn't gone yet. */
const TO_ARCHIVE = 60_000;

export const Someone = z.strictObject({ name: z.string().trim().max(120).optional(), email: z.email().max(200) });
export const sayPerson = (p: Person): string => (p.name ? `${p.name} (${p.email})` : p.email);
const again = (subject: string): string => (/^re:/i.test(subject) ? subject : `Re: ${subject}`);
const first = (list: Person[]): string => (list.length === 1 ? (list[0]!.name?.split(" ")[0] ?? list[0]!.email) : `${list.length} people`);
const Ids = z.array(z.string().min(1).max(200)).min(1).max(50);

const Letter = z.strictObject({
  replyTo: z.string().min(1).max(200).optional().describe("The id of the mail this answers. Leave it out for a new mail."),
  to: z.array(Someone).min(1).max(20), cc: z.array(Someone).max(20).default([]),
  subject: z.string().trim().min(1).max(200).optional().describe("Needed for a new mail. Leave it out for a reply, which keeps its own"), text: z.string().trim().min(1).max(10_000).describe("Plain text in the owner's voice, with a greeting and their name if that is how they write"),
}).refine((m) => m.replyTo || m.subject, { message: "A new mail needs a subject", path: ["subject"] });
type Letter = z.infer<typeof Letter>;
type LetterFacts = { subject: string; strangers: string[] };

export function mailActions(source: Fastmail): Action[] {
  const prepare = async (mail: Letter): Promise<LetterFacts> => {
    const everyone = [...mail.to, ...mail.cc];
    if (mail.replyTo) {
      const answered = await source.mail(mail.replyTo);
      const thread = await source.thread(answered.thread);
      const there = new Set([...(await source.own()), ...[answered, ...thread].flatMap((m) => [...m.from, ...m.to, ...m.cc, ...m.replyTo]).map((p) => p.email.toLowerCase())]);
      return { subject: answered.subject, strangers: everyone.filter((p) => !there.has(p.email.toLowerCase())).map((p) => `${sayPerson(p)} isn't in this conversation`) };
    }
    const known = await Promise.all(everyone.map(async (p) => (await source.own()).includes(p.email.toLowerCase()) || (await source.contacts(p.email)).some((c) => c.emails.some((e) => e.toLowerCase() === p.email.toLowerCase()))));
    return { subject: mail.subject!, strangers: everyone.filter((_, i) => !known[i]).map((p) => `${sayPerson(p)} isn't in your contacts`) };
  };
  const show = (verb: string) => (mail: Letter, facts: LetterFacts | null) => ({
    title: `${mail.replyTo ? "Reply to" : verb === "Send" ? "Write to" : "Draft for"} ${first(mail.to)}`,
    // Without a subject of its own, a reply gets this one from Fastmail.
    lines: [`To: ${mail.to.map(sayPerson).join(", ")}`, ...(mail.cc.length ? [`Copy to: ${mail.cc.map(sayPerson).join(", ")}`] : []), `Subject: ${mail.subject ?? again(facts?.subject ?? "")}`, mail.text],
    warn: facts?.strangers ?? [], verb,
  });
  const editable = [{ key: "subject", label: "Subject" }, { key: "text", label: "Message", long: true }];
  const letter = ({ to, cc, subject, text, replyTo }: Letter) => ({ to, cc, subject, text, replyTo });
  const titles = (facts: MarkFacts | null, ids: string[]) => (facts?.mails ?? []).slice(0, 8).map((m) => `${m.from}: ${m.subject}`).concat(ids.length > 8 ? [`and ${ids.length - 8} more`] : []);
  type MarkFacts = { mails: { id: string; from: string; subject: string; read: boolean; labels: string[]; starred?: boolean }[] };
  const look = async (ids: string[]): Promise<MarkFacts> => ({
    mails: (await Promise.all(ids.map((id) => source.mail(id)))).map((m: Mail) => ({ id: m.id, from: m.from[0]?.name ?? m.from[0]?.email ?? "Unknown", subject: short(m.subject, 100), read: m.read, starred: m.flagged, labels: m.labels.map((l) => l.name) })),
  });
  const several = (n: number) => (n === 1 ? "1 mail" : `${n} mails`);

  return [
    action({
      name: "mail.send", label: "Send mail", description: "Send a mail, or a reply when replyTo is given. List every recipient yourself. The owner sees it first.",
      schema: Letter, level: "ask", min: "ask", delayMs: TO_STOP, prepare, show: show("Send"), editable,
      execute: (mail) => source.send(letter(mail)),
      // The words aren't lost when the owner changes their mind.
      stopped: async (mail) => { await source.draft(letter(mail)); return "Stopped in time. The words are in your drafts."; },
    }),
    action({
      name: "mail.draft", label: "Save a draft", description: "Save a mail in the owner's drafts without sending it, when they want to finish it themselves.",
      schema: Letter, level: "direct", min: "direct", prepare, show: show("Save"), editable,
      execute: (mail) => source.draft(letter(mail)),
      undo: (_mail, saved: { id: string | null }) => { if (!saved.id) throw new Error("Fastmail didn't say which draft it is. You can delete it in your drafts."); return source.trash([saved.id]); },
    }),
    action({
      name: "mail.archive", label: "Archive mail", description: "Move mail out of the inbox, by mail id. Only when the owner wants it gone from there.",
      schema: z.strictObject({ mails: Ids }), level: "direct", min: "direct", askUnattended: true, delayMs: TO_ARCHIVE,
      safeWithoutUndo: "It waits a minute in which it can be stopped, and an archived mail is still there to find.",
      prepare: ({ mails }) => look(mails), show: ({ mails }, facts) => ({ title: `Archive ${several(mails.length)}`, lines: titles(facts, mails), verb: "Archive" }),
      execute: async ({ mails }) => { await source.archive(mails); return { archived: mails.length }; },
    }),
    action({
      name: "mail.mark", label: "Mark or label mail", description: "Mark mail as read or unread, star it, or add or remove the owner's own labels, by mail id.",
      schema: z.strictObject({ mails: Ids, read: z.boolean().optional(), star: z.boolean().optional(), addLabels: z.array(z.string().min(1).max(100)).max(10).optional(), removeLabels: z.array(z.string().min(1).max(100)).max(10).optional() }).refine((m) => m.read !== undefined || m.star !== undefined || m.addLabels?.length || m.removeLabels?.length, "Say what to change"),
      level: "direct", min: "direct", askUnattended: true,
      prepare: ({ mails }) => look(mails),
      show: ({ mails, read, star, addLabels, removeLabels }, facts) => ({
        title: [read === undefined ? null : `Mark ${several(mails.length)} as ${read ? "read" : "unread"}`, star === undefined ? null : `${star ? "Star" : "Unstar"} ${several(mails.length)}`, addLabels?.length ? `Label ${several(mails.length)} ${addLabels.join(", ")}` : null, removeLabels?.length ? `Take ${removeLabels.join(", ")} off ${several(mails.length)}` : null].filter(Boolean).join(", "),
        lines: titles(facts, mails), verb: "Do it",
      }),
      execute: async ({ mails, read, star, addLabels, removeLabels }) => {
        await source.update(mails, { ...(read === undefined ? {} : { isRead: read }), ...(star === undefined ? {} : { isFlagged: star }), ...(addLabels?.length ? { addLabels } : {}), ...(removeLabels?.length ? { removeLabels } : {}) });
        return { changed: mails.length };
      },
      // Only what this changed goes back: a mail that was read before stays read.
      undo: async ({ read, star, addLabels, removeLabels }, _result, { facts }) => {
        const { mails } = facts as MarkFacts;
        const flipped = mails.filter((m) => read !== undefined && m.read !== read).map((m) => m.id);
        if (flipped.length) await source.update(flipped, { isRead: !read });
        const starred = mails.filter((m) => star !== undefined && m.starred !== star).map((m) => m.id);
        if (starred.length) await source.update(starred, { isFlagged: !star });
        for (const label of addLabels ?? []) { const ids = mails.filter((m) => !m.labels.includes(label)).map((m) => m.id); if (ids.length) await source.update(ids, { removeLabels: [label] }); }
        for (const label of removeLabels ?? []) { const ids = mails.filter((m) => m.labels.includes(label)).map((m) => m.id); if (ids.length) await source.update(ids, { addLabels: [label] }); }
      },
    }),
  ];
}
