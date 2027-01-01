#!/usr/bin/env bash
# Prints "production" or "prerelease" for a release tag.
#   usage: scripts/release-channel.sh <tag>
# A tag with a suffix (v1.3.0-beta.1) is always a prerelease. Otherwise gradle.properties decides:
#   hushpod.releaseChannel=production   GitHub release + Play Store draft, after scripts/check-release.sh
#   hushpod.releaseChannel=prerelease   GitHub prerelease only, nothing sent to Google Play
# Anything else, or no setting, counts as prerelease, so a forgotten setting never reaches the Play Store.
set -euo pipefail
TAG="${1:-}"
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
if [[ "$TAG" == *-* ]]; then
  echo prerelease
  exit 0
fi
CHANNEL="$(grep -E '^[[:space:]]*hushpod\.releaseChannel[[:space:]]*=' "$ROOT/gradle.properties" 2>/dev/null \
  | tail -n 1 | cut -d= -f2- | tr -d '[:space:]' || true)"
if [[ "$CHANNEL" == "production" ]]; then
  echo production
else
  echo prerelease
fi
