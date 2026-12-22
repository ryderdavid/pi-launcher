// Which phones are paired, and proof that a fingerprint was used on one of them.
import { EventEmitter } from "node:events";
import { createPublicKey, type KeyObject, randomBytes, verify } from "node:crypto";
import { z } from "zod";
import type { Core, ProofCheck } from "./core.ts";
import { newId, newSecret, ServiceError, sha256 } from "./util.ts";

const CODE_MS = 5 * 60_000;
export type PhoneRow = {
  id: string; name: string; token_hash: string; proof_key: string | null; push_token: string | null; created_at: number; seen_at: number; revoked_at: number | null;
};
export type PhoneView = { id: string; name: string; pairedAt: number; seenAt: number; canProve: boolean; canWake: boolean };

export const Pairing = z.strictObject({
  code: z.string().min(20).max(100),
  name: z.string().trim().min(1).max(60),
  /** Made by the app when it is installed, so a retry after a lost answer is recognised. */
  install: z.string().min(16).max(100),
  /** The public half of the key that needs a fingerprint for every use. */
  proofKey: z.string().max(1000).optional(),
});
const Proof = z.strictObject({ phone: z.string(), signature: z.string().max(1000) });

/** Exactly what the phone signs. */
export const proofText = (about: { digest: string; items: string[] }): string => `pi-launcher:v1\n${about.digest}\n${[...about.items].sort().join(",")}`;

function readKey(key: string): KeyObject {
  const read = createPublicKey({ key: Buffer.from(key, "base64"), format: "der", type: "spki" });
  if (read.asymmetricKeyType !== "ec" || read.asymmetricKeyDetails?.namedCurve !== "prime256v1") throw new Error("not a P-256 key");
  return read;
}

export class Phones {
  readonly #core: Core;
  constructor(core: Core) {
    this.#core = core;
  }

  /** A code that works once, for five minutes. Only its hash is kept. */
  newCode(): { code: string; expiresAt: number } {
    const { db, now } = this.#core;
    const code = randomBytes(24).toString("base64url");
    db.run("DELETE FROM pair_codes WHERE expires_at<?", now() - 86_400_000);
    db.insert("pair_codes", { hash: sha256(code), expires_at: now() + CODE_MS });
    return { code, expiresAt: now() + CODE_MS };
  }

  pair(input: z.infer<typeof Pairing>): { phone: string; token: string } {
    const { db, now, log } = this.#core;
    if (input.proofKey !== undefined) {
      try {
        readKey(input.proofKey);
      } catch {
        throw new ServiceError(400, "invalid", "The phone sent a key that can't be used.");
      }
    }
    const token = newSecret();
    const phone = db.tx(() => {
      const code = db.get<{ expires_at: number; phone_id: string | null; install: string | null }>("SELECT * FROM pair_codes WHERE hash=?", sha256(input.code));
      const again = code?.phone_id && code.install === sha256(input.install);
      if (!code || code.expires_at <= now() || (code.phone_id && !again)) throw new ServiceError(410, "old_code", "This code was used before or is older than five minutes. Make a new one on your Mac and scan it.");
      // A phone that connects again takes its old place, so there is never a second entry for it.
      const known = db.get<{ id: string }>("SELECT id FROM phones WHERE install=?", sha256(input.install))?.id;
      const id = known ?? newId("phone");
      if (known) db.update("phones", id, { token_hash: sha256(token), name: input.name, proof_key: input.proofKey ?? null, revoked_at: null });
      else db.insert("phones", { id, name: input.name, install: sha256(input.install), token_hash: sha256(token), proof_key: input.proofKey, created_at: now(), seen_at: now() });
      db.run("UPDATE pair_codes SET phone_id=?, install=? WHERE hash=?", id, sha256(input.install), sha256(input.code));
      return id;
    });
    log("paired", { phone });
    return { phone, token };
  }

  byToken(token: string): PhoneRow | undefined {
    const { db, now } = this.#core;
    const phone = token ? db.get<PhoneRow>("SELECT * FROM phones WHERE token_hash=? AND revoked_at IS NULL", sha256(token)) : undefined;
    if (phone && now() - phone.seen_at > 60_000) db.update("phones", phone.id, { seen_at: now() });
    return phone;
  }

  setPush(id: string, token: string | null): void {
    // One app has one address, also after it was paired again.
    if (token) this.#core.db.run("UPDATE phones SET push_token=NULL WHERE push_token=? AND id!=?", token, id);
    this.#core.db.run("UPDATE phones SET push_token=? WHERE id=?", token, id);
  }

  /** Tells when a phone is taken off, so that what it still has open can end. */
  readonly gone = new EventEmitter();
  revoke(id: string): void {
    if (!this.#core.db.run("UPDATE phones SET revoked_at=?, push_token=NULL WHERE id=? AND revoked_at IS NULL", this.#core.now(), id)) throw new ServiceError(404, "no_phone", "There is no such phone.");
    this.gone.emit(id);
    this.#core.log("revoked", { phone: id });
  }

  rows(): PhoneRow[] {
    return this.#core.db.all<PhoneRow>("SELECT * FROM phones WHERE revoked_at IS NULL ORDER BY created_at");
  }
  list(): PhoneView[] {
    return this.rows().map((p) => ({ id: p.id, name: p.name, pairedAt: p.created_at, seenAt: p.seen_at, canProve: p.proof_key !== null, canWake: p.push_token !== null }));
  }

  /** True only for a signature by a paired phone's fingerprint key, over exactly this card and these items. */
  readonly checkProof: ProofCheck = (proof, about) => {
    const given = Proof.safeParse(proof);
    if (!given.success) return false;
    const phone = this.#core.db.get<PhoneRow>("SELECT * FROM phones WHERE id=? AND revoked_at IS NULL", given.data.phone);
    if (!phone?.proof_key) return false;
    try {
      return verify("sha256", Buffer.from(proofText(about)), readKey(phone.proof_key), Buffer.from(given.data.signature, "base64"));
    } catch {
      return false;
    }
  };
}
