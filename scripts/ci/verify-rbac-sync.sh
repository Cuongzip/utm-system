#!/usr/bin/env bash
set -euo pipefail

# Verify RBAC role and capability consistency across:
#   1. identity/realm-export.json (Keycloak realm roles)
#   2. utm-contracts UtmRole enum
#   3. Backend Spring Security @PreAuthorize annotations across all Java services
#   4. backoffice-bff BffCapabilityMatrix (authoritative /api/v1/bff/auth/capabilities)
#   5. backoffice/src/utils/auth/rbac.ts & usePermissions.ts
# Modes:
#   default  : reports drift as warnings (exit 0)
#   --strict : fails (exit 1) on any role or capability drift

STRICT=0
REALM_FILE="identity/realm-export.json"
UTM_ROLE_FILE="utm-contracts/src/main/java/com/utm/contracts/security/UtmRole.java"
BFF_MATRIX_FILE="backoffice-bff/src/main/java/com/utm/backofficebff/service/BffCapabilityMatrix.java"
AIRSPACE_CTRL_FILE="registry-service/src/main/java/com/utm/registry/airspace/api/controller/AirspaceController.java"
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

for required in "$REALM_FILE" "$UTM_ROLE_FILE" "$BFF_MATRIX_FILE" "$AIRSPACE_CTRL_FILE" "$RBAC_TS_FILE" "$PERMS_TS_FILE"; do
  if [[ ! -f "$required" ]]; then
    echo "[ERROR] Required RBAC source file not found: $required" >&2
    exit 1
  fi
done

echo "=== RBAC Sync Check ==="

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
const FORBIDDEN_ROLES = new Set(["operator", "flight_operator", "viewer"]);
const EXPECTED_CANONICAL = ["admin", "atc", "hub_operator", "pilot"];
const ENUM_TO_ROLE = {
  ADMIN: "admin",
  ATC: "atc",
  HUB_OPERATOR: "hub_operator",
  PILOT: "pilot",
};

const drifts = [];

// 1. Keycloak realm roles
const realmJson = JSON.parse(fs.readFileSync("identity/realm-export.json", "utf8"));
const realmRoles = new Set(
  ((realmJson.roles && realmJson.roles.realm) || [])
    .map((r) => String(r.name || "").trim().toLowerCase())
    .filter((r) => r && !SYSTEM_ROLES.has(r) && !r.startsWith("default-roles-"))
);

// 2. UtmRole.java canonical roles
const utmRoleContent = fs.readFileSync(
  "utm-contracts/src/main/java/com/utm/contracts/security/UtmRole.java",
  "utf8"
);
const utmRoles = new Set();
for (const m of utmRoleContent.matchAll(/ROLE_NAME_[A-Z_]+\s*=\s*"([a-z0-9_-]+)"/g)) {
  utmRoles.add(m[1].toLowerCase());
}

// 3. Backend @PreAuthorize roles across all production Java files
const backendRoles = new Set();
function walkJava(dir) {
  if (!fs.existsSync(dir)) return;
  for (const entry of fs.readdirSync(dir, { withFileTypes: true })) {
    if (entry.name === "node_modules" || entry.name === "target" || entry.name === ".git") continue;
    const full = path.join(dir, entry.name);
    if (entry.isDirectory()) {
      walkJava(full);
    } else if (entry.name.endsWith(".java") && full.replace(/\\/g, "/").includes("/src/main/")) {
      const content = fs.readFileSync(full, "utf8");
      for (const m of content.matchAll(/has(?:Any)?Role\(([^)]+)\)/g)) {
        for (const r of m[1].matchAll(/['"]([a-zA-Z0-9_-]+)['"]/g)) {
          backendRoles.add(r[1].toLowerCase());
        }
      }
    }
  }
}
walkJava(".");

// 4. BFF BffCapabilityMatrix.java
const bffMatrixContent = fs.readFileSync(
  "backoffice-bff/src/main/java/com/utm/backofficebff/service/BffCapabilityMatrix.java",
  "utf8"
);
const bffCapabilities = new Map();
for (const m of bffMatrixContent.matchAll(
  /matrix\.put\(\s*"([a-zA-Z0-9_]+)"\s*,\s*EnumSet\.of\(([^)]+)\)\s*\)/g
)) {
  const cap = m[1];
  const roles = [];
  for (const r of m[2].matchAll(/UtmRole\.([A-Z_]+)/g)) {
    const mapped = ENUM_TO_ROLE[r[1]];
    if (!mapped) {
      drifts.push(`Unknown UtmRole enum '${r[1]}' in BffCapabilityMatrix for '${cap}'`);
    } else {
      roles.push(mapped);
    }
  }
  bffCapabilities.set(cap, [...new Set(roles)].sort());
}

// 5. Backoffice rbac.ts & usePermissions.ts
const rbacContent = fs.readFileSync("backoffice/src/utils/auth/rbac.ts", "utf8");
const permsContent = fs.readFileSync("backoffice/src/hooks/usePermissions.ts", "utf8");
const backofficeRoles = new Set();
for (const arrName of ["STANDARD_ROLES", "ROLE_PRIORITY"]) {
  const arrMatch = rbacContent.match(new RegExp(`${arrName}[^=]*=\\s*\\[([\\s\\S]*?)\\]`));
  if (arrMatch) {
    for (const r of arrMatch[1].matchAll(/["']([a-zA-Z0-9_-]+)["']/g)) {
      backofficeRoles.add(r[1].toLowerCase());
    }
  }
}
for (const r of permsContent.matchAll(/roleSet\.has\(\s*["']([a-zA-Z0-9_-]+)["']\s*\)/g)) {
  backofficeRoles.add(r[1].toLowerCase());
}

const tsCapabilities = new Map();
const capBlockMatch = rbacContent.match(/CAPABILITY_ROLES\s*=\s*\{([\s\S]*?)\}\s*as const/);
if (!capBlockMatch) {
  drifts.push("CAPABILITY_ROLES map not found in backoffice/src/utils/auth/rbac.ts");
} else {
  for (const m of capBlockMatch[1].matchAll(/([a-zA-Z0-9_]+)\s*:\s*\[([^\]]*)\]/g)) {
    const cap = m[1];
    const roles = [];
    for (const r of m[2].matchAll(/["']([a-zA-Z0-9_-]+)["']/g)) {
      roles.push(r[1].toLowerCase());
    }
    tsCapabilities.set(cap, [...new Set(roles)].sort());
  }
}

// 6. Verify Airspace Q3-A backend controller parity
const airspaceContent = fs.readFileSync(
  "registry-service/src/main/java/com/utm/registry/airspace/api/controller/AirspaceController.java",
  "utf8"
);
const airspaceChecks = [
  { method: "POST /zones", pattern: /@PostMapping\("\/zones"\)\s*@PreAuthorize\("hasAnyRole\('admin',\s*'atc'\)"\)/, cap: "canCreateAirspaceZone", expected: ["admin", "atc"] },
  { method: "PUT /zones/{id}", pattern: /@PutMapping\("\/zones\/\{id\}"\)\s*@PreAuthorize\("hasAnyRole\('admin',\s*'atc'\)"\)/, cap: "canEditAirspaceZone", expected: ["admin", "atc"] },
  { method: "DELETE /zones/{id}", pattern: /@DeleteMapping\("\/zones\/\{id\}"\)\s*@PreAuthorize\("hasRole\('admin'\)"\)/, cap: "canDeleteAirspaceZone", expected: ["admin"] },
];
for (const check of airspaceChecks) {
  if (!check.pattern.test(airspaceContent)) {
    drifts.push(`AirspaceController ${check.method} @PreAuthorize drifted from Q3-A contract (${check.expected.join(", ")})`);
  }
  const bffRoles = bffCapabilities.get(check.cap) || [];
  if (bffRoles.join(",") !== check.expected.join(",")) {
    drifts.push(`BffCapabilityMatrix '${check.cap}' (${bffRoles.join(", ")}) drifted from Q3-A contract (${check.expected.join(", ")})`);
  }
}

console.log(`Keycloak realm roles (${realmRoles.size}): ${[...realmRoles].sort().join(", ")}`);
console.log(`UtmRole enum roles (${utmRoles.size}): ${[...utmRoles].sort().join(", ")}`);
console.log(`Backend @PreAuthorize roles (${backendRoles.size}): ${[...backendRoles].sort().join(", ")}`);
console.log(`Backoffice RBAC roles (${backofficeRoles.size}): ${[...backofficeRoles].sort().join(", ")}`);
console.log(`BFF capabilities (${bffCapabilities.size}) vs Backoffice fallback (${tsCapabilities.size})`);

if ([...realmRoles].sort().join(",") !== EXPECTED_CANONICAL.join(",")) {
  drifts.push(`Keycloak realm roles [${[...realmRoles].sort().join(", ")}] do not match canonical 4 roles [${EXPECTED_CANONICAL.join(", ")}]`);
}
if ([...utmRoles].sort().join(",") !== EXPECTED_CANONICAL.join(",")) {
  drifts.push(`UtmRole.java roles [${[...utmRoles].sort().join(", ")}] do not match canonical 4 roles [${EXPECTED_CANONICAL.join(", ")}]`);
}
if ([...backofficeRoles].sort().join(",") !== EXPECTED_CANONICAL.join(",")) {
  drifts.push(`Backoffice roles [${[...backofficeRoles].sort().join(", ")}] do not match canonical 4 roles [${EXPECTED_CANONICAL.join(", ")}]`);
}
for (const r of [...backendRoles].sort()) {
  if (!realmRoles.has(r) || FORBIDDEN_ROLES.has(r)) {
    drifts.push(`Backend @PreAuthorize role '${r}' is missing from canonical Keycloak realm roles`);
  }
}
for (const r of [...backofficeRoles].sort()) {
  if (!realmRoles.has(r) || FORBIDDEN_ROLES.has(r)) {
    drifts.push(`Backoffice role '${r}' is missing from canonical Keycloak realm roles`);
  }
}

if (bffCapabilities.size === 0) {
  drifts.push("BffCapabilityMatrix.java parsed 0 capabilities");
}
for (const [cap, bffRoles] of bffCapabilities.entries()) {
  if (!tsCapabilities.has(cap)) {
    drifts.push(`Capability '${cap}' exists in BffCapabilityMatrix.java but is missing in backoffice/src/utils/auth/rbac.ts`);
  } else {
    const tsRoles = tsCapabilities.get(cap);
    if (bffRoles.join(",") !== tsRoles.join(",")) {
      drifts.push(`Capability '${cap}' role drift: BFF=[${bffRoles.join(", ")}] vs Backoffice=[${tsRoles.join(", ")}]`);
    }
  }
}
for (const cap of tsCapabilities.keys()) {
  if (!bffCapabilities.has(cap)) {
    drifts.push(`Capability '${cap}' exists in backoffice/src/utils/auth/rbac.ts but is missing in BffCapabilityMatrix.java`);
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
  console.log(`[INFO] Baseline mode: recorded ${drifts.length} RBAC drift(s).`);
} else {
  console.log("[PASS] All 5 RBAC layers (Keycloak, UtmRole, Backend @PreAuthorize, BFF Capabilities, Backoffice RBAC) are 100% synchronized.");
}
EOF
else
  STRICT="$STRICT" python3 - <<'EOF'
import json, os, re, sys

strict = os.environ.get("STRICT") == "1"
system_roles = {"uma_authorization", "offline_access"}
forbidden_roles = {"operator", "flight_operator", "viewer"}
expected_canonical = ["admin", "atc", "hub_operator", "pilot"]
enum_to_role = {
    "ADMIN": "admin",
    "ATC": "atc",
    "HUB_OPERATOR": "hub_operator",
    "PILOT": "pilot",
}

drifts = []

with open("identity/realm-export.json", "r", encoding="utf-8") as f:
    realm = json.load(f)
realm_roles = {
    str(r.get("name", "")).strip().lower()
    for r in realm.get("roles", {}).get("realm", [])
    if r.get("name")
}
realm_roles = {r for r in realm_roles if r not in system_roles and not r.startswith("default-roles-")}

with open("utm-contracts/src/main/java/com/utm/contracts/security/UtmRole.java", "r", encoding="utf-8") as f:
    utm_role_content = f.read()
utm_roles = {m.group(1).lower() for m in re.finditer(r'ROLE_NAME_[A-Z_]+\s*=\s*"([a-z0-9_-]+)"', utm_role_content)}

backend_roles = set()
for root, dirs, files in os.walk("."):
    dirs[:] = [d for d in dirs if d not in {"node_modules", "target", ".git"}]
    for name in files:
        if name.endswith(".java"):
            full = os.path.join(root, name).replace("\\", "/")
            if "/src/main/" not in full:
                continue
            with open(full, "r", encoding="utf-8", errors="ignore") as f:
                content = f.read()
            for m in re.finditer(r"has(?:Any)?Role\(([^)]+)\)", content):
                for r in re.finditer(r"['\"]([a-zA-Z0-9_-]+)['\"]", m.group(1)):
                    backend_roles.add(r.group(1).lower())

with open("backoffice-bff/src/main/java/com/utm/backofficebff/service/BffCapabilityMatrix.java", "r", encoding="utf-8") as f:
    bff_content = f.read()
bff_caps = {}
for m in re.finditer(r'matrix\.put\(\s*"([a-zA-Z0-9_]+)"\s*,\s*EnumSet\.of\(([^)]+)\)\s*\)', bff_content):
    cap = m.group(1)
    roles = []
    for r in re.finditer(r"UtmRole\.([A-Z_]+)", m.group(2)):
        mapped = enum_to_role.get(r.group(1))
        if not mapped:
            drifts.append(f"Unknown UtmRole enum '{r.group(1)}' in BffCapabilityMatrix for '{cap}'")
        else:
            roles.append(mapped)
    bff_caps[cap] = sorted(set(roles))

with open("backoffice/src/utils/auth/rbac.ts", "r", encoding="utf-8") as f:
    rbac_content = f.read()
with open("backoffice/src/hooks/usePermissions.ts", "r", encoding="utf-8") as f:
    perms_content = f.read()

backoffice_roles = set()
for arr_name in ("STANDARD_ROLES", "ROLE_PRIORITY"):
    m = re.search(rf"{arr_name}[^=]*=\s*\[([\s\S]*?)\]", rbac_content)
    if m:
        for r in re.finditer(r"['\"]([a-zA-Z0-9_-]+)['\"]", m.group(1)):
            backoffice_roles.add(r.group(1).lower())
for r in re.finditer(r"roleSet\.has\(\s*['\"]([a-zA-Z0-9_-]+)['\"]\s*\)", perms_content):
    backoffice_roles.add(r.group(1).lower())

ts_caps = {}
cap_block = re.search(r"CAPABILITY_ROLES\s*=\s*\{([\s\S]*?)\}\s*as const", rbac_content)
if not cap_block:
    drifts.append("CAPABILITY_ROLES map not found in backoffice/src/utils/auth/rbac.ts")
else:
    for m in re.finditer(r"([a-zA-Z0-9_]+)\s*:\s*\[([^\]]*)\]", cap_block.group(1)):
        cap = m.group(1)
        roles = [r.group(1).lower() for r in re.finditer(r"['\"]([a-zA-Z0-9_-]+)['\"]", m.group(2))]
        ts_caps[cap] = sorted(set(roles))

with open("registry-service/src/main/java/com/utm/registry/airspace/api/controller/AirspaceController.java", "r", encoding="utf-8") as f:
    airspace_content = f.read()
for label, pat, cap, expected in [
    ("POST /zones", r'@PostMapping\("/zones"\)\s*@PreAuthorize\("hasAnyRole\(\'admin\',\s*\'atc\'\)"\)', "canCreateAirspaceZone", ["admin", "atc"]),
    ("PUT /zones/{id}", r'@PutMapping\("/zones/\{id\}"\)\s*@PreAuthorize\("hasAnyRole\(\'admin\',\s*\'atc\'\)"\)', "canEditAirspaceZone", ["admin", "atc"]),
    ("DELETE /zones/{id}", r'@DeleteMapping\("/zones/\{id\}"\)\s*@PreAuthorize\("hasRole\(\'admin\'\)"\)', "canDeleteAirspaceZone", ["admin"]),
]:
    if not re.search(pat, airspace_content):
        drifts.append(f"AirspaceController {label} @PreAuthorize drifted from Q3-A contract ({', '.join(expected)})")
    if bff_caps.get(cap, []) != expected:
        drifts.append(f"BffCapabilityMatrix '{cap}' ({', '.join(bff_caps.get(cap, []))}) drifted from Q3-A contract ({', '.join(expected)})")

print(f"Keycloak realm roles ({len(realm_roles)}): {', '.join(sorted(realm_roles))}")
print(f"UtmRole enum roles ({len(utm_roles)}): {', '.join(sorted(utm_roles))}")
print(f"Backend @PreAuthorize roles ({len(backend_roles)}): {', '.join(sorted(backend_roles))}")
print(f"Backoffice RBAC roles ({len(backoffice_roles)}): {', '.join(sorted(backoffice_roles))}")
print(f"BFF capabilities ({len(bff_caps)}) vs Backoffice fallback ({len(ts_caps)})")

if sorted(realm_roles) != expected_canonical:
    drifts.append(f"Keycloak realm roles {sorted(realm_roles)} do not match canonical 4 roles {expected_canonical}")
if sorted(utm_roles) != expected_canonical:
    drifts.append(f"UtmRole.java roles {sorted(utm_roles)} do not match canonical 4 roles {expected_canonical}")
if sorted(backoffice_roles) != expected_canonical:
    drifts.append(f"Backoffice roles {sorted(backoffice_roles)} do not match canonical 4 roles {expected_canonical}")
for r in sorted(backend_roles):
    if r not in realm_roles or r in forbidden_roles:
        drifts.append(f"Backend @PreAuthorize role '{r}' is missing from canonical Keycloak realm roles")
for r in sorted(backoffice_roles):
    if r not in realm_roles or r in forbidden_roles:
        drifts.append(f"Backoffice role '{r}' is missing from canonical Keycloak realm roles")

if not bff_caps:
    drifts.append("BffCapabilityMatrix.java parsed 0 capabilities")
for cap, b_roles in bff_caps.items():
    if cap not in ts_caps:
        drifts.append(f"Capability '{cap}' exists in BffCapabilityMatrix.java but is missing in backoffice/src/utils/auth/rbac.ts")
    elif b_roles != ts_caps[cap]:
        drifts.append(f"Capability '{cap}' role drift: BFF={b_roles} vs Backoffice={ts_caps[cap]}")
for cap in ts_caps:
    if cap not in bff_caps:
        drifts.append(f"Capability '{cap}' exists in backoffice/src/utils/auth/rbac.ts but is missing in BffCapabilityMatrix.java")

if drifts:
    tag = "FAIL" if strict else "BASELINE WARN"
    for d in drifts:
        print(f"[{tag}] {d}")
    if strict:
        print(f"[FAIL] RBAC sync failed with {len(drifts)} drift(s).", file=sys.stderr)
        sys.exit(1)
    print(f"[INFO] Baseline mode: recorded {len(drifts)} RBAC drift(s).")
else:
    print("[PASS] All 5 RBAC layers (Keycloak, UtmRole, Backend @PreAuthorize, BFF Capabilities, Backoffice RBAC) are 100% synchronized.")
EOF
fi
