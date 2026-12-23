// A world with mail and a calendar in it.
import type { Options } from "../src/service.ts";
import type { ConfigInput } from "../src/config.ts";
import { MailServer } from "./mail-server.ts";
import { ModelServer } from "./model-server.ts";
import { createSandbox } from "./sandbox.ts";
import { World } from "./world.ts";

export const PRIYA = { name: "Priya Nair", email: "priya@work.test" };

export class MailWorld extends World {
  readonly post: MailServer;
  constructor(post: MailServer, model: ModelServer) {
    super(createSandbox(), model);
    this.post = post;
  }
  /** Without a morning brief that starts by itself: whether seven o'clock passes during a test depends on when it is run. */
  static async open(config: Partial<ConfigInput> = {}, options: Partial<Options> = {}): Promise<MailWorld> {
    const world = await MailWorld.withBrief(config, options);
    world.service.core.db.run("UPDATE jobs SET enabled=0, next_due=NULL");
    return world;
  }
  static async withBrief(config: Partial<ConfigInput> = {}, options: Partial<Options> = {}): Promise<MailWorld> {
    const post = await new MailServer().start();
    const world = new MailWorld(post, await new ModelServer().start());
    await world.start({ fastmailUrl: post.url, ...config }, { keys: { openrouter: "k1", anthropic: "k2", fastmail: "mail-key" }, ...options });
    return world;
  }
  override async close(): Promise<void> {
    await super.close();
    await this.post.stop();
  }
  /** What Pi was told a tool said. */
  told(): string {
    return this.model.seen();
  }
}
export const use = (name: string, args: unknown) => ({ name, args });
/** A day this many days ahead, as 2026-12-22, on the owner's clock in these tests. */
export const ahead = (days: number): string => new Date(Date.now() + days * 86_400_000).toLocaleDateString("sv-SE", { timeZone: "Europe/London" });
