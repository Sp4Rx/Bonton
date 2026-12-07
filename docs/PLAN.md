# Bonton — Plan

Legend: `[x]` done · `[ ]` todo · `[~]` in progress · **(you)** needs the owner (money, accounts, real devices, sign-off).
Product spec: [SPEC.md](SPEC.md). Reusable parts: [REGISTRY.md](REGISTRY.md).
Rule: tick a box and add a one-line note of what was really built **in the same change** as the work.

**Gates**
- No UI code until Phase 4 (brand) and Phase 5 (design system) are done. Non-UI work (core engine) may start after Phase 6.
- No Phase 8.4+ (sync) until 8.1 core tests pass.

---

## Phase 1 — Discovery
- [x] `docs/SPEC.md` sections 1–7 (2026-12-08, from defaults and earlier discussion). Tech design, testing, OSS standards and risks drafted as SPEC §8–11.

## Phase 2 — Living plan
- [x] `docs/PLAN.md`, `docs/REGISTRY.md`, `CLAUDE.md` (2026-12-08). Old root `plan.md` removed; its content lives in SPEC §8–11 and here.

## Phase 3 — Name and voice
- [x] Checked "Bonton" in English, Hindi and Bengali, plus a quick US trademark flag (low–medium risk; India and EU not searched). See BRAND.md (2026-12-08).
- [x] `docs/BRAND.md` voice (warm · plain · trustworthy) and `docs/TAGLINES.md`. Main tagline: "Split expenses. No network needed." Join/QR: "Your group's hisaab, on every phone." Landing: "No network in the mountains. Your hisaab still adds up." All three in Hindi and Bengali (2026-12-08).
- [ ] **(you)** Buy `bonton.app` once it drops (RDAP 2026-12-08: expired 2026-10-15, in redemption/pending delete, expected around late Dec 2026 to early Jan 2027). Fallbacks that looked unregistered: `getbonton.app`, `usebonton.app`, `bontonapp.com`.
- [ ] **(you)** Trademark search in India, the US and the EU, Class 9 and 42, before launch.

## Phase 4 — Visual identity and logo
- [x] flow-mcp reviewed (server listens on 127.0.0.1 only; talks only to flow.google.com, plus Google/HuggingFace for optional voice and caption features), installed at `C:\Users\heysu\flow-mcp` (commit 1a3460b), and registered as the `flow` MCP server for this project (2026-12-08).
- [ ] **(you)** Sign in to Google Flow once: run `npm run login` in `C:\Users\heysu\flow-mcp`.
- [x] Palette "Night trek", dark only (near-black, lime action, coral owe, violet/periwinkle accents), all text pairs ≥ 4.5:1 (BRAND.md, 2026-12-08). Replaced "Himalayan trail" at owner's request.
- [x] Type: Baloo 2 / Baloo Da 2 for display, system sans for UI, with Indic line heights (BRAND.md).
- [x] Logo concepts in `assets/brand/logo/concepts/`: round 1 (A fair share, B shared peak, C split B) was rejected; round 2 (D common ground, E prayer-flag shares, F ridge split) was rejected; round 3 is G wordmark with coin o's (preview only, not yet an SVG file), H cutting chai, I Bengali ব lettermark (draft), and all of round 3 was rejected. Round 4 was made in Google Flow (`assets/brand/logo/flow-round4/`); owner chose 1-TR mark + 3-BL wordmark. Round 5 mixed them (`flow-round5/`) and was rejected. Round 6 (`flow-round6/`): owner chose the split-o wordmark with violet dot. Built as SVG (`master/`, via `build_logo.py`). Owner: the full wordmark is the logo, app icon included (no separate symbol).
- [x] Logo kit (2026-12-08): regular + small cut (wider o gap, bigger dot) in colour/black/white, tagline lockups, app tile, Play Store 512, social card, Android adaptive + themed icon XML, PNG exports, `assets/brand/logo/README.md`. Baloo 2 font + OFL stored in `assets/brand/fonts/`.
- [ ] **(you)** Decide the small-size icon: at 48 dp launcher size the one-line wordmark is ~7 dp tall and favicons are unreadable. Options: keep it; stack it as "bon / ton" (same wordmark, about twice as big); or a lettermark used only below 48 px.
- [ ] Illustration style plus `docs/IMAGE_PROMPTS.md`; one test set **(you check)** before the rest. Background removal via the local Python tools.

## Phase 5 — Design system and UX rules
- [ ] Compose theme tokens (colour, type, spacing, radius, elevation, motion). No one-off values in screens.
- [ ] Atom components plus a debug-only gallery screen showing every state.
- [ ] `DESIGN.md` with the UX rules and bans list (adapted from the master prompt for native Android).

## Phase 6 — Architecture and scaffold
- [ ] **(you)** Decide: license (Apache-2.0 or GPL-3.0), min Android version (recommend API 26), keep this repo or start a new one.
- [ ] Fresh project: app ID `app.bonton`; modules `:core` (pure Kotlin) + `:app`; remove old app code and the Sync Lab; port SplitCalculator, DebtSimplifier and the SyncCore engine into `:core` with their tests; remove Firebase and google-services.
- [ ] GitHub Actions: tests, lint and debug APK on every PR.
- [ ] LICENSE, README, CONTRIBUTING, CODE_OF_CONDUCT, SECURITY.md.
- [ ] Finalise SPEC §8 (tech stack, Cloudflare free-tier limits checked, not guessed).

## Phase 7 — Data and migrations
- [ ] Room schema: op log + materialised tables; exported schema JSON; numbered forward-only migrations.
- [ ] Data model written into SPEC.

## Phase 8 — Features
- [ ] 8.1 Core engine in `:core`: models, op log, field-LWW merge, sync protocol, libsodium crypto, signed ops. Tests: all-orders replay, random gossip, tamper, forged leader op.
- [ ] 8.2 Local app: groups, quick add + full expense form, balances, settle-up (UPI intent + cash), kitty, comments, multi-currency, manager mode.
- [ ] 8.3 Onboarding and pairing: name, QR show/scan, invite link, shadow-member claim.
- [ ] 8.4 Nearby BLE sync (foreground only) plus per-group sync status. **(you)** test on 3 phones from different brands with airplane mode on.
- [ ] 8.5 Cloud relay: Worker + Durable Object per group, WebSocket + HTTP, mailbox expiry, relay auth. **(you)** Cloudflare account (free tier; STOP if a card is needed).
- [ ] 8.6 Settings: name, cloud on/off, relay URL, export/import, delete local data, delete relay data, language.

## Phase 9 — Testing and screenshot review
- [ ] Compose screenshot tests (phone + tablet, every language).
- [ ] Real-device checklist (SPEC §9) **(you)**.
- [ ] Performance pass: cold start, APK size, battery during a sync session.

## Phase 10 — PR workflow
- [ ] One branch + PR per feature on `github.com/Sp4Rx/Bonton`. Merge only when the owner says so.

## Phase 11 — Legal, privacy and safety
- [ ] Privacy policy + terms that match the code (SPEC §7), and a delete-your-data page.
- [ ] **(you)** Lawyer review before launch.

## Phase 12 — Launch
- [ ] Landing page on bonton.app (English, Hindi, Bengali).
- [ ] F-Droid metadata + reproducible build; Play Store listing **(you: developer account, paid)**.
- [ ] Pilot with 5–10 trek groups; decide v2 from the SPEC §5 metrics.
- [ ] **(you)** Native-speaker review of Hindi and Bengali strings.

---

## Assumed defaults
- Phase 1: primary user = trek-group member on Android; metrics from a pilot (no analytics); targets in SPEC §5 are guesses to adjust.
- Phase 3: tone warm and plain; UI uses आप/আপনি, taglines use तुम/তুমি.
- Phase 2: master-prompt phases kept, adapted for native Android: no accounts, no admin panel, no PWA, Compose screenshot tests instead of Playwright.

## Skipped (and why)
- Admin panel: the relay is zero-knowledge, so there's nothing app-wide to show.
- Accounts, sessions, sign-up bot check, account deletion: no accounts by design.

## Later (v2+)
- Wi-Fi Direct for large transfers, NFC tap to join, background sync, iPhone (Kotlin Multiplatform), receipt photos, CSV/PDF export, recurring flatmate bills.
