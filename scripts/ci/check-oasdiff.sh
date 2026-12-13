#!/usr/bin/env bash
set -euo pipefail

# Check OpenAPI specifications for breaking changes using oasdiff.
# Modes:
#   default (baseline): runs oasdiff if OpenAPI specs & baseline exist; skips
#                       cleanly with an explicit note until OpenAPI snapshots
#                       are committed in P0.3/P1.
#   --strict          : requires oasdiff CLI, committed OpenAPI specs, and a valid
#                       base git ref (different from HEAD), failing on any breaking
#                       change or missing prerequisite.

STRICT=0
BASE_REF="${BASE_REF:-}"
SPEC_DIR="docs/api/openapi"
ZERO_SHA="0000000000000000000000000000000000000000"

while [[ $# -gt 0 ]]; do
  case "$1" in
    --strict)
      STRICT=1
      shift
      ;;
    --base)
      BASE_REF="${2:?Missing argument for --base}"
      shift 2
      ;;
    --spec-dir)
      SPEC_DIR="${2:?Missing argument for --spec-dir}"
      shift 2
      ;;
    -h|--help)
      echo "Usage: $0 [--strict] [--base <git-ref>] [--spec-dir <dir>]"
      exit 0
      ;;
    *)
      echo "Unknown option: $1" >&2
      exit 2
      ;;
  esac
done

# Normalize SPEC_DIR (strip leading './' and trailing '/') for git tree path lookups.
while [[ "$SPEC_DIR" == ./* ]]; do
  SPEC_DIR="${SPEC_DIR#./}"
done
while [[ "$SPEC_DIR" == */ && "$SPEC_DIR" != "/" ]]; do
  SPEC_DIR="${SPEC_DIR%/}"
done

echo "=== OpenAPI Breaking-Change Check (spec-dir=$SPEC_DIR) ==="

SPECS=()
if [[ -d "$SPEC_DIR" ]]; then
  while IFS= read -r -d '' f; do
    f="${f#./}"
    [[ -n "$f" ]] && SPECS+=("$f")
  done < <(find "$SPEC_DIR" -type f \( -name "*.yaml" -o -name "*.yml" -o -name "*.json" \) -print0 | LC_ALL=C sort -z)
fi

if [[ "${#SPECS[@]}" -eq 0 ]]; then
  if [[ "$STRICT" -eq 1 ]]; then
    echo "[FAIL] No OpenAPI spec files found under $SPEC_DIR." >&2
    exit 1
  fi
  echo "[INFO] Baseline mode: no committed OpenAPI YAML/JSON specs in $SPEC_DIR yet (TODO(P0.3/P1): export OpenAPI snapshots & enable --strict)."
  exit 0
fi

if ! command -v oasdiff >/dev/null 2>&1; then
  if [[ "$STRICT" -eq 1 ]]; then
    echo "[FAIL] oasdiff CLI is not installed." >&2
    exit 1
  fi
  echo "[WARN] oasdiff CLI not installed; skipping breaking-change diff in baseline mode."
  exit 0
fi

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

if [[ -z "$BASE_REF" ]]; then
  if [[ "$STRICT" -eq 1 ]]; then
    echo "[FAIL] No valid base git ref available for oasdiff comparison in --strict mode." >&2
    exit 1
  fi
  echo "[INFO] No base git ref available for oasdiff comparison; skipping."
  exit 0
fi

TMP_DIR="$(mktemp -d)"
trap 'rm -rf "$TMP_DIR"' EXIT

BREAKING=0
for spec in "${SPECS[@]}"; do
  if git cat-file -e "${BASE_REF}:${spec}" 2>/dev/null; then
    base_copy="${TMP_DIR}/$(basename "$spec")"
    git show "${BASE_REF}:${spec}" > "$base_copy"
    echo "[INFO] Checking breaking changes: $spec (vs $BASE_REF)"
    if ! oasdiff breaking "$base_copy" "$spec" --fail-on ERR; then
      BREAKING=$((BREAKING + 1))
    fi
  else
    echo "[INFO] New OpenAPI spec (no base in $BASE_REF): $spec"
  fi
done

if [[ "$BREAKING" -gt 0 ]]; then
  echo "[FAIL] Detected breaking OpenAPI changes in $BREAKING spec(s)." >&2
  exit 1
fi

echo "[PASS] No breaking OpenAPI changes detected across ${#SPECS[@]} spec(s)."
