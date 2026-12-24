// Wakes phones through Firebase. A push says "look" and nothing else: Google sees no title, no text
// and no name, only a random id.
import { createSign } from "node:crypto";
import { readFileSync } from "node:fs";
import { assertPrivate } from "./config.ts";
import type { Core } from "./core.ts";
import type { Phones } from "./phones.ts";
import { message, sha256 } from "./util.ts";

export type Wake = { to: string; data: { look: string; /** Something for the phone alone, which the owner isn't told about. */ draft?: string }; loud: boolean };
/** Returns "gone" when this address no longer exists. */
export type Sender = (wake: Wake) => Promise<"sent" | "gone">;

export class Push {
  readonly #core: Core;
  readonly #phones: Phones;
  readonly #send: Sender | undefined;
  readonly #waits: number[];
  constructor(core: Core, phones: Phones, send: Sender | undefined, waits = [0, 2_000, 15_000]) {
    this.#core = core;
    this.#phones = phones;
    this.#send = send;
    this.#waits = waits;
  }
  wake(subject: string, loud: boolean): void {
    if (this.#send) for (const phone of this.#phones.rows()) if (phone.push_token) void this.#try(phone.id, { to: phone.push_token, data: { look: sha256(subject).slice(0, 20) }, loud });
  }
  /** Has one phone try a draft of a tile, or every phone. It has to be quick, or Android keeps it until the phone is picked up. */
  nudge(only: string | null): void {
    if (this.#send) for (const phone of this.#phones.rows()) if (phone.push_token && (!only || phone.id === only)) void this.#try(phone.id, { to: phone.push_token, data: { look: "draft", draft: "1" }, loud: true });
  }
  async #try(phone: string, wake: Wake): Promise<void> {
    const { log } = this.#core;
    for (const wait of this.#waits) {
      if (wait) await new Promise((done) => setTimeout(done, wait).unref());
      try {
        const answer = await this.#send!(wake);
        log("push", { phone, answer });
        if (answer === "gone") this.#phones.setPush(phone, null);
        return;
      } catch (error) {
        // The phone also looks by itself when it is opened, so a lost push only costs time.
        log("push_failed", { phone, why: message(error).replace(/\s+/g, "_").slice(0, 60) });
      }
    }
  }
}

type Account = { project_id: string; client_email: string; private_key: string; token_uri: string };

export function firebaseSender(file: string, request: typeof fetch = fetch): Sender {
  assertPrivate(file);
  const account = JSON.parse(readFileSync(file, "utf8")) as Account;
  let access = { token: "", until: 0 };
  const part = (value: unknown) => Buffer.from(JSON.stringify(value)).toString("base64url");
  async function token(): Promise<string> {
    if (access.until > Date.now()) return access.token;
    const now = Math.floor(Date.now() / 1000);
    const claim = `${part({ alg: "RS256", typ: "JWT" })}.${part({ iss: account.client_email, scope: "https://www.googleapis.com/auth/firebase.messaging", aud: account.token_uri, iat: now, exp: now + 3600 })}`;
    const signature = createSign("RSA-SHA256").update(claim).sign(account.private_key, "base64url");
    const answer = await request(account.token_uri, { method: "POST", signal: AbortSignal.timeout(10_000), body: new URLSearchParams({ grant_type: "urn:ietf:params:oauth:grant-type:jwt-bearer", assertion: `${claim}.${signature}` }) });
    if (!answer.ok) throw new Error(`sign-in ${answer.status}`);
    const { access_token, expires_in } = (await answer.json()) as { access_token: string; expires_in: number };
    access = { token: access_token, until: Date.now() + (expires_in - 300) * 1000 };
    return access_token;
  }
  return async ({ to, data, loud }) => {
    const answer = await request(`https://fcm.googleapis.com/v1/projects/${account.project_id}/messages:send`, {
      method: "POST", signal: AbortSignal.timeout(10_000), headers: { authorization: `Bearer ${await token()}`, "content-type": "application/json" },
      body: JSON.stringify({ message: { token: to, data, android: { priority: loud ? "HIGH" : "NORMAL", ttl: "86400s", collapse_key: data.draft ? "draft" : "look" } } }),
    });
    if (answer.ok) return "sent";
    if (answer.status === 404) return "gone";
    if (answer.status === 401) access = { token: "", until: 0 };
    throw new Error(`firebase ${answer.status}`);
  };
}
