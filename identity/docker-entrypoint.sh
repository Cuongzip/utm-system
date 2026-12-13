#!/usr/bin/env bash
set -euo pipefail
shopt -u patsub_replacement 2>/dev/null || true

validate_and_json_escape() {
  local LC_ALL=C
  local name="$1"
  local val="$2"
  local out_var="$3"

  if [ -z "$val" ]; then
    echo "ERROR: ${name} must be set" >&2
    exit 1
  fi

  if [[ "$val" == *[[:cntrl:]]* ]]; then
    echo "ERROR: ${name} must not contain newlines or control characters" >&2
    exit 1
  fi

  val="${val//\\/\\\\}"
  val="${val//\"/\\\"}"
  printf -v "$out_var" '%s' "$val"
}

validate_and_json_escape "KEYCLOAK_CLIENT_SECRET" "${KEYCLOAK_CLIENT_SECRET:-}" ESCAPED_BFF_SECRET
validate_and_json_escape "UTM_SYSTEM_AUTH_CLIENT_SECRET" "${UTM_SYSTEM_AUTH_CLIENT_SECRET:-}" ESCAPED_M2M_SECRET

TEMPLATE="/opt/keycloak/data/import-template/realm-export.json"
TARGET="/opt/keycloak/data/import/realm-export.json"

if [ -f "$TEMPLATE" ]; then
  umask 077
  mkdir -p /opt/keycloak/data/import
  content=$(<"$TEMPLATE")
  content="${content//\$\{KEYCLOAK_CLIENT_SECRET\}/$ESCAPED_BFF_SECRET}"
  content="${content//\$\{UTM_SYSTEM_AUTH_CLIENT_SECRET\}/$ESCAPED_M2M_SECRET}"
  printf '%s\n' "$content" > "$TARGET"
  chmod 600 "$TARGET"
fi

exec /opt/keycloak/bin/kc.sh "$@"
