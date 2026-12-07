# Bonton — Product Spec

A product of Anthroverse Ventures. Domain: bonton.app (not yet bought). App ID: `app.bonton`.
Status: Phase 1 (discovery), written from defaults and earlier decisions on 2026-12-08.

## 1. What it is

Bonton (বণ্টন, "sharing out") splits group expenses for people who are offline together, like a trek with no signal for days.
Every phone keeps the full ledger, phones in the group sync with each other over Bluetooth, and an encrypted relay catches everyone up when there's internet.
It's free, open source, and needs no account. Nobody, including us, can read your data.

## 2. Users and roles

**Primary user:** a member of a self-organised trek or road-trip group (Spiti, Ladakh, Kedarkantha, Nepal), 20–40 years old, Android, often in places with no signal, paying in cash and settling up later with UPI.

Secondary (served by the same product, not designed for separately):
- Trek leaders and organisers who handle the whole group's money.
- People leaving Splitwise over its daily cap and ads.
- Privacy and open-source users.

**Roles inside a group:**
| Role | Can do |
|---|---|
| **Leader** (whoever creates the group) | Everything a member can, plus turn on manager mode (the leader's edits win conflicts) and hold the kitty. |
| **Member** (has the app) | Add, edit and delete expenses, settlements and comments. Invite others. |
| **Shadow member** (no app) | Exists only as a name in the group. Becomes a member when they join and claim the name. |

## 3. Core flows

**A. Start a trip**
1. Open the app. There's no sign-up; enter a name once.
2. Tap **New group**, enter a name (e.g. "Hampta Pass"), and add friends by name. They become shadow members if they don't have the app.
3. Optionally turn on manager mode ("Only I manage the bills") and the kitty.

**B. Invite friends**
1. The leader taps **Invite**. One screen shows a QR code with a **Share link** button under it.
2. A friend scans the code or taps the link, picks their name from the list (or adds a new one), and is in the group.

**C. Log an expense (offline)**
1. Tap **+**, type the amount, pick who paid (defaults to you) and tap **Save**. Everyone is split equally by default.
2. Optionally:
   - title and category
   - split exact, by percent or by shares, or among only some people
   - several payers
   - paid from the kitty
   - another currency at a typed-in rate
   - a comment
3. Saved on the phone at once. No network needed.

**D. Sync (no tap needed)**
1. While Bonton is open, it looks for nearby phones in the same group over Bluetooth.
2. When another member's phone has different data, the two swap only the missing changes and stop.
3. When there's internet, changes also go through the encrypted relay, so members who never met catch up.
4. Each group shows its status, e.g. "✓ Up to date with Raj · 2 min ago".

**E. Kitty**
1. The leader turns on the kitty and records who paid in how much.
2. Expenses can be marked "paid from kitty". The app shows the kitty's balance and each person's share of what's left.

**F. Settle up**
1. **Balances** shows who owes whom, using the fewest payments by default.
2. Tap a row and choose **Pay with UPI** (opens a UPI app with the amount filled in) or **Mark as paid in cash**.
3. The payment syncs like any other change.

## 4. MVP vs later

**MVP (v1):**
- Groups, members and shadow members; join by QR code or invite link.
- Expenses: equal, exact, percent and shares split; several payers; split among a subset of people; categories; comments.
- Quick add for cash, kitty, offline multi-currency with a typed-in rate, manager mode.
- Balances, simplified debts, settle-up with UPI or cash.
- Sync over nearby Bluetooth LE and the encrypted Cloudflare relay, while the app is open.
- Settings: name, cloud on/off, custom relay URL, encrypted export and import, delete my data from the relay.
- English. Hindi and Bengali before the public launch.

**Later (v2+):**
- Wi-Fi Direct for large transfers.
- NFC tap to join.
- Background sync.
- iPhone (Kotlin Multiplatform).
- Receipt photos, CSV/PDF export, recurring bills for flatmates.

## 5. Success metrics

Bonton has no analytics, because it's zero-knowledge. Metrics come from a **pilot with 5–10 real trek groups**: a short interview after each trip, plus counts the user can choose to share from an "About this trip" screen. Nothing is sent automatically.

| Metric | Target for the pilot |
|---|---|
| **Activation:** a group created, at least 2 members joined, and a first expense logged on day 1 | ≥ 80% of pilot groups |
| **Core action:** expenses logged per group per trip day | ≥ 5 |
| **Sync works:** phones agree at the end of the trip without anyone re-entering data | 100% of groups |
| **Settle-up:** groups that settle up fully in the app within 7 days of the trip | ≥ 60% |
| **Return:** pilot users who start a second group within 60 days | ≥ 30% |

Trips are occasional, so "day-7 return" is replaced by the second-group measure.

## 6. Out of scope

- Chat (comments on expenses only).
- Maps, GPS, SOS, weather.
- Accounts, email or phone login.
- Relaying through strangers' phones.
- Ads, tracking or analytics SDKs.
- iPhone and web in v1.

## 7. Privacy and safety rules (non-negotiable)

1. **No account and no personal identifiers.** No email, phone number, contacts access or ad ID. A name is whatever the user types, and it stays inside the group.
2. **End-to-end encryption for everything that leaves a phone,** over Bluetooth and through the relay. Keys exist only on members' phones.
3. **The relay is a mailbox, not storage.** It holds ciphertext only and deletes it once every member device has it, or after 30 days. It never logs payload contents, and it keeps IP addresses only as long as rate limiting needs.
4. **No third-party SDKs** that send data: no Firebase, analytics, crash reporters or ads. Crash reports only by the user choosing to share them.
5. **Permissions only when needed, with a reason shown first:** Bluetooth when sync is first used, camera when scanning a QR code. No location permission on Android 12+.
6. **The user controls their data:** cloud can be turned off, the relay is replaceable (self-hosted), and they can export, delete everything locally, and delete their group's data from the relay.
7. **Invite links carry the key after the `#`,** which is never sent to a server. Links show an expiry; rotating the group key revokes old links.
8. **Any change to what's collected, who can see it, or how long it's kept** needs explicit sign-off from the owner and an update to the privacy policy in the same change.

## 8. Tech design (draft — finalised in Phase 6)

```
:core   (pure Kotlin/JVM, no Android; ready for KMP)
  model/      Group, Member, Expense, Settlement, Kitty, Comment
  split/      SplitCalculator, DebtSimplifier        (ported from today's app, with tests)
  crdt/       Op log + field-level LWW merge          (from syncpoc/SyncCore.kt)
  sync/       version-vector session protocol, frame encode/decode
  crypto/     group key, sealing, pairing invite

:app    (Android, Compose + Material 3)
  data/       Room: op log + materialised tables, DAO, repository
  sync/ble/   BLE advertiser + scanner + GATT server/client
  sync/cloud/ WebSocket + HTTP client for the relay
  pair/       QR (CameraX + ZXing; not ML Kit, which is closed source and blocks F-Droid), invite links
  ui/         screens

cloudflare-worker/  Worker + one Durable Object per group (WebSocket hibernation, SQLite storage)
```

### 8.1 Data and conflicts
- Every change is an **op**: `(deviceId, seq, hlc, entityId, fields)`. The op log is append-only; screens read materialised tables rebuilt from it.
- **Merge rule:** for each field, the op with the highest `(leaderPriority, HLC)` wins. Deletes are a field. The result never depends on arrival order. This is proven by a test that replays the ops in every order.
- Amount + splits are one field (a single JSON value), so a bill's total and its shares can never disagree.
- Money is `Long` paise.

### 8.2 Sync protocol (same for BLE and cloud)
1. Each side sends a per-group **summary** (a version vector: highest seq seen per device).
2. Each side replies with only the ops the other lacks.
3. Repeat until both sides have nothing to send.
- Frames are `groupTag + AES-GCM(ciphertext)`. A phone outside the group sees random bytes and ignores them.
- Group members relay each other's ops automatically: if A and C never meet, B carries the changes. Non-members never relay.

### 8.3 Nearby (BLE)
- **Advertise:** a Bonton service UUID plus, per group, a short tag + fingerprint (hash of the version vector).
- **Scan:** connect only when a known group's fingerprint differs from ours. After syncing, disconnect.
- **Transfer:** GATT with a negotiated MTU and chunking. Expense ops are tiny, so BLE throughput is enough.
- Runs while the app is in the foreground only (v1). No Bluetooth system pairing dialog.

### 8.4 Cloud relay (Cloudflare)
- One Durable Object per group, addressed by the group tag (random, unlinkable to people).
- **App open:** WebSocket. New ops are pushed live to connected members.
- **App opening / cold start:** one HTTP request (summary in, missing ops out).
- **Mailbox, not storage:** ops are deleted once every known member device has acked them, or after 30 days.
- Each relay request is authenticated with a key derived from the group key (not the encryption key), so strangers can't fill a group's mailbox.
- **Self-hosting:** README gives a one-command `wrangler deploy`, and the app has a relay URL setting.

### 8.5 Pairing
- **QR (in person):** the inviter's screen shows a QR code holding `groupId + groupKey + leader`. Scanning it is the secure channel, so no code comparison is needed.
- **Invite link (remote):** `https://<domain>/j#<payload>`. The key sits in the URL fragment, which browsers never send to a server. Anyone holding the link can join, so links show an expiry and can be revoked by rotating the group key.
- **On join:** the new member's phone adds a member op ("Raj joined") or links itself to a shadow member with the same name (the user confirms).

### 8.6 Crypto
- **Library:** libsodium via `lazysodium-android`. It works on API 24+ and is the standard choice, instead of hand-rolled JDK crypto.
- **Group key:** 32 random bytes. Keys for encryption, tags and relay auth are derived from it.
- **Signatures:** each device has an Ed25519 key and signs its ops, so a member can't forge the leader's edits in leader mode. Members' public keys are recorded in the group.
- Keys are stored with the Android Keystore wrapping them.

## 9. Testing approach

- **`:core`:** pure JVM, runs in seconds. Every merge or protocol change adds an all-orders or random-gossip test.
- **`:app`:** Robolectric for the Room/repository layer. Compose UI tests for add-expense and settle-up.
- **Real devices (phases 4–5):** a checklist run on 3 phones from different brands (e.g. Pixel/Samsung/Xiaomi) with airplane mode on and Bluetooth on: offline edits, same-field conflict, edit-vs-delete, leader mode, app restart, phone joining late, relay-through-a-member.

## 10. Open-source standards

- **License:** to decide (Apache-2.0, or GPL-3.0 to keep forks open).
- **Repo files:** README with screenshots, CONTRIBUTING, CODE_OF_CONDUCT, SECURITY.md (how to report vulnerabilities), CHANGELOG.
- **CI:** GitHub Actions for tests, lint and APK on every PR. Reproducible builds for F-Droid.
- **No trackers or analytics.** Crash reports only if the user chooses to send them.

## 11. Risks

- **BLE across phone brands:** Xiaomi and Oppo battery savers kill Bluetooth work. Mitigation: foreground only in v1, test early on cheap phones in Phase 4.
- **Lost keys:** if every member loses their phone, the group is gone. Mitigation: any member's phone is a backup, plus encrypted export.
- **Invite links leak:** anyone with the link can join. Mitigation: expiry, rotating the key, and a visible member list.
- **Scope creep:** v2 items stay in v2 until v1 has been used on a real trek.
