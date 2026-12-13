#!/usr/bin/env bash
set -euo pipefail

# Block oversized binary/data files from entering the repository.
# Modes:
#   default (PR/diff): checks ADDED or MODIFIED files relative to --base (or
#                      origin/$GITHUB_BASE_REF / HEAD~1) so new >1MB files are
#                      blocked immediately without failing on legacy files
#                      scheduled for cleanup in PR 0.4.
#   --strict / --all : checks ALL tracked files in the repository (enable in P0.4+).

MAX_BYTES=$((1024 * 1024)) # 1 MiB
MODE="diff"
BASE_REF=""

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

FILES=()
if [[ "$MODE" == "all" ]]; then
  while IFS= read -r f; do
    [[ -n "$f" ]] && FILES+=("$f")
  done < <(git ls-files)
else
  if [[ -z "$BASE_REF" ]]; then
    if [[ -n "${GITHUB_BASE_REF:-}" ]] && git rev-parse --verify "origin/${GITHUB_BASE_REF}" >/dev/null 2>&1; then
      BASE_REF="origin/${GITHUB_BASE_REF}"
    elif git rev-parse --verify "origin/main" >/dev/null 2>&1; then
      BASE_REF="origin/main"
    elif git rev-parse --verify "HEAD~1" >/dev/null 2>&1; then
      BASE_REF="HEAD~1"
    fi
  fi

  if [[ -n "$BASE_REF" ]]; then
    echo "[INFO] Comparing added/modified files against $BASE_REF...HEAD"
    while IFS= read -r f; do
      [[ -n "$f" ]] && FILES+=("$f")
    done < <(git diff --diff-filter=AM --name-only "${BASE_REF}...HEAD" || true)
  else
    echo "[INFO] No base ref available; checking staged/unstaged modified files."
    while IFS= read -r f; do
      [[ -n "$f" ]] && FILES+=("$f")
    done < <(git diff --diff-filter=AM --name-only || true)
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
