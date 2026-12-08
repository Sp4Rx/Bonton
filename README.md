# Bonton (বণ্টন)

**Bonton** is an open-source, India-first, offline-first bill splitter for Android — a Splitwise alternative that works with zero mobile signal.

- Split bills equally, by exact amount, percentage or shares — always exact to the paisa.
- **Works offline.** Everything lives on your phone (Room/SQLite). Phones sync nearby over Wi-Fi Direct, local hotspot, Bluetooth, or an encrypted share code / QR / `.bonton` file.
- **Trip Leader mode.** One person can run the whole group, add friends who don't have the app yet, and — when *"Only one person manages bills"* is on — be the only one who can add or change bills.
- **UPI-first settle up.** Save your UPI ID and friends who owe you get a one-tap *Pay via UPI* button (GPay, PhonePe, Paytm, BHIM…) with the exact amount filled in.
- **End-to-end encrypted.** AES-256-GCM with a per-group key for nearby sync and online backup.
- **Optional, free, self-hosted backup** on Cloudflare Workers + D1 free tier — no Firebase, no accounts. Signed requests and rate limiting keep strangers off your Worker; it only ever stores ciphertext.
- Automatic conflict resolution (Hybrid Logical Clocks + field-level CRDT merge) with an *Edit history* to review or undo overlapping offline edits.
- Export any group as a CSV spreadsheet; see where the money went by category.

## Project layout

| Path | What's there |
| --- | --- |
| `app/src/main/java/com/example/domain` | Pure Kotlin: split engine, debt simplifier, HLC, currency formatting, UPI links, CSV export, permissions |
| `app/src/main/java/com/example/data` | Room database, CRDT merge engine, E2EE, nearby mesh transports, Cloudflare sync + background backup |
| `app/src/main/java/com/example/ui` | Jetpack Compose (Material 3) screens and theme |
| `cloudflare-worker/` | Optional TypeScript Worker + D1 schema for encrypted backup ([README](cloudflare-worker/README.md)) |
| `plan.md` | Product & engineering plan, done vs. pending |

## Build & test

Requirements: Android Studio (or the Android SDK with platform 36 + build-tools 36), and JDK 25 for the Gradle daemon (Gradle will auto-provision it via the foojay toolchain resolver if missing).

```bash
# a debug keystore is expected at the repo root (gitignored)
keytool -genkeypair -keystore debug.keystore -storepass android -alias androiddebugkey \
  -keypass android -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Android Debug,O=Android,C=US"

./gradlew :app:testDebugUnitTest   # JVM + Robolectric unit tests
./gradlew :app:assembleDebug       # app/build/outputs/apk/debug/
```

Worker tests (Node 22+):

```bash
cd cloudflare-worker && npm ci && npm test
```

Every push and pull request runs both suites plus a debug APK build in GitHub Actions (`.github/workflows/android-ci.yml`); the APK is attached to each run as an artifact.

## Optional online backup

See [`cloudflare-worker/README.md`](cloudflare-worker/README.md) for a three-command deploy to your own free Cloudflare account. Then paste the Worker URL into **Backup → Connect free Cloudflare backup** in the app.

## Contributing

PRs welcome — see [CONTRIBUTING.md](CONTRIBUTING.md).

## License

[MIT](LICENSE)
