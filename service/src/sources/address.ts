// Where a connection is, and how its key goes along. A key is sent to the address it was given for and nowhere else.
import { z } from "zod";
import { ServiceError } from "../util.ts";

/** Where the key goes: the usual header, one of its own, the end of the address, or in what is sent. */
export const Place = z.discriminatedUnion("in", [
  z.strictObject({ in: z.literal("bearer") }),
  ...(["header", "query", "body"] as const).map((where) => z.strictObject({ in: z.literal(where), name: z.string().trim().regex(/^[\w.-]{1,60}$/, "that isn't a name a key can have") })),
]);
export type Place = z.infer<typeof Place>;
export const USUAL: Place = { in: "bearer" };
export type Signed = { url: string; headers: Record<string, string>; body: Record<string, unknown> | undefined };

export function sign(url: string, key: string | undefined, place: Place, body?: Record<string, unknown>): Signed {
  if (!key) return { url, headers: {}, body };
  if (place.in === "bearer") return { url, headers: { authorization: `Bearer ${key}` }, body };
  if (place.in === "header") return { url, headers: { [place.name]: key }, body };
  if (place.in === "body") return { url, headers: {}, body: { ...body, [place.name]: key } };
  const at = new URL(url);
  at.searchParams.set(place.name, key);
  return { url: at.href, headers: {}, body };
}
/** Some services repeat what they were sent. */
export const without = (text: string, key: string | undefined): string => (key && key.length > 5 ? text.replaceAll(key, "•••").replaceAll(encodeURIComponent(key), "•••") : text);

const PRIVATE = [/^localhost$/, /^127\./, /^10\./, /^192\.168\./, /^172\.(1[6-9]|2\d|3[01])\./, /^100\.(6[4-9]|[7-9]\d|1[01]\d|12[0-7])\./, /^\[(::1|f[cd]|fe80)/, /\.local$/, /\.ts\.net$/, /^[a-z0-9-]*[a-z][a-z0-9-]*$/];
/** Checks an address the owner typed. Anyone on the way can read plain http, so it stays at home. */
export function addressOf(text: string): string {
  let url: URL;
  try {
    url = new URL(text.trim());
  } catch {
    throw new ServiceError(400, "address", "That isn't a whole address. It starts with https://");
  }
  if (url.protocol !== "https:" && url.protocol !== "http:") throw new ServiceError(400, "address", "An address starts with https://");
  if (url.username || url.password) throw new ServiceError(400, "address", "Leave the name and password out of the address. A key has its own field.");
  if (url.protocol === "http:" && !PRIVATE.some((it) => it.test(url.hostname))) throw new ServiceError(400, "plain_http", "Plain http is only for your home network and Tailscale, because others on the way could read your key. Try it with https://");
  url.hash = "";
  return url.href;
}

/** Follows a redirect only on the same host. */
export async function send(url: string, init: RequestInit): Promise<Response> {
  let at = url;
  for (let hop = 0; ; hop++) {
    const answer = await fetch(at, { ...init, redirect: "manual" });
    const to = answer.status >= 300 && answer.status < 400 && answer.headers.get("location");
    if (!to) return answer;
    await answer.body?.cancel();
    const next = new URL(to, at);
    if (next.origin !== new URL(at).origin || hop >= 3) throw new Moved(next.hostname);
    // Anything but these two would turn what was sent into a plain look.
    if (answer.status !== 307 && answer.status !== 308 && (init.method ?? "GET") !== "GET") throw new Moved(next.hostname);
    at = next.href;
  }
}
export class Moved extends Error {
  readonly to: string;
  constructor(to: string) {
    super(`It sends you on to ${to}, and a key never goes to another place by itself. If that is right, use the new address.`);
    this.to = to;
  }
}
