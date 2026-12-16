#!/usr/bin/env bash
set -euo pipefail

# Check OpenAPI specifications for breaking changes using oasdiff.
# Modes:
#   default (baseline): runs oasdiff if OpenAPI specs & baseline exist.
#   --strict          : requires oasdiff CLI (or Docker fallback), committed OpenAPI
#                       specs under contracts/openapi, and a valid base git ref
#                       (different from HEAD), failing on any breaking change,
#                       invalid spec, or missing prerequisite.

STRICT=0
BASE_REF="${BASE_REF:-}"
SPEC_DIR="contracts/openapi"
ZERO_SHA="0000000000000000000000000000000000000000"
OASDIFF_DOCKER_IMAGE="${OASDIFF_DOCKER_IMAGE:-tufin/oasdiff:v1.11.7}"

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
  echo "[INFO] Baseline mode: no committed OpenAPI YAML/JSON specs in $SPEC_DIR yet."
  exit 0
fi

OASDIFF_RUNNER=""
if command -v oasdiff >/dev/null 2>&1; then
  OASDIFF_RUNNER="cli"
elif command -v docker >/dev/null 2>&1 && docker info >/dev/null 2>&1; then
  OASDIFF_RUNNER="docker"
else
  if [[ "$STRICT" -eq 1 ]]; then
    echo "[FAIL] oasdiff CLI is not installed and Docker fallback is unavailable." >&2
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

TMP_REL=".oasdiff-base-$$"
mkdir -p "$TMP_REL"
trap 'rm -rf "$TMP_REL"' EXIT

HOST_PWD="$(pwd -W 2>/dev/null || pwd)"

run_oasdiff_breaking() {
  local base_rel="$1"
  local head_rel="$2"
  if [[ "$OASDIFF_RUNNER" == "cli" ]]; then
    oasdiff breaking "$base_rel" "$head_rel" --fail-on ERR
  else
    MSYS_NO_PATHCONV=1 docker run --rm \
      -v "${HOST_PWD}:/work:ro" \
      -w /work \
      "$OASDIFF_DOCKER_IMAGE" \
      breaking "$base_rel" "$head_rel" --fail-on ERR
  fi
}

echo "[INFO] Runner: ${OASDIFF_RUNNER} (base=${BASE_REF}, specs=${#SPECS[@]})"

BREAKING=0
NEW_BASELINES=0
for spec in "${SPECS[@]}"; do
  if git cat-file -e "${BASE_REF}:${spec}" 2>/dev/null; then
    base_copy="${TMP_REL}/$(basename "$spec")"
    git show "${BASE_REF}:${spec}" > "$base_copy"
    echo "[INFO] Checking breaking changes: $spec (vs $BASE_REF)"
    if ! run_oasdiff_breaking "$base_copy" "$spec"; then
      BREAKING=$((BREAKING + 1))
    fi
  else
    NEW_BASELINES=$((NEW_BASELINES + 1))
    echo "[INFO] New OpenAPI baseline spec (no base in $BASE_REF); validating spec parse: $spec"
    if ! run_oasdiff_breaking "$spec" "$spec"; then
      BREAKING=$((BREAKING + 1))
    fi
  fi
done

if [[ "$BREAKING" -gt 0 ]]; then
  echo "[FAIL] Detected breaking or invalid OpenAPI changes in $BREAKING spec(s)." >&2
  exit 1
fi

echo "[PASS] OpenAPI contract check passed across ${#SPECS[@]} spec(s) (${NEW_BASELINES} new baseline(s))."
