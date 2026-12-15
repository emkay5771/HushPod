#!/usr/bin/env bash
set -euo pipefail

ARTIFACT=""
MAPPING=""
FLAVOR=""
TAG=""

while [[ $# -gt 0 ]]; do
  case "$1" in
    --artifact) ARTIFACT="$2"; shift 2 ;;
    --mapping)  MAPPING="$2";  shift 2 ;;
    --flavor)   FLAVOR="$2";   shift 2 ;;
    --tag)      TAG="$2";      shift 2 ;;
    *) echo "Unknown arg: $1" >&2; exit 2 ;;
  esac
done

if [[ -z "$ARTIFACT" || ! -f "$ARTIFACT" ]]; then
  echo "ERROR: --artifact file not found: $ARTIFACT" >&2
  exit 1
fi
if [[ -z "$MAPPING" || ! -f "$MAPPING" ]]; then
  echo "ERROR: --mapping file not found: $MAPPING" >&2
  exit 1
fi
if [[ "$FLAVOR" != "foss" && "$FLAVOR" != "play" ]]; then
  echo "ERROR: --flavor must be 'foss' or 'play' (got '$FLAVOR')" >&2
  exit 1
fi

echo "=== Verifying $FLAVOR release artifact: $ARTIFACT ==="

# 1. R8 mapping.txt: ensure JNI-bridged & kept packages were not obfuscated
echo "[1/5] Checking R8 mapping.txt for obfuscated JNI/kept packages..."
python3 - "$MAPPING" "$FLAVOR" <<'PY'
import re, sys

mapping_path, flavor = sys.argv[1], sys.argv[2]
kept_prefixes = (
    "app.hushpod.automute.nativebridge.",
    "com.k2fsa.sherpa.onnx.",
    "app.hushpod.billing.",
)
if flavor == "play":
    kept_prefixes += ("com.android.billingclient.",)

class_re = re.compile(r"^([^\s].+?) -> ([^\s]+):$")
member_re = re.compile(r"^\s+(?:\d+:\d+:)?\S+\s+([^\s(]+)(?:\([^)]*\))?(?::\d+:\d+)?\s+->\s+([^\s]+)$")

current_kept = None
violations = []
found_prefixes = set()
foss_billing = []

with open(mapping_path, "r", encoding="utf-8", errors="replace") as f:
    for line in f:
        line = line.rstrip("\n")
        m = class_re.match(line)
        if m:
            orig, obf = m.group(1), m.group(2)
            if flavor == "foss" and orig.startswith("com.android.billingclient."):
                foss_billing.append(orig)
            current_kept = None
            # Skip R8-generated synthetic classes (e.g. $$ExternalSynthetic...)
            if "$$ExternalSynthetic" in orig:
                continue
            for p in kept_prefixes:
                if orig.startswith(p):
                    found_prefixes.add(p)
                    current_kept = orig
                    if orig != obf:
                        violations.append(f"Class renamed: {orig} -> {obf}")
                    break
            continue

        if current_kept is not None:
            mm = member_re.match(line)
            if mm:
                orig_m, obf_m = mm.group(1), mm.group(2)
                # Skip synthetic/compiler-generated members and inlined frames (contain '.')
                if "$" in orig_m or "." in orig_m or orig_m in ("<init>", "<clinit>"):
                    continue
                if orig_m != obf_m:
                    violations.append(f"Member renamed in {current_kept}: {orig_m} -> {obf_m}")

if flavor == "foss" and foss_billing:
    print(f"ERROR: FOSS build contains Play Billing classes ({len(foss_billing)} found, e.g. {foss_billing[0]})", file=sys.stderr)
    sys.exit(1)

if violations:
    print("ERROR: R8 obfuscated kept JNI/billing symbols:", file=sys.stderr)
    for v in violations[:20]:
        print(f"  - {v}", file=sys.stderr)
    if len(violations) > 20:
        print(f"  ... and {len(violations) - 20} more", file=sys.stderr)
    sys.exit(1)

print(f"  OK: {len(found_prefixes)} kept package prefixes verified clean.")
PY

# 2. Native .so presence, no leaked ABIs, and 16 KB ELF page alignment
echo "[2/5] Checking native ABIs and expected .so libraries..."
ZIP_LIST=$(unzip -Z1 "$ARTIFACT")

LEAKED_ABIS=$(echo "$ZIP_LIST" | grep -E '(^|/)lib/(x86|x86_64|armeabi-v7a)/' || true)
if [[ -n "$LEAKED_ABIS" ]]; then
  echo "ERROR: Unexpected non-arm64-v8a native libraries found:" >&2
  echo "$LEAKED_ABIS" | head -n 10 >&2
  exit 1
fi

for required_so in libsherpa-onnx-jni.so libonnxruntime.so libhushcast_audio.so libhushcast_llama.so; do
  if ! echo "$ZIP_LIST" | grep -qE "(^|/)lib/arm64-v8a/${required_so}$"; then
    echo "ERROR: Required native library missing from artifact: lib/arm64-v8a/$required_so" >&2
    exit 1
  fi
done
echo "  OK: arm64-v8a-only and required native libs present."

echo "[3/5] Checking 16 KB ELF page alignment on all .so files..."
TMP_SO_DIR=$(mktemp -d)
trap 'rm -rf "$TMP_SO_DIR"' EXIT
unzip -q -o "$ARTIFACT" '*lib/arm64-v8a/*.so' -d "$TMP_SO_DIR"

READELF_BIN=""
if command -v readelf >/dev/null 2>&1; then
  READELF_BIN="readelf"
elif command -v llvm-readelf >/dev/null 2>&1; then
  READELF_BIN="llvm-readelf"
elif [[ -n "${ANDROID_HOME:-}" ]]; then
  READELF_BIN=$(find "$ANDROID_HOME/ndk" -name "llvm-readelf" 2>/dev/null | head -n 1 || true)
fi

if [[ -z "$READELF_BIN" ]]; then
  echo "  WARN: readelf/llvm-readelf not found; skipping 16 KB alignment check."
else
  UNALIGNED=0
  SO_COUNT=0
  while IFS= read -r so_file; do
    SO_COUNT=$((SO_COUNT + 1))
    # Every LOAD segment must have Align >= 0x4000 (16384)
    BAD_LOADS=$("$READELF_BIN" -lW "$so_file" | python3 -c '
import sys
for line in sys.stdin:
    parts = line.split()
    if parts and parts[0] == "LOAD":
        try:
            if int(parts[-1], 0) < 16384:
                print(parts[-1])
        except ValueError:
            pass
')
    if [[ -n "$BAD_LOADS" ]]; then
      echo "ERROR: $(basename "$so_file") has LOAD segment(s) with < 16 KB alignment: $BAD_LOADS" >&2
      UNALIGNED=$((UNALIGNED + 1))
    fi
  done < <(find "$TMP_SO_DIR" -name "*.so" -type f)
  if [[ "$UNALIGNED" -gt 0 ]]; then
    exit 1
  fi
  echo "  OK: All $SO_COUNT arm64-v8a .so files are 16 KB aligned."
fi

# 4. Non-debuggable check (for APK when aapt2 is available)
echo "[4/5] Checking manifest debuggable flag..."
if [[ "$ARTIFACT" == *.apk && -n "${ANDROID_HOME:-}" ]]; then
  AAPT2=$(ls -d "$ANDROID_HOME"/build-tools/*/aapt2 2>/dev/null | tail -n 1 || true)
  if [[ -n "$AAPT2" ]]; then
    if "$AAPT2" dump badging "$ARTIFACT" | grep -q "application-debuggable"; then
      echo "ERROR: Release APK has android:debuggable=true!" >&2
      exit 1
    fi
    echo "  OK: APK is not debuggable."
  else
    echo "  SKIP: aapt2 not found."
  fi
else
  echo "  SKIP: not an APK or ANDROID_HOME unset."
fi

# 5. Tag <-> versionName <-> RELEASE_NOTES.md consistency
echo "[5/5] Checking tag / versionName / RELEASE_NOTES.md consistency..."
if [[ "$TAG" == v* ]]; then
  VERSION="${TAG#v}"
  if ! grep -qE "versionName\s*=\s*\"${VERSION}\"" app/build.gradle.kts; then
    echo "ERROR: Tag is $TAG, but app/build.gradle.kts does not have versionName = \"$VERSION\"" >&2
    exit 1
  fi
  if [[ ! -f RELEASE_NOTES.md ]] || ! grep -qE "^# .*v${VERSION}([^0-9]|$)|^## \[?${VERSION}\]?" RELEASE_NOTES.md; then
    echo "ERROR: RELEASE_NOTES.md is missing a heading for v${VERSION}" >&2
    exit 1
  fi
  echo "  OK: Tag $TAG matches versionName and RELEASE_NOTES.md."
else
  echo "  SKIP: non-tag build."
fi

echo "=== All release artifact checks passed! ==="
