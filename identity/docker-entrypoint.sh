#!/usr/bin/env bash
set -euo pipefail
shopt -u patsub_replacement 2>/dev/null || true

if [ -z "${KEYCLOAK_CLIENT_SECRET:-}" ]; then
  echo "ERROR: KEYCLOAK_CLIENT_SECRET must be set" >&2
  exit 1
fi
if [ -z "${UTM_SYSTEM_AUTH_CLIENT_SECRET:-}" ]; then
  echo "ERROR: UTM_SYSTEM_AUTH_CLIENT_SECRET must be set" >&2
  exit 1
fi

TEMPLATE="/opt/keycloak/data/import-template/realm-export.json"
TARGET="/opt/keycloak/data/import/realm-export.json"

if [ -f "$TEMPLATE" ]; then
  mkdir -p /opt/keycloak/data/import
  content=$(<"$TEMPLATE")
  content="${content//\$\{KEYCLOAK_CLIENT_SECRET\}/$KEYCLOAK_CLIENT_SECRET}"
  content="${content//\$\{UTM_SYSTEM_AUTH_CLIENT_SECRET\}/$UTM_SYSTEM_AUTH_CLIENT_SECRET}"
  printf '%s\n' "$content" > "$TARGET"
fi

exec /opt/keycloak/bin/kc.sh "$@"
