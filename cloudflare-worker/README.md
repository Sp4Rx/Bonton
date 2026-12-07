# Bonton Cloudflare Workers + D1 Free-Tier Sync Backend

This lightweight TypeScript Worker lets you self-host optional end-to-end encrypted cloud backup and cross-device sync for **Bonton** entirely within Cloudflare's Free Tier (100,000 Worker requests/day, 5M D1 rows read/day, 100,000 D1 rows written/day, 5 GB storage).

## 3-Step Deploy

```bash
cd cloudflare-worker
wrangler d1 create bonton-ledger
# Copy the returned database_id into wrangler.toml
wrangler d1 execute bonton-ledger --remote --file=schema.sql
wrangler deploy
```

Paste your deployed `https://bonton-sync.<subdomain>.workers.dev` URL into **Bonton -> Backup -> Connect free Cloudflare backup** and tap **Test Link**.
