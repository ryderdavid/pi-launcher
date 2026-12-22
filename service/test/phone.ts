// A stand-in for the app: it pairs, signs with its "fingerprint" key and follows the feed.
import { generateKeyPairSync, type KeyObject, sign } from "node:crypto";
import type { CardView } from "../src/approvals.ts";
import type { Entry } from "../src/feed.ts";
import { proofText } from "../src/phones.ts";
import type { World } from "./world.ts";

export class Phone {
  readonly world: World;
  readonly install = `install-${Math.random()}-${Math.random()}`;
  readonly key: KeyObject;
  readonly proofKey: string;
  token = "";
  id = "";
  feedId = "";
  version = 0;
  readonly entries = new Map<string, Entry>();

  constructor(world: World) {
    this.world = world;
    const pair = generateKeyPairSync("ec", { namedCurve: "prime256v1" });
    this.key = pair.privateKey;
    this.proofKey = pair.publicKey.export({ format: "der", type: "spki" }).toString("base64");
  }
  static async paired(world: World): Promise<Phone> {
    const phone = new Phone(world);
    await phone.scan((await world.call("POST", "/v1/pair/code")).link);
    return phone;
  }
  /** What the app does with a scanned link. */
  async scan(link: string): Promise<{ status: number; body: any }> {
    const code = new URL(link).searchParams.get("c");
    const answer = await this.world.raw("POST", "/pair", { code, name: "Test phone", install: this.install, proofKey: this.proofKey }, null);
    if (answer.status === 200) [this.token, this.id, this.feedId] = [answer.body.token, answer.body.phone, answer.body.feed];
    return answer;
  }
  raw(method: string, path: string, body?: unknown): Promise<{ status: number; body: any }> {
    return this.world.raw(method, path, body, this.token);
  }
  async sync(wait = 0): Promise<Entry[]> {
    const { body } = await this.raw("GET", `/v1/feed?since=${this.version}&feed=${this.feedId}&wait=${wait}`);
    if (body.reset) this.entries.clear();
    for (const entry of body.entries) entry.gone ? this.entries.delete(entry.subject) : this.entries.set(entry.subject, entry);
    [this.version, this.feedId] = [body.version, body.feed];
    return body.entries;
  }
  section(name: string): Entry[] {
    return [...this.entries.values()].filter((entry) => entry.section === name);
  }
  prove(card: Pick<CardView, "digest">, items: string[]): { phone: string; signature: string } {
    return { phone: this.id, signature: sign("sha256", Buffer.from(proofText({ digest: card.digest, items })), this.key).toString("base64") };
  }
  decide(card: CardView, extra: Record<string, unknown> = {}): Promise<{ status: number; body: any }> {
    return this.raw("POST", `/v1/approvals/${card.id}/decide`, { digest: card.digest, approve: card.items.map((i) => i.id), ...extra });
  }
}
