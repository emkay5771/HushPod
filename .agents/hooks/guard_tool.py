#!/usr/bin/env python3
"""Antigravity lifecycle hook guard for HushPod.

Follows Antigravity's native hooks.json stdin/stdout contract:
- PreToolUse safety gates ALWAYS exit 0 with a JSON decision (fail-closed on errors).
- PostToolUse redacts literal signing/API secret assignments if echoed in command output.

Note: Regex hooks are an accident guardrail, not an OS-level security sandbox.
"""

import json
import re
import sys

SECRET_FILES_RE = r"(?:keystore\.jks|ci-debug\.keystore)"
SECRET_FILES = ("keystore.jks", "ci-debug.keystore")

# Exact-command allowlist for cleaning rendered Compose preview PNGs (no chaining allowed).
SAFE_PREVIEWS_CLEAN_RE = re.compile(r"^\s*rm\s+-(?:rf|fr)\s+(?:\./)?previews/?\s*$")

READ_ONLY_CMD_RE = re.compile(
    r"^\s*(?:grep|egrep|fgrep|rg|ag|cat|less|more|head|tail|wc|stat|ls|git\s+(?:diff|log|show|grep|status|blame))\b"
)

DENY_CMD_PATTERNS = (
    (
        rf"\b(?:cat|less|more|head|tail|base64|xxd|hexdump|strings|od|cp|mv|scp|tar|zip|gzip|keytool|openssl|curl|python3?|perl|ruby|node)\b.*{SECRET_FILES_RE}",
        "Accessing, copying, or inspecting keystore binaries is blocked.",
    ),
    (
        r"\b(?:printenv|env|export)\b.*(?:SIGNING_STORE_PASSWORD|SIGNING_KEY_PASSWORD|PODCAST_INDEX_API_SECRET)",
        "Printing signing or API secrets is blocked.",
    ),
    (
        r"\becho\b.*\$(?:\{)?(?:SIGNING_STORE_PASSWORD|SIGNING_KEY_PASSWORD|PODCAST_INDEX_API_SECRET)\b",
        "Echoing signing or API secrets is blocked.",
    ),
)

FORCE_ASK_CMD_PATTERNS = (
    # Release-triggering actions (scripts/release-channel.sh & verify-release-artifact.sh are read-only and NOT gated)
    (r"\bgit\s+push\b.*(?:--force(?:-with-lease)?\b|-f\b)", "Force-push requires explicit approval."),
    (r"\bgit\s+push\b.*(?:--(?:follow-)?tags\b|refs/tags/v|(?<=[\s:])v\d)", "Pushing a release v* tag triggers CI release workflows; confirm first."),
    (r"\bgh\s+workflow\s+run\b", "Manually triggering a GitHub Actions workflow requires explicit approval."),
    (r"\bgh\s+release\s+(?:create|edit|upload|delete)\b", "Modifying a GitHub release requires explicit approval."),
    (r"\b(?:assemble|bundle)(?:Play|Foss)?Release\b", "Release build task requires explicit approval."),
    (r"\bmodal\s+deploy\b", "Production Modal deployment requires explicit approval."),
    # wrangler uses production unless --env staging is given. Dry runs change nothing.
    (
        r"\bwrangler\b(?!.*(?:--env|-e)[\s=]+[\"']?staging\b)(?!.*--dry-run\b).*\b(?:deploy|rollback|delete|secret\s+(?:put|bulk))\b",
        "Without --env staging this changes production on Cloudflare; confirm first.",
    ),
    (r"\bnpm\s+(?:run|run-script)\s+deploy\b", "npm run deploy goes to production; use npx wrangler deploy --env staging."),
    (r"hushpod\.releaseChannel\s*=\s*production", "Switching hushpod.releaseChannel to production requires explicit approval."),
    # Case-insensitive recursive force-delete (-rf, -Rf, -FR, -rF, --recursive --force, split flags)
    (r"\brm\b\s+.*(?:-+[a-zA-Z]*[rR][a-zA-Z]*[fF]\b|-+[a-zA-Z]*[fF][a-zA-Z]*[rR]\b)", "Recursive force-delete requires explicit approval."),
    (r"\brm\b\s+.*(?:--recursive\b.*--force\b|--force\b.*--recursive\b|-[rR]\b.*-[fF]\b|-[fF]\b.*-[rR]\b)", "Recursive force-delete requires explicit approval."),
)

SECRET_REDACT_RE = re.compile(
    r"\b(SIGNING_STORE_PASSWORD|SIGNING_KEY_PASSWORD|PODCAST_INDEX_API_SECRET)(\s*[:=]\s*)([^\s'\";,]+)"
)
PROD_CHANNEL_RE = re.compile(
    r"^\s*hushpod\.releaseChannel\s*=\s*production(?:\s*(?:#.*)?)?$",
    re.MULTILINE,
)
PROD_VALUE_RE = re.compile(r"^\s*(?!#).*\bproduction\b", re.MULTILINE)
GRADLE_PROPS_CMD_RE = re.compile(r"\bgradle\.properties\b")
PROD_WORD_RE = re.compile(r"\bproduction\b")

# Keys in write_file/edit_file args (including multi-edit Edits items) that hold
# paths, metadata, or prior/target text rather than newly written content.
IGNORED_EDIT_KEYS = frozenset(
    {
        "path",
        "target",
        "targetcontent",
        "oldtext",
        "oldstring",
        "search",
        "before",
        "original",
        "description",
        "explanation",
        "instruction",
        "summary",
        "reason",
    }
)


def split_shell_segments(cmd: str) -> list[str]:
    """Split a shell command on unquoted &&, ||, ;, |, or newlines."""
    segments: list[str] = []
    buf: list[str] = []
    in_single = False
    in_double = False
    escaped = False
    i = 0
    n = len(cmd)
    while i < n:
        ch = cmd[i]
        if escaped:
            buf.append(ch)
            escaped = False
            i += 1
            continue
        if ch == "\\" and not in_single:
            buf.append(ch)
            escaped = True
            i += 1
            continue
        if ch == "'" and not in_double:
            in_single = not in_single
            buf.append(ch)
            i += 1
            continue
        if ch == '"' and not in_single:
            in_double = not in_double
            buf.append(ch)
            i += 1
            continue
        if not in_single and not in_double:
            if ch in ";\n":
                seg = "".join(buf).strip()
                if seg:
                    segments.append(seg)
                buf = []
                i += 1
                continue
            if cmd[i : i + 2] in ("&&", "||"):
                seg = "".join(buf).strip()
                if seg:
                    segments.append(seg)
                buf = []
                i += 2
                continue
            if ch == "|":
                seg = "".join(buf).strip()
                if seg:
                    segments.append(seg)
                buf = []
                i += 1
                continue
        buf.append(ch)
        i += 1
    seg = "".join(buf).strip()
    if seg:
        segments.append(seg)
    return segments


def collect_edit_texts(obj) -> list[str]:
    """Recursively gather non-target string values from write_file/edit_file args."""
    texts: list[str] = []
    if isinstance(obj, str):
        texts.append(obj)
    elif isinstance(obj, list):
        for item in obj:
            texts.extend(collect_edit_texts(item))
    elif isinstance(obj, dict):
        for k, v in obj.items():
            if str(k).lower() in IGNORED_EDIT_KEYS:
                continue
            texts.extend(collect_edit_texts(v))
    return texts


def emit(obj: dict) -> None:
    sys.stdout.write(json.dumps(obj) + "\n")
    sys.exit(0)


def handle_pre_tool_use(payload: dict) -> None:
    tool_call = payload.get("toolCall") or {}
    name = tool_call.get("name", "")
    args = tool_call.get("args") or {}

    if name == "run_command":
        cmd = str(args.get("CommandLine", ""))
        segments = split_shell_segments(cmd)

        # Evaluate deny rules across every shell segment first so deny always wins
        # and unrelated chained commands (e.g. cat README.md && grep keystore.jks .gitignore) don't collide.
        for seg in segments:
            for pattern, reason in DENY_CMD_PATTERNS:
                if re.search(pattern, seg):
                    emit({"decision": "deny", "reason": reason})

        # Exact-command allowlist checked on the full unsplit command so chaining stays gated.
        if SAFE_PREVIEWS_CLEAN_RE.fullmatch(cmd):
            emit({"decision": "allow"})

        for seg in segments:
            for pattern, reason in FORCE_ASK_CMD_PATTERNS:
                if re.search(pattern, seg):
                    emit({"decision": "force_ask", "reason": reason})
            if (
                not READ_ONLY_CMD_RE.match(seg)
                and GRADLE_PROPS_CMD_RE.search(seg)
                and PROD_WORD_RE.search(seg)
            ):
                emit(
                    {
                        "decision": "force_ask",
                        "reason": "Mutating gradle.properties with 'production' may flip hushpod.releaseChannel; confirm first.",
                    }
                )
        emit({"decision": "allow"})

    if name in ("read_file", "write_file", "edit_file"):
        path = str(args.get("Path", "")).replace("\\", "/")
        lower = path.lower()
        if any(f in lower for f in SECRET_FILES):
            emit({"decision": "deny", "reason": "Keystore files are protected by HushPod hook policy."})
        if name in ("write_file", "edit_file") and (lower.startswith(".git/") or "/.git/" in lower):
            emit({"decision": "deny", "reason": "Direct edits inside .git/ are blocked."})
        if name in ("write_file", "edit_file") and (lower.endswith("/gradle.properties") or lower == "gradle.properties"):
            text = "\n".join(collect_edit_texts(args))
            if PROD_CHANNEL_RE.search(text) or PROD_VALUE_RE.search(text):
                emit({"decision": "force_ask", "reason": "Flipping hushpod.releaseChannel=production publishes tagged releases to Google Play; confirm first."})
        if name in ("write_file", "edit_file") and ("app/schemas/" in lower or "core/automute-engine/schemas/" in lower):
            emit({"decision": "force_ask", "reason": "Room schema JSON files are generated by KSP; confirm manual edit."})
        emit({"decision": "allow"})

    emit({"decision": "allow"})


def handle_post_tool_use(payload: dict) -> None:
    result = payload.get("result")
    if isinstance(result, str) and result:
        redacted, count = SECRET_REDACT_RE.subn(r"\1\2[REDACTED]", result)
        if count > 0:
            emit({"overwriteResult": redacted})
    emit({})


def main() -> None:
    raw_event = ""
    try:
        payload = json.loads(sys.stdin.read() or "{}")
        raw_event = str(payload.get("hookEventName", ""))
        if raw_event == "PreToolUse":
            handle_pre_tool_use(payload)
        elif raw_event == "PostToolUse":
            handle_post_tool_use(payload)
        else:
            emit({})
    except Exception as exc:
        if raw_event == "PostToolUse":
            emit({})
        emit({"decision": "deny", "reason": f"guard_tool.py error (fail-closed): {exc}"})


if __name__ == "__main__":
    main()
