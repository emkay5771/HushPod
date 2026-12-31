---
trigger: glob
globs: "app/src/**/*.kt"
description: "Jetpack Compose, Navigation 3, Media3 UI, flavor isolation, and android preview rules for HushPod :app."
---
# HushPod `:app` Kotlin & Compose Rules

- Check `gradle/libs.versions.toml` for current Compose, Material 3, Navigation 3, Media3, Coil, and MaterialKolor versions instead of assuming hardcoded versions.
- Preserve `play` vs `foss` flavor isolation: Play Billing belongs only in `playImplementation` and `app/src/play/`. Keep donation logic gated by `ALLOW_DONATIONS` / `app/src/foss/`.
- Avoid unnecessary recompositions: defer frequently changing state reads (e.g., playback progress/scroll offsets) into lambda-based modifiers or `drawWithContent`, and avoid backwards writes. Use the `jetpack-compose-performance` skill for UI audits.
- Add or update `@Preview` coverage for light theme, dark theme, and large font scale when adding or changing screens/components.
- Verify UI changes headlessly before deploying to an emulator (bare `:app` fails because `:app` has no unflavored `debug` variant):
  - Default: `android preview render :app@fossDebug --daemon --component-tree --fqn=<PreviewFQN> --output=previews`
  - When touching `play/` or `billing/`: use `:app@playDebug` instead of `:app@fossDebug`.
  - Inspect both the rendered PNG and component-tree JSON (bounds, clipping, text wrapping, semantics) before claiming a visual fix is done.
  - Run `android preview release` at the end of a UI session to free memory.
- For fast interactive UI, navigation, dark-mode, form-factor, or animation smoke checks on `fossDebug` without booting a full AVD (~1 s launch, ~0.5 GB RAM), use `ANDROID_CLI_APKSIM=1 android apksim app/build/outputs/apk/foss/debug/app-foss-debug.apk` (supports `--headless`, `--profile phone|foldable|tablet|auto`, `screenshot`, `input`, `ctl dump-views`, and `ctl night`). Fall back to `HushCast_Review` / `HushCast_Auto` for native C++/JNI automute, Media3 playback, Android Auto, Play Billing, Perfetto profiling, or Maestro E2E.
- Keep user-visible strings in resource files and remember `MissingTranslation` fails **lint** across `en`, `de`, `es`, `fr`, `it`, and `tr`.
- Run `./gradlew :app:testPlayDebugUnitTest :app:testFossDebugUnitTest :app:lintPlayDebug :app:lintFossDebug` after non-trivial Kotlin changes. (No `ktlint`/`detekt`/`spotless` plugin is installed in this repo, so match existing formatting conventions.)
