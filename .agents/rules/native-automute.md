---
trigger: glob
globs: "core/automute-engine/**/*, **/CMakeLists.txt"
description: "NDK, CMake, 16 KB page alignment, sherpa-onnx, and arm64-v8a rules for :core:automute-engine."
---
# HushPod `:core:automute-engine` Native & Engine Rules

- Check `core/automute-engine/build.gradle.kts` and `gradle/libs.versions.toml` for exact NDK, CMake, and dependency versions.
- Keep STL `-DANDROID_STL=c++_shared` and **16 KB page alignment** (`-DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON`). Never remove or downgrade flexible page-size flags.
- ABI policy: **`arm64-v8a` only** (`x86`, `x86_64`, and `armeabi-v7a` are intentionally excluded in `:app`). On Apple Silicon Mac, test against an `arm64-v8a` AVD.
- Prebuilt native library: the bundled `sherpa-onnx` arm64 AAR in `libs/` is 16 KB aligned and shares `libonnxruntime.so`. Verify compatibility before upgrading ONNX Runtime, whisper, or llama sources.
- Keep `jniLibs.keepDebugSymbols += "**/*.so"` intact unless explicitly changing release symbol stripping.
- Preserve `core/automute-engine/.cxx` build cache unless CMake flags or toolchain versions change (avoids long full native rebuilds).
- Run `android-jni-security` skill audits when modifying JNI boundaries or C/C++ memory handling.
- Exported Room schemas live under `core/automute-engine/schemas/`; never hand-edit generated schema JSON files.
- Verify engine changes with `./gradlew :core:automute-engine:testDebugUnitTest`.
