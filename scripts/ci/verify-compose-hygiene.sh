#!/usr/bin/env bash
set -euo pipefail

# Verify docker-compose.yml syntax and hygiene rules.
# Modes:
#   default (baseline): enforces `docker compose --profile tools config -q` and
#                       reports existing hygiene debt as warnings (exit 0).
#   --strict          : fails (exit 1) on any hygiene violation (enable in P0.2+).

STRICT=0
COMPOSE_FILE="docker-compose.yml"

while [[ $# -gt 0 ]]; do
  case "$1" in
    --strict)
      STRICT=1
      shift
      ;;
    --file)
      COMPOSE_FILE="${2:?Missing argument for --file}"
      shift 2
      ;;
    -h|--help)
      echo "Usage: $0 [--strict] [--file <docker-compose.yml>]"
      exit 0
      ;;
    *)
      echo "Unknown option: $1" >&2
      exit 2
      ;;
  esac
done

if [[ ! -f "$COMPOSE_FILE" ]]; then
  echo "[ERROR] Compose file not found: $COMPOSE_FILE" >&2
  exit 1
fi

echo "=== Compose Hygiene Check ($COMPOSE_FILE) ==="

# 1. Static schema & interpolation validation (always enforced when Docker CLI is present)
if command -v docker >/dev/null 2>&1; then
  if ! docker compose -f "$COMPOSE_FILE" --profile tools config -q; then
    echo "[FAIL] docker compose --profile tools config -q failed." >&2
    exit 1
  fi
  echo "[PASS] docker compose --profile tools config -q"
else
  if [[ "$STRICT" -eq 1 ]]; then
    echo "[FAIL] docker CLI is required in --strict mode." >&2
    exit 1
  fi
  echo "[WARN] docker CLI not found; skipped static config validation."
fi

VIOLATIONS=0
report_issue() {
  local severity="BASELINE WARN"
  if [[ "$STRICT" -eq 1 ]]; then
    severity="FAIL"
  fi
  echo "[$severity] $1"
  VIOLATIONS=$((VIOLATIONS + 1))
}

# 2. Detect hardcoded default passwords / insecure credential fallbacks
while IFS= read -r match; do
  [[ -n "$match" ]] && report_issue "Hardcoded/default credential pattern: $match"
done < <(grep -nE 'PASSWORD.*(:-admin|: *admin|:-password|: *password)' "$COMPOSE_FILE" || true)

# 3. Detect hardcoded container_name (prevents parallel compose projects / scaling)
while IFS= read -r match; do
  [[ -n "$match" ]] && report_issue "Hardcoded container_name: $match"
done < <(grep -nE '^[[:space:]]*container_name:' "$COMPOSE_FILE" || true)

# 4. Detect Keycloak dev mode flag
while IFS= read -r match; do
  [[ -n "$match" ]] && report_issue "Dev-mode command in compose: $match"
done < <(grep -nE 'start-dev' "$COMPOSE_FILE" || true)

if [[ "$VIOLATIONS" -gt 0 ]]; then
  if [[ "$STRICT" -eq 1 ]]; then
    echo "[FAIL] Compose hygiene failed with $VIOLATIONS violation(s)." >&2
    exit 1
  fi
  echo "[INFO] Baseline mode: recorded $VIOLATIONS known hygiene item(s) (TODO(P0.2): harden compose & enable --strict)."
else
  echo "[PASS] No compose hygiene violations detected."
fi
