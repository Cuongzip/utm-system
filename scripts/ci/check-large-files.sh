#!/usr/bin/env bash
set -euo pipefail

# Block oversized binary/data files from entering the repository.
# Modes:
#   default (PR/diff): checks ADDED or MODIFIED files relative to --base / BASE_REF
#                      (or origin/$GITHUB_BASE_REF / origin/main / HEAD~1) so new
#                      >1 MiB files are blocked immediately without failing on
#                      legacy files scheduled for cleanup in PR 0.4.
#   --strict / --all : checks ALL tracked files in the repository (enable in P0.4+).

MAX_BYTES=$((1024 * 1024)) # 1 MiB
MODE="diff"
BASE_REF="${BASE_REF:-}"
ZERO_SHA="0000000000000000000000000000000000000000"

while [[ $# -gt 0 ]]; do
  case "$1" in
    --strict|--all)
      MODE="all"
      shift
      ;;
    --base)
      BASE_REF="${2:?Missing argument for --base}"
      shift 2
      ;;
    --max-bytes)
      MAX_BYTES="${2:?Missing argument for --max-bytes}"
      shift 2
      ;;
    -h|--help)
      echo "Usage: $0 [--strict|--all] [--base <git-ref>] [--max-bytes <bytes>]"
      exit 0
      ;;
    *)
      echo "Unknown option: $1" >&2
      exit 2
      ;;
  esac
done

echo "=== Large File Check (mode=$MODE, limit=${MAX_BYTES} bytes) ==="

HEAD_SHA="$(git rev-parse --verify HEAD 2>/dev/null || true)"

is_usable_base() {
  local ref="$1"
  [[ -n "$ref" && "$ref" != "$ZERO_SHA" ]] || return 1
  local resolved
  resolved="$(git rev-parse --verify "${ref}^{commit}" 2>/dev/null || true)"
  [[ -n "$resolved" ]] || return 1
  if [[ -n "$HEAD_SHA" && "$resolved" == "$HEAD_SHA" ]]; then
    return 1
  fi
  return 0
}

FILES=()
if [[ "$MODE" == "all" ]]; then
  while IFS= read -r -d '' f; do
    [[ -n "$f" ]] && FILES+=("$f")
  done < <(git -c core.quotepath=false ls-files -z)
else
  if [[ -n "$BASE_REF" ]] && ! is_usable_base "$BASE_REF"; then
    echo "[INFO] Provided base ref '$BASE_REF' is unavailable or equals HEAD; falling back."
    BASE_REF=""
  fi

  if [[ -z "$BASE_REF" ]]; then
    if [[ -n "${GITHUB_BASE_REF:-}" ]] && is_usable_base "origin/${GITHUB_BASE_REF}"; then
      BASE_REF="origin/${GITHUB_BASE_REF}"
    elif is_usable_base "origin/main"; then
      BASE_REF="origin/main"
    elif is_usable_base "HEAD~1"; then
      BASE_REF="HEAD~1"
    fi
  fi

  if [[ -n "$BASE_REF" ]]; then
    echo "[INFO] Comparing added/modified files against $BASE_REF...HEAD"
    while IFS= read -r -d '' f; do
      [[ -n "$f" ]] && FILES+=("$f")
    done < <(git -c core.quotepath=false diff --diff-filter=AM --name-only -z "${BASE_REF}...HEAD")
  else
    echo "[INFO] No base ref available; checking staged/unstaged modified files."
    while IFS= read -r -d '' f; do
      [[ -n "$f" ]] && FILES+=("$f")
    done < <(git -c core.quotepath=false diff --diff-filter=AM --name-only -z)
  fi
fi

if [[ "${#FILES[@]}" -eq 0 ]]; then
  echo "[PASS] No files to inspect in mode=$MODE."
  exit 0
fi

FAILED=0
for f in "${FILES[@]}"; do
  [[ -f "$f" ]] || continue
  size=$(wc -c < "$f" | tr -d '[:space:]')
  if [[ "$size" -gt "$MAX_BYTES" ]]; then
    mb=$(awk -v s="$size" 'BEGIN { printf "%.2f", s / 1048576 }')
    echo "[FAIL] File exceeds size limit (${mb} MiB > ${MAX_BYTES} bytes): $f" >&2
    FAILED=$((FAILED + 1))
  fi
done

if [[ "$FAILED" -gt 0 ]]; then
  echo "[FAIL] $FAILED file(s) exceeded the ${MAX_BYTES}-byte limit." >&2
  exit 1
fi

echo "[PASS] Checked ${#FILES[@]} file(s); none exceed ${MAX_BYTES} bytes."
