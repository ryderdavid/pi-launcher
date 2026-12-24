// The service's own operations, and nothing else. There is no way through to a Pi process.
import { createHash, timingSafeEqual } from "node:crypto";
import fastify, { type FastifyInstance, type FastifyRequest } from "fastify";
import { z } from "zod";
import { ScriptInput } from "./scripts.ts";
import { LEVELS } from "./actions/types.ts";
import { Decision } from "./approvals.ts";
import { RunInput } from "./chat/chats.ts";
import { Pairing } from "./phones.ts";
import { MarkInput } from "./reading.ts";
import type { Service } from "./service.ts";
import { PRESETS } from "./access.ts";
import { JobChange } from "./jobs.ts";
import { tellJob } from "./prompts.ts";
import { changeSettings, isQuiet, Plain, settings, Zone } from "./settings.ts";
import { HandsOff, Unreachable } from "./sources/mcp.ts";
import { Asked } from "./readings.ts";
import { ChangedConnection, Look, NewConnection, Try } from "./connections.ts";
import { NO_MODEL } from "./local.ts";
import { ServiceError, VERSION } from "./util.ts";
import { NewWidget } from "./widgets.ts";
import { CheckedInput } from "./checks.ts";
import { NewMaking } from "./tiles.ts";

const same = (a: string, b: string): boolean => timingSafeEqual(createHash("sha256").update(a).digest(), createHash("sha256").update(b).digest());
export const bearer = (request: FastifyRequest): string => /^Bearer (.+)$/.exec(request.headers.authorization ?? "")?.[1] ?? "";

export function check<S extends z.ZodType>(schema: S, body: unknown): z.infer<S> {
  const parsed = schema.safeParse(body ?? {});
  if (parsed.success) return parsed.data;
  const issue = parsed.error.issues[0]!;
  throw new ServiceError(400, "invalid", `${issue.path.join(".") || "Request"}: ${issue.message}`, { field: issue.path.join(".") });
}
/** A request that makes something, sent again with the same Idempotency-Key, gets the first answer. */
export function once<T>(service: Service, request: FastifyRequest, make: () => T): T {
  const key = request.headers["idempotency-key"];
  if (typeof key !== "string" || !/^[\w-]{8,80}$/.test(key)) return make();
  const { db, now } = service.core;
  return db.tx(() => {
    const before = db.get<{ answer: string }>("SELECT answer FROM requests WHERE key=?", key);
    if (before) return JSON.parse(before.answer) as T;
    const answer = make();
    db.insert("requests", { key, answer: JSON.stringify(answer), at: now() });
    return answer;
  });
}
type Id = { Params: { id: string } };

export function buildApi(service: Service): FastifyInstance {
  const api = fastify({ logger: false, bodyLimit: 1_000_000, forceCloseConnections: true });
  const { core } = service;

  api.setErrorHandler((error: any, _request, reply) => {
    if (error instanceof ServiceError) return reply.code(error.status).send({ code: error.code, message: error.message, ...error.detail });
    if (error instanceof HandsOff) return reply.code(409).send({ code: "hands_off", message: error.message });
    // Not 502 to 504: those would tell the phone that this Mac is away.
    if (error instanceof Unreachable) return reply.code(409).send({ code: "away", message: error.message });
    if (error.statusCode && error.statusCode < 500) return reply.code(error.statusCode).send({ code: "bad_request", message: "The request could not be read." });
    core.log("error", { name: error?.name, at: String(error?.stack ?? "").split("\n")[1]?.trim().replace(/\s/g, "_").slice(-80) });
    return reply.code(500).send({ code: "internal", message: "Something went wrong in the service." });
  });
  api.setNotFoundHandler((_request, reply) => reply.code(404).send({ code: "not_found", message: "There is nothing here." }));

  api.get("/health", () => ({ ok: true }));

  // For the one Pi process that holds the key, while its run lasts.
  api.register(async (scope) => {
    scope.decorateRequest("runId", "");
    scope.addHook("onRequest", async (request: any) => {
      const run = service.runs.byKey(bearer(request));
      if (!run) throw new ServiceError(401, "unauthorized", "Not allowed.");
      request.runId = run;
    });
    const Call = z.strictObject({ callId: z.string().min(1).max(200), args: z.unknown() });
    scope.post("/run/propose", (request: any) => {
      const { callId, args } = check(Call, request.body);
      return service.runs.propose(request.runId, callId, args);
    });
    scope.post("/run/local/chat/completions", { bodyLimit: 8_000_000 }, async (request: any, reply) => {
      // Not a failure that is worth trying again, so Pi stops there.
      if (!(await service.runs.askLocal(request.runId, request.body, reply))) reply.code(404).send({ error: { message: NO_MODEL } });
      return reply;
    });
    scope.post("/run/tool", (request: any) => {
      const { name, args } = check(Call.extend({ name: z.string() }), request.body);
      return service.runs.read(request.runId, name, args);
    });
  });

  // The only thing a phone can do before it is paired. The code from the Mac is what allows it.
  api.post("/pair", (request) => ({ ...service.phones.pair(check(Pairing, request.body)), feed: service.feed.id }));

  // For the owner: with the Mac's own token, or from a paired phone.
  api.register(async (scope) => {
    scope.decorateRequest("phone", "");
    scope.addHook("onRequest", async (request: any) => {
      const token = bearer(request);
      if (same(token, core.config.token)) return;
      const phone = service.phones.byToken(token);
      if (!phone) throw new ServiceError(401, "unauthorized", "This phone is no longer connected. Connect it again to carry on.");
      request.phone = phone.id;
    });
    const { jobs, runs, approvals, phones, feed, chats } = service;
    /** For what only someone at the Mac may do. */
    const fromMac = (request: any) => {
      if (request.phone) throw new ServiceError(403, "mac_only", "This can only be done on the Mac.");
    };

    scope.post("/v1/pair/code", (request) => {
      fromMac(request);
      const { url } = check(z.strictObject({ url: z.url().optional() }), request.body);
      const { code, expiresAt } = phones.newCode();
      const address = url ?? core.config.publicUrl ?? service.url;
      return { code, expiresAt, url: address, link: `pilauncher://pair?${new URLSearchParams({ u: address, c: code })}` };
    });
    scope.get("/v1/phones", (request: any) => phones.list().map((phone) => ({ ...phone, me: phone.id === request.phone })));
    scope.delete<Id>("/v1/phones/:id", (request, reply) => {
      phones.revoke(request.params.id);
      chats.hangUp(request.params.id);
      return reply.code(204).send();
    });
    scope.put("/v1/me/push", (request: any, reply) => {
      const { token } = check(z.strictObject({ token: z.string().min(1).max(4096).nullable() }), request.body);
      if (!request.phone) throw new ServiceError(400, "no_phone", "Only a phone has a push address.");
      phones.setPush(request.phone, token);
      return reply.code(204).send();
    });

    // Answers at once when there is something new, and otherwise holds the line until there is.
    scope.get<{ Querystring: Record<string, string> }>("/v1/feed", async (request: any, reply) => {
      const { since, wait, feed: known } = check(z.object({ since: z.coerce.number().int().min(0).default(0), wait: z.coerce.number().min(0).max(55).default(0), feed: z.string().optional() }), request.query);
      const first = feed.since(since, known);
      if (!wait || first.reset || first.entries.length || first.version !== since) return first;
      const gone = new AbortController();
      reply.raw.on("close", () => gone.abort());
      const { phone } = request;
      const off = () => gone.abort();
      if (phone) phones.gone.once(phone, off);
      // An app in front of the owner hears of a draft here, without a push.
      let draft = false;
      service.checks.onDraft(phone || null, gone.signal, () => { draft = true; gone.abort(); });
      await feed.next(wait * 1000, gone.signal);
      gone.abort();
      if (phone) phones.gone.off(phone, off);
      if (phone && !phones.rows().some((p) => p.id === phone)) throw new ServiceError(401, "unauthorized", "This phone is no longer paired.");
      return { ...feed.since(since, known), ...(draft ? { draft } : {}) };
    });

    // Live chat. A run starts with AG-UI's own input; following it is ours, because AG-UI can't rejoin a stream.
    scope.post("/v1/chats/run", (request: any, reply) => {
      const input = check(RunInput, request.body);
      const started = chats.say(input);
      if (!/event-stream/.test(request.headers.accept ?? "")) return reply.code(202).send(started);
      reply.hijack();
      chats.follow(started.chat, 0, reply.raw, started.run, request.phone);
    });
    scope.get<{ Params: { id: string }; Querystring: { after?: string } }>("/v1/chats/:id/events", (request: any, reply) => {
      const { after } = check(z.object({ after: z.coerce.number().int().min(0).default(0) }), request.query);
      chats.view(request.params.id);
      reply.hijack();
      chats.follow(request.params.id, after, reply.raw, undefined, request.phone);
    });
    scope.get("/v1/chats", () => chats.list());
    scope.get<Id>("/v1/chats/:id", (request) => chats.view(request.params.id));
    scope.post<Id>("/v1/chats/:id/role", (request, reply) => reply.code(202).send(chats.giveTo(request.params.id, check(z.strictObject({ role: z.string() }), request.body).role)));
    scope.post<Id>("/v1/chats/:id/stop", (request) => {
      chats.stop(request.params.id);
      return chats.view(request.params.id);
    });
    scope.get<Id>("/v1/chats/:id/sources", (request) => {
      chats.view(request.params.id);
      return runs.evidence.of(request.params.id).map((row) => runs.evidence.view(request.params.id, row.n));
    });
    scope.get<{ Params: { id: string; n: string } }>("/v1/chats/:id/sources/:n", (request) => runs.evidence.read(request.params.id, check(z.coerce.number().int().min(1), request.params.n)));
    scope.post<Id>("/v1/chats/:id/without", (request, reply) => {
      const { sources } = check(z.strictObject({ sources: z.array(z.number().int().min(1)).max(100) }), request.body);
      return reply.code(202).send(once(service, request, () => chats.leaveOut(request.params.id, sources)));
    });
    // Sent when the bar opens, so the answer doesn't wait for a process to start.
    scope.post("/v1/talk/warm", (request, reply) => {
      const { chat } = check(z.strictObject({ chat: z.string().optional() }), request.body);
      if (!chat) runs.warm("desk", "quick");
      return reply.code(202).send({});
    });
    scope.get("/v1/roles", () => {
      const { rolesOff } = settings(core);
      const all = jobs.list();
      return core.roles.all().map(({ name, title, says }) => ({ name, title, about: says ?? "", on: !rolesOff.includes(name), jobs: all.filter((job) => job.role === name && job.enabled).length }));
    });
    scope.patch<{ Params: { name: string } }>("/v1/roles/:name", (request) => {
      const { on } = check(z.strictObject({ on: z.boolean() }), request.body);
      const role = core.roles.made(request.params.name);
      if (!role) throw new ServiceError(404, "no_role", "There is no such role.");
      return service.changes.make(`${role.title} is ${on ? "on" : "off"}`, [["meta", "key='settings'"]], () => {
        changeSettings(core, { rolesOff: [...settings(core).rolesOff.filter((name) => name !== role.name), ...(on ? [] : [role.name])] });
        return null;
      }, () => ({ after: on ? "Its jobs start again at their next time." : "Its jobs rest, and nobody passes it work." }));
    });
    scope.post<Id>("/v1/changes/:id/undo", (request) => service.changes.undo(request.params.id));

    scope.get("/v1/settings", () => settings(core));
    scope.patch("/v1/settings", (request) => changeSettings(core, check(Plain, request.body)));

    scope.get("/v1/status", () => ({
      ok: true, version: VERSION, handsOff: service.handsOff(), spentToday: runs.spentToday(), dailyCap: core.config.dailyCapUsd, models: core.models.describe(),
      waiting: approvals.list("pending").length, unknown: approvals.list("unknown").length,
    }));

    scope.get("/v1/days", () => service.brief.days());
    scope.get("/v1/brief", () => service.brief.view());
    scope.post("/v1/brief/look", (_request, reply) => reply.code(202).send({ run: service.brief.look() }));

    const { widgets } = service;
    scope.get<{ Querystring: { look?: string } }>("/v1/widgets", (request) => widgets.list(request.query.look === "true"));
    scope.put<Id>("/v1/widgets/:id", (request) => widgets.add(check(z.string().regex(/^[\w-]{8,64}$/), request.params.id), check(NewWidget, request.body)));
    scope.post<Id>("/v1/widgets/:id/again", (request, reply) => reply.code(202).send(widgets.again(request.params.id)));
    scope.delete<Id>("/v1/widgets/:id", (request, reply) => {
      widgets.remove(request.params.id);
      return reply.code(204).send();
    });

    // What the scripts on this Mac last said. A tile that is looked at asks, and that is what makes them run.
    scope.get("/v1/scripts", () => service.scripts.list());
    // They run as the owner, so only the Mac itself can put one in.
    scope.put<Id>("/v1/scripts/:id", async (request, reply) => {
      fromMac(request);
      const { about, ...script } = check(z.strictObject({ every: z.number(), text: z.string(), about: z.string().trim().min(1).max(600) }), request.body);
      service.scripts.stand(check(ScriptInput, { ...script, name: request.params.id }), about);
      return reply.code(204).send();
    });
    scope.delete<Id>("/v1/scripts/:id", async (request, reply) => {
      fromMac(request);
      service.scripts.unstand(request.params.id);
      service.tiles.settle();
      return reply.code(204).send();
    });
    scope.get<{ Params: { id: string }; Querystring: { look?: string; now?: string } }>("/v1/scripts/:id", (request) => service.scripts.read(request.params.id, { look: request.query.look === "true", now: request.query.now === "true" }));

    // Drafts of tiles for this phone to try. The line is held while there is none.
    scope.get("/v1/tiles/checks", async (request: any, reply) => {
      const { wait } = check(z.object({ wait: z.coerce.number().min(0).max(55).default(0) }), request.query);
      const gone = new AbortController();
      reply.raw.on("close", () => gone.abort());
      return service.checks.next(request.phone || null, wait, gone.signal);
    });
    scope.post<Id>("/v1/tiles/checks/:id", { bodyLimit: 8_000_000 }, (request: any, reply) => {
      if (!service.checks.answer(request.phone || null, request.params.id, check(CheckedInput, request.body))) throw new ServiceError(409, "older_draft", "There is a newer draft by now.");
      return reply.code(204).send();
    });

    // Tiles by asking. A draft shows on the phone; only keeping one changes the page.
    const { tiles } = service;
    scope.get("/v1/tiles/makings", () => tiles.list());
    scope.put<Id>("/v1/tiles/makings/:id", (request: any) => tiles.start(check(z.string().regex(/^[\w-]{8,64}$/), request.params.id), request.phone || null, check(NewMaking, request.body)));
    scope.get<Id>("/v1/tiles/makings/:id", (request) => tiles.view(request.params.id));
    scope.post<Id>("/v1/tiles/makings/:id/tell", (request, reply) => reply.code(202).send(once(service, request, () => tiles.tell(request.params.id, check(z.strictObject({ text: z.string().trim().min(1).max(4000).nullable() }), request.body).text))));
    scope.post<Id>("/v1/tiles/makings/:id/script", (request, reply) => reply.code(202).send(tiles.answer(request.params.id, check(z.strictObject({ yes: z.boolean() }), request.body).yes)));
    scope.post<Id>("/v1/tiles/makings/:id/keep", (request) => tiles.keep(request.params.id));
    scope.delete<Id>("/v1/tiles/makings/:id", (request, reply) => (tiles.drop(request.params.id), reply.code(204).send()));
    scope.get<Id>("/v1/tiles/:id", (request) => tiles.tile(request.params.id));
    scope.post<{ Params: { id: string; n: string } }>("/v1/tiles/:id/versions/:n", (request) => tiles.back(request.params.id, check(z.coerce.number().int(), request.params.n)));
    scope.delete<Id>("/v1/tiles/:id", (request) => tiles.remove(request.params.id) ?? {});

    scope.get("/v1/house/access", () => service.houseAccess());
    scope.get("/v1/house/evening", () => service.evenings.view());

    // MCP servers and APIs. A key comes in here and never goes out again.
    const { connections, access } = service;
    type Name = { Params: { name: string } };
    scope.get("/v1/connections", () => connections.list());
    scope.post("/v1/connections/look", (request) => connections.look(check(Look, request.body)));
    scope.post("/v1/connections/try", (request) => connections.try(check(Try, request.body)));
    scope.post("/v1/connections", async (request) => {
      const input = check(NewConnection, request.body);
      const made = once(service, request, () => connections.add(input));
      const { name, kind } = made.result;
      if (kind === "mcp") {
        // One that is away is kept, and its tools come when it answers.
        await service.connected.look(name).then(() => (service.connected.say(name, true, input.looks), service.connected.met(name)), () => {});
      } else await connections.check(name);
      return { result: access.view(made.result.id), change: made.change };
    });
    scope.patch<Name>("/v1/connections/:name", async (request) => {
      const { change } = await connections.change(request.params.name, check(ChangedConnection, request.body));
      const { id, kind, name } = connections.view(request.params.name);
      if (kind === "mcp") await service.connected.look(name).catch(() => {});
      return { result: access.view(id), change };
    });
    scope.delete<Name>("/v1/connections/:name", (request) => connections.remove(request.params.name));
    scope.post<Name>("/v1/connections/:name/test", async (request) => access.view((await connections.check(request.params.name)).id));
    // For a tile that is looked at. It only reads.
    scope.post<Name>("/v1/connections/:name/read", (request) => service.readings.read(request.params.name, check(Asked, request.body)));
    /** For all tools whose server doesn't say what they do. */
    scope.put<Name>("/v1/connections/:name/looks", (request) => access.say(connections.view(request.params.name).id, check(z.strictObject({ on: z.boolean() }), request.body).on));

    // Tools of connected servers. The owner allows each one, by the shape they looked at.
    scope.get("/v1/tools", () => service.connected.view());
    scope.put<{ Params: { server: string; tool: string } }>("/v1/tools/:server/:tool", (request) => {
      const { on, shape } = check(z.strictObject({ on: z.boolean(), shape: z.string() }), request.body);
      return service.connected.set(request.params.server, request.params.tool, on, shape);
    });

    const Which = z.object({ id: z.string(), mark: z.string().regex(/^[a-z0-9]{8,24}$/) });
    const { reading } = service;
    scope.get("/v1/reading", () => reading.view());
    scope.get<Id>("/v1/reading/:id", (request) => reading.article(request.params.id));
    scope.get<{ Params: { id: string; n: string } }>("/v1/reading/:id/pictures/:n", (request, reply) => {
      const { type, bytes } = reading.picture(request.params.id, check(z.coerce.number().int().min(0).max(99), request.params.n));
      return reply.type(type).header("x-content-type-options", "nosniff").send(bytes);
    });
    scope.put<Id>("/v1/reading/:id/read", (request) => reading.setRead(request.params.id, check(z.strictObject({ read: z.boolean() }), request.body).read));
    scope.put<{ Params: { id: string; mark: string } }>("/v1/reading/:id/marks/:mark", (request) => {
      const { id, mark } = check(Which, request.params);
      return reading.keep(id, mark, check(MarkInput, request.body));
    });
    scope.delete<{ Params: { id: string; mark: string } }>("/v1/reading/:id/marks/:mark", async (request, reply) => {
      await reading.drop(check(Which, request.params).mark);
      return reply.code(204).send();
    });

    scope.get("/v1/jobs", () => jobs.list());
    scope.post("/v1/jobs", (request, reply) => reply.code(201).send(once(service, request, () => jobs.create(request.body))));
    scope.get<Id>("/v1/jobs/:id", (request) => ({ ...jobs.view(request.params.id), runs: runs.list({ job: request.params.id }) }));
    scope.patch<Id>("/v1/jobs/:id", (request) => {
      const { result, change } = jobs.change(request.params.id, check(JobChange, request.body));
      return { ...result, change };
    });
    scope.delete<Id>("/v1/jobs/:id", (request) => jobs.drop(request.params.id));
    // In the owner's own words. The run can change this one job and nothing else, and what it changed is on it with a way back.
    scope.post<Id>("/v1/jobs/:id/tell", (request, reply) => {
      const { text } = check(z.strictObject({ text: z.string().trim().min(1).max(2000) }), request.body);
      const job = jobs.view(request.params.id);
      return reply.code(202).send(once(service, request, () => runs.view(runs.add({ kind: "change", role: job.role, work: "quick", prompt: tellJob(job, text), title: text, aboutJob: job.id }))));
    });

    // Everything that starts by itself, over the next day.
    scope.get("/v1/always", () => {
      const now = core.now(), to = now + 86_400_000;
      const { quiet, paused, rolesOff } = settings(core);
      const widgets = new Set(core.db.all<{ job_id: string }>("SELECT job_id FROM widgets").map((row) => row.job_id));
      const running = new Set(core.db.all<{ job_id: string }>("SELECT job_id FROM runs WHERE job_id IS NOT NULL AND status IN ('queued','running')").map((row) => row.job_id));
      return {
        at: now, to, timeZone: core.config.timeZone, paused, quiet, quietNow: isQuiet(core),
        jobs: jobs.list().map((job) => ({ ...job, widget: widgets.has(job.id), running: running.has(job.id), resting: paused !== null || rolesOff.includes(job.role), times: jobs.times(job, to) })),
      };
    });
    scope.put("/v1/always/paused", (request) => jobs.pause(check(z.strictObject({ paused: z.boolean() }), request.body).paused));
    scope.put("/v1/me/zone", (request, reply) => {
      const { timeZone } = check(Zone, request.body);
      service.setZone(timeZone);
      return reply.code(204).send();
    });

    // Who may use what.
    const { skills, grow, engine } = service;
    scope.get("/v1/access", async () => (await service.connected.view(), access.list()));
    scope.get<Id>("/v1/access/:id", (request) => access.view(request.params.id));
    scope.put<Id>("/v1/access/:id", (request) => access.preset(request.params.id, check(z.strictObject({ preset: z.enum(PRESETS) }), request.body).preset));
    scope.put<{ Params: { id: string; role: string } }>("/v1/access/:id/roles/:role", (request) => access.give(request.params.id, request.params.role, check(z.strictObject({ on: z.boolean() }), request.body).on));
    scope.put<{ Params: { id: string; name: string } }>("/v1/access/:id/parts/:name", (request) => access.set(request.params.id, request.params.name, check(z.strictObject({ set: z.enum(["yes", "ask", "off"]) }), request.body).set));

    scope.get("/v1/skills", () => skills.list());
    scope.post<Id>("/v1/skills/:id/open", (request) => skills.open(request.params.id));
    scope.patch<Id>("/v1/skills/:id", (request) => skills.set(request.params.id, check(z.strictObject({ on: z.boolean() }), request.body).on));
    scope.post<Id>("/v1/skills/:id/run", (request, reply) => reply.code(202).send(once(service, request, () => {
      const run = skills.use(request.params.id);
      return { ...runs.view(run), chat: core.db.get<{ chat_id: string }>("SELECT c.chat_id FROM runs r JOIN conversations c ON c.id=r.conversation_id WHERE r.id=?", run)!.chat_id };
    })));

    // New abilities. A draft can only be tried, and a trial changes nothing.
    const Words = z.strictObject({ text: z.string().trim().min(1).max(4000) });
    scope.get("/v1/abilities", () => grow.list());
    scope.put<Id>("/v1/abilities/:id", (request) => grow.start(check(z.string().regex(/^[\w-]{8,64}$/), request.params.id), check(Words, request.body).text));
    scope.get<Id>("/v1/abilities/:id", (request) => grow.view(request.params.id));
    scope.patch<Id>("/v1/abilities/:id", (request) => grow.touch(request.params.id, check(z.strictObject({ off: z.array(z.string()).max(40) }), request.body).off));
    scope.post<Id>("/v1/abilities/:id/tell", (request, reply) => reply.code(202).send(grow.tell(request.params.id, check(Words, request.body).text)));
    scope.post<Id>("/v1/abilities/:id/try", (request, reply) => reply.code(202).send(grow.try(request.params.id)));
    scope.post<Id>("/v1/abilities/:id/keep", (request) => grow.keep(request.params.id));
    scope.delete<Id>("/v1/abilities/:id", (request) => grow.drop(request.params.id));

    scope.get("/v1/engine", () => engine.view());
    scope.post("/v1/engine/check", async () => (await engine.check(), engine.view()));
    scope.put("/v1/engine/backup", (request) => engine.setBackup(check(z.strictObject({ on: z.boolean() }), request.body).on));
    scope.post<Id>("/v1/jobs/:id/run", (request, reply) => {
      check(z.strictObject({}), request.body);
      return reply.code(202).send(once(service, request, () => runs.view(jobs.runNow(request.params.id))));
    });

    scope.get("/v1/runs", () => runs.list());
    scope.get<Id>("/v1/runs/:id", (request) => ({ ...runs.view(request.params.id), items: approvals.itemsOfRun(request.params.id) }));
    scope.post<Id>("/v1/runs/:id/continue", (request, reply) => reply.code(202).send(runs.view(runs.continue(request.params.id))));
    scope.post<Id>("/v1/runs/:id/stop", (request) => {
      runs.stop(request.params.id);
      return runs.view(request.params.id);
    });

    scope.get<{ Querystring: { show?: string } }>("/v1/approvals", (request) => approvals.list(check(z.enum(["pending", "unknown", "recent"]).default("pending"), request.query.show ?? "pending")));
    scope.get<Id>("/v1/approvals/:id", (request) => approvals.view(request.params.id));
    scope.post<Id>("/v1/approvals/:id/decide", (request) => approvals.decide(request.params.id, check(Decision, request.body)));
    scope.post<Id>("/v1/approvals/:id/edit", (request) =>
      approvals.edit(request.params.id, check(z.strictObject({ digest: z.string(), item: z.string(), args: z.unknown() }), request.body) as any));

    scope.post<Id>("/v1/items/:id/undo", (request) => approvals.undo(request.params.id));
    scope.post<Id>("/v1/items/:id/stop", (request) => approvals.stop(request.params.id));
    scope.post<Id>("/v1/items/:id/settle", (request) => {
      const { answer, proof } = check(z.strictObject({ answer: z.enum(["happened", "didnt", "again"]), proof: z.unknown().optional() }), request.body);
      return approvals.settle(request.params.id, answer, proof);
    });

    scope.get("/v1/levels", () => approvals.levels());
    scope.put<{ Params: { action: string } }>("/v1/levels/:action", (request) => {
      approvals.setLevel(request.params.action, check(z.strictObject({ level: z.enum(LEVELS) }), request.body).level);
      return approvals.levels().find((l) => l.action === request.params.action);
    });
  });
  return api;
}
