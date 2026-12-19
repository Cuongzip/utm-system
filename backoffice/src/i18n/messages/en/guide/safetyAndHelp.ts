export const enGuideSafetyAndHelp = {
    safetySimulationSection: {
        heading: "Live C2 Supervision, 4D Safety, Emergency & PX4 SITL",
        lead: "Supervise airborne traffic through real-time 4D Conformance corridors and tactical C2 commands, resolve predictive CPA separation conflicts, manage Supervised or Autonomous emergency failsafes, and integrate built-in Simulation, PX4 SITL, or external OEM bridges.",
        c2: {
            title: "1. Control Center, 3D Flight Cockpit & C2 Commands",
            lead: "Operators track multiple active flights on Control Center or open the dedicated dark 3D Flight Cockpit for single-aircraft instrument flying and direct C2 dispatch.",
            ctaLabel: "Control Center",
            stepsHeading: "Step-by-step live telemetry supervision & C2 dispatch",
            steps: [
                {
                    title: "Lock target aircraft on Operations Radar or open 3D Cockpit",
                    detail: "Select an Active or Authorized flight from the Live Telemetry selector in Control Center (or click its 3D track on the map), or launch Flight Cockpit from Flights for dedicated pitch-dark HUD gauges.",
                    result: "Streams live telemetry and centers optional Follow UAV camera tracking.",
                },
                {
                    title: "Audit 4 primary gauges, link freshness, and 4D Conformance",
                    detail: "Monitor Altitude AGL vs cleared ceiling, Ground Speed (m/s and km/h), Battery Pack (amber caution <= 40%, red critical < 20%), Heading (0°-359°), C2 link status, and lateral/vertical corridor error.",
                    result: "Confirms aircraft health and corridor SLA before sending maneuver directives.",
                },
                {
                    title: "Dispatch tactical C2 commands with safety confirmation",
                    detail: "Use Flight Control or Cockpit Tactical C2 tab to send Takeoff, Hover, Pause, Resume, Goto coordinate, Set Altitude, RTH (Return to Home), Land, or confirmed Emergency Stop (ESTOP).",
                    result: "High-impact actions (Land, RTH, ESTOP) require explicit confirmation dialog to prevent accidental taps.",
                },
                {
                    title: "Verify COMMAND_ACK completion in Recent Commands",
                    detail: "Watch the Recent Commands log transition from Pending and Sent to Acked and Completed as the onboard autopilot or PX4 MAVLink bridge executes the instruction.",
                    result: "Records an immutable operator command audit entry tied to the Flight Replay Dossier.",
                },
            ],
            conformanceHeading: "4D Conformance metrics & corridor statuses",
            conformanceFields: [
                {
                    field: "Cross-Track Error (XTE, meters)",
                    rule: "Compared vs Flight corridorRadiusM",
                    purpose:
                        "Perpendicular horizontal distance from live GNSS coordinates to the active planned route segment; exceeding corridorRadiusM flags lateral breach.",
                },
                {
                    field: "Vertical Altitude Delta & Battery Thresholds",
                    rule: "Compared vs altitudeBufferM · Batt <=40% / <20%",
                    purpose:
                        "Measures altitude deviation from cleared leg altitude and triggers automated Low/Critical Battery warnings before reserve Wh is exhausted.",
                },
                {
                    field: "Conformance SLA %",
                    rule: "Conforming frames / total airborne frames",
                    purpose:
                        "Tracks cumulative corridor adherence across the flight for post-flight operator quality scoring.",
                },
            ],
            conformanceStates: [
                {
                    status: "conforming",
                    code: "conforming / conformant",
                    meaning:
                        "Aircraft position and altitude remain inside cleared lateral corridorRadiusM and vertical altitudeBufferM.",
                    impact: "Normal green corridor badge; no corrective ATC intervention required.",
                },
                {
                    status: "non_conforming",
                    code: "non_conforming",
                    meaning:
                        "Aircraft exceeded lateral XTE or vertical altitude buffer outside cleared tolerances.",
                    impact: "Raises real-time safety alert for Pilot/ATC; prolonged deviation escalates to an emergency alert.",
                },
                {
                    status: "contingent",
                    code: "contingent",
                    meaning:
                        "Aircraft is flying an approved contingency diversion, RTH path, or failsafe descent.",
                    impact: "Notifies nearby traffic and suppresses false route-deviation alarms along the contingency vector.",
                },
            ],
            commandsHeading: "C2 command types & COMMAND_ACK lifecycle statuses",
            commandFields: [
                {
                    field: "Takeoff / Land / RTH (takeoff, land, rtl)",
                    rule: "Terminal vertical & return maneuvers",
                    purpose:
                        "Initiates liftoff on Authorized/Active flights, commands immediate vertical landing in place, or aborts route to return to Home/Departure Hub.",
                },
                {
                    field: "Hover / Pause / Resume / Goto / Set Altitude",
                    rule: "In-flight tactical separation maneuvers",
                    purpose:
                        "Holds position in air, resumes planned waypoints, or applies lateral/vertical deconfliction vectors issued by Pilot or ATC.",
                },
                {
                    field: "Emergency Stop (emergency_stop / ESTOP)",
                    rule: "Mandatory confirmation · Last-resort cutoff",
                    purpose:
                        "Triggers immediate flight termination / parachute failsafe when imminent ground or mid-air collision cannot be avoided by Land or RTH.",
                },
            ],
            commandStatuses: [
                {
                    status: "pending",
                    code: "pending -> sent",
                    meaning: "Command accepted by the system and dispatched toward the aircraft.",
                    impact: "Displays in-flight command progress indicator in Recent Commands.",
                },
                {
                    status: "acknowledged",
                    code: "acknowledged -> executing",
                    meaning:
                        "Autopilot or PX4 bridge returned MAVLink COMMAND_ACK (#77) confirming receipt and active execution.",
                    impact: "Confirms C2 link integrity between operator console and airframe.",
                },
                {
                    status: "completed",
                    code: "completed",
                    meaning:
                        "Target maneuver (such as altitude change, hover hold, or landing) finished successfully.",
                    impact: "Closes command lifecycle in audit trail.",
                },
                {
                    status: "failed",
                    code: "failed / cancelled",
                    meaning:
                        "Autopilot rejected command, link timed out without ACK, or command was superseded.",
                    impact: "Surfaces error toast and audit entry so operator can retry or trigger Emergency protocol.",
                },
            ],
        },
        conflicts: {
            title: "2. 4D Foresight & Airspace Conflicts",
            lead: "The 4D Foresight engine projects active trajectories forward (3, 5, and 10 minutes) to compute Closest Point of Approach (CPA), Time to CPA (TCPA), and ICAO/EASA SERA.3210 right-of-way responsibilities before loss of separation occurs.",
            ctaLabel: "Airspace Conflicts",
            stepsHeading: "Step-by-step conflict detection, preview & SERA.3210 resolution",
            steps: [
                {
                    title: "Preview future CPA hotspots with 4D Foresight or Run Airspace Scan",
                    detail: "Toggle 4D Foresight on the Operations Center map to scrub 3m / 5m / 10m forward trajectories, or open Safety & Weather > Conflicts and click Run Airspace Scan for immediate network-wide evaluation.",
                    result: "Detects pairwise separation breaches and active geofence intrusions.",
                },
                {
                    title: "Select conflict to inspect CPA geometry and SERA.3210 rule",
                    detail: "Click any open conflict row to center the 3D map on the predicted CPA marker, inspect horizontal/vertical separation meters and TCPA countdown, and verify which aircraft must give way under SERA.3210 (manned priority, special ops, head-on both right, converging right yields, overtaking yields).",
                    result: "Identifies the exact give-way flight and encounter geometry.",
                },
                {
                    title: "Acknowledge alert and preview Tactical Advisor maneuvers",
                    detail: "Click Acknowledge so peer controllers see the conflict is owned, then open Resolve / Air Traffic Director to preview ranked maneuvers (Hover hold, Altitude change, Speed adjustment, Reroute, or Return to base) in 4D.",
                    result: "Simulates post-maneuver separation clearance before committing commands.",
                },
                {
                    title: "Apply resolution and archive to Resolved History",
                    detail: "Confirm the chosen resolution strategy to dispatch the corrective C2 command and record controller notes.",
                    result: "Transitions conflict to Resolving / Resolved and logs full audit history.",
                },
            ],
            statusesHeading: "Conflict severities & resolution lifecycle statuses",
            statuses: [
                {
                    status: "critical",
                    code: "emergency / critical / warning",
                    meaning:
                        "Severity tier calculated from CPA miss distance and TCPA time remaining.",
                    impact: "Critical and Emergency severities surface in the top alert banner and prioritize ATC queue sorting.",
                },
                {
                    status: "detected",
                    code: "detected -> notified",
                    meaning: "Loss of separation or geofence breach identified in real time.",
                    impact: "Increments sidebar Conflicts badge and highlights conflict ring on tactical maps.",
                },
                {
                    status: "acknowledged",
                    code: "acknowledged -> resolving",
                    meaning:
                        "ATC or Hub Operator has claimed the conflict and dispatched a corrective deconfliction maneuver.",
                    impact: "Tracks live separation recovery while the give-way UAV executes the C2 vector.",
                },
                {
                    status: "resolved",
                    code: "resolved / dismissed",
                    meaning:
                        "Safe horizontal and vertical separation is restored (or false positive dismissed with justification).",
                    impact: "Clears active map alarm ring and moves record to Resolved Conflicts audit table.",
                },
            ],
        },
        emergency: {
            title: "3. Emergency Response, Failsafe Modes & Blackbox Replay",
            lead: "Emergency Response governs automated and human-supervised failsafe protocols across 17 fault types (battery, C2 signal, GNSS, motor, geofence, collision, weather, Remote ID), authority interdiction orders, and frame-by-frame Blackbox incident investigation.",
            ctaLabel: "Emergency Response",
            stepsHeading: "Step-by-step Supervised/Auto failsafe handling & incident replay",
            steps: [
                {
                    title: "Select Supervised Mode or Autonomous Safety Mode",
                    detail: "In the Emergency header (Admin / ATC), choose Supervised Mode when human confirmation must gate automated failsafe commands, or Autonomous Mode for zero-delay automatic RTH/LAND execution.",
                    result: "Sets network-wide failsafe gating behavior.",
                },
                {
                    title: "Confirm or reject Pending Confirmation actions before timeout",
                    detail: "When an incident triggers in Supervised Mode, inspect the recommended response action (RTH, LAND, HOVER, DIVERT, DESCEND, CLIMB, ESTOP) and click Confirm or Reject before the protocol countdown expires.",
                    result: "If unconfirmed at zero seconds, the protocol's configured fallback rule executes to protect ground safety.",
                },
                {
                    title: "Tune Emergency Protocols per fault type",
                    detail: "Open the Protocols panel (Admin / ATC) to customize default response Action and confirmation timeout seconds for each fault category (such as battery_critical, signal_lost, motor_failure, gps_lost).",
                    result: "Tailors automated contingency behavior to operational risk policy.",
                },
                {
                    title: "Scrub Blackbox Replay and record Root Cause",
                    detail: "Open Incident History and select an incident to scrub the 3D Flight Blackbox Replay frame by frame, inspect authority tier / interdiction level (permit cancellation, flight suspension, forced landing), and save Root Cause (equipment, weather, pilot error, software, or external).",
                    result: "Feeds Trend Analysis for preventive fleet maintenance.",
                },
            ],
            statusesHeading: "Emergency incident statuses & interdiction levels",
            statuses: [
                {
                    status: "pending_confirmation",
                    code: "pending_confirmation",
                    meaning:
                        "Supervised Mode incident awaiting human Confirm or Reject within countdown window.",
                    impact: "Displays urgent countdown card in Emergency and the top alert banner.",
                },
                {
                    status: "active",
                    code: "active -> executing",
                    meaning:
                        "Emergency incident is open and the failsafe maneuver (such as RTH or LAND) is actively executing on the UAV.",
                    impact: "Elevates device telemetry to Emergency 10 Hz mode and locks routine mission edits.",
                },
                {
                    status: "escalated",
                    code: "escalated / forced_landing",
                    meaning:
                        "Secondary fault occurred, timeout elapsed without recovery, or competent authority issued an interdiction order.",
                    impact: "Commands immediate forced landing or airspace exclusion cordon around the distressed aircraft.",
                },
                {
                    status: "resolved",
                    code: "resolved / rejected",
                    meaning:
                        "Aircraft has landed safely and incident is closed with root-cause audit (or false trigger rejected).",
                    impact: "Archives blackbox frames for replay and clears active emergency counters.",
                },
            ],
        },
        simOem: {
            title: "4. Built-in Simulation, PX4 / Gazebo SITL & OEM Developer Portal",
            lead: "Test end-to-end flight plans with zero hardware using the built-in Simulation service, connect real PX4 SITL + Gazebo physics over MAVLink v2 UDP :14540, or onboard third-party OEM gateways via scoped API keys.",
            openSimulation: "Open Simulation",
            openConnectivity: "Open Connectivity",
            openDeveloper: "Open Developer Portal",
            stepsHeading: "Step-by-step Simulation, fault injection & Monte Carlo benchmark",
            steps: [
                {
                    title: "Launch a synthetic Simulation session on an Authorized flight",
                    detail: "Open Operations > Simulation, click Launch Simulation, select an Authorized Flight Plan, and set cruise speed, time scale multiplier (x), and starting battery %.",
                    result: "Streams realistic 4D telemetry frames to Operations Center, Control Center, and safety checks.",
                },
                {
                    title: "Inject onboard chaos faults or toggle Virtual Devices",
                    detail: "Open a Running session to inject 1 of 5 fault scenarios (GPS Failure, Battery Drain, C2 Link Lost, Motor Failure, Geofence Breach), or use the Virtual Devices tab to power simulated modems ON/OFF.",
                    result: "Verifies end-to-end Alert, Conformance, and Emergency protocol escalation without risking hardware.",
                },
                {
                    title: "Run Monte Carlo 4D Foresight benchmarks",
                    detail: "Switch to the Benchmark tab to run comparative ablation jobs across BASELINE, ACAS_ONLY, TWO_LAYER_DETERMINISTIC, and TWO_LAYER_HYBRID_AI deconfliction modes.",
                    result: "Produces reproducible safety separation metrics across multi-aircraft traffic densities.",
                },
                {
                    title: "Connect External PX4 SITL or issue OEM X-API-Key credentials",
                    detail: "For PX4 + Gazebo, register device PX4-1 in Connectivity and point MAVLink UDP to :14540. For external OEM clouds, open Platform > Developer (Admin only) to create scoped API keys (telemetry:write, drone:register, status:read) and test them in API Playground.",
                    result: "Live MAVLink telemetry automatically takes priority over synthetic Simulation frames.",
                },
            ],
            px4Heading: "PX4 MAVLink v2 integration specs, OEM scopes & Simulation statuses",
            sitlSpecHeading: "MAVLink v2 / PX4 SITL & OEM Gateway",
            sitlSpecs: [
                { label: "MAVLink UDP Port", value: "UDP :14540" },
                { label: "System Mapping", value: "PX4-1 / MAV_SYS_ID=1" },
                { label: "Telemetry Source", value: 'source = "mavlink"' },
                { label: "Command ACK", value: "COMMAND_ACK (#77)" },
            ],
            sitlFields: [
                {
                    field: "PX4 Automatic Yield Rule",
                    rule: 'source = "mavlink" overrides synthetic sim',
                    purpose:
                        "When live MAVLink v2 packets arrive on UDP :14540 for a linked Drone, Simulation automatically yields so synthetic frames never overwrite real PX4 physics.",
                },
                {
                    field: "OEM API Key Scopes (X-API-Key)",
                    rule: "telemetry:write · drone:register · status:read",
                    purpose:
                        "Enforces least-privilege access for external manufacturer bridges; full secret is shown only once at creation and can be revoked instantly.",
                },
            ],
            simStatuses: [
                {
                    status: "running",
                    code: "running",
                    meaning:
                        "Simulation engine is actively advancing 4D waypoints, battery drain, and fault physics.",
                    impact: "Publishes live telemetry frames and responds to Control Center C2 commands.",
                },
                {
                    status: "paused",
                    code: "paused",
                    meaning:
                        "Synthetic clock and telemetry emission are frozen at the current coordinate.",
                    impact: "Can be resumed cleanly without losing elapsed route progress.",
                },
                {
                    status: "stopped",
                    code: "stopped / completed",
                    meaning:
                        "Session was stopped manually by operator or reached the destination hub pad.",
                    impact: "Ends synthetic telemetry stream and retains session summary for review.",
                },
            ],
        },
    },
    contextualHelp: {
        openHelp: "Open page help",
        closeHelp: "Close help drawer",
        operatingRoles: "Roles",
        yourRoleTag: "Your role",
        operationalSteps: "Quick steps",
        mapShortcutsTitle: "Map controls",
        openFullGuide: "Open {section} guide",
        routeLabel: "Route",
        mapShortcuts: {
            pan: { gesture: "Left drag", action: "Pan map" },
            zoom: { gesture: "Scroll / Right drag", action: "Zoom in or out" },
            orbitTilt: { gesture: "Ctrl + drag / Middle", action: "Orbit and tilt 3D" },
            selectEntity: { gesture: "Left click", action: "Inspect object" },
            modeSwitch: { gesture: "3D | 2D", action: "Switch projection" },
        },
        topics: {
            dashboard: {
                title: "Operations Center",
                purpose:
                    "Track active flights, vertiport capacity, conflicts, and live 3D traffic.",
                steps: [
                    "Click a KPI cell to jump to Flights, Hubs, Drones, or Conflicts.",
                    "Use the map toolbar to toggle 4D Foresight, 3D/2D view, or Reset.",
                    "Select an aircraft on the map to inspect telemetry and flight status.",
                ],
            },
            controlCenter: {
                title: "Live Operations & C2",
                purpose: "Supervise airborne flights on radar and send tactical C2 commands.",
                steps: [
                    "Pick an active flight from Live Telemetry or click its radar track.",
                    "Toggle Follow UAV, Airspace, Hubs, or ADS-B layers in the radar header.",
                    "Check C2 link status and corridor XTE before sending maneuvers.",
                    "Dispatch Takeoff, Hover, RTH, Land, or ESTOP and verify COMMAND_ACK.",
                ],
            },
            connectivity: {
                title: "Device Connectivity",
                purpose:
                    "Register telemetry units or PX4 bridges, manage X.509 certificates, and set reporting rates.",
                steps: [
                    "Click Register Device, link a Drone, and enter its ID (such as PX4-1).",
                    "Open X.509 Certificate in row actions to issue or rotate 90-day keys.",
                    "Set Telemetry Mode (Idle, 1 Hz, 2 Hz, or 10 Hz) or ping heartbeat.",
                ],
            },
            simulation: {
                title: "Flight Simulation",
                purpose:
                    "Run synthetic flights on authorized plans, inject faults, and run 4D benchmarks.",
                steps: [
                    "Click Launch Simulation, pick an authorized flight, and set speed and battery.",
                    "Open a running session to inject GPS, battery, C2, motor, or geofence faults.",
                    "Use Virtual Devices to toggle simulated hardware units on or off.",
                    "Switch to Benchmark to run Monte Carlo 4D Foresight comparisons.",
                ],
            },
            missions: {
                title: "Mission Planning",
                purpose:
                    "Manage reusable multi-leg mission templates, schedules, and fleet dispatch.",
                steps: [
                    "Filter by code, name, or status, or click New Mission to build a route.",
                    "Click Execute Mission to preview legs, battery margin, and airspace crossings.",
                    "Pick auto-assign or a manual drone, enable Auto-Split if needed, and launch.",
                ],
            },
            missionEditor: {
                title: "Mission 3D Editor",
                purpose:
                    "Build 3D routes between vertiports, add charging stopovers, and check altitude clearance.",
                steps: [
                    "Enter mission details, pick Departure and Arrival Hubs, and set VLOS/BVLOS rules.",
                    "Use Add, Draw, or Hub-to-Hub on the map toolbar to place waypoints.",
                    "Check the Altitude Profile chart below for airspace floor or ceiling crossings.",
                    "Use the Waypoints tab for stopovers or Auto-Plan, then save or execute.",
                ],
            },
            flights: {
                title: "Flight Operations",
                purpose:
                    "Track planned, authorized, airborne, and completed flights with ATC clearance.",
                steps: [
                    "Filter flights by number, drone, hub, or current status.",
                    "Click New Flight Plan to file a 4D route and time window.",
                    "Open a pending flight to review feasibility and SORA v2.5 before approval.",
                    "Open Flight Cockpit for active flights or Replay Dossier after landing.",
                ],
            },
            flightEditor: {
                title: "Flight Plan Editor",
                purpose:
                    "Create or edit a 4D flight plan, verify feasibility, and request ATC clearance.",
                steps: [
                    "Select a Drone, Departure and Arrival Hubs, Pilot ID, and corridor buffers.",
                    "Place waypoints on the map and verify the vertical altitude profile.",
                    "Set the 4D departure and arrival window in the Schedule tab.",
                    "Save the plan, review Briefing checks, and wait for ATC authorization.",
                ],
            },
            flightDetail: {
                title: "Flight Detail & Replay",
                purpose:
                    "Inspect feasibility, SORA risk, and ATC clearance, or replay blackbox telemetry.",
                steps: [
                    "Verify Feasibility status and SORA v2.5 score before authorizing or starting.",
                    "Open Briefing to check weather, ADS-B traffic, NOTAMs, and restricted zones.",
                    "Open Flight Cockpit for live HUD telemetry and C2 on active flights.",
                    "Use Replay Dossier and Audit after landing to scrub frames and commands.",
                ],
            },
            flightCockpit: {
                title: "3D Flight Cockpit",
                purpose:
                    "Fly and supervise a single aircraft with dark HUD gauges, 4D SLA, and C2 controls.",
                steps: [
                    "Watch top-bar XTE, altitude delta, C2 link status, and active alerts.",
                    "Toggle Follow UAV, Fit Route, Airspace, Hubs, and ADS-B from the top bar.",
                    "Use Telemetry, Tactical C2, and Safety tabs to change altitude, speed, or GOTO.",
                    "Authorize pending plans (ATC/Admin) or trigger Abort if margins drop.",
                ],
            },
            fleet: {
                title: "Fleet Orchestration",
                purpose:
                    "Balance drone readiness across hubs and tune automated assignment weights.",
                steps: [
                    "Check pad usage and stationed drones per hub in Hub Status.",
                    "Open Rebalancing, click Analyze Needs, and approve or queue transfers.",
                    "Use Configuration to switch presets or edit scoring weights totaling 100%.",
                ],
            },
            drones: {
                title: "Drone Registry",
                purpose:
                    "Register UAV airframes, energy specs, home hubs, and Remote ID identifiers.",
                steps: [
                    "Click Register Drone to set registration, model, Home Hub, and battery (Wh).",
                    "Expand Advanced Energy & Performance to tune cruise speed, power, and wind limits.",
                    "Enter CTA-2063-A serial, VN registration, and MTOW, or retire unused airframes.",
                ],
            },
            hubs: {
                title: "Vertiport Hubs",
                purpose:
                    "Manage vertiport coordinates, protection cylinders, pad capacity, and FAA geometry.",
                steps: [
                    "Switch between Split view (table and map) and Table view in the header.",
                    "Select a hub to highlight its protection cylinder and active pad load.",
                    "Click Add Hub or Edit Specifications, pick coordinates on the map, and verify pad bounds.",
                ],
            },
            organizations: {
                title: "Organizations",
                purpose:
                    "Maintain drone operators, enterprise partners, and regulatory authority records.",
                steps: [
                    "Search organizations by name, registration code, or contact.",
                    "Click Register Organization (Admin) to onboard a new tenant or authority.",
                    "Edit classification and contact details, or deactivate inactive records.",
                ],
            },
            airspace: {
                title: "Airspace & Geofencing",
                purpose:
                    "Browse NFZ, restricted, and corridor sectors and run 4D pre-flight checks.",
                steps: [
                    "Filter zones by code, name, status, or ED-269 restriction level.",
                    "Click Pre-Flight Check to test a 4D route for restricted zone intersections.",
                    "Click Add Zone (Admin/ATC) to draw a 3D geofence, or open a row for details.",
                ],
            },
            airspaceEditor: {
                title: "Airspace 3D Editor",
                purpose:
                    "Draw circular or polygonal 3D geofences with AGL/AMSL altitudes and ED-269 rules.",
                steps: [
                    "Enter zone code, name, type, and Floor/Ceiling altitudes in meters.",
                    "Select AGL or AMSL datum, ED-269 restriction, reason, and active window.",
                    "Open the Boundary tab, pick Circle or Polygon, and click the map to draw.",
                    "Use Undo or Clear to adjust vertices, then save (Admin/ATC).",
                ],
            },
            weather: {
                title: "Weather & AIS",
                purpose:
                    "Check vertiport Go/No-Go weather, METAR/TAF bulletins, NOTAMs, and ADS-B traffic.",
                steps: [
                    "Click a hub in the Go/No-Go Matrix to inspect wind, gusts, visibility, and QNH.",
                    "Switch to METAR / TAF / SIGMET or NOTAM Board to filter local advisories.",
                    "Open Live ADS-B Traffic to track nearby manned aircraft altitude and squawk.",
                ],
            },
            conflicts: {
                title: "Airspace Conflicts",
                purpose:
                    "Detect and resolve 4D separation losses and geofence breaches under SERA.3210.",
                steps: [
                    "Click Run Airspace Scan to check active traffic for separation breaches.",
                    "Select a conflict to center the map on CPA and check the SERA.3210 give-way flight.",
                    "Click Resolve to preview ranked Tactical Advisor maneuvers in 4D.",
                    "Apply the chosen maneuver to dispatch C2 and archive the resolution.",
                ],
            },
            emergency: {
                title: "Emergency Response",
                purpose:
                    "Manage active UAV emergencies, Supervised failsafe gating, protocols, and replays.",
                steps: [
                    "Toggle Supervised Mode when human confirmation must gate failsafe commands.",
                    "Confirm or reject Pending Confirmation actions before the countdown ends.",
                    "Open Protocols to configure default response actions and timeouts per fault.",
                    "Use Incident History and Trends to replay blackbox frames and log root cause.",
                ],
            },
            developer: {
                title: "Developer Portal",
                purpose:
                    "Issue scoped OEM API keys, test requests in Playground, and download Root CA.",
                steps: [
                    "Click Create API Key, choose scopes, and copy the one-time secret immediately.",
                    "Open API Playground to test live gateway requests with X-API-Key.",
                    "Switch to Docs & Root CA to download trust certificates and open Swagger.",
                ],
            },
            settings: {
                title: "Settings & Clearance",
                purpose: "Review your RBAC clearance, switch EN/VI language, and set map defaults.",
                steps: [
                    "Check Operator Profile and the RBAC Clearance Matrix for your active permissions.",
                    "Switch Display Language between English and Tiếng Việt across the interface.",
                    "Set Default Projection (2D or 3D) and Default Basemap for all map views.",
                ],
            },
        },
    },
};
