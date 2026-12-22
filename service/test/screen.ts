// A screen following a conversation the way the app does. Every event is checked against AG-UI's own rules.
import { EventSchemas } from "@ag-ui/core/schemas";
import { TOKEN, until, type World } from "./world.ts";

export type Seen = { seq: number; type: string; [key: string]: any };
let made = 0;
export const newRun = () => `run_test${String(++made).padStart(8, "0")}`;
export const newChat = () => `chat_test${String(++made).padStart(8, "0")}`;

export class Screen {
  readonly world: World;
  readonly chat: string;
  readonly events: Seen[] = [];
  #line: AbortController | undefined;
  #open: Promise<void> = Promise.resolve();
  constructor(world: World, chat = newChat()) {
    this.world = world;
    this.chat = chat;
  }
  get last(): number {
    return this.events.at(-1)?.seq ?? 0;
  }
  /** What the owner types and sends. */
  async say(text: string, extra: Record<string, unknown> = {}, run = newRun()): Promise<{ status: number; body: any }> {
    return this.world.raw("POST", "/v1/chats/run", { threadId: this.chat, runId: run, state: {}, messages: [{ id: "m", role: "user", content: text }], tools: [], context: [], forwardedProps: {}, ...extra });
  }
  /** Follows on from the last number this screen has. */
  async follow(): Promise<this> {
    const line = new AbortController();
    this.#line = line;
    const response = await fetch(`${this.world.service.url}/v1/chats/${this.chat}/events?after=${this.last}`, { headers: { authorization: `Bearer ${TOKEN}` }, signal: line.signal });
    if (response.status !== 200) throw new Error(`${response.status} ${await response.text()}`);
    this.#open = read(response, (event) => this.events.push(event)).catch(() => {});
    return this;
  }
  async drop(): Promise<void> {
    this.#line?.abort();
    await this.#open;
  }
  /** Each message as the owner would read it. */
  texts(): string[] {
    const texts = new Map<string, string>();
    for (const e of this.events) {
      if (e.type === "TEXT_MESSAGE_START") texts.set(e.messageId, "");
      if (e.type === "TEXT_MESSAGE_CONTENT") texts.set(e.messageId, texts.get(e.messageId)! + e.delta);
      if (e.type === "TEXT_MESSAGE_END" && e.metadata?.broken) texts.delete(e.messageId);
    }
    return [...texts.values()];
  }
  of(type: string): Seen[] {
    return this.events.filter((e) => e.type === type);
  }
  activity(type: string): any[] {
    return this.of("ACTIVITY_SNAPSHOT").filter((e) => e.activityType === type).map((e) => e.content);
  }
  ended(runs = 1): Promise<unknown> {
    return until(() => this.of("RUN_FINISHED").length + this.of("RUN_ERROR").length >= runs, `${runs} run(s) to end; saw ${this.events.map((e) => e.type).join(" ")}`);
  }
}

export async function read(response: Response, each: (event: Seen) => void): Promise<void> {
  let held = "";
  const decoder = new TextDecoder();
  for await (const chunk of response.body as unknown as AsyncIterable<Uint8Array>) {
    held += decoder.decode(chunk, { stream: true });
    for (let end = held.indexOf("\n\n"); end >= 0; end = held.indexOf("\n\n")) {
      const lines = held.slice(0, end).split("\n");
      held = held.slice(end + 2);
      const data = lines.find((l) => l.startsWith("data: "));
      if (data) each({ ...(EventSchemas.parse(JSON.parse(data.slice(6))) as any), seq: Number(lines.find((l) => l.startsWith("id: "))!.slice(4)) });
    }
  }
}
