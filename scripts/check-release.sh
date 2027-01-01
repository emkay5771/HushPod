#!/usr/bin/env bash
# Stops a production release whose GitHub settings aren't ready. Both release workflows run it first,
# so a release never goes out on only one of GitHub and Google Play.
#   usage: PLAY_CLOUD_ENABLED=… GITHUB_CLOUD_ENABLED=… HUSHCAST_CLOUD_URL=… scripts/check-release.sh <tag>
# For a production tag:
#   PLAY_CLOUD_ENABLED     must be "true", or the Play app would ship without HushPod Plus
#   GITHUB_CLOUD_ENABLED   must be "true" or "false", so leaving Plus out of the GitHub app is a choice
#   HUSHCAST_CLOUD_URL     must be unset or the live server
# A prerelease always passes.
set -euo pipefail
TAG="${1:?usage: scripts/check-release.sh <tag>}"
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
LIVE_URL="https://api.hushpod.app"
URL="${HUSHCAST_CLOUD_URL:-$LIVE_URL}"

if [[ "$("$ROOT/scripts/release-channel.sh" "$TAG")" != "production" ]]; then
  echo "$TAG is a prerelease: nothing to check."
  exit 0
fi

problems=0
problem() {
  echo "::error::$1"
  problems=$((problems + 1))
}

if [[ "${PLAY_CLOUD_ENABLED:-}" != "true" ]]; then
  problem "HushPod Plus is off for Google Play. Set the repository variable PLAY_CLOUD_ENABLED to true, then run this again."
fi
case "${GITHUB_CLOUD_ENABLED:-}" in
  true) ;;
  false)
    if awk '/^---$/{exit} {print}' "$ROOT/RELEASE_NOTES.md" | grep -q "HushPod Plus"; then
      echo "::warning::The GitHub app has no HushPod Plus in this release, but the release notes mention it."
    fi
    ;;
  *) problem "Choose whether the GitHub app has HushPod Plus: set the repository variable GITHUB_CLOUD_ENABLED to true or false." ;;
esac
if [[ "${URL%/}" != "$LIVE_URL" ]]; then
  problem "HUSHCAST_CLOUD_URL isn't the live server. Delete the variable or set it to $LIVE_URL."
fi

if ((problems > 0)); then
  exit 1
fi
echo "$TAG is ready to release."
