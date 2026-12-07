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
 */

export interface Env {
  DB: D1Database;
}

interface WireLedgerOp {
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

interface SyncRequestBody {
  groupId: string;
  deviceNodeId: string;
  sinceSeq: number;
  groupSecretHash: string;
  ops: WireLedgerOp[];
}

function jsonResponse(payload: unknown, status = 200): Response {
  return new Response(JSON.stringify(payload), {
    status,
    headers: {
      "content-type": "application/json; charset=utf-8",
      "cache-control": "no-store",
    },
  });
}

export default {
  async fetch(request: Request, env: Env): Promise<Response> {
    const url = new URL(request.url);

    if (request.method === "GET" && url.pathname === "/v1/health") {
      return jsonResponse({
        ok: true,
        service: "bonton-cf-d1-sync",
        d1Bound: Boolean(env.DB),
        serverTimeMs: Date.now(),
      });
    }

    const match = url.pathname.match(/^\/v1\/groups\/([a-zA-Z0-9_-]+)\/sync$/);
    if (request.method === "POST" && match) {
      return handleGroupSync(match[1], request, env);
    }

    return jsonResponse({ error: "Not found" }, 404);
  },
};

async function handleGroupSync(
  groupId: string,
  request: Request,
  env: Env
): Promise<Response> {
  try {
    const body = (await request.json()) as SyncRequestBody;
    if (!body || body.groupId !== groupId || !body.groupSecretHash) {
      return jsonResponse({ error: "Malformed sync payload" }, 400);
    }
    if (!Array.isArray(body.ops) || body.ops.length > 200) {
      return jsonResponse({ error: "Batch size must be <= 200 ops" }, 400);
    }

    // Register group secret hash on first sync; enforce exact match on all future requests
    const existingGroup = await env.DB.prepare(
      "SELECT secret_hash FROM groups_registry WHERE group_id = ?"
    )
      .bind(groupId)
      .first<{ secret_hash: string }>();

    if (!existingGroup) {
      await env.DB.prepare(
        "INSERT INTO groups_registry (group_id, secret_hash, created_at_ms) VALUES (?, ?, ?)"
      )
        .bind(groupId, body.groupSecretHash, Date.now())
        .run();
    } else if (existingGroup.secret_hash !== body.groupSecretHash) {
      return jsonResponse({ error: "Invalid group sync credential" }, 403);
    }

    let rowsWritten = 0;
    const acceptedOpIds: string[] = [];

    if (body.ops.length > 0) {
      const now = Date.now();
      const insertStmt = env.DB.prepare(
        `INSERT OR IGNORE INTO ledger_ops
          (op_id, group_id, entity_type, entity_id, op_type, payload_json,
           hlc_physical_ms, hlc_logical, node_id, hlc_key, author_member_id, received_at_ms)
         VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`
      );

      const batchStatements = body.ops.map((op) =>
        insertStmt.bind(
          op.opId,
          groupId,
          op.entityType,
          op.entityId,
          op.opType,
          op.payloadJson,
          op.hlcPhysicalMs,
          op.hlcLogical,
          op.nodeId,
          op.hlcKey,
          op.authorMemberId,
          now
        )
      );

      const results = await env.DB.batch(batchStatements);
      for (let i = 0; i < results.length; i++) {
        rowsWritten += results[i].meta?.rows_written ?? 0;
        acceptedOpIds.push(body.ops[i].opId);
      }
    }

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

    for (const row of rows) {
      const seq = Number(row.server_seq ?? 0);
      if (seq > latestSeq) latestSeq = seq;
      // Skip echoing ops that came from the exact same device in this request
      const opId = String(row.op_id);
      if (acceptedOpIds.includes(opId)) continue;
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
      return jsonResponse({ error: "Cloudflare free-tier daily quota reached" }, 429);
    }
    return jsonResponse({ error: message }, 500);
  }
}
