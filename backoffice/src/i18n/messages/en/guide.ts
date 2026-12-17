export const enGuide = {
    guide: {
        metaTitle: "Operations Guide",
        topBar: {
            brandLabel: "Operations Handbook",
            signIn: "Sign in",
            openOperationsCenter: "Operations Center",
            signedInAs: "Signed in as {username}",
            skipToContent: "Skip to operations guide content",
            langSwitchAria: "Select handbook language",
            langEn: "EN",
            langVi: "VI",
        },
        masthead: {
            title: "UTM Operations Guide",
            subtitle:
                "Operational workflows, 4-role RBAC clearances, Cesium 3D/4D planning, safety monitoring, and PX4 SITL integration.",
            activeSessionBanner: "Active session: {username} ({roles})",
            guestBanner:
                "Public handbook mode. Sign in to highlight your active role clearances and open protected routes directly.",
            sectionNavAria: "Operations guide sections",
            prevSection: "Previous section",
            nextSection: "Next section",
        },
        sections: {
            quickstart: "01. 5-Min Quickstart",
            roles: "02. 4 Operational Roles",
            tacticalMap: "03. 3D Map & 4D Planning",
            safetySimulation: "04. Safety & PX4 SITL",
        },
        quickstart: {
            heading: "5-Minute End-to-End Quickstart",
            lead: "Follow this 6-stage sequence from initial clearance check to post-flight blackbox debrief.",
            railAria: "Six-step operational workflow",
            yourRoleBadge: "Your role",
            openScreen: "Open {screen}",
            steps: {
                signInClearance: {
                    title: "Sign in and check clearance",
                    summary:
                        "Authenticate through Keycloak SSO, inspect your assigned role in Settings, and confirm which permissions are active for your shift.",
                    primaryLabel: "Settings & Clearance",
                },
                verifyRegistry: {
                    title: "Verify Registry or launch Simulation",
                    summary:
                        "Confirm active Organizations, Vertiport Hubs, Drones, and Airspace sectors, or start a virtual Simulation session for dry runs.",
                    primaryLabel: "Vertiport Hubs",
                    secondaryLabels: ["Drones", "Airspace", "Simulation"],
                },
                planMission: {
                    title: "Plan and validate 4D Mission",
                    summary:
                        "Place departure and arrival hubs, edit 3D waypoints, inspect the altitude profile, and verify local 4D trajectory separation.",
                    primaryLabel: "New Mission",
                },
                submitApproveFlight: {
                    title: "Submit and authorize Flight",
                    summary:
                        "Create a Flight Plan, review route energy feasibility and pre-flight briefing, then obtain ATC authorization before takeoff.",
                    primaryLabel: "New Flight Plan",
                    secondaryLabels: ["Flights"],
                },
                monitorTelemetrySafety: {
                    title: "Monitor live 3D telemetry and Safety",
                    summary:
                        "Track airborne aircraft on the Operations Center map, inspect 4D Foresight CPA predictions and Conformance status, and issue C2 commands.",
                    primaryLabel: "Operations Center",
                    secondaryLabels: ["Control Center"],
                },
                replayDossier: {
                    title: "Inspect post-flight Replay Dossier",
                    summary:
                        "Open any completed, aborted, or emergency flight to scrub frame-by-frame telemetry breadcrumbs, C2 command logs, and safety events.",
                    primaryLabel: "Flights Log",
                },
            },
        },
        rolesSection: {
            heading: "4 Operational Roles Matrix",
            lead: "Access across the backoffice follows a strict 4-role RBAC contract enforced in Keycloak, the BFF capability matrix, and backend endpoints.",
            handoffHeading: "Cross-Role Shift Handoff Sequence",
            handoffStepLabel: "Stage {order}",
            activeRoleTag: "Active role",
            primaryScreensLabel: "Primary screens",
            demoAccountLabel: "Local account",
            capabilityHeading: "Capability Clearance Matrix",
            capabilityCol: "Operational Domain",
            accessLabels: {
                full: "Full control",
                scoped: "Scoped edit",
                read: "Read only",
                none: "Restricted",
            },
            demoHeading: "Local Demo Accounts & Keycloak Realm",
            demoDesc:
                "Local development uses the pre-configured UTM realm in Keycloak. Check README.md or the local Keycloak Admin Console (realm UTM) for local account credentials.",
            demoAccountCol: "Username / Reference",
            demoRoleCol: "Assigned Role",
            demoScopeCol: "Operational Focus",
            hubOperatorDemoNote: "Keycloak UTM realm (hub_operator)",
            profiles: {
                admin: {
                    name: "Admin",
                    responsibility:
                        "Full system governance: Organizations, Hub creation and deactivation, Airspace deletion, fleet decommissioning, emergency protocols, and OEM API keys.",
                    handoffRole:
                        "Provisions tenant organizations, vertiport hubs, and OEM integration keys before flight ops begin.",
                    screens: ["Organizations", "Vertiport Hubs", "Developer Portal"],
                },
                hub_operator: {
                    name: "Hub Operator",
                    responsibility:
                        "Vertiport readiness and fleet balancing: edits assigned Hub profiles, manages Fleet rebalancing, registers Drones and device links, files Missions/Flights, and resolves Conflicts.",
                    handoffRole:
                        "Maintains vertiport capacity, drone readiness, and hardware links prior to pilot filing.",
                    screens: ["Vertiport Hubs", "Fleet", "Device Connectivity"],
                },
                pilot: {
                    name: "Pilot",
                    responsibility:
                        "Flight preparation and execution: registers Drones, builds 4D Missions, files Flight Plans, runs Simulations, monitors Control Center, and confirms Emergency actions.",
                    handoffRole:
                        "Plans the 4D trajectory, submits the Flight Plan for ATC clearance, and flies or supervises C2 execution.",
                    screens: ["New Mission", "Flights", "Control Center"],
                },
                atc: {
                    name: "ATC",
                    responsibility:
                        "Airspace authority and separation: draws and edits Airspace zones, authorizes or rejects Flights, oversees 4D Foresight, resolves Conflicts, and manages Emergency protocols.",
                    handoffRole:
                        "Audits airspace conflicts and feasibility, authorizes flight clearance, and intervenes on separation or safety alerts.",
                    screens: ["Flights", "Airspace", "Airspace Conflicts"],
                },
            },
            capabilities: {
                organizations: "Organizations governance",
                hubs: "Vertiport Hubs lifecycle",
                drones: "Drone registry and airframes",
                airspace: "Airspace & NFZ geofences",
                fleet: "Fleet rebalancing & scoring",
                missions: "4D Mission planning",
                flightsCreate: "Flight Plan filing & editing",
                flightsAuthorize: "ATC Flight authorization & override",
                conflicts: "4D Conflict & alert resolution",
                emergency: "Emergency response & protocols",
                simulation: "Simulation & 4D Foresight benchmark",
                developer: "OEM API keys & Developer Portal",
            },
        },
        tacticalMapSection: {
            heading: "3D Cesium Tactical Map & 4D Planning",
            lead: "All map workspaces share a unified Cesium 3D/2D canvas with opaque tactical HUD controls and persistent projection preferences.",
            controlsHeading: "Map Camera, Keyboard & HUD Controls",
            colAction: "Control / Gesture",
            colMode2d: "2D Flat Mode",
            colMode3d: "3D Globe Mode",
            controls: {
                pan: {
                    gesture: "Left drag",
                    mode2d: "Pan across the 2D ground plane.",
                    mode3d: "Pan across terrain and sea-level surface.",
                },
                zoom: {
                    gesture: "Wheel / Right drag",
                    mode2d: "Zoom map scale in and out.",
                    mode3d: "Adjust camera range from horizon to street level.",
                },
                orbitTilt: {
                    gesture: "Ctrl + Left drag / Middle drag",
                    mode2d: "Locked top-down orientation.",
                    mode3d: "Orbit heading and tilt pitch freely to inspect altitude curtains.",
                },
                selectEntity: {
                    gesture: "Left click entity",
                    mode2d: "Open MapInspector for aircraft, route, hub, or conflict.",
                    mode3d: "Select 3D aircraft, waypoint vertical tether, or corridor cylinder.",
                },
                modeSwitch: {
                    gesture: "3D | 2D toggle",
                    mode2d: "Switch to 3D tilted corridor perspective.",
                    mode3d: "Switch to 2D flat planimetric view.",
                },
                compassTilt: {
                    gesture: "Compass & 48° | 90°",
                    mode2d: "Compass resets map heading to True North (0°).",
                    mode3d: "Reset North (0°) or toggle between 48° oblique and 90° top-down pitch.",
                },
                basemapReset: {
                    gesture: "Basemap, Reset & Esc",
                    mode2d: "Choose 1 of 5 basemaps, fit active traffic bounds, or exit Fullscreen (Esc).",
                    mode3d: "Same 5 basemaps plus OSM 3D Buildings and World Terrain toggles when Ion is configured.",
                },
            },
            airspaceHeading: "Airspace / NFZ Boundaries & Vertical Bands",
            airspaceSummary:
                "Define exclusion sectors as Circle radius or Polygon vertices in the Airspace Editor, then bound their vertical slab using Floor and Ceiling meters.",
            aglNote:
                "AGL (Above Ground Level): measured upward from local terrain elevation under the drone or sector.",
            amslNote:
                "AMSL (Above Mean Sea Level): absolute orthometric altitude datum shared across manned ADS-B and regional terrain.",
            openAirspaceEditor: "Open Airspace Editor",
            schematicAria: "Vertical altitude band diagram showing AGL and AMSL separation",
            schematicAmslLabel: "AMSL Ceiling",
            schematicBandLabel: "Protected Sector [Floor - Ceiling]",
            schematicTerrainLabel: "Local Terrain (0 m AGL)",
            schematicMslLabel: "Mean Sea Level (0 m AMSL)",
            missionHeading: "4D Waypoint Construction & Local Conflict Check",
            missionPoints: [
                "Select Departure Hub and Arrival Hub, then click Hub-to-Hub or map-click waypoints to generate altitude-indexed checkpoints.",
                "Set cruising altitude per leg or waypoint; vertical drop lines and the bottom Altitude Profile chart highlight airspace floor/ceiling intersections.",
                "Before saving or executing, Flight Ops runs local 4D trajectory separation checks across waypoints, time windows, and active restricted zones.",
            ],
            openMissionEditor: "Open Mission Editor",
        },
        safetySimulationSection: {
            heading: "Safety Monitoring, Alerts & Simulation / PX4 SITL",
            lead: "Monitor real-time corridor conformance, 4D predictive conflicts, failsafe escalation, and virtual or external PX4 autopilot feeds.",
            conformanceTitle: "4D Conformance Corridor",
            conformanceDesc:
                "Telemetry streams compare live GNSS position and AGL/AMSL altitude against the cleared corridor radius and altitude buffer, reporting lateral XTE, vertical delta, and SLA compliance.",
            conformanceStates: [
                {
                    status: "conforming",
                    detail: "Within lateral corridor radius and vertical altitude buffer.",
                },
                {
                    status: "non_conforming",
                    detail: "Breached lateral XTE or altitude band; raises alert and ATC review.",
                },
                {
                    status: "contingent",
                    detail: "Executing approved diversion or contingency failsafe trajectory.",
                },
            ],
            foresightTitle: "4D Foresight & Conflict Resolution",
            foresightDesc:
                "The predictive engine projects active trajectories forward to identify Closest Point of Approach (CPA) and Time to CPA (TCPA) before loss of separation occurs.",
            foresightPoints: [
                "Inspect ranked deconfliction maneuvers (altitude step, lateral offset, speed hold, or departure delay) in 4D preview before dispatching.",
                "Use Airspace Conflicts to run an immediate airspace scan, acknowledge warnings, and inspect SERA.3210 right-of-way rules.",
            ],
            controlTitle: "Control Center & Emergency Failsafes",
            controlDesc:
                "Dispatch real-time C2 commands (Takeoff, HOVER, RESUME, RTH, LAND, or ESTOP) from Control Center or Flight Cockpit, and manage Supervised Mode failsafes in Emergency.",
            controlLinks: {
                controlCenter: "Control Center",
                conflicts: "Conflicts",
                emergency: "Emergency",
            },
            simulationTitle: "Built-in Simulation Service",
            simulationDesc:
                "Use Simulation to run synthetic flight sessions against authorized or active flight plans without external autopilot hardware.",
            simulationPoints: [
                "Launch sessions with configurable cruise speed, time scale (x), and initial battery %, or power virtual devices ON/OFF.",
                "Inject chaos scenarios (GPS Failure, Battery Drain, C2 Link Lost, Motor Failure, Geofence Breach) to verify alert and failsafe escalation.",
                "Run Monte Carlo 4D Foresight ablation benchmarks in the Benchmark tab.",
            ],
            openSimulation: "Open Simulation",
            sitlTitle: "External PX4 / Gazebo SITL (MAVLink v2)",
            sitlDesc:
                "Connect an external PX4 SITL + Gazebo instance directly to Telemetry Gateway over MAVLink v2 UDP without changing flight plan workflows.",
            sitlSpecs: [
                { label: "MAVLink UDP Port", value: "UDP :14540" },
                { label: "System Mapping", value: "PX4-1 / MAV_SYS_ID=1" },
                { label: "Telemetry Source", value: 'source = "mavlink"' },
                { label: "Command ACK", value: "COMMAND_ACK (#77)" },
            ],
            sitlNote:
                'Register the drone device in Connectivity as PX4-1 (or set metadata mavlinkSystemId). When Telemetry Gateway ingests source = "mavlink", Simulation automatically yields so synthetic telemetry never overwrites PX4.',
            openConnectivity: "Open Connectivity",
        },
    },
    contextualHelp: {
        openHelp: "Open page help",
        closeHelp: "Close help drawer",
        drawerTitle: "Contextual Help",
        screenPurpose: "Screen purpose",
        operatingRoles: "Operating roles",
        yourRoleTag: "Your role",
        operationalSteps: "Operational steps",
        mapShortcutsTitle: "Cesium 3D/2D shortcuts",
        openFullGuide: "Open full guide",
        guideSectionRef: "Guide section",
        routeLabel: "Route",
        topics: {
            dashboard: {
                title: "Operations Center",
                purpose:
                    "Monitor network-wide active flights, online vertiports, fleet size, separation conflicts, and live Cesium 3D traffic from one view.",
                steps: [
                    "Check the top status badge for live WebSocket telemetry count or degraded service warnings.",
                    "Click KPI cells to jump directly to Flights, Hubs, Drones, or Active Conflicts.",
                    "Use the Tactical Map toolbar to toggle 4D Foresight predictions, 3D/2D projection, or Reset camera bounds.",
                    "Select any aircraft on the map to inspect its coordinates, altitude, battery, and active flight log.",
                ],
            },
            controlCenter: {
                title: "Live Operations & C2",
                purpose:
                    "Supervise active flights on Operations Radar, monitor real-time telemetry gauges, and dispatch C2 commands to connected UAVs.",
                steps: [
                    "Select an active or authorized flight in the Live Telemetry panel or click its track on the radar map.",
                    "Toggle Follow UAV, Airspace, Hubs, and ADS-B layers in the radar header to clear visual clutter.",
                    "Verify Link Status and Corridor conformance (XTE and vertical delta) before issuing maneuvers.",
                    "Use Flight Control to dispatch Takeoff, Hover, Resume, RTH, Land, or confirmed ESTOP commands.",
                    "Review Recent Commands and Active Alerts panels below to confirm COMMAND_ACK completion.",
                ],
            },
            connectivity: {
                title: "Device Connectivity",
                purpose:
                    "Register onboard UAV telemetry units or PX4/MAVLink bridges, issue mTLS X.509 certificates, and tune adaptive telemetry rates.",
                steps: [
                    "Click Register Device, link an existing Drone, and enter its identifier (such as PX4-1 for MAVLink sysId=1).",
                    "Open X.509 Certificate from row actions to issue or rotate 90-day RSA-2048 keys and download the Root CA.",
                    "Adjust Telemetry Mode (Idle, Normal 1 Hz, Enhanced 2 Hz, Emergency 10 Hz) per aircraft mission phase.",
                    "Ping Heartbeat or revoke compromised devices directly from the connectivity table.",
                ],
            },
            simulation: {
                title: "Flight Simulation",
                purpose:
                    "Execute synthetic UAV flights against authorized flight plans, inject onboard faults, toggle virtual devices, and run 4D Foresight benchmarks.",
                steps: [
                    "Click Launch Simulation, pick an ATC-authorized flight plan, and set speed, time scale (x), and starting battery.",
                    "Open a running session to inject fault scenarios (GPS Failure, Battery Drain, C2 Link Lost, Motor Failure, Geofence Breach).",
                    "Switch to Virtual Devices to power simulated hardware units ON or OFF.",
                    "Switch to the Benchmark tab to run headless Monte Carlo 4D Foresight ablation scenarios.",
                ],
            },
            missions: {
                title: "Mission Planning",
                purpose:
                    "Manage multi-leg mission templates, duplicate routes, schedule departures, and launch automated fleet dispatch.",
                steps: [
                    "Filter missions by code, name, or operational status, or click New Mission to open the 3D route builder.",
                    "Click Execute Mission on a ready template to preview legs, energy margin, and airspace crossings.",
                    "Choose Auto-Assign Best Drone or Manual selection, optionally enable Auto-Split via charging hubs, and launch.",
                    "Use row actions to schedule dispatch, revert to draft, or duplicate an existing route.",
                ],
            },
            missionEditor: {
                title: "Mission 3D Editor",
                purpose:
                    "Author 3D mission routes between vertiport hubs, manage stopovers and operational profiles, and inspect the vertical altitude profile.",
                steps: [
                    "Enter mission identity, select Departure Hub and Arrival Hub, and configure VLOS/BVLOS and lost-C2 failsafe behavior.",
                    "Use the map toolbar (Add, Draw, Hub-to-Hub) to place waypoints at the target altitude in meters.",
                    "Inspect the Altitude Profile chart below the map to spot airspace ceiling or floor intersections.",
                    "Switch to Waypoints tab to insert charging hub stopovers or run Auto-Plan, then save or execute the mission.",
                ],
            },
            flights: {
                title: "Flight Operations",
                purpose:
                    "Track planned, authorized, airborne, and completed flights, run pre-flight briefings, and manage ATC clearances.",
                steps: [
                    "Filter the flight log by flight number, drone registration, hub, or current flight status.",
                    "Click New Flight Plan to register a single-corridor operation with 4D departure/arrival windows.",
                    "Open a pending flight to review Route Feasibility and SORA v2.5 assessment before ATC authorization.",
                    "Use row actions on active flights to open Flight Cockpit, start/complete operations, or view Replay Dossier after landing.",
                ],
            },
            flightEditor: {
                title: "Flight Plan Editor",
                purpose:
                    "Create or update a 4D flight plan, validate energy feasibility and airspace sectors, and submit for ATC clearance.",
                steps: [
                    "Assign an available Drone, Departure Hub, Arrival Hub, Pilot ID, and cruising altitude/corridor buffers.",
                    "Place or refine route waypoints on the Cesium map and verify the vertical altitude profile.",
                    "Set the scheduled 4D departure and arrival window in the Schedule tab.",
                    "Save the flight plan, open Briefing to inspect weather/NOTAM/airspace checks, and await ATC authorization.",
                ],
            },
            flightDetail: {
                title: "Flight Detail & Replay Dossier",
                purpose:
                    "Review flight plan details, 4D feasibility, SORA risk score, and ATC authorization while active, or scrub blackbox telemetry replay post-flight.",
                steps: [
                    "Check Feasibility (FEASIBLE / MARGINAL / NO GO) and SORA v2.5 metrics before authorizing or starting a flight.",
                    "Open Briefing to verify METAR/TAF weather, ADS-B manned traffic, NOTAMs, and restricted sector intersections.",
                    "For authorized or active flights, switch to Flight Cockpit for live instruments and tactical C2.",
                    "For completed or aborted flights, use the Replay Dossier timeline scrubber and Audit tab to inspect frames, commands, and safety events.",
                ],
            },
            flightCockpit: {
                title: "3D Flight Cockpit",
                purpose:
                    "Operate a high-contrast tactical 3D cockpit for a single flight with live HUD instruments, 4D conformance SLA, and direct C2 maneuvers.",
                steps: [
                    "Monitor top bar 4D conformance (XTE and vertical error), C2 link freshness, and active alert triggers.",
                    "Toggle Follow UAV, Fit Route, Airspace, Hubs, and ADS-B layers directly from the cockpit top bar.",
                    "Use the Telemetry, Tactical C2, and Safety tabs in the side drawer to adjust target altitude/speed or pick a GOTO coordinate on the map.",
                    "Authorize pending plans (ATC/Admin) or trigger Abort / Emergency maneuvers when safety margins degrade.",
                ],
            },
            fleet: {
                title: "Fleet Orchestration",
                purpose:
                    "Balance UAV availability across active vertiport hubs, review automated rebalancing tasks, and tune multi-factor assignment weights.",
                steps: [
                    "Inspect pad utilization and stationed aircraft readiness per hub in the Hub Status tab.",
                    "Open Rebalancing and click Analyze Needs to detect under-stocked hubs and queue transfers.",
                    "Approve and execute pending transfers or create a Manual Rebalance task between donor and target hubs.",
                    "Switch to Configuration to activate presets or edit scoring weights summing to 100%.",
                ],
            },
            drones: {
                title: "Drone Registry",
                purpose:
                    "Register UAV airframes, configure battery capacity and propulsion specs, assign home hubs, and verify Remote ID compliance.",
                steps: [
                    "Click Register Drone to add registration number, manufacturer, model, Home Hub, and battery capacity (Wh).",
                    "Expand Advanced Energy & Performance to tune cruise speed, cruise/hover power, and wind tolerance used by feasibility checks.",
                    "Enter CTA-2063-A serial number, Vietnam registration ID, and MTOW in the regulatory section for compliance badges.",
                    "Filter by status or decommission retired airframes from row actions (Admin only).",
                ],
            },
            hubs: {
                title: "Vertiport Hubs",
                purpose:
                    "Manage takeoff and landing vertiports, protection airspace cylinders, concurrent pad capacity, and FAA AC 150/5390-2D geometry.",
                steps: [
                    "Switch between Split view (table plus Cesium map) and Table view from the top header toggle.",
                    "Select a hub row or map marker to highlight its protection cylinder and pad load.",
                    "Click Add Hub (Admin) or Edit Specifications (Admin / Hub Operator) and click the map to place exact coordinates.",
                    "Verify TLOF, FATO, Safety Area, and Floor/Ceiling bounds before saving or toggling Maintenance status.",
                ],
            },
            organizations: {
                title: "Organizations",
                purpose:
                    "Maintain tenant organizations, regulatory bodies, partners, and operator contact records across the UTM ecosystem.",
                steps: [
                    "Search by organization name, registration code, or contact metadata.",
                    "Click Register Organization (Admin) to onboard a drone operator, enterprise client, or authority.",
                    "Edit organization classification type, operational status, or contact information.",
                    "Deactivate inactive organizations via row actions when revoking tenant operations.",
                ],
            },
            airspace: {
                title: "Airspace & Geofencing",
                purpose:
                    "Inspect active NFZ, restricted, controlled, and hub corridor sectors, and run pre-flight 4D corridor clearance checks.",
                steps: [
                    "Filter sectors by code, name, status, or ED-269 restriction level.",
                    "Click Pre-Flight Check to test whether an origin-to-destination 4D path intersects any active restricted or prohibited sector.",
                    "Click Add Zone (Admin / ATC) to draw a new 3D circle or polygon geofence.",
                    "Open any sector row to review vertical datum (AGL/AMSL), effective schedule, or competent authority details.",
                ],
            },
            airspaceEditor: {
                title: "Airspace 3D Editor",
                purpose:
                    "Draw circular or polygonal 3D geofence volumes on Cesium, bind AGL/AMSL floor-to-ceiling slabs, and configure ED-269 metadata.",
                steps: [
                    "Enter zone code, name, classification type (such as No-fly zone or Hub corridor), and Floor/Ceiling altitudes in meters.",
                    "Select Vertical Datum (AGL or AMSL), ED-269 restriction, justification reason, and effective activation window.",
                    "Switch to the Boundary tab, choose Circle or Polygon mode, and click on the Cesium map to place the center or polygon vertices.",
                    "Use Undo or Clear on the map toolbar to refine vertices before saving (Admin/ATC) or deleting (Admin only).",
                ],
            },
            weather: {
                title: "Weather & AIS",
                purpose:
                    "Evaluate vertiport Go/No-Go weather thresholds, read aviation METAR/TAF/SIGMET bulletins, scan NOTAMs, and view live ADS-B traffic.",
                steps: [
                    "Review the Vertiport Go/No-Go Matrix and click a hub to inspect current wind, gusts, visibility, QNH, and 24-hour forecast.",
                    "Switch to METAR / TAF / SIGMET to monitor aerodrome observations and severe weather advisories.",
                    "Open NOTAM Board and filter by FIR, severity, or UAS TFR notices along planned corridors.",
                    "Check Live ADS-B Traffic to track nearby manned aircraft altitude, squawk, and ground/airborne state.",
                ],
            },
            conflicts: {
                title: "Airspace Conflicts",
                purpose:
                    "Detect, preview, and resolve 4D separation losses and geofence breaches using CPA/TCPA metrics and SERA.3210 right-of-way rules.",
                steps: [
                    "Click Run Airspace Scan to trigger immediate separation and geofence evaluation across active traffic.",
                    "Select an active conflict to center the radar map on the CPA point, give-way aircraft, and SERA.3210 rule.",
                    "Click Resolve to inspect Tactical Advisor ranked maneuvers (hover, altitude step, speed adjustment, reroute) and target values.",
                    "Apply the selected resolution to dispatch corrective C2 instructions and log the conflict in Resolved History.",
                ],
            },
            emergency: {
                title: "Emergency Response",
                purpose:
                    "Manage active UAV emergencies, toggle Supervised vs Autonomous failsafe mode, review blackbox incident replays, and configure protocols.",
                steps: [
                    "Toggle Supervised Mode in the header when personnel confirmation must gate automated failsafes.",
                    "Confirm or reject Pending Confirmation failsafe actions (RTH, LAND, HOVER, ESTOP) before the countdown expires.",
                    "Open Protocols to adjust automated response actions and confirmation timeouts per fault type.",
                    "Use Incident History and Trend Analysis tabs to replay blackbox telemetry frames and record root-cause findings.",
                ],
            },
            developer: {
                title: "Developer Portal",
                purpose:
                    "Issue scoped OEM API keys, test telemetry and registration endpoints in the API Playground, and inspect integration docs (Admin only).",
                steps: [
                    "Click Create API Key, enter the manufacturer name and validity days, and copy the one-time secret immediately.",
                    "Choose scoped permissions (telemetry write, drone register, status read) matching the external OEM gateway role.",
                    "Open API Playground to test live HTTP requests with an X-API-Key header against gateway endpoints.",
                    "Switch to Docs & Root CA to download trust certificates and open Swagger API specifications.",
                ],
            },
            settings: {
                title: "Settings & Clearance",
                purpose:
                    "Verify your signed-in operator profile and active RBAC permissions, switch EN/VI language, and set default Cesium map projection.",
                steps: [
                    "Inspect Operator Profile and the 12-row RBAC Clearance Matrix to confirm what actions your current role permits.",
                    "Switch Display Language between English and Tiếng Việt across UI labels, server events, and error messages.",
                    "Choose Default Projection (2D Flat or 3D Globe) and Default Basemap applied across tactical map views.",
                    "Open Platform Tools (Swagger UI) or Sign Out cleanly when ending your shift.",
                ],
            },
        },
    },
};
