// The service's own operations, and nothing else. There is no way through to a Pi process.
import { createHash, timingSafeEqual } from "node:crypto";
import fastify, { type FastifyInstance, type FastifyRequest } from "fastify";
import { z } from "zod";
import { LEVELS } from "./actions/types.ts";
import { Decision } from "./approvals.ts";
import type { Service } from "./service.ts";
import { ServiceError } from "./util.ts";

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
  const api = fastify({ logger: false, bodyLimit: 1_000_000 });
  const { core } = service;

  api.setErrorHandler((error: any, _request, reply) => {
    if (error instanceof ServiceError) return reply.code(error.status).send({ code: error.code, message: error.message, ...error.detail });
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
    scope.post("/run/tool", (request: any) => {
      const { name, args } = check(Call.extend({ name: z.string() }), request.body);
      return service.runs.read(request.runId, name, args);
    });
  });

  // For the owner.
  api.register(async (scope) => {
    scope.addHook("onRequest", async (request) => {
      if (!same(bearer(request), core.config.token)) throw new ServiceError(401, "unauthorized", "Not allowed.");
    });
    const { jobs, runs, approvals } = service;

    scope.get("/v1/status", () => ({
      ok: true, spentToday: runs.spentToday(), dailyCap: core.config.dailyCapUsd, models: core.models.describe(),
      waiting: approvals.list("pending").length, unknown: approvals.list("unknown").length,
    }));

    scope.get("/v1/jobs", () => jobs.list());
    scope.post("/v1/jobs", (request, reply) => reply.code(201).send(once(service, request, () => jobs.create(request.body))));
    scope.get<Id>("/v1/jobs/:id", (request) => ({ ...jobs.view(request.params.id), runs: runs.list({ job: request.params.id }) }));
    scope.patch<Id>("/v1/jobs/:id", (request) => jobs.setEnabled(request.params.id, check(z.strictObject({ enabled: z.boolean() }), request.body).enabled));
    scope.delete<Id>("/v1/jobs/:id", (request, reply) => {
      jobs.remove(request.params.id);
      return reply.code(204).send();
    });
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
