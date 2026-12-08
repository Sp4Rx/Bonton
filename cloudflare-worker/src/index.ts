/**
 * Bonton — Free-Tier Cloudflare Workers + D1 Batched CRDT Delta Sync Backend
 *
 * Endpoints:
 *   GET  /v1/health                  -> Verifies worker & D1 binding health
 *   POST /v1/groups/:groupId/sync    -> Single round-trip batched push + incremental cursor pull
 *
 * Free-tier safeguards:
 *   - Accepts up to 200 ops in one D1 batch() call (1 Worker request instead of 200)
 *   - Queries strictly by indexed (group_id, server_seq > sinceSeq) LIMIT 500
 *   - Returns HTTP 429 cleanly if D1 daily quota is exceeded so Android stays offline-safe
 *
 * Request authentication (v2):
 *   Every phone derives a per-group *auth token* from the group secret:
 *       authToken = hex(HMAC-SHA256(key = groupSecret, msg = "bonton-worker-auth-v1"))
 *   The auth token is distinct from the AES-256-GCM encryption key (which is
 *   SHA-256("onda-e2ee-v1:" + groupSecret)), so the Worker can verify requests
 *   without ever being able to decrypt the ledger.
 *
 *   Each sync request carries:
 *       X-Bonton-Timestamp: <unix ms>
 *       X-Bonton-Signature: hex(HMAC-SHA256(key = authToken,
 *                               msg = "POST\n/v1/groups/<id>/sync\n<timestamp>\n<sha256hex(body)>"))
 *   The very first request for a group also includes `authToken` in the JSON body
 *   so the Worker can register it (trust-on-first-use, same model as before).
 *
 * Rate limiting:
 *   Fixed one-minute windows per group and per client IP, stored in D1
 *   (`rate_limits` table). Limits are configurable with the
 *   RATE_LIMIT_GROUP_PER_MINUTE / RATE_LIMIT_IP_PER_MINUTE vars in wrangler.toml.
 */

export interface Env {
  DB: D1Database;
  RATE_LIMIT_GROUP_PER_MINUTE?: string;
  RATE_LIMIT_IP_PER_MINUTE?: string;
  /** Set to "false" to reject legacy (unsigned) clients entirely. Defaults to allowing them on legacy rows. */
  ALLOW_LEGACY_UNSIGNED?: string;
}

export interface WireLedgerOp {
  opId: string;
  groupId: string;
  entityType: string;
  entityId: string;
  opType: string;
  payloadJson: string;
  hlcPhysicalMs: number;
  hlcLogical: number;
  nodeId: string;
  hlcKey: string;
  authorMemberId: string;
}

export interface SyncRequestBody {
  groupId: string;
  deviceNodeId: string;
  sinceSeq: number;
  groupSecretHash: string;
  /** Only needed on the first sync of a group (registration) or to upgrade a legacy registration. */
  authToken?: string | null;
  ops: WireLedgerOp[];
}

export const MAX_BODY_BYTES = 2 * 1024 * 1024;
export const MAX_CLOCK_SKEW_MS = 5 * 60 * 1000;
export const DEFAULT_GROUP_LIMIT_PER_MINUTE = 30;
export const DEFAULT_IP_LIMIT_PER_MINUTE = 120;
const HEX64 = /^[0-9a-f]{64}$/;

function jsonResponse(payload: unknown, status = 200, extraHeaders: Record<string, string> = {}): Response {
  return new Response(JSON.stringify(payload), {
    status,
    headers: {
      "content-type": "application/json; charset=utf-8",
      "cache-control": "no-store",
      ...extraHeaders,
    },
  });
}

const encoder = new TextEncoder();

function toHex(buffer: ArrayBuffer): string {
  return [...new Uint8Array(buffer)].map((b) => b.toString(16).padStart(2, "0")).join("");
}

export async function sha256Hex(input: string): Promise<string> {
  return toHex(await crypto.subtle.digest("SHA-256", encoder.encode(input)));
}

export async function hmacSha256Hex(key: string, message: string): Promise<string> {
  const cryptoKey = await crypto.subtle.importKey(
    "raw",
    encoder.encode(key),
    { name: "HMAC", hash: "SHA-256" },
    false,
    ["sign"]
  );
  return toHex(await crypto.subtle.sign("HMAC", cryptoKey, encoder.encode(message)));
}

/** Constant-time comparison of two hex strings. */
export function timingSafeEqualHex(a: string, b: string): boolean {
  if (a.length !== b.length) return false;
  let diff = 0;
  for (let i = 0; i < a.length; i++) diff |= a.charCodeAt(i) ^ b.charCodeAt(i);
  return diff === 0;
}

export function canonicalString(method: string, path: string, timestamp: string, bodySha256: string): string {
  return `${method.toUpperCase()}\n${path}\n${timestamp}\n${bodySha256}`;
}

export async function signRequest(
  authToken: string,
  method: string,
  path: string,
  timestamp: string,
  rawBody: string
): Promise<string> {
  return hmacSha256Hex(authToken, canonicalString(method, path, timestamp, await sha256Hex(rawBody)));
}

function parseLimit(raw: string | undefined, fallback: number): number {
  const n = Number(raw);
  return Number.isFinite(n) && n > 0 ? Math.floor(n) : fallback;
}

/**
 * Increments the counter for `bucket` in the current one-minute window and
 * returns whether the request is still within `limit`.
 */
async function consumeRateLimit(env: Env, bucket: string, limit: number, nowMs: number): Promise<boolean> {
  const windowStart = Math.floor(nowMs / 60_000) * 60_000;
  const key = `${bucket}:${windowStart}`;
  const row = await env.DB.prepare(
    `INSERT INTO rate_limits (bucket, window_start_ms, count) VALUES (?, ?, 1)
     ON CONFLICT(bucket) DO UPDATE SET count = count + 1
     RETURNING count`
  )
    .bind(key, windowStart)
    .first<{ count: number }>();
  // Opportunistic cleanup of expired windows (~2% of requests) to keep the table tiny.
  if (Math.random() < 0.02) {
    await env.DB.prepare("DELETE FROM rate_limits WHERE window_start_ms < ?")
      .bind(windowStart - 5 * 60_000)
      .run();
  }
  return Number(row?.count ?? 1) <= limit;
}

function rateLimited(): Response {
  return jsonResponse(
    { error: "Too many sync requests — please wait a minute", code: "rate_limited" },
    429,
    { "retry-after": "60" }
  );
}

export default {
  async fetch(request: Request, env: Env): Promise<Response> {
    const url = new URL(request.url);

    if (request.method === "GET" && url.pathname === "/v1/health") {
      return jsonResponse({
        ok: true,
        service: "bonton-cf-d1-sync",
        d1Bound: Boolean(env.DB),
        authVersion: 2,
        serverTimeMs: Date.now(),
      });
    }

    const match = url.pathname.match(/^\/v1\/groups\/([a-zA-Z0-9_-]{1,80})\/sync$/);
    if (request.method === "POST" && match) {
      return handleGroupSync(match[1], url.pathname, request, env);
    }

    return jsonResponse({ error: "Not found" }, 404);
  },
};

async function handleGroupSync(
  groupId: string,
  path: string,
  request: Request,
  env: Env
): Promise<Response> {
  try {
    const now = Date.now();

    const declaredLength = Number(request.headers.get("content-length") ?? "0");
    if (declaredLength > MAX_BODY_BYTES) {
      return jsonResponse({ error: "Payload too large" }, 413);
    }

    const ip = request.headers.get("cf-connecting-ip") ?? "unknown";
    const ipLimit = parseLimit(env.RATE_LIMIT_IP_PER_MINUTE, DEFAULT_IP_LIMIT_PER_MINUTE);
    if (!(await consumeRateLimit(env, `ip:${ip}`, ipLimit, now))) {
      return rateLimited();
    }

    const rawBody = await request.text();
    if (rawBody.length > MAX_BODY_BYTES) {
      return jsonResponse({ error: "Payload too large" }, 413);
    }

    let body: SyncRequestBody;
    try {
      body = JSON.parse(rawBody) as SyncRequestBody;
    } catch {
      return jsonResponse({ error: "Malformed sync payload" }, 400);
    }
    if (!body || body.groupId !== groupId || typeof body.groupSecretHash !== "string" || !body.groupSecretHash) {
      return jsonResponse({ error: "Malformed sync payload" }, 400);
    }
    if (!Array.isArray(body.ops) || body.ops.length > 200) {
      return jsonResponse({ error: "Batch size must be <= 200 ops" }, 400);
    }

    // ---- Authentication ----
    const timestamp = request.headers.get("x-bonton-timestamp") ?? "";
    const signature = (request.headers.get("x-bonton-signature") ?? "").toLowerCase();
    const hasSignature = timestamp !== "" && signature !== "";

    if (hasSignature) {
      const ts = Number(timestamp);
      if (!Number.isFinite(ts) || Math.abs(now - ts) > MAX_CLOCK_SKEW_MS) {
        return jsonResponse(
          { error: "Request timestamp outside allowed window — check the phone's date & time", code: "clock_skew" },
          401
        );
      }
    }

    const bodySha = await sha256Hex(rawBody);
    const canonical = canonicalString("POST", path, timestamp, bodySha);
    const signedWith = async (token: string) =>
      hasSignature && timingSafeEqualHex(await hmacSha256Hex(token, canonical), signature);

    const offeredToken = typeof body.authToken === "string" ? body.authToken.toLowerCase() : "";
    const offeredTokenValid = HEX64.test(offeredToken);

    const existingGroup = await env.DB.prepare(
      "SELECT secret_hash, auth_token FROM groups_registry WHERE group_id = ?"
    )
      .bind(groupId)
      .first<{ secret_hash: string; auth_token: string | null }>();

    if (!existingGroup) {
      // First sync of this group: register its auth token (trust on first use).
      if (!offeredTokenValid || !(await signedWith(offeredToken))) {
        return jsonResponse({ error: "Signed registration required", code: "auth_required" }, 401);
      }
      await env.DB.prepare(
        "INSERT INTO groups_registry (group_id, secret_hash, auth_token, created_at_ms) VALUES (?, ?, ?, ?)"
      )
        .bind(groupId, body.groupSecretHash, offeredToken, now)
        .run();
    } else if (existingGroup.auth_token) {
      if (!(await signedWith(existingGroup.auth_token))) {
        return jsonResponse({ error: "Invalid group sync credential", code: "bad_signature" }, 403);
      }
    } else {
      // Legacy registration (created before signed requests existed).
      if (!timingSafeEqualHex(existingGroup.secret_hash, body.groupSecretHash)) {
        return jsonResponse({ error: "Invalid group sync credential" }, 403);
      }
      if (offeredTokenValid && (await signedWith(offeredToken))) {
        await env.DB.prepare("UPDATE groups_registry SET auth_token = ? WHERE group_id = ?")
          .bind(offeredToken, groupId)
          .run();
      } else if (env.ALLOW_LEGACY_UNSIGNED === "false") {
        return jsonResponse({ error: "Please update Bonton to keep using backup", code: "auth_required" }, 401);
      }
    }

    const groupLimit = parseLimit(env.RATE_LIMIT_GROUP_PER_MINUTE, DEFAULT_GROUP_LIMIT_PER_MINUTE);
    if (!(await consumeRateLimit(env, `group:${groupId}`, groupLimit, now))) {
      return rateLimited();
    }

    // ---- Push ----
    let rowsWritten = 0;
    const acceptedOpIds: string[] = [];

    if (body.ops.length > 0) {
      const insertStmt = env.DB.prepare(
        `INSERT OR IGNORE INTO ledger_ops
          (op_id, group_id, entity_type, entity_id, op_type, payload_json,
           hlc_physical_ms, hlc_logical, node_id, hlc_key, author_member_id, received_at_ms)
         VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`
      );

      const batchStatements = body.ops.map((op) =>
        insertStmt.bind(
          String(op.opId),
          groupId,
          String(op.entityType),
          String(op.entityId),
          String(op.opType),
          String(op.payloadJson),
          Number(op.hlcPhysicalMs) || 0,
          Number(op.hlcLogical) || 0,
          String(op.nodeId),
          String(op.hlcKey),
          String(op.authorMemberId),
          now
        )
      );

      const results = await env.DB.batch(batchStatements);
      for (let i = 0; i < results.length; i++) {
        rowsWritten += results[i].meta?.rows_written ?? 0;
        acceptedOpIds.push(body.ops[i].opId);
      }
    }

    // ---- Pull ----
    const sinceSeq = Number.isFinite(body.sinceSeq) ? Math.max(0, body.sinceSeq) : 0;
    const pullResult = await env.DB.prepare(
      `SELECT server_seq, op_id, group_id, entity_type, entity_id, op_type, payload_json,
              hlc_physical_ms, hlc_logical, node_id, hlc_key, author_member_id
         FROM ledger_ops
        WHERE group_id = ? AND server_seq > ?
        ORDER BY server_seq ASC
        LIMIT 500`
    )
      .bind(groupId, sinceSeq)
      .all<Record<string, unknown>>();

    const rows = pullResult.results ?? [];
    let latestSeq = sinceSeq;
    const remoteOps: WireLedgerOp[] = [];
    const accepted = new Set(acceptedOpIds);

    for (const row of rows) {
      const seq = Number(row.server_seq ?? 0);
      if (seq > latestSeq) latestSeq = seq;
      // Skip echoing ops that came from the exact same device in this request
      const opId = String(row.op_id);
      if (accepted.has(opId)) continue;
      remoteOps.push({
        opId,
        groupId: String(row.group_id),
        entityType: String(row.entity_type),
        entityId: String(row.entity_id),
        opType: String(row.op_type),
        payloadJson: String(row.payload_json),
        hlcPhysicalMs: Number(row.hlc_physical_ms),
        hlcLogical: Number(row.hlc_logical),
        nodeId: String(row.node_id),
        hlcKey: String(row.hlc_key),
        authorMemberId: String(row.author_member_id),
      });
    }

    return jsonResponse({
      groupId,
      latestSeq,
      acceptedOpIds,
      remoteOps,
      quotaMeta: {
        rowsRead: pullResult.meta?.rows_read ?? rows.length,
        rowsWritten,
        batchSize: body.ops.length,
      },
    });
  } catch (err) {
    const message = err instanceof Error ? err.message : String(err);
    if (message.toLowerCase().includes("quota") || message.toLowerCase().includes("limit")) {
      return jsonResponse({ error: "Cloudflare free-tier daily quota reached", code: "quota" }, 429);
    }
    return jsonResponse({ error: "Internal error" }, 500);
  }
}
