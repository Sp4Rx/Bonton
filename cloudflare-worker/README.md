# Bonton Cloudflare Workers + D1 Free-Tier Sync Backend

This lightweight TypeScript Worker lets you self-host optional end-to-end encrypted cloud backup and cross-device sync for **Bonton** entirely within Cloudflare's Free Tier (100,000 Worker requests/day, 5M D1 rows read/day, 100,000 D1 rows written/day, 5 GB storage).

The Worker only ever stores AES-256-GCM ciphertext — it cannot read anyone's bills.

## 3-Step Deploy

```bash
cd cloudflare-worker
npm ci
npx wrangler login
npx wrangler d1 create bonton-ledger
# Copy the returned database_id into wrangler.toml
npx wrangler d1 execute bonton-ledger --remote --file=schema.sql
npx wrangler deploy
```

Paste your deployed `https://bonton-sync.<subdomain>.workers.dev` URL into **Bonton → Backup → Connect free Cloudflare backup** and tap **Test Link**.

### Upgrading an existing (v1) deployment

If you deployed the Worker before signed requests existed, apply the migration once, then redeploy:

```bash
npx wrangler d1 execute bonton-ledger --remote --file=migrations/0002_auth_and_rate_limits.sql
npx wrangler deploy
```

Existing groups keep working: the first sync from an updated app upgrades each group to signed requests automatically. Once every phone runs the new app, set `ALLOW_LEGACY_UNSIGNED = "false"` in `wrangler.toml` and redeploy.

## Security model

- **Signed requests.** Each phone derives a per-group *auth token* `HMAC-SHA256(groupSecret, "bonton-worker-auth-v1")`. It is independent of the encryption key, so the Worker can verify requests but never decrypt data. Every sync carries `X-Bonton-Timestamp` and `X-Bonton-Signature = HMAC-SHA256(authToken, "POST\n<path>\n<timestamp>\n<sha256(body)>")`. Requests more than 5 minutes off the server clock are rejected.
- **Trust on first use.** The first sync of a group registers its auth token; after that only phones that know the group secret can read or write that group.
- **Rate limiting.** Fixed one-minute windows per group (`RATE_LIMIT_GROUP_PER_MINUTE`, default 30) and per client IP (`RATE_LIMIT_IP_PER_MINUTE`, default 120). Over-limit requests get HTTP 429 with `Retry-After: 60`.
- Payloads over 2 MB or batches over 200 ops are rejected.

## Endpoints

| Method | Path | Purpose |
| --- | --- | --- |
| `GET` | `/v1/health` | Health check (`d1Bound`, `authVersion`) |
| `POST` | `/v1/groups/:groupId/sync` | Batched push + incremental pull (`sinceSeq` cursor) |

## Tests

```bash
npm ci && npm test   # typecheck + node:test suite against an in-memory SQLite D1 shim
```
