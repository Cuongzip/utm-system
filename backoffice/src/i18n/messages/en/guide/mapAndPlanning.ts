export const enGuideMapAndPlanning = {
    tacticalMapSection: {
        heading: "3D Cesium Tactical Map, Airspace & Aviation Weather",
        lead: "Operate the shared 3D/2D Cesium geospatial workspace, author EUROCAE ED-269 geofences with AGL or AMSL vertical datums, and evaluate Vertiport Go/No-Go weather, NOTAMs, and live ADS-B manned traffic.",
        controlsHeading: "1. Cesium 3D/2D Camera, HUD & Layer Legend",
        controlsLead:
            "Every map workspace shares opaque Dark Slate HUD controls, persistent user projection settings, and standardized tactical color semantics.",
        gesturesSubheading: "Camera gestures, keyboard controls & 5 basemaps",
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
                mode3d: "Adjust camera range from regional horizon down to landing pad.",
            },
            orbitTilt: {
                gesture: "Ctrl + Left drag / Middle drag",
                mode2d: "Locked top-down orientation.",
                mode3d: "Orbit heading and tilt pitch freely to inspect altitude curtains.",
            },
            selectEntity: {
                gesture: "Left click entity",
                mode2d: "Open the object inspector panel for aircraft, route, hub, or conflict.",
                mode3d: "Select 3D aircraft, waypoint vertical tether, or corridor cylinder.",
            },
            modeSwitch: {
                gesture: "3D | 2D toggle",
                mode2d: "Switch to 3D tilted corridor perspective (48° tactical pitch).",
                mode3d: "Switch to 2D flat planimetric view.",
            },
            compassTilt: {
                gesture: "Compass & 48° | 90°",
                mode2d: "Compass resets map heading to True North (0°).",
                mode3d: "Reset North (0°) or toggle between 48° oblique and 90° top-down pitch.",
            },
            basemapReset: {
                gesture: "Basemap, Reset & Esc",
                mode2d: "Choose 1 of 5 basemaps (Satellite Hybrid, Satellite Clean, Tactical Dark, Light Gray, Street), fit active bounds, or exit Fullscreen (Esc).",
                mode3d: "Same 5 basemaps plus OSM 3D Buildings and World Terrain toggles when Cesium Ion is configured.",
            },
        },
        colorsSubheading: "Map layer & visual color semantics",
        colorLegend: [
            {
                field: "Red 3D Volume / Polygon",
                rule: "no_fly_zone · prohibited · emergency_exclusion",
                purpose:
                    "Hard exclusion airspace within [Floor, Ceiling]; local 4D planner flags red ZONE PENETRATION and blocks routine clearance.",
            },
            {
                field: "Amber / Yellow 3D Sector",
                rule: "restricted · temporary_restriction · warning",
                purpose:
                    "Requires explicit ATC authorization, conditional exemption, or heightened obstacle vigilance before transit.",
            },
            {
                field: "Slate / Blue Terminal Cylinder & Corridor",
                rule: "hub_corridor · hub_zone · controlled",
                purpose:
                    "Managed transit corridors and Vertiport terminal protection cylinders used for approach/departure sequencing.",
            },
            {
                field: "Aircraft Track Marker (Green / Bright Cyan / Red)",
                rule: "Nominal (>=20% batt) | Selected target | Alert (<20% / Emergency)",
                purpose:
                    "Shows live GNSS telemetry state at a glance; selected target highlights its trailing breadcrumb path and vertical ground tether.",
            },
        ],
        airspaceHeading: "2. Airspace & EUROCAE ED-269 Geofencing",
        airspaceLead:
            "Define permanent or scheduled 3D exclusion zones, restricted sectors, and hub corridors so every Mission and Flight Plan is automatically checked for spatial and temporal overlap.",
        openAirspaceEditor: "Open Airspace Editor",
        airspaceStepsHeading: "Step-by-step 3D zone authoring & Pre-Flight Check",
        airspaceSteps: [
            {
                title: "Run Pre-Flight Check or launch the 3D Airspace Editor",
                detail: "In Safety & Weather > Airspace, click Pre-Flight Check to test any origin-to-destination 4D path against active zones, or click Add Zone (Admin / ATC) to create a new geofence.",
                result: "Opens the split-view Cesium 3D geometry editor.",
            },
            {
                title: "Draw Circle radius or multi-vertex Polygon boundary",
                detail: "Switch to the Boundary tab or map toolbar: pick Circle to click a center point and set radius in meters, or pick Polygon to click 3 or more vertices (drag white vertex handles to refine, or use Undo / Clear).",
                result: "Bottom HUD calculates real-time covered area (ha / km²) and extrudes the 3D volume.",
            },
            {
                title: "Set Floor, Ceiling, and Vertical Datum (AGL vs AMSL)",
                detail: "In the Details tab, enter Floor and Ceiling altitudes in meters and choose AGL (terrain-relative) or AMSL (sea-level datum).",
                result: "Binds the vertical slab checked against waypoint altitudes in Altitude Profile and flight planning.",
            },
            {
                title: "Configure ED-269 restriction, schedule, and authority",
                detail: "Select Zone Type, confirm or override the derived EUROCAE ED-269 Restriction and Reason, optionally set effectiveStart / effectiveEnd timestamps, priority, and Competent Authority contact, then save.",
                result: "Active zones immediately take effect in spatial airspace checks.",
            },
        ],
        airspaceDatumHeading: "Vertical datum (AGL vs AMSL) & Airspace field dictionary",
        airspaceSummary:
            "Choosing the right vertical reference prevents terrain-clearance errors when corridors cross hills or coastal aerodromes.",
        aglNote:
            "AGL (Above Ground Level): measured upward from local terrain elevation directly beneath the drone or sector.",
        amslNote:
            "AMSL (Above Mean Sea Level): absolute orthometric elevation shared with manned ADS-B traffic and barometric altimeters.",
        schematicAria: "Vertical altitude band diagram showing AGL and AMSL separation",
        schematicAmslLabel: "AMSL Ceiling",
        schematicBandLabel: "Protected Sector [Floor - Ceiling]",
        schematicTerrainLabel: "Local Terrain (0 m AGL)",
        schematicMslLabel: "Mean Sea Level (0 m AMSL)",
        airspaceFields: [
            {
                field: "Zone Code, Name & Priority (code, name, priority)",
                rule: "Auto-gen code · Priority integer",
                purpose:
                    "Identifies the sector in conflict warnings; when two zones overlap spatially, higher priority governs the applied restriction.",
            },
            {
                field: "Floor, Ceiling & Vertical Reference (altitudeFloor, altitudeCeiling, verticalReference)",
                rule: "Meters · AGL | AMSL",
                purpose:
                    "Defines the 3D vertical slab; trajectories flying completely below Floor or safely above Ceiling (outside horizontal buffer) pass without penetration.",
            },
            {
                field: "ED-269 Restriction & Reason (restriction, reason, conditionExpression)",
                rule: "prohibited | req_authorisation | conditional | no_restriction",
                purpose:
                    "Standardizes machine-readable access rules per EUROCAE ED-269 (for example air_traffic, sensitive, population, nature, emergency).",
            },
            {
                field: "Effective Window & Recurring Schedule (effectiveStart, effectiveEnd, schedule)",
                rule: "ISO-8601 timestamps & time windows",
                purpose:
                    "Activates temporary TFRs or daytime-only restrictions exclusively during overlapping 4D flight departure/arrival windows.",
            },
            {
                field: "Competent Authority & Rules (authority, rules)",
                rule: "Authorization contact & maxSpeed / allowedOrganizations",
                purpose:
                    "Specifies who grants clearance and enforces in-zone speed caps or organization whitelists.",
            },
        ],
        airspaceStatusesHeading: "Airspace zone types, restrictions & operational statuses",
        airspaceStatuses: [
            {
                status: "no_fly_zone",
                code: "no_fly_zone / prohibited / emergency_exclusion",
                meaning:
                    "Strict exclusion airspace (military/sensitive sites or active emergency cordons).",
                impact: "Defaults to Prohibited restriction; triggers red ZONE PENETRATION and blocks standard flight filing unless emergency exempt.",
            },
            {
                status: "restricted",
                code: "restricted / temporary_restriction",
                meaning:
                    "Controlled entry airspace requiring explicit authorization or schedule coordination.",
                impact: "Defaults to Req auth; flags pre-flight briefing for ATC review before Authorize.",
            },
            {
                status: "hub_corridor",
                code: "hub_corridor / controlled / warning",
                meaning:
                    "Structured transit corridors, vertiport approach zones, or obstacle advisory sectors.",
                impact: "Guides standard routing and surfaces situational advisories in Pilot Briefing without hard blocking.",
            },
            {
                status: "active",
                code: "active",
                meaning:
                    "Geofence is currently enforced across all 4D trajectory and live conformance checks.",
                impact: "Evaluated on every Mission save, Flight feasibility check, and live telemetry frame.",
            },
            {
                status: "inactive",
                code: "inactive",
                meaning: "Draft, archived, or suspended zone retained in records but not enforced.",
                impact: "Bypassed by 4D conflict and conformance engines until reactivated.",
            },
        ],
        weatherHeading: "3. Aviation Weather, NOTAMs & Live ADS-B (Weather & AIS)",
        weatherLead:
            "External aviation feeds publish live weather observations, NOTAM bulletins, and nearby manned ADS-B traffic for immediate pre-flight checks.",
        openWeatherCta: "Weather & AIS",
        weatherStepsHeading: "Step-by-step meteorological & airspace intelligence check",
        weatherSteps: [
            {
                title: "Check the Vertiport Go/No-Go Matrix",
                detail: "Open Safety & Weather > Weather & AIS and click any Vertiport Hub card at the top to load its surface wind, gusts, visibility, cloud ceiling, QNH pressure, and 24-hour forecast.",
                result: "Compares live station meteorology against UAV operating thresholds.",
            },
            {
                title: "Inspect METAR, TAF, and SIGMET aviation bulletins",
                detail: "Switch to the METAR / TAF / SIGMET tab to read decoded aerodrome observations, terminal forecasts, and convective or wind-shear advisories.",
                result: "Identifies flight category shifts (VFR, MVFR, IFR, LIFR) before scheduling BVLOS legs.",
            },
            {
                title: "Filter NOTAM Board for UAS TFR notices",
                detail: "Open NOTAM Board and filter by FIR, severity, or classification (UAS TFR, FDC TFR, NOTAM D) to spot temporary crane obstacles, VIP exclusions, or military exercises.",
                result: "Highlights active notices intersecting planned flight windows.",
            },
            {
                title: "Monitor Live ADS-B manned aircraft traffic",
                detail: "Switch to Live ADS-B Traffic to inspect callsign, barometric altitude, ground speed, squawk code, and airborne/ground state of nearby manned aviation.",
                result: "Supports SERA.3210 manned-priority separation awareness.",
            },
        ],
        weatherRefHeading: "Weather parameters, NOTAM classes & Go/No-Go verdicts",
        weatherFields: [
            {
                field: "Wind Speed & Wind Gusts (m/s or kt)",
                rule: "Compared vs Drone windToleranceMs",
                purpose:
                    "Primary Go/No-Go driver; gusts approaching or exceeding the assigned Drone's windToleranceMs downgrade feasibility to Marginal or No go.",
            },
            {
                field: "Visibility, Cloud Ceiling & WMO Weather Code",
                rule: "Meters / km & localized WMO phenomena",
                purpose:
                    "Governs VLOS visual separation minimums and flags precipitation, fog, or thunderstorm cells degrading optical/GNSS sensors.",
            },
            {
                field: "QNH Barometric Pressure & Temperature",
                rule: "hPa & °C",
                purpose:
                    "Calibrates AMSL barometric altimetry and accounts for high-temperature air density reduction affecting rotor hover power.",
            },
        ],
        weatherStatuses: [
            {
                status: "go",
                code: "go (Feasible / VFR)",
                meaning:
                    "Wind, gusts, visibility, and precipitation are safely within standard UAV operating limits.",
                impact: "Clears meteorological check in Pre-Flight Briefing.",
            },
            {
                status: "marginal",
                code: "marginal (Caution / MVFR)",
                meaning:
                    "Moderate gusts, reduced visibility, or light rain nearing airframe or VLOS thresholds.",
                impact: "Requires Pilot and ATC review of airframe windToleranceMs and battery reserve before authorizing.",
            },
            {
                status: "no_go",
                code: "no_go (No go / Severe)",
                meaning:
                    "Severe wind/gusts, thunderstorm SIGMET, or visibility below safe operating minimums.",
                impact: "Recommends holding departure on ground or diverting airborne traffic to nearest safe hub.",
            },
            {
                status: "uas_tfr",
                code: "uas_tfr / fdc_tfr / notam_d",
                meaning:
                    "Temporary Flight Restriction or Aeronautical Notice affecting UAS altitude bands.",
                impact: "Surfaced directly inside Flight Pre-Flight Briefing for corridor clearance verification.",
            },
        ],
    },
    flightOperationsSection: {
        heading: "4D Mission Planning, Flight Clearances & Fleet Orchestration",
        lead: "Design reusable multi-leg 4D Missions, file concrete Flight Plans backed by EnergyMath feasibility and SORA v2.5 risk scoring, obtain ATC authorization, and balance UAV inventory across Vertiport Hubs.",
        missions: {
            title: "1. 4D Mission Planning",
            lead: "Missions act as reusable 3D/4D route templates between Vertiport Hubs with intermediate charging or payload stopovers and automated multi-drone or sequential dispatch.",
            ctaLabel: "Missions",
            stepsHeading: "Step-by-step 3D route authoring & automated execution",
            steps: [
                {
                    title: "Create Mission and declare operational profile",
                    detail: "Open Planning & Assets > Missions and click New Mission. Enter Name, Code (AUTO-GEN), Departure Hub, Arrival Hub, Flight Type, EU Operation Category (open, specific, certified), VLOS Mode (vlos, evlos, bvlos), Lost C2 Link procedure, and Payload Weight (kg).",
                    result: "Initializes route bounds and airframe capability constraints.",
                },
                {
                    title: "Place 3D waypoints and inspect Altitude Profile",
                    detail: "Use the Cesium toolbar (Add Point, Draw, Hub-to-Hub) to place waypoints and set altitudes in meters. Watch the bottom Altitude Profile chart: if red ZONE PENETRATION appears, drag vertices laterally or adjust altitude until clear.",
                    result: "Guarantees geometric clearance against active Airspace Floor/Ceiling bands.",
                },
                {
                    title: "Insert stopover hubs or run Auto-Plan",
                    detail: "In the Waypoints tab, configure waypoint actions (fly_through, hover, photo, payload_drop, winch_drop) or add Hub stopovers (recharge 30 min, battery_swap 10 min, relay_handoff 10 min, payload_pickup/dropoff 5 min).",
                    result: "Splits long corridors into energy-safe legs across intermediate hubs.",
                },
                {
                    title: "Execute Mission with Auto-Assign Best Drone",
                    detail: "Save the mission, then click Execute Mission from the list or editor. Choose Auto-Assign Best Drone (or manual selection), pick Same-Drone Sequential or Multi-Drone Relay mode, enable Auto-Split if needed, and launch.",
                    result: "Automatically generates concrete Flight Plan leg(s) ready for ATC authorization.",
                },
            ],
            fieldsHeading: "Mission fields, stopover types & operational purpose",
            fields: [
                {
                    field: "Departure & Arrival Hubs (departureHubId, arrivalHubId)",
                    rule: "Required active Hub UUIDs",
                    purpose:
                        "Anchors route start and end pads, determines candidate stationed Drones at the departure hub, and bounds terminal elevation.",
                },
                {
                    field: "Operation Category & VLOS Mode (operationCategory, vlosMode)",
                    rule: "open | specific | certified · vlos | evlos | bvlos",
                    purpose:
                        "Declares EU 2019/947 regulatory category and visual line-of-sight regime propagated into SORA risk assessment on generated Flights.",
                },
                {
                    field: "Lost C2 Link Procedure (lostC2LinkProcedure)",
                    rule: "return_to_home | hover_and_wait | land_immediately | continue_mission | divert_to_alternate",
                    purpose:
                        "Pre-programs deterministic onboard behavior if command-and-control telemetry drops mid-flight.",
                },
                {
                    field: "Payload Weight & Required Capabilities (payloadWeightKg, requiredCapabilities)",
                    rule: "0-50 kg & capability tags",
                    purpose:
                        "Filters Fleet auto-assignment so only Drones meeting payload mass and sensor/winch tags can be selected.",
                },
                {
                    field: "Schedule Type, Priority & Special Operation (scheduleType, priority, specialOperation)",
                    rule: "immediate | scheduled · priority 0-100",
                    purpose:
                        "Controls immediate vs timed dispatch; Special Operation (SAR/medevac/security) elevates priority >= 100 for SERA.3210 right-of-way precedence.",
                },
                {
                    field: "Waypoint Type, Action & Stopover (waypointType, action, stopoverType)",
                    rule: "coordinate | hub · recharge | battery_swap | relay_handoff",
                    purpose:
                        "Adds deterministic ground turnaround time (5 to 30 min) and decides whether one drone recharges or hands off to a fresh relay drone at the intermediate hub.",
                },
            ],
            statusesHeading: "Mission lifecycle statuses & execution rules",
            statuses: [
                {
                    status: "draft",
                    code: "draft",
                    meaning: "Route template is being authored or edited.",
                    impact: "Fully editable; can be validated and executed directly or promoted to Ready/Scheduled.",
                },
                {
                    status: "ready",
                    code: "ready",
                    meaning: "Validated mission template cleared for on-demand dispatch.",
                    impact: "Available for one-click Execute Mission whenever an airframe is stationed.",
                },
                {
                    status: "scheduled",
                    code: "scheduled",
                    meaning: "Queued for dispatch at a declared scheduledAt timestamp.",
                    impact: "Reserves operational planning visibility ahead of departure window.",
                },
                {
                    status: "executing",
                    code: "executing",
                    meaning: "One or more generated Flight legs are currently active in progress.",
                    impact: "Locks structural route edits on the active execution run; monitor child legs in Flights / Control Center.",
                },
                {
                    status: "paused",
                    code: "paused",
                    meaning:
                        "Multi-leg mission execution is temporarily held between legs or holding in place.",
                    impact: "Awaits operator resume or abort action.",
                },
                {
                    status: "completed",
                    code: "completed",
                    meaning: "All generated flight legs landed and closed normally.",
                    impact: "Template remains reusable: can be executed again or duplicated for future runs.",
                },
                {
                    status: "aborted",
                    code: "aborted / cancelled / failed",
                    meaning:
                        "Execution was terminated early by operator command, pre-departure cancellation, or leg fault.",
                    impact: "Logs execution outcome in history; template can be inspected, adjusted, and re-run once conditions clear.",
                },
            ],
        },
        flights: {
            title: "2. Flight Plans, SORA v2.5 & ATC Clearance",
            lead: "A Flight Plan represents a concrete, time-bounded 4D operational intent binding a specific Drone, Pilot, corridor tube, energy feasibility check, SORA v2.5 SAIL assessment, and ATC authorization.",
            ctaLabel: "Flights",
            stepsHeading:
                "Step-by-step flight filing, feasibility audit, ATC authorization & replay",
            steps: [
                {
                    title: "File a 4D Flight Plan with Drone and corridor buffers",
                    detail: "Open Planning & Assets > Flights and click New Flight Plan. Pick an Available Drone, Departure Hub, Arrival Hub, Pilot ID, Cruising Altitude (m), Corridor Radius (1-500 m), and Altitude Buffer (1-150 m), then set Waypoints and Scheduled Departure / Arrival timestamps.",
                    result: "Defines the exact 4D spatiotemporal volume reserved for this flight.",
                },
                {
                    title: "Verify EnergyMath Route Feasibility & SORA v2.5 SAIL score",
                    detail: "Inspect the Route Feasibility panel (distance, flight duration, Wh consumption vs usable battery reserve -> Feasible, Marginal, or No go) and review SORA v2.5 parameters (Population Density, Airspace Encounter Category AEC 1-12, ground/ARC mitigations -> SAIL I to VI).",
                    result: "Flags under-powered or high-risk urban trajectories before submission.",
                },
                {
                    title: "Review Pre-Flight Briefing and obtain ATC Authorization",
                    detail: "Open Flight Detail > Briefing to audit live METAR/TAF weather, NOTAM TFRs, ADS-B traffic, and ED-269 zone crossings in one view. An ATC or Admin operator then clicks Authorize (or Reject with reason).",
                    result: "Transitions flight to Authorized (authorizationStatus = approved) and operational intent to Accepted.",
                },
                {
                    title: "Start flight, operate 3D Cockpit, and scrub Replay Dossier after landing",
                    detail: "At departure time, click Start (status -> Active) and open Flight Cockpit for dedicated #0B1220 HUD instruments and C2 control. After landing (Completed) or termination (Cancelled / Emergency landing), open Flight Detail to scrub the blackbox Replay Dossier.",
                    result: "Completes the closed-loop lifecycle and releases the Drone back to pad inventory.",
                },
            ],
            fieldsHeading: "Flight Plan fields, 4D corridor tube & SORA v2.5 purpose",
            fields: [
                {
                    field: "Flight Number, Assigned Drone & Pilot (flightNumber, droneId, pilotId)",
                    rule: "Auto-gen code · Required droneId",
                    purpose:
                        "Binds the airframe's physical battery/power/wind specs to this flight and records the accountable remote pilot.",
                },
                {
                    field: "4D Schedule Window (scheduledDeparture, scheduledArrival)",
                    rule: "Required ISO-8601 start & end",
                    purpose:
                        "Enables strategic 4D deconfliction against other scheduled flights and time-windowed Airspace restrictions.",
                },
                {
                    field: "Cruising Altitude, Corridor Radius & Altitude Buffer (cruisingAltitudeM, corridorRadiusM, altitudeBufferM)",
                    rule: "Radius 1-500 m · Alt buffer 1-150 m",
                    purpose:
                        "Defines the 3D conformance tube around the planned polyline; during live flight, exceeding corridorRadiusM (XTE) or altitudeBufferM triggers Non-conforming alerts.",
                },
                {
                    field: "Expected Initial Battery & Turnaround (expectedInitialBatteryPct, minimumTurnaroundMinutes)",
                    rule: "% charge & minutes",
                    purpose:
                        "Refines EnergyMath feasibility for multi-leg sequences where a drone departs after a timed pad recharge.",
                },
                {
                    field: "SORA v2.5 Risk Inputs (populationDensityClass, groundMitigationScore, airspaceEncounterCategory, arcStrategicMitigation)",
                    rule: "Controlled ground..Gathering · AEC 1..12",
                    purpose:
                        "Computes JARUS SORA v2.5 Final Ground Risk Class (GRC), Residual Air Risk Class (ARC), and resulting SAIL I-VI assurance level.",
                },
                {
                    field: "Remote ID Technology (identificationTechnology)",
                    rule: "network_remote_id | direct_remote_id | dual_remote_id | none",
                    purpose:
                        "Documents ASTM F3411 broadcast/network telemetry compliance required for BVLOS and controlled airspace clearance.",
                },
            ],
            statusesHeading: "Flight lifecycle & ATC authorization statuses",
            statuses: [
                {
                    status: "planned",
                    code: "planned / scheduled",
                    meaning:
                        "Flight Plan is registered and awaiting ATC clearance or its scheduled departure window.",
                    impact: "Editable (waypoints, schedule, buffers); cannot dispatch live C2 takeoff until ATC authorizes.",
                },
                {
                    status: "authorized",
                    code: "authorized (ATC approved)",
                    meaning:
                        "ATC has verified feasibility, SORA risk, and airspace separation and issued clearance.",
                    impact: "Unlocks Start flight, Simulation session launch, and Flight Cockpit readiness.",
                },
                {
                    status: "active",
                    code: "active",
                    meaning: "Aircraft is airborne executing the cleared 4D trajectory.",
                    impact: "Sets Drone to In flight; enables live 4D Conformance monitoring, 4D Foresight CPA prediction, and tactical C2 commands.",
                },
                {
                    status: "diverted",
                    code: "diverted",
                    meaning:
                        "Aircraft is executing an approved alternate/contingency reroute away from its original corridor.",
                    impact: "Maintains active radar tracking under Contingent conformance state until landing.",
                },
                {
                    status: "emergency_landing",
                    code: "emergency_landing",
                    meaning:
                        "Critical fault or interdiction order has forced immediate descent/landing.",
                    impact: "Triggers the high-priority top alert banner, Emergency incident workflow, and blackbox capture.",
                },
                {
                    status: "completed",
                    code: "completed",
                    meaning: "Aircraft landed safely at destination and flight plan is closed.",
                    impact: "Releases Drone status from In flight and unlocks full post-flight Replay Dossier & Audit timeline.",
                },
                {
                    status: "cancelled",
                    code: "cancelled / rejected",
                    meaning:
                        "Flight was cancelled prior to completion, aborted, or denied clearance by ATC (authorizationStatus = rejected).",
                    impact: "Frees reserved airspace slot and Drone assignment; preserves rejection/abort reason in audit log.",
                },
            ],
        },
        fleet: {
            title: "3. Fleet Orchestration & Hub Rebalancing",
            lead: "Fleet Orchestration prevents pad starvation and overflow across the Vertiport network by monitoring live hub stock levels, recommending empty repositioning flights, and tuning multi-factor drone assignment weights.",
            ctaLabel: "Fleet",
            stepsHeading: "Step-by-step pad balancing & scoring configuration",
            steps: [
                {
                    title: "Audit pad occupancy in Hub Status",
                    detail: "Open Planning & Assets > Fleet. Inspect stationed vs maximum pad capacity per hub and expand any station to see which Drones are Available, Charging, or in Maintenance.",
                    result: "Highlights hubs marked Low stock or nearing pad saturation.",
                },
                {
                    title: "Run Analyze Needs to generate transfer recommendations",
                    detail: "Switch to the Rebalancing tab and click Analyze Needs. The engine identifies donor hubs with surplus Available UAVs and target hubs with deficits.",
                    result: "Queues Pending rebalancing tasks with recommended Drone, donor hub, and receiver hub.",
                },
                {
                    title: "Approve recommended transfers or create Manual Rebalance",
                    detail: "Approve and execute a Pending task (or click Manual Rebalance to specify donor hub, target hub, and Drone directly).",
                    result: "Creates a repositioning transfer flight and tracks it through In progress to Completed.",
                },
                {
                    title: "Tune assignment scoring weights to 100%",
                    detail: "Open the Configuration tab to activate an operational preset or adjust custom percentage weights (battery level, proximity, airframe health/hours, payload fit) summing strictly to 100%.",
                    result: "Governs how Mission Auto-Assign ranks candidate Drones across the network.",
                },
            ],
            refHeading: "Scoring parameters & rebalancing lifecycle statuses",
            fields: [
                {
                    field: "Stationed Load & Minimum Reserve Threshold",
                    rule: "Stationed count / maxSimultaneousDrones",
                    purpose:
                        "Flags Low stock hubs before scheduled mission peaks fail due to zero local available airframes.",
                },
                {
                    field: "Multi-Factor Assignment Weights (Sum = 100%)",
                    rule: "Battery % · Distance · Health/Hours · Payload margin",
                    purpose:
                        "Deterministically ranks candidate Available Drones during Mission Execute Auto-Assign.",
                },
            ],
            statuses: [
                {
                    status: "low_stock",
                    code: "low_stock",
                    meaning:
                        "Hub's Available drone count has dropped below its minimum operational reserve.",
                    impact: "Prioritizes this vertiport as a receiver target when Analyze Needs runs.",
                },
                {
                    status: "pending",
                    code: "pending -> approved",
                    meaning:
                        "Rebalancing transfer recommendation generated and awaiting Hub Operator / Admin approval.",
                    impact: "Does not move aircraft until operator confirms and dispatches the transfer.",
                },
                {
                    status: "in_progress",
                    code: "in_progress",
                    meaning:
                        "Repositioning flight is actively transferring the UAV from donor hub to target hub.",
                    impact: "Counts against target pad arrival load and locks the Drone as In flight.",
                },
                {
                    status: "completed",
                    code: "completed / cancelled / failed",
                    meaning:
                        "Terminal state of the rebalancing task after landing, manual cancellation, or dispatch failure.",
                    impact: "Updates Drone currentHubId to the receiver vertiport upon completion.",
                },
            ],
        },
    },
};
