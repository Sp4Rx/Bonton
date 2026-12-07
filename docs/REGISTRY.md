# Bonton — Registry

Every reusable part of the codebase. **Read this before creating anything; extend an entry (new parameter or variant) instead of duplicating it.**
Status: `planned` · `built` · `deprecated`. Update a row in the same change that builds or changes it.

The fresh project hasn't been scaffolded yet (PLAN Phase 6), so everything is `planned`. "Source to port" points at today's code to carry over.

## `:core` (pure Kotlin)
| Name | Status | Purpose | Source to port |
|---|---|---|---|
| `SplitCalculator` | planned | Equal / exact / percent / shares split in paise, deterministic remainder | `app/.../domain/engine/SplitCalculator.kt` + tests in `OndaCoreEngineTest` |
| `DebtSimplifier` | planned | Net balances, pairwise debts, fewest-payments transfers | `app/.../domain/engine/DebtSimplifier.kt` + tests |
| `CurrencyFormatter` | planned | ₹ with lakh/crore grouping; other currency symbols | `app/.../domain/model/CurrencyFormatter.kt` |
| `Hlc` / `Clock` | planned | Hybrid logical clock | `app/.../syncpoc/SyncCore.kt` |
| `Op`, `Group` (op log + field-LWW merge) | planned | Order-independent merge; leader priority | `syncpoc/SyncCore.kt` |
| `Replica` / sync session | planned | Version-vector exchange: summary, then missing ops | `syncpoc/SyncCore.kt` |
| `Frame`, `Wire` | planned | Group tag + ciphertext framing; binary encoding | `syncpoc/SyncCore.kt` |
| `GroupCrypto` | planned | libsodium: key derivation, seal/open, Ed25519 signing | new (replaces JDK crypto in SyncCore) |
| `Invite` | planned | QR / link payload encode, decode and validate | new |

## `:app` (Android)
| Name | Status | Purpose |
|---|---|---|
| `BontonDatabase` + DAOs | planned | Room: op log + materialised tables |
| `LedgerRepository` | planned | Writes ops, reads materialised state as Flows |
| `BleSyncService` | planned | Advertise/scan group fingerprints, GATT session, foreground only |
| `RelayClient` | planned | WebSocket + HTTP to the relay, same protocol |
| `QrScanner`, `QrCode` | planned | CameraX + ZXing scan; QR render |
| `UpiIntent` | planned | Build a `upi://pay` intent with the amount filled in |
| Theme tokens | planned | Colour, type, spacing, radius, elevation, motion (Phase 5) |
| Atom components | planned | Button, TextField, Chip, Toggle, Avatar, AmountText, Sheet, Skeleton… (Phase 5) |
| Component gallery | planned | Debug-only screen listing every component and its states |

## `assets/brand/logo/`
| Name | Status | Purpose |
|---|---|---|
| `build_logo.py` | built | Builds the whole logo kit from geometry: wordmark in regular and small cuts (colour, black, white), tagline lockups, app tile and square, social card into `master/`; Android adaptive + themed icon into `android/` |
| `render_png.js` | built | Renders `png/` exports from `master/` with Playwright Chromium |
| `android/` icon resources | built | Adaptive icon, monochrome icon, background colour; copy into `app/src/main/res/` in Phase 6 |

## `cloudflare-worker/`
| Name | Status | Purpose |
|---|---|---|
| `GroupMailbox` Durable Object | planned | Per-group ciphertext mailbox, WebSocket hibernation, expiry |
| `POST /v1/g/:tag/sync` | planned | HTTP form of the sync session |
| `GET /v1/g/:tag/ws` | planned | WebSocket form of the sync session |
| `GET /v1/health` | built (old) | Health check; carried over |

## Deprecated (to delete in Phase 6)
| Name | Why |
|---|---|
| `CrdtMergeEngine`, `CrdtPayloads`, `EndToEndCrypto` | Order-dependent merge; fake link encryption (see CLAUDE.md history) |
| `MultiTransportMeshManager`, `MeshProtocol` | Sends the group key in the clear; replaced by `BleSyncService` |
| `CloudflareSyncManager`, `CloudflareSyncApi` | Replaced by `RelayClient` |
| `SyncLab`, `SyncLabActivity` | Test harness the owner asked to remove |
