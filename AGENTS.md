# HushPod — Antigravity Agent Instructions

Repository: `https://github.com/emkay5771/HushPod/` (GPL-3.0, default branch `main`)
Legacy Gradle root project name: `HushCast` (`settings.gradle.kts`)

## Project Layout & Single Sources of Truth

- `:app` — namespace / `applicationId`: `app.hushpod` (UI, Media3 playback/session, navigation, scanning, billing, Room DB, WorkManager)
- `:core:automute-engine` — namespace: `app.hushpod.automute` (native C/C++/CMake/JNI whisper/llama pipeline, local `sherpa-onnx` arm64 AAR, Room DB)
- Non-Android directories (do not modify unless asked): `desktop-worker/`, `model/`, `site/`, `scripts/`
- Legacy test path note: `app/src/androidTest/java/app/hushcast/automute/engine` still uses the `hushcast` package path.
- **Versions:** Read exact dependency, AGP, Gradle, Kotlin, Compose, Media3, NDK, and SDK versions from `gradle/libs.versions.toml`, `gradle/wrapper/gradle-wrapper.properties`, `app/build.gradle.kts`, and `core/automute-engine/build.gradle.kts` rather than assuming pinned numbers here.

## Invariant Constraints

- JDK: **JDK 17** (`temurin` in CI); bytecode target is `JVM_11`.
- ABI: **`arm64-v8a` only** (`x86`, `x86_64`, and `armeabi-v7a` are excluded in `:app`). Native engine builds with `-DANDROID_STL=c++_shared` and **16 KB page alignment** (`-DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON`).
- Keep **Gradle + Kotlin DSL**. Do not migrate to experimental Lightbuild.
- No Firebase or Crashlytics is integrated (skip the `firebase` plugin and `android signals` commands).
- No formatting plugin (`ktlint`, `detekt`, `spotless`), Roborazzi, Paparazzi, Journeys, or Maestro flows are configured yet.

## Product Flavors & Build Types

Flavor dimension `"distribution"`:

- `play`: `applicationId = "app.hushpod"`, `IS_PLAY_STORE = true`, `ALLOW_DONATIONS = false`, includes `billing-ktx` (`playImplementation` only)
- `foss`: `IS_PLAY_STORE = false`, `ALLOW_DONATIONS = true`

Build types:

- `debug`: `applicationIdSuffix = ".debug"`, `DEV_TOOLS = true`
- `release`: minified & resource-shrunk, `DEV_TOOLS = false`, signed via `keystore.jks` and `SIGNING_*` env vars
- `publish`: `initWith(release)`, `applicationIdSuffix = ".debug"`, `isDebuggable = false`, `DEV_TOOLS = false`, signed with `app/ci-debug.keystore`

Build flags:

- `-PhushcastCloudEnabled=true` enables `HUSHCAST_CLOUD_ENABLED` (defaults to `false`; default URL `https://api.hushpod.app`).
- `hushpod.releaseChannel` in `gradle.properties` (`prerelease` by default; `production` sends tagged releases to Google Play draft + non-prerelease GitHub release).

## Standard Commands

```bash
# Full CI unit tests + lint (matches .github/workflows/release-apk.yml line 91)
# MissingTranslation errors only fire during lint, not unit tests.
./gradlew :core:automute-engine:testDebugUnitTest :app:testPlayDebugUnitTest :app:testFossDebugUnitTest :app:lintPlayDebug :app:lintFossDebug

# FOSS release-channel APK (matches release-apk.yml CI)
./gradlew :app:assembleFossPublish

# Headless Compose Previews — MUST specify flavor variant (:app@fossDebug or :app@playDebug)
android preview list :app@fossDebug
android preview render :app@fossDebug --daemon --component-tree --fqn=<PreviewFQN> --output=previews
android preview release

# Fast lightweight interactive UI/animation checks (~1s launch, ~0.5 GB RAM; fossDebug UI/nav/form-factors only — no native JNI/Media3/Play Services)
ANDROID_CLI_APKSIM=1 android apksim app/build/outputs/apk/foss/debug/app-foss-debug.apk -- --headless --timeout 10
ANDROID_CLI_APKSIM=1 android apksim app/build/outputs/apk/foss/debug/app-foss-debug.apk -- --profile foldable   # phone, phone-small, foldable, tablet, auto

# Local AVDs on Mac (HushCast_Review = default Pixel 8 test device; HushCast_Auto = car/Android Auto AVD; IconsWidget_Test)
# ALWAYS resolve the emulator serial first instead of hardcoding emulator-5554 (another AVD may take 5556)
# and pass --device=<serial> to layout, input, run, install, and device hub so commands never hit another adb device.
android emulator list --long
android emulator start --headless HushCast_Review
android run --device=<emulator-serial> :app@fossDebug
android layout --device=<emulator-serial>
android input tap --device=<emulator-serial> <selector>
android device hub --device=<emulator-serial>   # or pass an AVD ID to auto-start it headless
android emulator stop
```

## HushPod Cloud and the Web Player

- The server is in its own repository, `../HushPod-Cloud`. **Read `../HushPod-Cloud/AGENTS.md` before you change, test or deploy anything there**; it isn't loaded by itself when this folder is open.
- `web-player/` is the website for listening in a browser. No build step. Test it with `node --test web-player/test/`.
- Deploy the web player only with `cd web-player && npx wrangler deploy --env staging` (`beta.hushpod.app`). **Without `--env staging` it goes to `play.hushpod.app`, which is production.** Ask first either way.
- An app that needs a new server feature ships after that server is deployed. The Play build uses the repository variable `HUSHCAST_CLOUD_URL`; check that it isn't still set to staging before a production build.

## Mandatory Guardrails & Conventions

1. **Flavor-explicit previews:** Never run `android preview` on bare `:app` — `:app` has no plain `debug` variant because of the `"distribution"` flavor dimension, so the docs require `@<variant>`. Use `:app@fossDebug` by default, or `:app@playDebug` when touching `play/` or `billing/`.
2. **Always target `--device=<emulator-serial>`:** Never omit `--device` on `android layout`, `android input`, `android run`, `android install`, or `android device hub`, and never hardcode `emulator-5554`. Query `android emulator list --long` (or `adb devices`) first and target the exact emulator serial so commands don't hit another attached/Wi-Fi device or wrong AVD.
3. **Play vs. FOSS isolation:** Keep `billing-ktx` strictly in `playImplementation` and flavor-specific code in `app/src/play/` or `app/src/foss/`. Run both `:app:testPlayDebugUnitTest :app:testFossDebugUnitTest` and `:app:lintPlayDebug :app:lintFossDebug` after shared changes.
4. **Translations:** Android lint treats `MissingTranslation` as an **error** across `localeFilters` (`en`, `de`, `es`, `fr`, `it`, `tr`). When adding or renaming user-visible strings, update or explicitly flag all six locales.
5. **Room schemas:** Schema JSON exports live under `app/schemas/` and `core/automute-engine/schemas/`. Never hand-edit schema JSONs; bump DB versions and regenerate via Gradle/KSP.
6. **Secrets & release safety:** Never read, copy, inspect with `keytool`, print, or modify `keystore.jks`, `app/ci-debug.keystore`, `SIGNING_STORE_PASSWORD`, `SIGNING_KEY_PASSWORD`, or `PODCAST_INDEX_API_SECRET`. Ask before pushing any `v*` tag / `--tags` / `--follow-tags`, running `gh workflow run` or `gh release create|edit|upload|delete`, flipping `hushpod.releaseChannel=production` in `gradle.properties`, running `*Release` builds, or running `modal deploy`. (`scripts/release-channel.sh` and `scripts/verify-release-artifact.sh` are read-only helpers and safe to run.) Antigravity ignores `.aiexclude`, so file guards live in `.agents/hooks.json` (treat regex hooks as accident guardrails, not an OS sandbox).
7. **macOS 18 GB unified memory hygiene:** Prefer `android preview` (static) and `ANDROID_CLI_APKSIM=1 android apksim` (fast interactive `fossDebug` UI/animation checks, ~0.5 GB RAM) before booting a full AVD. Run at most **one** local `arm64-v8a` AVD at a time (use `--headless` for autonomous runs; mirror on demand via `android device hub --device=<serial>`). Use a real AVD (`HushCast_Review` / `HushCast_Auto`) for native C++/JNI automute, Media3 audio playback, Android Auto, Play Billing, Perfetto profiling, and Maestro E2E. Avoid concurrent full Gradle builds across Git worktrees while an AVD is booted. Run `android preview release` at the end of a UI session.
8. **Doc fetching:** When fetching `developer.android.com` documentation directly, append `.md` to the URL (or send `Accept: text/markdown`) to reduce token usage. Prefer `android docs search` for quick API lookups.
9. **Native build preservation:** Do not wipe `core/automute-engine/.cxx` unless CMake/NDK flags or native sources require a clean rebuild.
