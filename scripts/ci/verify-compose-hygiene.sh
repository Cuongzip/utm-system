#!/usr/bin/env bash
set -euo pipefail

# Verify docker-compose.yml syntax, Phase P2 structural budgets, and hygiene rules.
# Modes:
#   default (baseline): enforces compose schema, <= 280 lines, 12/13/16 service counts,
#                       16/16 healthchecks, and Hikari(52)+KC(15)+8 <= 75/150; reports
#                       legacy local-dev credential/start-dev debt as warnings (exit 0).
#   --strict          : fails (exit 1) on any hygiene violation.

STRICT=0
COMPOSE_FILE="docker-compose.yml"
MAX_COMPOSE_LINES=280
EXPECTED_CORE_SERVICES=12
EXPECTED_SIM_SERVICES=13
EXPECTED_ALL_SERVICES=16
MAX_HIKARI_POOL_SUM=52
MAX_KEYCLOAK_POOL=15
ADMIN_HEADROOM=8
MAX_TOTAL_DB_BUDGET=75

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

# 1. Line count budget (<= 280 lines via YAML anchors)
LINE_COUNT=$(wc -l < "$COMPOSE_FILE" | tr -d '[:space:]')
if [[ "$LINE_COUNT" -gt "$MAX_COMPOSE_LINES" ]]; then
  echo "[FAIL] $COMPOSE_FILE has $LINE_COUNT lines (max $MAX_COMPOSE_LINES)." >&2
  exit 1
fi
echo "[PASS] Line count: $LINE_COUNT / $MAX_COMPOSE_LINES"

# 1b. Hard-fail on WS_REQUIRE_AUTH=false or BFF->Nginx double-hop
if grep -nE 'WS_REQUIRE_AUTH[[:space:]]*[:=][[:space:]]*["'\'']?(\$\{WS_REQUIRE_AUTH:-)?false' "$COMPOSE_FILE"; then
  echo "[FAIL] $COMPOSE_FILE must enforce WS_REQUIRE_AUTH=true (WS_REQUIRE_AUTH=false is forbidden)." >&2
  exit 1
fi
echo "[PASS] Static WS_REQUIRE_AUTH=true check"

# 2. Static schema, profile counts, 16/16 healthchecks & DB connection pool budget
if command -v docker >/dev/null 2>&1; then
  if ! docker compose -f "$COMPOSE_FILE" --profile sim --profile tools config -q; then
    echo "[FAIL] docker compose --profile sim --profile tools config -q failed." >&2
    exit 1
  fi
  echo "[PASS] docker compose --profile sim --profile tools config -q"

  CORE_COUNT=$(docker compose -f "$COMPOSE_FILE" config --services | grep -c . || true)
  SIM_COUNT=$(docker compose -f "$COMPOSE_FILE" --profile sim config --services | grep -c . || true)
  ALL_COUNT=$(docker compose -f "$COMPOSE_FILE" --profile sim --profile tools config --services | grep -c . || true)

  if [[ "$CORE_COUNT" -ne "$EXPECTED_CORE_SERVICES" || "$SIM_COUNT" -ne "$EXPECTED_SIM_SERVICES" || "$ALL_COUNT" -ne "$EXPECTED_ALL_SERVICES" ]]; then
    echo "[FAIL] Unexpected service counts: core=$CORE_COUNT (expected $EXPECTED_CORE_SERVICES), core+sim=$SIM_COUNT (expected $EXPECTED_SIM_SERVICES), all=$ALL_COUNT (expected $EXPECTED_ALL_SERVICES)." >&2
    exit 1
  fi
  echo "[PASS] Service counts: core=$CORE_COUNT, core+sim=$SIM_COUNT, all=$ALL_COUNT"

  COMPOSE_JSON_FILE=$(mktemp)
  trap 'rm -f "$COMPOSE_JSON_FILE"' EXIT
  docker compose -f "$COMPOSE_FILE" --profile sim --profile tools config --format json > "$COMPOSE_JSON_FILE"
  if command -v node >/dev/null 2>&1; then
    COMPOSE_JSON_FILE="$COMPOSE_JSON_FILE" \
    MAX_HIKARI_POOL_SUM="$MAX_HIKARI_POOL_SUM" \
    MAX_KEYCLOAK_POOL="$MAX_KEYCLOAK_POOL" \
    ADMIN_HEADROOM="$ADMIN_HEADROOM" \
    MAX_TOTAL_DB_BUDGET="$MAX_TOTAL_DB_BUDGET" \
    EXPECTED_ALL_SERVICES="$EXPECTED_ALL_SERVICES" \
    node - <<'EOF'
const fs = require("fs");
const cfg = JSON.parse(fs.readFileSync(process.env.COMPOSE_JSON_FILE, "utf8"));
const services = cfg.services || {};
const names = Object.keys(services);
const expectedAll = Number(process.env.EXPECTED_ALL_SERVICES);

const missingHc = names.filter((name) => {
  const hc = services[name].healthcheck;
  return !hc || hc.disable === true || !hc.test || hc.test.length === 0;
});
if (missingHc.length > 0 || names.length !== expectedAll) {
  console.error(`[FAIL] Healthcheck coverage ${names.length - missingHc.length}/${names.length}; missing: ${missingHc.join(", ")}`);
  process.exit(1);
}
console.log(`[PASS] Healthcheck coverage: ${names.length}/${expectedAll} (100%)`);

let hikariSum = 0;
let kcPool = 0;
for (const [name, svc] of Object.entries(services)) {
  const env = svc.environment || {};
  if (env.SPRING_DATASOURCE_HIKARI_MAXIMUM_POOL_SIZE !== undefined) {
    hikariSum += Number(env.SPRING_DATASOURCE_HIKARI_MAXIMUM_POOL_SIZE);
  }
  if (name === "identity" && env.KC_DB_POOL_MAX_SIZE !== undefined) {
    kcPool = Number(env.KC_DB_POOL_MAX_SIZE);
  }
}

const pgCmd = Array.isArray(services.postgres?.command)
  ? services.postgres.command.join(" ")
  : String(services.postgres?.command || "");
const maxConnMatch = pgCmd.match(/max_connections=(\d+)/);
const maxConnections = maxConnMatch ? Number(maxConnMatch[1]) : 0;

const adminHeadroom = Number(process.env.ADMIN_HEADROOM);
const totalBudget = hikariSum + kcPool + adminHeadroom;
const maxHikari = Number(process.env.MAX_HIKARI_POOL_SUM);
const maxKc = Number(process.env.MAX_KEYCLOAK_POOL);
const maxTotal = Number(process.env.MAX_TOTAL_DB_BUDGET);

if (hikariSum > maxHikari || kcPool === 0 || kcPool > maxKc || totalBudget > maxTotal || maxConnections < 150) {
  console.error(
    `[FAIL] DB connection budget exceeded: Hikari=${hikariSum} (max ${maxHikari}), Keycloak=${kcPool} (max ${maxKc}), total=${totalBudget} (max ${maxTotal}), postgres max_connections=${maxConnections}`
  );
  process.exit(1);
}
console.log(`[PASS] DB pool budget: Hikari=${hikariSum} + Keycloak=${kcPool} + admin=${adminHeadroom} = ${totalBudget}/${maxConnections}`);

for (const wsSvc of ["telemetry-gateway-service", "safety-service"]) {
  const wsEnv = services[wsSvc]?.environment || {};
  const wsAuth = wsEnv.WS_REQUIRE_AUTH;
  if (String(wsAuth).toLowerCase() !== "true") {
    console.error(`[FAIL] Service '${wsSvc}' must enforce WS_REQUIRE_AUTH=true (got: ${wsAuth})`);
    process.exit(1);
  }
}
console.log("[PASS] WebSocket auth enforced: WS_REQUIRE_AUTH=true on telemetry-gateway-service & safety-service");

const bffEnv = services["backoffice-bff"]?.environment || {};
if (bffEnv.API_GATEWAY_URL && String(bffEnv.API_GATEWAY_URL).includes("nginx")) {
  console.error(`[FAIL] backoffice-bff must route directly to the 6 backend services without API_GATEWAY_URL=${bffEnv.API_GATEWAY_URL}`);
  process.exit(1);
}
console.log("[PASS] Zero BFF->Nginx double-hop verified");
EOF
  elif command -v python3 >/dev/null 2>&1; then
    COMPOSE_JSON_FILE="$COMPOSE_JSON_FILE" \
    MAX_HIKARI_POOL_SUM="$MAX_HIKARI_POOL_SUM" \
    MAX_KEYCLOAK_POOL="$MAX_KEYCLOAK_POOL" \
    ADMIN_HEADROOM="$ADMIN_HEADROOM" \
    MAX_TOTAL_DB_BUDGET="$MAX_TOTAL_DB_BUDGET" \
    EXPECTED_ALL_SERVICES="$EXPECTED_ALL_SERVICES" \
    python3 - <<'EOF'
import json, os, re, sys
with open(os.environ["COMPOSE_JSON_FILE"], "r", encoding="utf-8") as f:
    cfg = json.load(f)
services = cfg.get("services") or {}
names = list(services.keys())
expected_all = int(os.environ["EXPECTED_ALL_SERVICES"])
missing_hc = [n for n in names if not (services[n].get("healthcheck") or {}).get("test")]
if missing_hc or len(names) != expected_all:
    print(f"[FAIL] Healthcheck coverage {len(names) - len(missing_hc)}/{len(names)}; missing: {', '.join(missing_hc)}", file=sys.stderr)
    sys.exit(1)
print(f"[PASS] Healthcheck coverage: {len(names)}/{expected_all} (100%)")
hikari_sum = sum(int((s.get("environment") or {}).get("SPRING_DATASOURCE_HIKARI_MAXIMUM_POOL_SIZE", 0)) for s in services.values())
kc_pool = int(((services.get("identity") or {}).get("environment") or {}).get("KC_DB_POOL_MAX_SIZE", 0))
pg_cmd = services.get("postgres", {}).get("command", "")
if isinstance(pg_cmd, list):
    pg_cmd = " ".join(pg_cmd)
m = re.search(r"max_connections=(\d+)", str(pg_cmd))
max_conn = int(m.group(1)) if m else 0
admin_headroom = int(os.environ["ADMIN_HEADROOM"])
total_budget = hikari_sum + kc_pool + admin_headroom
if hikari_sum > int(os.environ["MAX_HIKARI_POOL_SUM"]) or kc_pool == 0 or kc_pool > int(os.environ["MAX_KEYCLOAK_POOL"]) or total_budget > int(os.environ["MAX_TOTAL_DB_BUDGET"]) or max_conn < 150:
    print(f"[FAIL] DB connection budget exceeded: Hikari={hikari_sum}, KC={kc_pool}, total={total_budget}/{max_conn}", file=sys.stderr)
    sys.exit(1)
print(f"[PASS] DB pool budget: Hikari={hikari_sum} + Keycloak={kc_pool} + admin={admin_headroom} = {total_budget}/{max_conn}")

for ws_svc in ("telemetry-gateway-service", "safety-service"):
    ws_auth = ((services.get(ws_svc) or {}).get("environment") or {}).get("WS_REQUIRE_AUTH")
    if str(ws_auth).lower() != "true":
        print(f"[FAIL] Service '{ws_svc}' must enforce WS_REQUIRE_AUTH=true (got: {ws_auth})", file=sys.stderr)
        sys.exit(1)
print("[PASS] WebSocket auth enforced: WS_REQUIRE_AUTH=true on telemetry-gateway-service & safety-service")

bff_env = (services.get("backoffice-bff") or {}).get("environment") or {}
if "nginx" in str(bff_env.get("API_GATEWAY_URL", "")):
    print(f"[FAIL] backoffice-bff must route directly to the 6 backend services without API_GATEWAY_URL={bff_env.get('API_GATEWAY_URL')}", file=sys.stderr)
    sys.exit(1)
print("[PASS] Zero BFF->Nginx double-hop verified")
EOF
  fi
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

# 3. Detect hardcoded default passwords / insecure credential fallbacks
while IFS= read -r match; do
  [[ -n "$match" ]] && report_issue "Hardcoded/default credential pattern: $match"
done < <(grep -nE 'PASSWORD.*(:-admin|: *admin|:-password|: *password)' "$COMPOSE_FILE" || true)

# 4. Detect hardcoded container_name (prevents parallel compose projects / scaling)
while IFS= read -r match; do
  [[ -n "$match" ]] && report_issue "Hardcoded container_name: $match"
done < <(grep -nE '^[[:space:]]*container_name:' "$COMPOSE_FILE" || true)

# 5. Detect Keycloak dev mode flag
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
