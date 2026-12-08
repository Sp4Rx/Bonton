# Contributing to Bonton

Thanks for helping! Bonton aims to stay simple for everyday users, private by default, and fully usable offline.

## Ground rules

- **Offline first.** Every feature must work with no network. Online backup is optional.
- **Money is exact.** Amounts are `Long` minor units (paise). Never use floating point for money; splits must always add up to the bill total.
- **Privacy.** Anything that leaves the phone (nearby sync, backup) must be end-to-end encrypted with the group key. The Worker must never be able to read ledger data.
- **Sync compatibility.** Ledger ops are exchanged between phones running different app versions:
  - Only add *optional* fields (nullable or with defaults) to `CrdtPayloads.kt`; never rename or remove fields.
  - Changes to `CrdtMergeEngine` must keep merges deterministic and convergent regardless of arrival order — add a test in `CrdtMergeEngineRobolectricTest`.
  - Room schema changes need a `Migration` in `OndaDatabase` plus a test.
- **Plain language in the UI.** No jargon like CRDT, HLC, RFCOMM or D1 on everyday screens.

## Workflow

1. Fork and create a branch.
2. Run `./gradlew :app:testDebugUnitTest` (and `npm test` in `cloudflare-worker/` if you touched the Worker).
3. Open a pull request describing the change and how you tested it. CI builds the APK and runs all tests.

For nearby-sync changes, please also test on at least two physical phones (emulators can't do Wi-Fi Direct or Bluetooth) and mention the models in the PR.

## Worker ↔ app protocol

Request signing must stay byte-compatible between `cloudflare-worker/src/index.ts` and `CloudflareRequestSigner.kt`. Both test suites assert the same cross-language test vector — update both if the scheme changes.
