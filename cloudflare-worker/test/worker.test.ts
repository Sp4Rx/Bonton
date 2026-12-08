import { test } from "node:test";
import assert from "node:assert/strict";
import { fileURLToPath } from "node:url";
import worker, { hmacSha256Hex, sha256Hex, signRequest, type Env } from "../src/index.ts";
import { createD1 } from "./d1-shim.ts";

const schemaPath = fileURLToPath(new URL("../schema.sql", import.meta.url));
const migrationPath = fileURLToPath(new URL("../migrations/0002_auth_and_rate_limits.sql", import.meta.url));

// Dummy, low-entropy test value — not a real credential.
const GROUP_SECRET = "test-group-secret-not-real";
const GROUP_ID = "grp_test123";

function makeEnv(overrides: Partial<Env> = {}): Env {
  return { DB: createD1(schemaPath) as unknown as D1Database, ...overrides };
}

async function authTokenFor(secret: string) {
  return hmacSha256Hex(secret, "bonton-worker-auth-v1");
}

function op(i: number) {
  return {
    opId: `op_${i}`,
    groupId: GROUP_ID,
    entityType: "EXPENSE",
    entityId: `exp_${i}`,
    opType: "UPSERT",
    payloadJson: "E2EE1:ciphertext",
    hlcPhysicalMs: 1000 + i,
    hlcLogical: 0,
    nodeId: "nd_a",
    hlcKey: `000${i}`,
    authorMemberId: "m1",
  };
}

async function syncRequest(opts: {
  secret?: string;
  includeToken?: boolean;
  ops?: unknown[];
  sinceSeq?: number;
  timestamp?: number;
  signWith?: string | null;
  ip?: string;
}) {
  const secret = opts.secret ?? GROUP_SECRET;
  const token = await authTokenFor(secret);
  const body = JSON.stringify({
    groupId: GROUP_ID,
    deviceNodeId: "nd_a",
    sinceSeq: opts.sinceSeq ?? 0,
    groupSecretHash: await sha256Hex(secret),
    authToken: opts.includeToken === false ? null : token,
    ops: opts.ops ?? [],
  });
  const path = `/v1/groups/${GROUP_ID}/sync`;
  const ts = String(opts.timestamp ?? Date.now());
  const headers: Record<string, string> = { "content-type": "application/json", "cf-connecting-ip": opts.ip ?? "1.2.3.4" };
  if (opts.signWith !== null) {
    headers["x-bonton-timestamp"] = ts;
    headers["x-bonton-signature"] = await signRequest(opts.signWith ?? token, "POST", path, ts, body);
  }
  return new Request(`https://worker.example${path}`, { method: "POST", headers, body });
}

test("health endpoint reports auth version", async () => {
  const res = await worker.fetch(new Request("https://worker.example/v1/health"), makeEnv());
  assert.equal(res.status, 200);
  const json = (await res.json()) as { ok: boolean; authVersion: number };
  assert.equal(json.ok, true);
  assert.equal(json.authVersion, 2);
});

test("first signed sync registers group and stores ops", async () => {
  const env = makeEnv();
  const res = await worker.fetch(await syncRequest({ ops: [op(1), op(2)] }), env);
  assert.equal(res.status, 200);
  const json = (await res.json()) as { latestSeq: number; acceptedOpIds: string[]; remoteOps: unknown[] };
  assert.deepEqual(json.acceptedOpIds, ["op_1", "op_2"]);
  assert.equal(json.latestSeq, 2);
  assert.equal(json.remoteOps.length, 0);
});

test("unsigned registration is rejected", async () => {
  const res = await worker.fetch(await syncRequest({ signWith: null }), makeEnv());
  assert.equal(res.status, 401);
});

test("signature from a different secret is rejected after registration", async () => {
  const env = makeEnv();
  assert.equal((await worker.fetch(await syncRequest({}), env)).status, 200);
  const attacker = await syncRequest({ secret: "f".repeat(64) });
  assert.equal((await worker.fetch(attacker, env)).status, 403);
});

test("tampered body fails signature verification", async () => {
  const env = makeEnv();
  assert.equal((await worker.fetch(await syncRequest({}), env)).status, 200);
  const req = await syncRequest({ includeToken: false, ops: [op(1)] });
  const headers = new Headers(req.headers);
  const tampered = (await req.text()).replace("op_1", "op_evil");
  const res = await worker.fetch(
    new Request(req.url, { method: "POST", headers, body: tampered }),
    env
  );
  assert.equal(res.status, 403);
});

test("stale timestamps are rejected", async () => {
  const res = await worker.fetch(await syncRequest({ timestamp: Date.now() - 10 * 60 * 1000 }), makeEnv());
  assert.equal(res.status, 401);
  const json = (await res.json()) as { code: string };
  assert.equal(json.code, "clock_skew");
});

test("second device pulls ops pushed by first device", async () => {
  const env = makeEnv();
  await worker.fetch(await syncRequest({ ops: [op(1), op(2), op(3)] }), env);
  const res = await worker.fetch(await syncRequest({ includeToken: false, sinceSeq: 1 }), env);
  assert.equal(res.status, 200);
  const json = (await res.json()) as { latestSeq: number; remoteOps: { opId: string }[] };
  assert.deepEqual(json.remoteOps.map((o) => o.opId), ["op_2", "op_3"]);
  assert.equal(json.latestSeq, 3);
});

test("legacy registration without auth token is upgraded by a signed client", async () => {
  const env = makeEnv();
  const db = (env.DB as unknown as { raw: import("node:sqlite").DatabaseSync }).raw;
  db.prepare("INSERT INTO groups_registry (group_id, secret_hash, auth_token, created_at_ms) VALUES (?, ?, NULL, 0)")
    .run(GROUP_ID, await sha256Hex(GROUP_SECRET));

  // Old unsigned client still works on a legacy row by default.
  assert.equal((await worker.fetch(await syncRequest({ signWith: null, includeToken: false }), env)).status, 200);
  // Wrong secret hash is refused.
  assert.equal(
    (await worker.fetch(await syncRequest({ secret: "0".repeat(64), signWith: null, includeToken: false }), env)).status,
    403
  );
  // A new signed client upgrades the row ...
  assert.equal((await worker.fetch(await syncRequest({}), env)).status, 200);
  const row = db.prepare("SELECT auth_token FROM groups_registry WHERE group_id = ?").get(GROUP_ID) as { auth_token: string };
  assert.equal(row.auth_token, await authTokenFor(GROUP_SECRET));
  // ... after which unsigned requests are refused.
  assert.equal((await worker.fetch(await syncRequest({ signWith: null, includeToken: false }), env)).status, 403);
});

test("legacy unsigned clients can be disabled", async () => {
  const env = makeEnv({ ALLOW_LEGACY_UNSIGNED: "false" });
  const db = (env.DB as unknown as { raw: import("node:sqlite").DatabaseSync }).raw;
  db.prepare("INSERT INTO groups_registry (group_id, secret_hash, auth_token, created_at_ms) VALUES (?, ?, NULL, 0)")
    .run(GROUP_ID, await sha256Hex(GROUP_SECRET));
  assert.equal((await worker.fetch(await syncRequest({ signWith: null, includeToken: false }), env)).status, 401);
});

test("per-group rate limit returns 429 with retry-after", async () => {
  const env = makeEnv({ RATE_LIMIT_GROUP_PER_MINUTE: "3" });
  for (let i = 0; i < 3; i++) {
    assert.equal((await worker.fetch(await syncRequest({}), env)).status, 200);
  }
  const res = await worker.fetch(await syncRequest({}), env);
  assert.equal(res.status, 429);
  assert.equal(res.headers.get("retry-after"), "60");
  const json = (await res.json()) as { code: string };
  assert.equal(json.code, "rate_limited");
});

test("per-IP rate limit applies before auth", async () => {
  const env = makeEnv({ RATE_LIMIT_IP_PER_MINUTE: "2" });
  await worker.fetch(await syncRequest({ signWith: null }), env);
  await worker.fetch(await syncRequest({ signWith: null }), env);
  assert.equal((await worker.fetch(await syncRequest({ signWith: null }), env)).status, 429);
  // A different IP is unaffected.
  assert.equal((await worker.fetch(await syncRequest({ ip: "5.6.7.8" }), env)).status, 200);
});

test("oversized batches and malformed bodies are rejected", async () => {
  const env = makeEnv();
  const many = Array.from({ length: 201 }, (_, i) => op(i));
  assert.equal((await worker.fetch(await syncRequest({ ops: many }), env)).status, 400);
  const bad = new Request(`https://worker.example/v1/groups/${GROUP_ID}/sync`, { method: "POST", body: "{not json" });
  assert.equal((await worker.fetch(bad, env)).status, 400);
});

test("v1 -> v2 migration applies cleanly on top of a v1 database", async () => {
  const { DatabaseSync } = await import("node:sqlite");
  const { readFileSync } = await import("node:fs");
  const db = new DatabaseSync(":memory:");
  db.exec(`CREATE TABLE groups_registry (group_id TEXT PRIMARY KEY, secret_hash TEXT NOT NULL, created_at_ms INTEGER NOT NULL);`);
  db.exec(readFileSync(migrationPath, "utf8"));
  const cols = (db.prepare("PRAGMA table_info(groups_registry)").all() as { name: string }[]).map((c) => c.name);
  assert.ok(cols.includes("auth_token"));
});

test("cross-language vector: Kotlin client and Worker agree on signatures", async () => {
  // Public test vector (HMAC of the literal string "secret"), not a credential.
  // Same vector is asserted in app/src/test/.../CloudflareRequestSignerTest.kt
  const token = await authTokenFor("secret");
  const sig = await signRequest(token, "POST", "/v1/groups/g1/sync", "1700000000000", "{}");
  assert.equal(token, "932b79efff3114d9a0233e4950bbdb733c0d89c35de6115986bf8c257c1197c8");
  assert.equal(sig, "7b2fe4e01fb08b35398e5766649b4e2b2cf2f96628486b25ab9cf5c401b50549");
});
