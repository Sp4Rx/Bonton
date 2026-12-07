# Bonton — Brand

Phase 3 (name and voice), written from defaults on 2026-12-08. Visual identity comes in Phase 4.

## Name

**Bonton**, from Bengali বণ্টন (*bôṇṭôn*): distribution, sharing out. Said "bon-ton".

| Language | How it reads | Meaning or association | Verdict |
|---|---|---|---|
| Bengali | বণ্টন: a real, everyday word | "Distribution / allotment", exactly what the app does | ✅ Strong |
| Hindi | बंटन: formal Hindi for division or distribution, related to बाँटना and बँटवारा | Understood, slightly bookish | ✅ Fine |
| English | Sounds like the French phrase *bon ton*, "good form, good manners" | Positive. Also the name of a former US department store (The Bon-Ton) | ✅ Fine |

I found nothing rude or awkward in these three languages, though this is not checked by native speakers; that's a (you) item in PLAN Phase 12.

**Spelling:** always "Bonton": one word, capital B only. In Bengali UI: বণ্টন; in Hindi UI: बंटन, with the Latin wordmark kept on the logo.

### Trademark flag (not legal advice)
Quick US search (USPTO data via Justia and Markinton) on 2026-12-08:
- No "Bonton" mark found for software (Class 9 or 42).
- Existing marks are in other areas: cosmetics, leather goods and toys (ZED BT, pending 2025); education, entertainment and wine (Zus&Zo, registered 2024); clothing ("Bon Ton", Bonton Ventures).
- "The Bon-Ton" retail name is now owned by BrandX.com and used for an online store.
- **Risk:** low to medium. The Class 41 mark is the closest, and India (IP India) and the EU were not searched.
- **(you)** Run a proper search in India, the US and the EU for Class 9 and 42 before launch (PLAN Phase 3).

### Domain
`bonton.app` expired 2026-10-15 and is in redemption/pending delete (RDAP, 2026-12-08). It's expected to free up around late December 2026 to early January 2027 unless the owner renews it. Fallbacks that looked unregistered: `getbonton.app`, `usebonton.app`, `bontonapp.com`.

## Voice

**Three words:** warm · plain · trustworthy.

**Like a friend who keeps the trip's hisaab honestly, never like a bank statement or a tech manual.**

| Say | Don't say |
|---|---|
| group | ledger, workspace |
| who owes whom | liabilities, outstanding balance |
| phones nearby | mesh, Bluetooth LE, peers |
| up to date | synced, merged, replicated |
| paid / settled | transaction, reconciliation |

**Rules:**
- Sentences of 12 words or fewer on screens. One idea per line.
- Numbers always in ₹ with Indian grouping (₹1,25,000).
- Never blame the user. Write "Couldn't reach Raj's phone. We'll try again when it's close.", not "Sync failed."
- Tech words (encryption, relay) appear only in Settings and Help, each with a one-line plain explanation.
- **Hindi and Bengali:** screens use the respectful form (आप / আপনি); taglines and marketing may use the friendly form (तुम / তুমি). Use everyday spoken words, not textbook Hindi. Common English words people actually say (group, UPI, online) stay in English.

## Colour — "Night trek" (dark only)

Locked by the owner on 2026-12-08: colours taken from a reference site they liked (near-black, acid lime, soft violet). The app is **dark only**: one look, and dark saves battery on OLED phones during treks. Replaces the earlier "Himalayan trail" light/dark palette. Checked with `contrast.py` (WCAG 2.x) on 2026-12-08.

| Token | Role | Value |
|---|---|---|
| `bg` Night | Screen background | `#07080A` |
| `surface` | Cards, sheets | `#101319` |
| `raised` | Chips, inputs, dialogs | `#171B22` |
| `line` | Dividers, borders (white at 10%) | `#FFFFFF1A` |
| `ink` | Main text | `#F6F7F4` |
| `slate` | Secondary text | `#99A2B2` |
| `disabled` | Disabled controls only (3.4:1, exempt) | `#5C6470` |
| `lime` | **The only primary-action colour**; also "You're owed" | `#C8FF3D` |
| `limePressed` | Pressed lime button | `#B2E62E` |
| `limeTint` | "Owed" chips and cards | `#1D2410` |
| `onLime` | Text on lime | `#07080A` |
| `owe` (coral) | "You owe" amounts, destructive | `#FF6B5E` |
| `oweTint` | "Owe" chips and cards | `#2A1412` |
| `violet` | Logo dot, kitty, badges | `#A78BFA` |
| `sky` (periwinkle) | Links, info, sync status | `#A5AEFF` |
| `amber` | Warnings, pending sync | `#FFC24B` |

**Contrast (all ≥ 4.5:1 = AA for body text):**
| Pair | Ratio |
|---|---|
| ink on bg / surface / raised | 18.6 / 17.3 / 16.1 |
| slate on bg / surface / raised | 7.8 / 7.2 / 6.7 |
| onLime on lime / limePressed | 17.0 / 13.6 |
| lime on limeTint | 13.6 |
| owe on oweTint | 6.2 |
| amber on bg | 12.5 |
| lime on bg / surface | 17.0 / 15.8 |
| owe on bg / surface | 7.2 / 6.7 |
| violet on bg | 7.4 |
| sky on surface | 8.9 |

**Never:**
- Never use colour as the only signal for owe/owed. Always pair it with a word or sign ("You owe ₹500", "+₹500").
- Never add a second action colour. Buttons are lime or outlined lime.
- No gradients and no colours outside this table. Lime is for actions and good news, never large background areas.

## Type

| Use | Font | Why |
|---|---|---|
| **Display** (screen titles, big amounts, wordmark) | **Baloo 2** (Latin + Devanagari) and **Baloo Da 2** (Bengali), Ek Type, OFL | Warm and rounded, and one design across all three scripts |
| **UI** (everything else) | **System sans** (Roboto + Noto Sans Devanagari/Bengali on Android) | Already on every phone: 0 KB added, best rendering, and every script covered |

Amounts always use tabular figures (`fontFeatureSettings = "tnum"`), so columns of ₹ line up. Only the weights used (500, 700) and only the needed script subsets are bundled.

| Style | Size / line height (sp) | Indic line height | Font |
|---|---|---|---|
| Display | 34 / 40 | 48 | Baloo 700 |
| Title L | 24 / 30 | 36 | Baloo 700 |
| Title M | 20 / 26 | 30 | Baloo 500 |
| Amount L | 28 / 34 | 34 | Baloo 700, tnum |
| Body L | 16 / 24 | 28 | System 400 |
| Body M | 14 / 20 | 24 | System 400 |
| Label | 14 / 20 | 24 | System 500 |
| Caption | 12 / 16 | 20 | System 400 |

Indic scripts get roughly 20% more line height, because Devanagari and Bengali have tall marks above and below the line.
