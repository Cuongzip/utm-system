export const enGuideRegistryAssets = {
    registryAssetsSection: {
        heading: "Infrastructure Registry, Drones & Device Connectivity",
        lead: "Configure the foundational physical and cryptographic entities required before any Mission or Flight Plan can be filed: tenant Organizations, Vertiport Hubs, UAV Drone airframes, and X.509 mTLS telemetry devices.",
        organizations: {
            title: "1. Tenant Organizations",
            lead: "Every Vertiport Hub, Drone airframe, and fleet operator belongs to a registered Organization record used for ownership tracking, regulatory accountability, and airspace access rules.",
            ctaLabel: "Organizations",
            stepsHeading: "Step-by-step onboarding & governance",
            steps: [
                {
                    title: "Open Organizations and start registration",
                    detail: "Navigate to Planning & Assets > Organizations and click Register Organization (requires Admin role; other roles have read-only inspection access).",
                    result: "Opens the validated Organization registration modal.",
                },
                {
                    title: "Enter legal identity, code, and classification",
                    detail: "Provide the legal organization name, leave AUTO-GEN enabled for a standardized tracking code (or toggle it off to enter an aviation operator certificate code), and choose the classification type (operator, enterprise, partner, service_provider, regulatory, or authority).",
                    result: "Code uniqueness and character format (letters, numbers, hyphens, or underscores) are validated by the system.",
                },
                {
                    title: "Configure operational contact and save",
                    detail: "Fill primary contact email, phone, and headquarters address so airspace authorities and ATC know whom to reach during contingency events, then submit.",
                    result: "Organization becomes selectable as Owner on Drones and Operator on Vertiport Hubs.",
                },
                {
                    title: "Suspend or deactivate when revoking operations",
                    detail: "Use row actions to move an organization to Suspended during safety audits or Inactive when terminating a tenant contract instead of deleting historical records.",
                    result: "Preserves past Flight and Incident audit references while halting new asset onboarding.",
                },
            ],
            refHeading: "Organization fields, types & lifecycle statuses",
            fields: [
                {
                    field: "Organization Name & Code (name, code)",
                    rule: "Required · Auto-gen or 3-50 chars",
                    purpose:
                        "Identifies the legal operator across Drone ownership badges, Hub management headers, and Airspace allowedOrganizations exemption lists.",
                },
                {
                    field: "Organization Type (type)",
                    rule: "operator | enterprise | partner | service_provider | regulatory | authority",
                    purpose:
                        "Separates commercial UAV operators and enterprise cargo clients from civil/military regulatory authorities and UTM service providers.",
                },
                {
                    field: "Contact Metadata (email, phone, address)",
                    rule: "Structured contact object",
                    purpose:
                        "Surfaced in audit dossiers and emergency coordination so ATC can contact the accountable manager during airspace incidents.",
                },
            ],
            statuses: [
                {
                    status: "active",
                    code: "active",
                    meaning: "Approved organization cleared for normal UTM operations.",
                    impact: "Can own active Hubs and Drones and be whitelisted in conditional Airspace zones.",
                },
                {
                    status: "pending",
                    code: "pending",
                    meaning: "Newly submitted organization record awaiting initial review.",
                    impact: "Visible in the directory for setup preparation prior to full operational activation.",
                },
                {
                    status: "pending_verification",
                    code: "pending_verification",
                    meaning:
                        "Credentials or aviation operator certificates are under compliance verification.",
                    impact: "Holds operational clearance until Admin switches status to Active.",
                },
                {
                    status: "suspended",
                    code: "suspended",
                    meaning:
                        "Temporarily halted due to compliance audit, safety violation, or expired permit.",
                    impact: "Flags owned assets for operator review and blocks new commercial dispatch.",
                },
                {
                    status: "inactive",
                    code: "inactive",
                    meaning: "Deactivated organization no longer operating in the network.",
                    impact: "Retained strictly for historical flight logs and regulatory audit trails.",
                },
            ],
        },
        hubs: {
            title: "2. Vertiport Hubs",
            lead: "Vertiport Hubs define takeoff, landing, and charging stations along with their surrounding 3D terminal protection airspace cylinders and FAA AC 150/5390-2D physical pad geometry.",
            ctaLabel: "Vertiport Hubs",
            stepsHeading: "Step-by-step hub creation & 3D coordinate placement",
            steps: [
                {
                    title: "Inspect capacity in Split or Table view",
                    detail: "Open Planning & Assets > Hubs. Use Split view to inspect the table alongside the 3D Cesium cylinder preview, or switch to Table view for bulk geometry and load auditing.",
                    result: "Top KPI strip displays Total Hubs, Active Hubs, Maintenance/Inactive count, and live Pad Load / Capacity.",
                },
                {
                    title: "Place exact coordinates on the Cesium map",
                    detail: "Click Add Hub (Admin) or Edit Specifications (Admin / Hub Operator). Enter latitude, longitude, and ground elevation (altitudeMsl), or activate Click map to place coordinates and click directly on the landing pad imagery.",
                    result: "Anchors Mission departure/arrival waypoints and sets the terrain elevation datum for terminal transitions.",
                },
                {
                    title: "Configure concurrent pad capacity and protection cylinder",
                    detail: "Set Max Simultaneous Drones (default 10 pads), Airspace Radius (default 1500 m), and Airspace Floor / Ceiling (default 0 m to 120 m) plus approach and departure bearings.",
                    result: "Draws the 3D terminal cylinder on tactical maps and gates Fleet pad occupancy alerts.",
                },
                {
                    title: "Enter FAA AC 150/5390-2D physical pad dimensions",
                    detail: "Specify Vertiport Class (General aviation, Transport, Hospital, eVTOL vertiport, Cargo UAS), Controlling Dimension D, Rotor/Propulsion RD, TLOF diameter, FATO diameter, Safety Area width, surface slope %, wind cone, and EMI hazard flags.",
                    result: "Backend evaluates physical pad ratios and assigns Geometry pass or Geometry fail compliance badges.",
                },
            ],
            fieldsHeading: "Vertiport Hub fields & operational purpose",
            fields: [
                {
                    field: "Hub Code & Name (code, name)",
                    rule: "Auto-gen or 3-50 chars · Required name",
                    purpose:
                        "Primary station identifier (for example HUB-HAN-01) shown on Flight departure/arrival selectors, Fleet tables, and Weather Go/No-Go cards.",
                },
                {
                    field: "Coordinates & Ground Elevation (location, altitudeMsl)",
                    rule: "WGS84 lat/lng + meters MSL",
                    purpose:
                        "Sets exact 3D takeoff/landing origin, computes great-circle leg distances, and converts between AGL and AMSL altitudes at the terminal.",
                },
                {
                    field: "Max Simultaneous Drones (maxSimultaneousDrones)",
                    rule: "Integer pad slots (default 10)",
                    purpose:
                        "Caps concurrent stationed and arriving UAVs; drives Pad Load % bars and triggers Fleet Rebalancing recommendations when capacity saturates or drops to Low stock.",
                },
                {
                    field: "Terminal Airspace Cylinder (airspaceRadius, airspaceFloor, airspaceCeiling)",
                    rule: "Meters (default 1500 m radius, 0-120 m)",
                    purpose:
                        "Defines the controlled terminal protection cylinder rendered in 3D around the vertiport for approach and departure separation.",
                },
                {
                    field: "Approach & Departure Bearings (approachBearingDeg, departureBearingDeg)",
                    rule: "0° to 360° magnetic/true",
                    purpose:
                        "Documents cleared ingress and egress headings to prevent head-on traffic conflicts near the landing pad.",
                },
                {
                    field: "FAA AC 150/5390-2D Geometry (controllingDimensionDM, tlofDiameterM, fatoDiameterM, safetyAreaWidthM, surfaceSlopePct)",
                    rule: "Meters & slope %",
                    purpose:
                        "Verifies that Touchdown and Liftoff (TLOF), Final Approach and Takeoff (FATO >= 1.5x to 2x D), and obstacle-free Safety Area meet airframe size limits.",
                },
                {
                    field: "Site Safety Flags (vertiportClass, windConeInstalled, emiHazardPresent)",
                    rule: "Classification & boolean checks",
                    purpose:
                        "Alerts pilots and ATC to hospital medevac priority pads, missing visual wind indicators, or electromagnetic interference (EMI) risks affecting compass/GNSS.",
                },
            ],
            statusesHeading: "Vertiport Hub & geometry compliance statuses",
            statuses: [
                {
                    status: "active",
                    code: "active",
                    meaning:
                        "Vertiport is operational and accepting departures, arrivals, and charging stopovers.",
                    impact: "Selectable in Mission/Flight editors, included in Weather Go/No-Go polling, and eligible for Fleet rebalancing.",
                },
                {
                    status: "maintenance",
                    code: "maintenance",
                    meaning:
                        "Pad surface, charging hardware, or ground sensors are undergoing scheduled maintenance.",
                    impact: "Blocks new routine Flight Plan departures/arrivals to this hub while keeping stationed inventory visible.",
                },
                {
                    status: "inactive",
                    code: "inactive",
                    meaning: "Vertiport is closed or decommissioned from active network service.",
                    impact: "Excluded from active route planning, auto-split charging stopovers, and Fleet transfer targets.",
                },
                {
                    status: "geometry_compliant",
                    code: "geometry_compliant",
                    meaning:
                        "TLOF, FATO, Safety Area, and slope ratios satisfy FAA AC 150/5390-2D thresholds for the declared D dimension.",
                    impact: "Clears airframes up to the hub's controlling dimension D without physical pad warnings.",
                },
                {
                    status: "geometry_non_compliant",
                    code: "geometry_non_compliant",
                    meaning:
                        "One or more pad dimensions or slope values fall below FAA AC 150/5390-2D safety ratios.",
                    impact: "Surfaces a red compliance warning during hub audit so Hub Operators restrict oversized UAVs or correct pad specs.",
                },
            ],
        },
        drones: {
            title: "3. Drones (UAV Airframe Registry)",
            lead: "Each Drone record stores far more than a tail number: its battery Wh, cruise/hover power draw, speed, wind limit, and MTOW directly drive pre-flight EnergyMath feasibility, Weather Go/No-Go, SORA ground risk, and Fleet auto-assignment.",
            ctaLabel: "Drone Registry",
            stepsHeading: "Step-by-step drone registration, calibration & lifecycle",
            steps: [
                {
                    title: "Open Drone Registry and register airframe identity",
                    detail: "Go to Planning & Assets > Drones and click Register Drone (Admin, Hub Operator, or Pilot). Enter Registration Number (or leave AUTO-GEN on), Manufacturer, Model, Serial Number, Owner Organization, and Home Hub.",
                    result: "Creates the airframe record and stations it at the selected Home Hub inventory.",
                },
                {
                    title: "Configure battery and payload core specs",
                    detail: "Enter Battery Capacity (Wh, default 400 Wh), Current Battery %, Battery Health % (SOH), and Max Payload (kg, default 2.5 kg).",
                    result: "Establishes usable energy (batteryCapacityWh * batteryHealthPct * currentBatteryPct) and maximum cargo weight check.",
                },
                {
                    title: "Calibrate Advanced Energy & Propulsion physics",
                    detail: "Expand Advanced Energy & Performance to enter Cruise Speed (m/s), Max Speed (m/s), Cruise Power (W), Hover Power (W), Max Altitude (m), and Wind Tolerance (m/s, default 12 m/s).",
                    result: "Feeds route feasibility energy calculations and weather crosswind Go/No-Go checks.",
                },
                {
                    title: "Complete Remote ID and Circular 78 regulatory fields",
                    detail: "Fill ANSI/CTA-2063-A Serial Number, Remote ID broadcast string, Vietnam Registration ID, Registration Authority (for example Cuc A05 or MND Exempt), Expiry date, and MTOW (kg) / MTOW Class.",
                    result: "Computes CTA-2063-A OK and Circular 78 OK compliance badges and sets kinetic energy inputs for SORA v2.5.",
                },
                {
                    title: "Link telemetry device and manage operational status",
                    detail: "Bind a tracking device in Connectivity (such as PX4-1), update status to Maintenance or Charging when grounded, or use Decommission (Admin only) to retire an airframe permanently.",
                    result: "Synchronizes dispatch availability across Flights, Missions, and Fleet Orchestration.",
                },
            ],
            fieldsHeading: "Every Drone field & what the system uses it for",
            fields: [
                {
                    field: "Registration Number (registrationNumber)",
                    rule: "Auto-gen or 3-50 chars (letters, numbers, hyphens, or underscores)",
                    purpose:
                        "Unique tail callsign displayed on 3D map labels, radar tracks, Flight logs, Conflict alerts, and C2 command audit records.",
                },
                {
                    field: "Manufacturer, Model & Serial (manufacturer, model, serialNumber)",
                    rule: "Required manufacturer & model",
                    purpose:
                        "Identifies airframe hardware family for maintenance scheduling, incident trend grouping, and Fleet inspection.",
                },
                {
                    field: "Owner Organization & Home Hub (ownerId, homeHubId, currentHubId)",
                    rule: "UUID links to Organization & Hub",
                    purpose:
                        "Governs tenant ownership, sets default return/stationing vertiport, and tells Fleet Orchestration which hub currently holds this aircraft.",
                },
                {
                    field: "Battery Capacity (batteryCapacityWh)",
                    rule: "Required · Watt-hours (Wh, e.g. 400 Wh)",
                    purpose:
                        "Nominal full-charge energy reservoir used by EnergyMath to calculate maximum flight endurance and post-landing safety reserve.",
                },
                {
                    field: "Current Battery & Battery Health (currentBatteryPct, batteryHealthPct)",
                    rule: "0% to 100% (charge & SOH)",
                    purpose:
                        "Scales down usable Wh when cells age (SOH < 100%) or when dispatching below 100% charge; Fleet auto-assignment prioritizes higher usable energy.",
                },
                {
                    field: "Cruise Power & Hover Power (cruisePowerW, hoverPowerW)",
                    rule: "Watts (W, e.g. 280 W cruise / 350 W hover)",
                    purpose:
                        "EnergyMath multiplies Cruise Power by horizontal leg travel time and Hover Power by climb, descent, loiter, and waypoint action durations to predict total Wh burn.",
                },
                {
                    field: "Cruise Speed & Max Speed (cruiseSpeedMs, maxSpeed)",
                    rule: "Meters/second (m/s, e.g. 15 m/s)",
                    purpose:
                        "Determines 4D waypoint arrival timestamps (ETA), total route duration, and upper velocity bounds for speed-adjustment deconfliction maneuvers.",
                },
                {
                    field: "Max Payload (maxPayload)",
                    rule: "Required · Kilograms (kg)",
                    purpose:
                        "Validated against Mission and Flight payloadWeightKg; airframes whose maxPayload is smaller than the mission cargo are automatically excluded from auto-assign.",
                },
                {
                    field: "Wind Tolerance (windToleranceMs)",
                    rule: "Meters/second (m/s, e.g. 12 m/s)",
                    purpose:
                        "Compared against live METAR/forecast wind speed and gusts at Departure and Arrival Hubs during Pre-Flight Briefing and Feasibility evaluation.",
                },
                {
                    field: "Max Altitude & Max Range (maxAltitude, maxRangeM, maxFlightTimeMin)",
                    rule: "Meters & minutes",
                    purpose:
                        "Enforces airframe ceiling and range envelope checks so pilots cannot file waypoints exceeding certified hardware limits.",
                },
                {
                    field: "Communication Protocol & Radio Freq (communicationProtocol, radioFrequencyMhz, capabilities)",
                    rule: "MAVLink/MQTT/ cellular & capability tags",
                    purpose:
                        "Matches Mission requiredCapabilities (such as thermal_camera, payload_release, bvlos) and documents C2 link spectrum.",
                },
                {
                    field: "CTA-2063-A Serial & Remote ID (cta2063SerialNumber, remoteId)",
                    rule: "ANSI/CTA-2063-A format",
                    purpose:
                        "Validates ASTM F3411 Direct/Network Remote ID physical serial formatting; unlocks the CTA-2063-A OK compliance badge.",
                },
                {
                    field: "VN Registration ID & Authority (vnRegistrationId, registrationAuthority, registrationExpiry)",
                    rule: "Cuc A05 / Police / MND / MPS / Foreign CAA",
                    purpose:
                        "Tracks national UAS permit compliance (Circular 78) and expiry dates; unlocks the Circular 78 OK badge and informs authority jurisdiction.",
                },
                {
                    field: "MTOW & MTOW Class (mtowKg, mtowClass)",
                    rule: "Micro <250g up to Large >150kg",
                    purpose:
                        "Determines regulatory weight tier and kinetic impact category used by the SORA v2.5 engine to compute Intrinsic Ground Risk Class (iGRC).",
                },
            ],
            statusesHeading: "Drone statuses: exact meaning & dispatch rules",
            statuses: [
                {
                    status: "available",
                    code: "available",
                    meaning: "Airframe is on pad, airworthy, and ready for immediate tasking.",
                    impact: "Eligible for manual Flight Plan selection, Mission Auto-Assign Best Drone, and Fleet Rebalancing transfers.",
                },
                {
                    status: "in_flight",
                    code: "in_flight",
                    meaning:
                        "Currently airborne executing an active Flight Plan or Fleet transfer leg.",
                    impact: "Locked against overlapping immediate dispatch; streams live telemetry on Operations Center, Control Center, and Cockpit.",
                },
                {
                    status: "charging",
                    code: "charging",
                    meaning: "Docked on a vertiport pad replenishing battery energy.",
                    impact: "Excluded from immediate takeoff until returned to Available (or scheduled after recharge turnaround minutes).",
                },
                {
                    status: "maintenance",
                    code: "maintenance",
                    meaning:
                        "Grounded for scheduled inspection, battery replacement, or post-incident repair.",
                    impact: "Hard-blocked from Flight Plan filing, Mission execution, and Fleet rebalancing until cleared back to Available.",
                },
                {
                    status: "offline",
                    code: "offline",
                    meaning: "Onboard telemetry unit is powered down or has no active heartbeat.",
                    impact: "Cannot receive live C2 commands until Connectivity link transitions to Online or Simulation session starts.",
                },
                {
                    status: "retired",
                    code: "retired",
                    meaning:
                        "Permanently decommissioned airframe (set via Admin Decommission action).",
                    impact: "Removed from all operational dropdowns and Fleet counts while preserving historical Flight and Incident audit links.",
                },
                {
                    status: "cta2063_verified",
                    code: "cta2063_verified / vn_reg_verified",
                    meaning:
                        "Regulatory verification badges indicating valid ANSI/CTA-2063-A serial and national registration ID.",
                    impact: "Displayed in Drone Registry compliance column; missing or malformed IDs show ID unverified for pre-flight review.",
                },
            ],
        },
        connectivity: {
            title: "4. Device Connectivity & X.509 PKI",
            lead: "Device Connectivity binds physical telemetry modems, GCS bridges, or PX4 SITL instances to registered Drones, authenticates them with 90-day RSA-2048 X.509 mTLS certificates, and controls adaptive telemetry reporting rates.",
            ctaLabel: "Device Connectivity",
            stepsHeading: "Step-by-step device pairing & certificate lifecycle",
            steps: [
                {
                    title: "Register device and link to a Drone",
                    detail: "Open Operations > Connectivity and click Register Device. Select the target Drone and enter the Device Code (use PX4-1 to map MAVLink v2 MAV_SYS_ID=1, PX4-2 for sysId=2, or configure mavlinkSystemId metadata).",
                    result: "Binds incoming UDP/HTTPS telemetry frames to the correct Drone and active Flight Plan.",
                },
                {
                    title: "Issue or rotate 90-day X.509 mTLS certificate",
                    detail: "Open row actions > X.509 Certificate to generate a client certificate signed by the UTM Root CA, inspect its SHA-256 fingerprint and expiry timestamp, or download the Root CA bundle for onboard provisioning.",
                    result: "Authenticates hardware telemetry links over mutual TLS without static shared passwords.",
                },
                {
                    title: "Tune Adaptive Telemetry Mode per flight phase",
                    detail: "Select Idle, Normal (1 Hz), Enhanced (2 Hz), or Emergency (10 Hz) to balance radio/cellular bandwidth against positional update resolution.",
                    result: "The device reporting interval updates immediately without restarting the session.",
                },
                {
                    title: "Verify link via Ping Heartbeat or Revoke compromised units",
                    detail: "Trigger Ping Heartbeat to measure live round-trip readiness, or click Revoke if hardware is lost or compromised.",
                    result: "Revoked certificates are immediately rejected by the gateway ingress.",
                },
            ],
            refHeading: "Adaptive telemetry modes & device connection statuses",
            fields: [
                {
                    field: "Device Code & MAVLink Mapping (deviceCode, mavlinkSystemId)",
                    rule: "Unique code (e.g. PX4-1 -> sysId 1)",
                    purpose:
                        "Routes incoming MAVLink v2 UDP :14540 or OEM gateway packets to the linked Drone UUID and suppresses conflicting synthetic Simulation frames.",
                },
                {
                    field: "Telemetry Mode: Idle / Normal / Enhanced / Emergency",
                    rule: "0.2 Hz standby | 1 Hz cruise | 2 Hz approach | 10 Hz alert",
                    purpose:
                        "Conserves battery and bandwidth on ground (Idle) and cruise (Normal 1 Hz), increases precision near hubs (Enhanced 2 Hz), and maximizes CPA/blackbox resolution during incidents (Emergency 10 Hz).",
                },
                {
                    field: "X.509 Certificate & Fingerprint",
                    rule: "RSA-2048 · 90-day validity",
                    purpose:
                        "Provides cryptographic device identity and one-click revocation without impacting other aircraft in the same organization.",
                },
            ],
            statuses: [
                {
                    status: "online",
                    code: "online",
                    meaning:
                        "Active heartbeat and authenticated telemetry stream within freshness threshold.",
                    impact: "Ready for live C2 command dispatch and real-time 4D Conformance tracking.",
                },
                {
                    status: "connecting",
                    code: "connecting",
                    meaning: "Handshake or initial MAVLink/mTLS session negotiation in progress.",
                    impact: "Await Online confirmation before issuing Takeoff or tactical maneuvers.",
                },
                {
                    status: "offline",
                    code: "offline",
                    meaning: "No recent heartbeat received from the onboard modem or SITL bridge.",
                    impact: "If lost while airborne, triggers Signal Weak / Signal Lost alerts and onboard Lost C2 Link procedure.",
                },
                {
                    status: "revoked",
                    code: "revoked",
                    meaning: "Device X.509 certificate has been administratively revoked.",
                    impact: "All telemetry writes and C2 channels for this certificate are rejected until a new certificate is issued.",
                },
            ],
        },
    },
};
