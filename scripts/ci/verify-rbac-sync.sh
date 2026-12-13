#!/usr/bin/env bash
set -euo pipefail

# Verify RBAC role consistency across Keycloak realm-export.json, backend
# Spring Security @PreAuthorize annotations, and backoffice RBAC definitions.
# Modes:
#   default (baseline): validates source files exist and reports role drift as
#                       warnings (exit 0).
#   --strict          : fails (exit 1) on any role drift (enable in P0.2+).

STRICT=0
REALM_FILE="identity/realm-export.json"
RBAC_TS_FILE="backoffice/src/utils/auth/rbac.ts"
PERMS_TS_FILE="backoffice/src/hooks/usePermissions.ts"

while [[ $# -gt 0 ]]; do
  case "$1" in
    --strict)
      STRICT=1
      shift
      ;;
    -h|--help)
      echo "Usage: $0 [--strict]"
      exit 0
      ;;
    *)
      echo "Unknown option: $1" >&2
      exit 2
      ;;
  esac
done

for required in "$REALM_FILE" "$RBAC_TS_FILE" "$PERMS_TS_FILE"; do
  if [[ ! -f "$required" ]]; then
    echo "[ERROR] Required RBAC source file not found: $required" >&2
    exit 1
  fi
done

echo "=== RBAC Sync Check ==="

# Use node (or python3) to parse JSON & extract roles deterministically across OSes.
if command -v node >/dev/null 2>&1; then
  RUNNER="node"
elif command -v python3 >/dev/null 2>&1; then
  RUNNER="python3"
else
  echo "[ERROR] Either node or python3 is required to run verify-rbac-sync.sh." >&2
  exit 1
fi

if [[ "$RUNNER" == "node" ]]; then
  STRICT="$STRICT" node - <<'EOF'
const fs = require("fs");
const path = require("path");

const strict = process.env.STRICT === "1";
const SYSTEM_ROLES = new Set(["uma_authorization", "offline_access"]);

// 1. Keycloak realm roles
const realmJson = JSON.parse(fs.readFileSync("identity/realm-export.json", "utf8"));
const realmRoles = new Set(
  ((realmJson.roles && realmJson.roles.realm) || [])
    .map((r) => String(r.name || "").trim().toLowerCase())
    .filter((r) => r && !SYSTEM_ROLES.has(r) && !r.startsWith("default-roles-"))
);

// 2. Backend @PreAuthorize roles across all Java modules
const backendRoles = new Set();
function walkJava(dir) {
  if (!fs.existsSync(dir)) return;
  for (const entry of fs.readdirSync(dir, { withFileTypes: true })) {
    if (entry.name === "node_modules" || entry.name === "target" || entry.name === ".git") continue;
    const full = path.join(dir, entry.name);
    if (entry.isDirectory()) {
      walkJava(full);
    } else if (entry.name.endsWith(".java")) {
      const content = fs.readFileSync(full, "utf8");
      const matches = content.matchAll(/has(?:Any)?Role\(([^)]+)\)/g);
      for (const m of matches) {
        for (const r of m[1].matchAll(/['"]([a-zA-Z0-9_-]+)['"]/g)) {
          backendRoles.add(r[1].toLowerCase());
        }
      }
    }
  }
}
walkJava(".");

// 3. Backoffice RBAC roles (rbac.ts ROLE_PRIORITY + usePermissions.ts normalizedRoles.has)
const backofficeRoles = new Set();
const rbacContent = fs.readFileSync("backoffice/src/utils/auth/rbac.ts", "utf8");
const prioMatch = rbacContent.match(/ROLE_PRIORITY\s*=\s*\[([\s\S]*?)\]/);
if (prioMatch) {
  for (const r of prioMatch[1].matchAll(/["']([a-zA-Z0-9_-]+)["']/g)) {
    backofficeRoles.add(r[1].toLowerCase());
  }
}
const permsContent = fs.readFileSync("backoffice/src/hooks/usePermissions.ts", "utf8");
for (const r of permsContent.matchAll(/normalizedRoles\.has\(\s*["']([a-zA-Z0-9_-]+)["']\s*\)/g)) {
  backofficeRoles.add(r[1].toLowerCase());
}

console.log(`Keycloak realm roles (${realmRoles.size}): ${[...realmRoles].sort().join(", ")}`);
console.log(`Backend @PreAuthorize roles (${backendRoles.size}): ${[...backendRoles].sort().join(", ")}`);
console.log(`Backoffice RBAC roles (${backofficeRoles.size}): ${[...backofficeRoles].sort().join(", ")}`);

const drifts = [];
for (const r of [...backendRoles].sort()) {
  if (!realmRoles.has(r)) {
    drifts.push(`Backend role '${r}' is missing from identity/realm-export.json`);
  }
}
for (const r of [...backofficeRoles].sort()) {
  if (!realmRoles.has(r)) {
    drifts.push(`Backoffice role '${r}' is missing from identity/realm-export.json`);
  }
}

if (drifts.length > 0) {
  const tag = strict ? "FAIL" : "BASELINE WARN";
  for (const d of drifts) {
    console.log(`[${tag}] ${d}`);
  }
  if (strict) {
    console.error(`[FAIL] RBAC sync failed with ${drifts.length} drift(s).`);
    process.exit(1);
  }
  console.log(`[INFO] Baseline mode: recorded ${drifts.length} known RBAC drift(s) (TODO(P0.2): reconcile roles & enable --strict).`);
} else {
  console.log("[PASS] All backend and backoffice roles are synchronized with identity/realm-export.json.");
}
EOF
else
  STRICT="$STRICT" python3 - <<'EOF'
import json, os, re, sys

strict = os.environ.get("STRICT") == "1"
system_roles = {"uma_authorization", "offline_access"}

with open("identity/realm-export.json", "r", encoding="utf-8") as f:
    realm = json.load(f)

realm_roles = {
    str(r.get("name", "")).strip().lower()
    for r in realm.get("roles", {}).get("realm", [])
    if r.get("name")
}
realm_roles = {r for r in realm_roles if r not in system_roles and not r.startswith("default-roles-")}

backend_roles = set()
for root, dirs, files in os.walk("."):
    dirs[:] = [d for d in dirs if d not in {"node_modules", "target", ".git"}]
    for name in files:
        if name.endswith(".java"):
            with open(os.path.join(root, name), "r", encoding="utf-8", errors="ignore") as f:
                content = f.read()
            for m in re.finditer(r"has(?:Any)?Role\(([^)]+)\)", content):
                for r in re.finditer(r"['\"]([a-zA-Z0-9_-]+)['\"]", m.group(1)):
                    backend_roles.add(r.group(1).lower())

backoffice_roles = set()
with open("backoffice/src/utils/auth/rbac.ts", "r", encoding="utf-8") as f:
    rbac = f.read()
m = re.search(r"ROLE_PRIORITY\s*=\s*\[([\s\S]*?)\]", rbac)
if m:
    for r in re.finditer(r"['\"]([a-zA-Z0-9_-]+)['\"]", m.group(1)):
        backoffice_roles.add(r.group(1).lower())

with open("backoffice/src/hooks/usePermissions.ts", "r", encoding="utf-8") as f:
    perms = f.read()
for r in re.finditer(r"normalizedRoles\.has\(\s*['\"]([a-zA-Z0-9_-]+)['\"]\s*\)", perms):
    backoffice_roles.add(r.group(1).lower())

print(f"Keycloak realm roles ({len(realm_roles)}): {', '.join(sorted(realm_roles))}")
print(f"Backend @PreAuthorize roles ({len(backend_roles)}): {', '.join(sorted(backend_roles))}")
print(f"Backoffice RBAC roles ({len(backoffice_roles)}): {', '.join(sorted(backoffice_roles))}")

drifts = []
for r in sorted(backend_roles):
    if r not in realm_roles:
        drifts.append(f"Backend role '{r}' is missing from identity/realm-export.json")
for r in sorted(backoffice_roles):
    if r not in realm_roles:
        drifts.append(f"Backoffice role '{r}' is missing from identity/realm-export.json")

if drifts:
    tag = "FAIL" if strict else "BASELINE WARN"
    for d in drifts:
        print(f"[{tag}] {d}")
    if strict:
        print(f"[FAIL] RBAC sync failed with {len(drifts)} drift(s).", file=sys.stderr)
        sys.exit(1)
    print(f"[INFO] Baseline mode: recorded {len(drifts)} known RBAC drift(s) (TODO(P0.2): reconcile roles & enable --strict).")
else:
    print("[PASS] All backend and backoffice roles are synchronized with identity/realm-export.json.")
EOF
fi
