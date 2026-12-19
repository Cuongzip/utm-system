export const enGuideCoreAndRoles = {
    metaTitle: "Operations Guide",
    topBar: {
        brandLabel: "Operations handbook",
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
            "Complete step-by-step operating procedures, field-level data dictionary, status lifecycles, 4-role RBAC clearances, Cesium 3D/4D planning, and PX4 SITL integration.",
        activeSessionBanner: "Active session: {username} ({roles})",
        guestBanner:
            "Public handbook mode. Sign in to highlight your active role clearances and open protected routes directly.",
        sectionNavAria: "Operations guide chapters",
        prevSection: "Previous chapter",
        nextSection: "Next chapter",
    },
    sections: {
        quickstart: "01. End-to-End Workflow",
        roles: "02. 4 Operational Roles",
        registryAssets: "03. Registry, Drones & Connectivity",
        tacticalMap: "04. 3D Map, Airspace & Weather",
        flightOperations: "05. Missions, Flights & Fleet",
        safetySimulation: "06. Live C2, Safety & PX4 SITL",
    },
    commonTables: {
        fieldCol: "Field / Parameter",
        unitRuleCol: "Rule / Unit",
        purposeCol: "Operational purpose & how the system uses it",
        statusCol: "Status",
        meaningCol: "What this status means",
        impactCol: "Trigger & scheduling / C2 impact",
        stepResultLabel: "System check:",
        allowedRolesLabel: "Clearance:",
        openModuleCta: "Open {screen}",
    },
    toc: {
        sidebarAria: "Page table of contents",
        navAria: "On this page navigation",
        title: "On this page",
        mobileToggleLabel: "On this page",
        chapterCounter: "Chapter {current} / {total}",
        relatedRoutesHeading: "Quick open screens",
        backToTop: "Back to top",
        routes: {
            dashboard: "Operations Center",
            controlCenter: "Control Center",
            connectivity: "Connectivity",
            simulation: "Simulation",
            missions: "Missions",
            newMission: "New Mission",
            flights: "Flights",
            fleet: "Fleet",
            drones: "Drones",
            hubs: "Vertiport Hubs",
            organizations: "Organizations",
            airspace: "Airspace",
            weather: "Weather & AIS",
            conflicts: "Conflicts",
            emergency: "Emergency",
            developer: "Developer Portal",
            settings: "Settings",
        },
        items: {
            qsWorkflow: "Operations scope",
            qsHowto: "How to use this handbook",
            qsPipeline: "6-stage operational pipeline",
            qsSteps: "Step-by-step execution procedure",
            qsChecklist: "Shift readiness & debrief checklist",
            rolesHandoff: "Cross-role shift handoff",
            rolesMatrix: "12-domain capability matrix",
            rolesTiers: "Access tier definitions",
            rolesAccounts: "Demo accounts & Settings",
            regOrganizations: "Organization scope & clearance",
            regOrganizationsSteps: "Onboarding & governance steps",
            regOrganizationsRef: "Fields, types & statuses",
            regHubs: "Vertiport scope & clearance",
            regHubsSteps: "Setup & 3D coordinate placement",
            regHubsFields: "Airspace cylinder & FAA geometry fields",
            regHubsStatuses: "Hub & geometry compliance statuses",
            regDrones: "Airframe registry & clearance",
            regDronesSteps: "Registration & calibration steps",
            regDronesFields: "Drone fields & physics/regulatory purpose",
            regDronesStatuses: "Drone statuses & dispatch locking",
            regConnectivity: "Connectivity scope & clearance",
            regConnectivitySteps: "Device linking & X.509 certificate steps",
            regConnectivityRef: "Telemetry modes & link statuses",
            mapControls: "Tactical HUD & map workspace",
            mapGestures: "Camera gestures & 5 basemaps",
            mapColors: "Airspace & aircraft color legend",
            mapAirspace: "Geofencing scope & editor",
            mapAirspaceSteps: "Circle/Polygon drawing & Pre-Flight Check",
            mapAirspaceDatum: "AGL vs AMSL datum & zone fields",
            mapAirspaceStatuses: "Zone types, restrictions & statuses",
            mapWeather: "AIS feed scope & clearance",
            mapWeatherSteps: "Go/No-Go, METAR, NOTAM & ADS-B steps",
            mapWeatherRef: "Weather thresholds & verdict statuses",
            opsMissions: "Mission template scope & clearance",
            opsMissionsSteps: "3D route design & execution steps",
            opsMissionsFields: "Mission fields, stopovers & VLOS/BVLOS",
            opsMissionsStatuses: "Mission statuses & dispatch eligibility",
            opsFlights: "Flight clearance scope & roles",
            opsFlightsSteps: "Filing, feasibility, briefing & authorization",
            opsFlightsFields: "4D corridor, energy & SORA/SAIL fields",
            opsFlightsStatuses: "Flight lifecycle & authorization statuses",
            opsFleet: "Fleet balancing scope & clearance",
            opsFleetSteps: "Pad capacity analysis & transfer steps",
            opsFleetRef: "Scoring weights & rebalancing statuses",
            safeC2: "Radar, Cockpit & C2 scope",
            safeC2Steps: "Radar tracking & C2 command procedure",
            safeC2Conformance: "4D conformance metrics & statuses",
            safeC2Commands: "C2 command types & ACK lifecycle",
            safeConflicts: "Foresight & separation scope",
            safeConflictsSteps: "Airspace scan, CPA/TCPA & SERA.3210",
            safeConflictsStatuses: "Severities, maneuvers & conflict statuses",
            safeEmergency: "Failsafe & blackbox scope",
            safeEmergencySteps: "Supervised/Auto mode & replay steps",
            safeEmergencyStatuses: "Fault types, interdiction & incident statuses",
            safeSimOem: "Simulation, SITL & OEM scope",
            safeSimSteps: "Synthetic flights, fault injection & benchmark",
            safePx4Oem: "PX4 MAVLink UDP :14540 & OEM API keys",
        },
    },
    navGroups: {
        gettingStarted: "Getting started",
        infrastructure: "Infrastructure & fleet",
        mapAirspace: "Map, airspace & AIS",
        flightOps: "Missions & flight ops",
        safetySim: "C2, safety & simulation",
    },
    topics: {
        quickstart: {
            title: "Operations manual",
            summary:
                "Complete end-to-end operating procedures, field-level data dictionary, status lifecycles, 4-role RBAC clearances, Cesium 3D/4D planning, and PX4 SITL integration.",
        },
        roles: {
            title: "Operational roles & RBAC",
            summary:
                "Access across the platform follows a 4-role permission model enforced consistently across sign-in, navigation, and operational actions.",
        },
        organizations: {
            title: "Organizations",
            summary:
                "Every Vertiport Hub, Drone airframe, and fleet operator belongs to a registered Organization record used for ownership tracking, regulatory accountability, and airspace access rules.",
        },
        hubs: {
            title: "Vertiport hubs",
            summary:
                "Vertiport Hubs define takeoff, landing, and charging stations along with their surrounding 3D terminal protection airspace cylinders and FAA AC 150/5390-2D physical pad geometry.",
        },
        drones: {
            title: "Drone registry",
            summary:
                "Each Drone record stores battery Wh, cruise/hover power draw, speed, wind tolerance, and MTOW to drive pre-flight EnergyMath feasibility, Weather Go/No-Go, SORA ground risk, and Fleet assignment.",
        },
        connectivity: {
            title: "Device connectivity & PKI",
            summary:
                "Device Connectivity binds physical telemetry modems, GCS bridges, or PX4 SITL instances to registered Drones using 90-day RSA-2048 X.509 mTLS certificates and adaptive reporting rates.",
        },
        "map-controls": {
            title: "Cesium 3D/2D map controls",
            summary:
                "Operate the shared 3D/2D Cesium tactical map with opaque Dark Slate HUD controls, persistent user projection settings, 5 basemaps, and standardized layer color semantics.",
        },
        airspace: {
            title: "Airspace & ED-269 geofencing",
            summary:
                "Define permanent or scheduled 3D exclusion zones, restricted sectors, and hub corridors with AGL or AMSL vertical datums so every Mission and Flight Plan is checked automatically.",
        },
        weather: {
            title: "Weather & AIS intelligence",
            summary:
                "External aviation feeds publish live weather observations, NOTAM bulletins, and nearby manned ADS-B traffic for immediate pre-flight checks.",
        },
        missions: {
            title: "4D mission planning",
            summary:
                "Missions act as reusable 3D/4D route templates between Vertiport Hubs with intermediate charging or payload stopovers and automated multi-drone or sequential dispatch.",
        },
        flights: {
            title: "Flight plans & ATC clearance",
            summary:
                "A Flight Plan represents a concrete, time-bounded 4D operational intent binding a specific Drone, Pilot, corridor tube, energy feasibility check, SORA v2.5 SAIL assessment, and ATC authorization.",
        },
        fleet: {
            title: "Fleet orchestration",
            summary:
                "Fleet Orchestration prevents pad starvation and overflow across the Vertiport network by monitoring live hub stock levels, recommending empty repositioning flights, and tuning assignment weights.",
        },
        "control-center": {
            title: "Control center, cockpit & C2",
            summary:
                "Track multiple active flights on Control Center or open the dedicated #0B1220 3D Flight Cockpit for single-aircraft instrument flying, 4D conformance SLA, and direct C2 dispatch.",
        },
        conflicts: {
            title: "4D foresight & conflicts",
            summary:
                "The 4D Foresight engine projects active trajectories forward (3, 5, and 10 minutes) to compute Closest Point of Approach (CPA), Time to CPA (TCPA), and SERA.3210 right-of-way rules.",
        },
        emergency: {
            title: "Emergency & blackbox replay",
            summary:
                "Govern automated and human-supervised failsafe protocols across 17 fault types (battery, C2 signal, GNSS, motor, geofence, collision, weather, Remote ID), authority interdiction orders, and frame-by-frame Blackbox incident investigation.",
        },
        simulation: {
            title: "Simulation, PX4 SITL & OEM",
            summary:
                "Test end-to-end flight plans with the built-in Simulation service, connect real PX4 SITL + Gazebo physics over MAVLink v2 UDP :14540, or onboard third-party OEM gateways via scoped API keys.",
        },
    },
    actions: {
        copyPage: "Copy page as Markdown",
        copied: "Copied Markdown",
        copyPageLink: "Copy page link",
        linkCopied: "Page link copied",
        copySectionLink: "Copy link to section",
        openMenu: "Open manual navigation",
        closeMenu: "Close manual navigation",
        menuLabel: "Manual",
        prevPage: "Previous",
        nextPage: "Next",
        contextManualLabel: "UTM Operations Manual",
        contextScopeLabel: "4 RBAC roles · EN / VI",
        guestContextNote: "Public reference mode",
        overviewHeading: "Operations scope",
        sidebarNavAria: "Operations manual navigation",
        paginationAria: "Manual page navigation",
        rolesBadgeLabel: "Operating roles",
    },
    quickstart: {
        heading: "End-to-End Operational Workflow",
        lead: "Execute this 6-stage standard operating procedure from shift sign-in and asset verification through ATC clearance, live 3D supervision, and post-flight replay.",
        overviewBody: [
            "The UTM Operations platform coordinates Unmanned Aircraft System (UAS) traffic across vertiport hubs, 3D geofenced airspace, 4D trajectory planning, and live command-and-control (C2) telemetry.",
            "Every chapter in this handbook maps directly to live screens, operational checks, and status lifecycles. Sign in with SSO to highlight your role clearances and open screens directly.",
        ],
        howToHeading: "How to use this handbook",
        howToIntro: "The manual is organized into five operational sections:",
        howToItems: [
            {
                slug: "roles",
                label: "Getting started & RBAC",
                description:
                    "End-to-end workflow gates, shift handoff order, and the 12-domain capability clearance matrix across admin, hub_operator, pilot, and atc.",
            },
            {
                slug: "drones",
                label: "Infrastructure & fleet",
                description:
                    "Registration, physical pad geometry, airframe battery/propulsion parameters, and RSA-2048 X.509 device connectivity.",
            },
            {
                slug: "airspace",
                label: "Map, airspace & AIS",
                description:
                    "Cesium 3D/2D tactical controls, EUROCAE ED-269 geofencing with AGL/AMSL datums, and live METAR/NOTAM/ADS-B weather checks.",
            },
            {
                slug: "flights",
                label: "Missions & flight ops",
                description:
                    "Reusable 4D Mission templates, Flight Plan feasibility and SORA v2.5 SAIL scoring, ATC authorization, and Fleet rebalancing.",
            },
            {
                slug: "control-center",
                label: "C2, safety & simulation",
                description:
                    "Real-time radar and 3D Cockpit supervision, 4D Foresight conflict resolution, Emergency blackbox replay, and PX4 SITL / OEM API integration.",
            },
        ],
        railHeading: "6-stage operational pipeline",
        railAria: "Six-step operational workflow",
        stepsHeading: "Detailed step-by-step execution procedure",
        stepsLead:
            "Each stage runs automated validation checks before handing control to the next operational role.",
        yourRoleBadge: "Your role",
        openScreen: "Open {screen}",
        steps: {
            signInClearance: {
                title: "Sign in and verify RBAC clearance",
                summary:
                    "Sign in with SSO, open Settings to inspect your active role (admin, hub_operator, pilot, or atc), and choose your default 2D/3D map projection and language.",
                verification:
                    "Your secure session activates and loads the 12-domain clearance matrix for your role.",
                primaryLabel: "Settings & Clearance",
            },
            verifyRegistry: {
                title: "Verify infrastructure assets or start Simulation",
                summary:
                    "Confirm that the operating Organization is active, Departure and Arrival Vertiport Hubs are active with free pad slots, the assigned Drone is available with sufficient battery Wh, and active Airspace NFZ sectors are current.",
                verification:
                    "Hub pad counters, Drone battery/compliance badges, and active ED-269 geofences are ready for flight validation.",
                primaryLabel: "Vertiport Hubs",
                secondaryLabels: ["Drones", "Airspace", "Simulation"],
            },
            planMission: {
                title: "Author and validate a 4D Mission template",
                summary:
                    "In Mission 3D Editor, pick Departure and Arrival Hubs, place 3D waypoints or Hub-to-Hub legs, inspect the bottom Altitude Profile chart for red ZONE PENETRATION blocks, and insert charging stopovers if range requires splitting.",
                verification:
                    "Local 4D Trajectory Engine evaluates segment geometry and vertical floor/ceiling intersections in under 5 ms.",
                primaryLabel: "New Mission",
            },
            submitApproveFlight: {
                title: "File Flight Plan, audit SORA/Feasibility, and obtain ATC authorization",
                summary:
                    "Create a Flight Plan directly or via Execute Mission. Review the EnergyMath Route Feasibility verdict (Feasible, Marginal, No go), SORA v2.5 SAIL level, and Pre-Flight Briefing (METAR, NOTAM, ADS-B), then have ATC click Authorize.",
                verification:
                    "Flight transitions from Planned/Scheduled to Authorized and locks the assigned Drone against overlapping flight windows.",
                primaryLabel: "New Flight Plan",
                secondaryLabels: ["Flights"],
            },
            monitorTelemetrySafety: {
                title: "Supervise live 3D telemetry, 4D Foresight, and C2",
                summary:
                    "Start the authorized flight (or stream telemetry from Simulation / PX4 SITL UDP :14540). Monitor XTE lateral error, battery thresholds, and 4D Foresight CPA alerts on Operations Center, Control Center, or Flight Cockpit, issuing C2 maneuvers if separation degrades.",
                verification:
                    "Live telemetry, conformance SLA states, and C2 command acknowledgements stream in real time.",
                primaryLabel: "Operations Center",
                secondaryLabels: ["Control Center"],
            },
            replayDossier: {
                title: "Audit post-flight Replay Dossier and incident logs",
                summary:
                    "Once the flight reaches Completed, Cancelled, or Emergency landing, open its Flight Detail page to scrub frame-by-frame 3D telemetry breadcrumbs, review every C2 command ACK timestamp, and archive root-cause notes if an incident occurred.",
                verification:
                    "The system compiles telemetry frames, C2 command history, and safety alerts into an immutable Replay Dossier.",
                primaryLabel: "Flights Log",
            },
        },
        checklistHeading: "Shift readiness & post-flight verification gates",
        checklistLead:
            "Confirm each operational gate before transitioning between pre-flight filing, airborne supervision, and shift closure.",
        checklistItems: [
            {
                field: "Pre-filing asset gate",
                rule: "Before Mission / Flight",
                purpose:
                    "Hub status must be Active with available pad capacity; Drone status must be Available with calibrated batteryCapacityWh, cruisePowerW, and windToleranceMs; Connectivity device certificate must not be expired or revoked.",
            },
            {
                field: "ATC clearance gate",
                rule: "Before Authorize / Start",
                purpose:
                    "Route Feasibility must not return No go, no prohibited NFZ penetration may remain unmitigated, Vertiport Weather Go/No-Go must be within airframe wind tolerance, and 4D departure/arrival window must be conflict-free.",
            },
            {
                field: "Airborne safety gate",
                rule: "During Active / Diverted",
                purpose:
                    "Monitor Conformance badge (Conforming vs Non-conforming), Battery Pack (< 40% caution, < 20% critical), C2 link freshness, and Emergency Supervised countdown prompts.",
            },
            {
                field: "Post-flight closure gate",
                rule: "After Landing / Abort",
                purpose:
                    "Confirm Flight status transitions to Completed or Cancelled so the Drone returns from In flight to Available/Charging, and log root cause on any resolved Conflict or Emergency incident.",
            },
        ],
    },
    rolesSection: {
        heading: "4 Operational Roles Matrix",
        lead: "Access across the platform follows a 4-role permission model enforced consistently across sign-in, navigation, and operational actions.",
        handoffHeading: "Cross-role shift handoff sequence",
        handoffStepLabel: "Stage {order}",
        activeRoleTag: "Active role",
        primaryScreensLabel: "Primary screens",
        demoAccountLabel: "Local account",
        capabilityHeading: "Capability clearance matrix",
        matrixMeta: "{roles} roles · {domains} domains",
        tiersHeading: "Access tier definitions",
        capabilityCol: "Operational domain",
        accessLabels: {
            full: "Full control",
            scoped: "Scoped edit",
            read: "Read only",
            none: "Restricted",
        },
        accessTierExplain: [
            {
                field: "Full control",
                rule: "Create, edit, approve, delete",
                purpose:
                    "Unrestricted domain governance including creation, lifecycle state transitions, and destructive actions such as Hub deactivation, Airspace deletion, or Drone decommissioning.",
            },
            {
                field: "Scoped edit",
                rule: "Create & update within scope",
                purpose:
                    "Permits operational creation and updates (for example Hub Operator editing assigned Hub specs or registering Drones, or Pilot confirming an Emergency action) while blocking permanent deletion or protocol overrides.",
            },
            {
                field: "Read only",
                rule: "Inspect & filter",
                purpose:
                    "Allows viewing tables, 3D map layers, feasibility scores, and audit dossiers needed for cross-role situational awareness without mutation buttons.",
            },
            {
                field: "Restricted",
                rule: "Hidden & access blocked",
                purpose: "Hidden from navigation and blocked from direct access.",
            },
        ],
        demoHeading: "Role accounts & Settings check",
        demoDesc:
            "Request role login credentials from your system administrator, then open Settings to verify your active permissions matrix.",
        demoAccountCol: "Username / reference",
        demoRoleCol: "Assigned role",
        demoScopeCol: "Operational focus",
        hubOperatorDemoNote: "Assigned by administrator (hub_operator)",
        openSettingsCta: "Open Settings & Clearance",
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
};
