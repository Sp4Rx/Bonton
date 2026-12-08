# Bonton — Product & Engineering Plan

**Bonton** (*বণ্টন*) is an open-source, India-first, offline-first Android expense-splitting application (Splitwise alternative) built with Kotlin, Jetpack Compose, Material 3, Room SQLite, Hybrid Logical Clock (HLC) CRDT conflict resolution, AES-256-GCM end-to-end encryption, multi-transport nearby P2P sync, and optional self-hosted Cloudflare Workers + D1 Free Tier backup.

---

## 1. What Has Been Achieved

### A. Core Expense Splitting & Solo-Manager ("Trip Leader") Mode
- **Exact Minor-Unit Split Engine (`SplitCalculator`)**: Supports Equal, Exact amount, Percentage, and Shares splits with deterministic remainder distribution so splits always sum to the exact paise/cent.
- **Multi-Payer Support**: Handles both single payer and multiple payers per bill.
- **Debt Simplification (`DebtSimplifier`)**: Computes per-member net balances, direct pairwise debts, and minimum-cash-flow simplified transfers (toggleable as *"Fewest payments"*).
- **UPI-First Settlements**: Records payments with **UPI (GPay / PhonePe)** as the primary method alongside Cash and Bank Transfer, plus shareable plain-text settle-up summaries.
- **One-Person Group Management (Trip Leader Mode)**:
  - A single person can manage all group bills and add friends who do not have the app installed (*shadow members*).
  - When a shadow member later installs Bonton and joins with the same name, their phone automatically links to their existing member record.
  - When *"Only one person manages bills"* is enabled, the Group Leader's edits automatically take priority during offline sync merges.

### B. Custom Offline Database & CRDT Conflict Resolution
- **Local-First Room SQLite Database**: Complete schema for groups, members, expenses, payers, shares, settlements, append-only `ledger_ops`, `conflict_audit_log`, and `sync_peer_state`.
- **Hybrid Logical Clock (`HybridLogicalClock`)**: Handles offline phone clock drift monotonically without requiring an internet time server.
- **Deterministic CRDT Merge Engine (`CrdtMergeEngine`)**:
  - Idempotent, field-level Last-Write-Wins merging across devices.
  - Automatically logs overlapping offline edits into an **Edit History** (*"Overlapping offline edits"*) where users can inspect what was kept or restore the previous edit in one tap.

### C. No-Network Nearby Sync & Onboarding Auto-Join
- **Multi-Transport P2P Fallback Ladder (`MultiTransportMeshManager`)**:
  1. **Fast Nearby** — Runs Wi-Fi Direct (`WifiP2pManager` + TCP socket) and Local Hotspot / LAN discovery (`NsdManager` mDNS) simultaneously behind a simple 2-button UX (*"Share Group Nearby"* / *"Find Nearby Friend"*).
  2. **Bluetooth Fallback** — Bluetooth Classic RFCOMM (`BluetoothServerSocket` / `BluetoothSocket`) inside a collapsible *"Need another way?"* section.
  3. **Encrypted Share Code & File (`.bonton`)** — Zero-radio fallback for copying, sending via WhatsApp/SMS, or saving/opening a file.
- **Onboarding Nearby Group Scan**:
  - Brand-new users automatically run a zero-permission local hotspot/Wi-Fi passive scan during onboarding.
  - Users can also tap **"Find Nearby"** to scan Wi-Fi Direct peers or **"Use Code"** to paste a friend's share code and jump directly into the already-created group in one step.
- **Google Play Compliant Permissions**: Uses `NEARBY_WIFI_DEVICES` and `BLUETOOTH_SCAN` with `neverForLocation`, caps `ACCESS_FINE_LOCATION` to Android 12 and below (`maxSdkVersion="32"`), and requests no broad storage permissions.

### D. End-to-End Encryption (AES-256-GCM)
- **Zero-Knowledge Encryption (`EndToEndCrypto`)**:
  - Derives a 256-bit AES key via SHA-256 from each group's shared secret.
  - Encrypts every payload with a fresh 96-bit random IV and 128-bit GCM authentication tag (`E2EE1:` wire format).
  - Applied to both **Cloudflare D1 online backup** (server stores only opaque ciphertext) and **P2P transport framing** (`MeshWireFraming`) as well as compact `BONTON:` share codes.

### E. Optional Cloudflare Workers + D1 Free Tier Backend (No Firebase/Firestore)
- **Client Sync Engine (`CloudflareSyncManager` & `CloudflareSyncApi`)**:
  - Batched push/pull sync (`POST /v1/groups/:groupId/sync`, `GET /v1/health`) designed to stay well inside Cloudflare's Free Tier daily request and D1 row limits.
  - Graceful HTTP 429 / quota-pause handling that keeps the app working 100% offline.
- **Self-Hosted Worker Blueprint (`/cloudflare-worker/`)**: Includes `schema.sql`, `wrangler.toml`, `src/index.ts`, and `README.md` for one-command deployment (`wrangler deploy`).

### F. India-First Fixed Currency & Layman UX/UI Overhaul
- **India-First Fixed INR (`CurrencyFormatter`)**:
  - Defaults to `₹ (INR)` with authentic Indian Lakh/Crore comma grouping (e.g., `₹1,25,000`, `₹1,250.50`) and hides `.00` on whole rupees.
  - Currency is fixed at onboarding and group creation to avoid exchange-rate confusion; currency symbol can only be changed inside **Group Settings** as a **display-only symbolic change** that everyone in the group follows.
- **Warm Modern Indian Consumer Fintech Visual Identity**:
  - Custom adaptive terracotta launcher icon (`#C94B25`) generated across all Android mipmap densities (`mdpi` through `xxxhdpi`).
  - Editorial road-trip/chai onboarding illustration and settled-up artwork.
  - Bundled local Google Fonts (`Outfit` + `DM Sans`) on a warm cream (`#FAF6F0`), ivory, terracotta (`#C94B25`), monsoon teal (`#0E7C66`), and marigold (`#B87009`) palette with full Warm Espresso Dark Mode support.
  - Stripped technical jargon (`CRDT`, `HLC`, `RFCOMM`, `NSD`, `D1`, `Node ID`, `tombstone`) from everyday UI surfaces in favor of clear layman navigation (**Groups**, **Nearby**, **Backup**, **Profile**).

### G. Build & Automated Verification
- Debug APK compiles cleanly via Gradle (`compile_applet`).
- Core JVM unit tests (`OndaCoreEngineTest`) pass, verifying:
  - Exact equal, percentage, and share splits
  - Debt simplification and settlement clearing
  - Hybrid Logical Clock monotonicity under offline clock drift
  - AES-256-GCM encryption/decryption round-trip, unique random IVs, wrong-key rejection, and ciphertext tamper rejection
  - Indian Lakh/Crore INR and symbolic currency formatting

---

## 2. What Is Pending

_Legend: [x] done · [~] partly done · [ ] not started._

### A. User Deployment & Physical Device Validation
- [ ] **Deploy Cloudflare Worker + D1**: Run `wrangler d1 create bonton-ledger`, apply `cloudflare-worker/schema.sql`, deploy `cloudflare-worker/`, and paste the live `https://bonton-sync.<subdomain>.workers.dev` URL into the **Backup** tab if optional cloud backup is desired.
- [ ] **Real Multi-Device Radio Testing**: Validate Wi-Fi Direct group owner negotiation, Bluetooth Classic RFCOMM pairing/acceptance, and Local Hotspot NSD discovery across 2–3 physical Android phones (OEMs like Samsung, Xiaomi/Redmi, OnePlus, and Pixel handle Wi-Fi Direct power-saving differently; emulators cannot test real P2P radios).
- [ ] **Onboarding Nearby Auto-Join Field Test**: Verify joining a hosted group from a second fresh device during onboarding both on the same mobile hotspot and over Wi-Fi Direct.

### B. Security Hardening (Recommended Before Public Play Store Release)
- [ ] **Per-Group Asymmetric / Diffie-Hellman Handshake for Onboarding**: Currently, nearby discovery uses a transport link key plus group secret inside the invite envelope; adding an interactive 4-digit SAS verification code (or QR scan of the group key) during onboarding will protect against rogue nearby hosts on public Wi-Fi.
- [ ] **Android Keystore Backing for Local Secrets**: Encrypt the local Room database or wrap stored `syncSecret` fields using Android Keystore (`MasterKey`) for at-rest protection on rooted devices.
- [x] **Cloudflare Worker Authentication & Rate Limiting**: HMAC-signed requests using a derived per-group auth token (distinct from the E2EE key), 5-minute timestamp window, per-group and per-IP rate limits in D1, payload caps, and a v1→v2 D1 migration. Client signs with `CloudflareRequestSigner`; both sides share a cross-language test vector.

### C. High-Value Feature Roadmap (v2 Enhancements)
- [~] **QR Code Scan & Display**: *Display done* — the `BONTON:` share code is rendered as a QR (zxing) when it fits (≤2.9 KB). *Pending:* in-app scanning via CameraX + ML Kit (today friends scan with their camera app and paste into "Use Code").
- [x] **Direct UPI Payment Intent (`upi://pay`)**: Members save a UPI ID in Profile (synced to their groups via a new optional member field + Room v2 migration); payers see *Pay via UPI* in *"Who pays whom"*, then *Mark Paid* opens on return.
- [x] **Automatic Background Backup (`WorkManager`)**: Periodic (~6 h) batched backup when online and battery isn't low, with a toggle in the Backup tab.
- [x] **Bill Editing Permissions Enforcement**: Non-leader phones can't add/edit/delete bills (UI hidden + repository guard) when *"Only one person manages bills"* is on; only the leader can turn it off.
- [~] **Recurring Flatmate Bills & Group Analytics**: *Done:* "Where the money went" category breakdown card. *Pending:* monthly rent/maid/Wi-Fi recurring templates.
- [~] **Receipt Photo Compression & CSV/PDF Export**: *Done:* CSV export of bills + payments (spreadsheet-safe, formula-injection-proof) via the share sheet. *Pending:* receipt photos, PDF export.

### D. Expanded Testing & Open-Source Packaging
- [~] **Multi-Device CRDT Merge & Robolectric UI Tests**: *Done:* Robolectric + in-memory Room tests for idempotency, concurrent edits converging in any order (fixed an order-dependent merge bug), leader override, tombstones, shadow-member linking, UPI field compatibility, Room migration, WorkManager scheduling. *Pending:* Compose UI journey tests.
- [~] **Open-Source Repo Polish**: *Done:* MIT `LICENSE`, `README.md`, `CONTRIBUTING.md`, GitHub Actions CI (unit tests, debug APK artifact, Worker tests). *Pending:* screenshots in README.
