# Bonton — working rules

Offline-first, no-account, open-source expense splitter (Anthroverse Ventures; domain bonton.app; app ID `app.bonton`).
Start every session by reading `docs/PLAN.md` (what's next), `docs/SPEC.md` (what and why), `docs/REGISTRY.md` (what exists).

## Workflow
- Before each master-prompt phase, ask "Phase N: <name>. What it gives us: <line>. Do it / Use defaults / Skip?".
- For bigger features: pitch 2–3 options plus a pick, then wait. Small fixes: just do them.
- STOP and ask before anything that costs money, can't be undone, or changes what personal data is collected, shared or kept (SPEC §7).
- In the same change as the code: tests, strings, a PLAN tick with a one-line note, a REGISTRY row, and the privacy policy if data handling changed.
- Check REGISTRY before creating anything; extend instead of duplicating.
- Never claim something works without running it. Never guess facts (domains, prices, limits): check them.
- When the owner asks to test something "on the phone", build it into the app UI, not a separate module or CLI-only test.
- Lead with the answer or decision. Short, plain sentences.

## Code
- Money is `Long` minor units (paise). Never `Double`.
- Merge must not depend on delivery order or local DB state: each field is decided by its own (priority, HLC). Every sync or merge change gets a test that replays ops in many orders.
- Never put a group key on the wire except encrypted to a pairing key, or after `#` in an invite link.
- No Google Play Services, Firebase, analytics or tracking SDKs (F-Droid compatible).
- Until Phase 6 replaces the app, today's `app/` code is legacy. See REGISTRY "Deprecated" before touching it.

## Commands
- A JDK 17+ is needed (Android Studio's `jbr` folder on this machine is empty); set `JAVA_HOME`.
- Tests: `./gradlew :app:testDebugUnitTest` · APK: `./gradlew :app:assembleDebug`
