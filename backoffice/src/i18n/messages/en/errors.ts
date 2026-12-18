export const enErrors = {
    errors: {
        USER_NOT_FOUND: "User is not found",
        USER_WITH_EMAIL_NOT_FOUND: "User with email not found",
        PILOT_NOT_FOUND: "Pilot is not found",
        DRONE_NOT_FOUND: "Drone is not found",
        HUB_NOT_FOUND: "Hub / Vertiport is not found",
        FLIGHT_NOT_FOUND: "Flight is not found",
        NAME_ALREADY_EXITED: "Name ''{name}'' already exists",
        NAME_ALREADY_EXISTED: "Name ''{name}'' already exists",
        REGISTRATION_NUMBER_ALREADY_EXISTED:
            "Drone registration number ''{registrationNumber}'' already exists",
        ORGANIZATION_REGISTRATION_NUMBER_ALREADY_EXISTED:
            "Organization registration number ''{registrationNumber}'' already exists",
        HUB_CODE_ALREADY_EXISTED: "Hub code ''{code}'' already exists",
        FLIGHT_NUMBER_ALREADY_EXISTED: "Flight number ''{flightNumber}'' already exists",
        INVALID_FLIGHT_STATE: "Invalid flight status transition",
        AIRSPACE_ZONE_NOT_FOUND: "Airspace zone is not found",
        AIRSPACE_ZONE_NAME_ALREADY_EXISTED: "Airspace zone name ''{name}'' already exists",
        AIRSPACE_ZONE_CODE_ALREADY_EXISTED: "Airspace zone code ''{code}'' already exists",
        TELEMETRY_NOT_FOUND: "Telemetry record is not found",
        SIMULATION_ALREADY_ACTIVE: "Simulation is already active",
        SIMULATION_NOT_FOUND: "No active simulation found",
        INVALID_SIMULATION_WAYPOINTS:
            "Waypoints total distance must be at least 10 meters to simulate flight",
        INVALID_SIMULATION_STATE: "Invalid simulation status transition",
        CONFLICT_NOT_FOUND: "Airspace conflict is not found",
        ALERT_NOT_FOUND: "Alert is not found",
        ORGANIZATION_NOT_FOUND: "Organization is not found",
        DEVICE_REGISTRATION_NOT_FOUND: "Device registration is not found",
        DEVICE_IDENTIFIER_ALREADY_EXISTED:
            "Device identifier ''{identifier}'' is already registered",
        DRONE_ALREADY_HAS_DEVICE_REGISTRATION:
            "Drone ''{registrationNumber}'' already has registered hardware",
        DRONE_IN_FLIGHT_CANNOT_REVOKE:
            "Cannot revoke hardware registration for drone ''{registrationNumber}'': currently in flight",
        DRONE_IN_FLIGHT_CANNOT_UPDATE:
            "Cannot update flight parameters of drone ''{registrationNumber}'': currently in flight",
        DRONE_IN_FLIGHT_CANNOT_DELETE:
            "Cannot delete or deactivate drone ''{registrationNumber}'': currently in flight",
        MISSION_NOT_FOUND: "Mission is not found",
        MISSION_CODE_ALREADY_EXISTED: "Mission code ''{code}'' already exists",
        DEPARTURE_HUB_NOT_FOUND: "Departure hub is not found",
        ARRIVAL_HUB_NOT_FOUND: "Arrival hub is not found",
        SCHEDULED_TIME_MUST_BE_FUTURE: "Scheduled time must be in the future",
        CANNOT_EDIT_EXECUTING_MISSION: "Cannot edit an executing mission",
        CANNOT_DELETE_EXECUTING_MISSION: "Cannot delete an executing mission",
        MISSION_NOT_IN_DRAFT_STATUS: "Mission is not in draft status",
        INVALID_COORDINATES:
            "Coordinates must be valid GPS latitude (-90 to 90) and longitude (-180 to 180)",
        INVALID_ALTITUDE: "Altitude must be greater than 0",
        INVALID_TELEMETRY_VALUE: "Telemetry value is outside valid ASTM F3411 bounds.",
        WAYPOINT_REORDER_INVALID:
            "Reorder list must contain all waypoints of the mission with unique sequences",
        WAYPOINT_NOT_FOUND: "Waypoint is not found",
        MISSION_EXECUTION_NOT_FOUND: "Mission execution is not found",
        MISSION_WAYPOINTS_LESS_THAN_TWO: "Mission must have at least 2 waypoints to execute",
        DRONE_NOT_AVAILABLE:
            "Drone ''{registrationNumber}'' is not available for mission execution",
        FLIGHT_REJECTED: "Flight ''{flightNumber}'' was rejected by ATC",
        EMERGENCY_PROTOCOL_NOT_FOUND: "Emergency protocol is not found",
        EMERGENCY_INCIDENT_NOT_FOUND: "Emergency incident is not found",
        INCIDENT_NUMBER_ALREADY_EXISTED:
            "Emergency incident number ''{incidentNumber}'' already exists",
        PENDING_CONFIRMATION_NOT_FOUND: "Pending confirmation for incident is not found",
        COMMAND_NOT_FOUND: "Command is not found",
        CANNOT_CANCEL_EXECUTING_COMMAND:
            "Cannot cancel command that is already executing or completed",
        RESOURCE_ALREADY_EXISTED: "Resource already exists",
        RESOURCE_NOT_FOUND: "The requested resource was not found.",
        ACCESS_DENIED: "Access denied. You do not have permission to perform this action.",
        FORBIDDEN: "Access denied. You do not have permission to perform this action.",
        SIGN_IN_REQUIRED: "Authentication required. Please sign in.",
        WRONG_EMAIL_FORMAT: "Invalid email format.",
        UNAUTHORIZED: "Session expired. Please log in again.",
        SESSION_EXPIRED_REDIRECT: "Session expired. Redirecting to login...",
        INTERNAL_SERVER_ERROR: "An unexpected server error occurred. Please try again later.",
        NETWORK_ERROR: "Unable to connect to the server. Please check your network connection.",
        VALIDATION_FAILED: "Validation failed",
        VALIDATION_MULTIPLE_FIELDS: "Please check the highlighted form fields.",
        ORGANIZATION_HAS_ACTIVE_DRONES:
            "Cannot deactivate organization with drones currently in active flight.",
        HUB_HAS_ACTIVE_FLIGHTS: "Cannot deactivate hub with flights currently active.",
        FLIGHT_CREATION_FAILED: "Failed to create flight leg in flight service.",
        DEVICE_HEARTBEAT_FAILED: "Failed to establish initial heartbeat with connectivity service.",
        ALERT_ALREADY_RESOLVED: "Alert is already resolved.",
        INVALID_ALERT_SEVERITY: "Invalid alert severity value.",
        INVALID_FLIGHT_SCHEDULE: "Scheduled arrival must be after scheduled departure.",
        DRONE_SCHEDULE_CONFLICT: "Drone is already scheduled for an overlapping flight.",
        PREVIOUS_LEG_NOT_COMPLETED: "Previous mission flight leg must be completed first.",
        HUB_CAPACITY_EXCEEDED: "Hub simultaneous drone capacity limit reached.",
        AIRSPACE_VIOLATION: "Route intersects restricted or no-fly airspace.",
        MISSION_EXECUTION_INVALID_STATE: "Invalid mission execution state transition.",
        EXECUTION_LEG_NOT_FOUND: "Mission execution leg is not found.",
        INVALID_AIRSPACE_GEOMETRY: "Airspace zone polygon geometry is invalid.",
        ORGANIZATION_NOT_ACTIVE: "Target organization is not active.",
        HUB_NOT_ACTIVE: "Target vertiport hub is not active.",
        INVALID_AIRSPACE_BOUNDS: "Airspace floor must be strictly less than airspace ceiling.",
        INVALID_EFFECTIVE_WINDOW: "Effective end time must be after effective start time.",
        EMERGENCY_INCIDENT_ALREADY_RESOLVED: "Emergency incident is already resolved.",
        EMERGENCY_INCIDENT_ALREADY_ACTIVE:
            "An active emergency incident of this type already exists for this drone.",
        FLIGHT_NOT_SIMULATABLE: "Flight must be authorized or active to start simulation.",
        CONFLICT_ALREADY_RESOLVED: "Conflict has already been resolved.",
        INVALID_ARGUMENT: "Invalid request argument.",
        MALFORMED_REQUEST: "Malformed request payload or invalid field value.",
        CERTIFICATE_NOT_FOUND: "Device certificate is not found.",
        CERTIFICATE_ALREADY_REVOKED: "Device certificate is already revoked.",
        API_KEY_NOT_FOUND: "Manufacturer API key is not found.",
        API_KEY_INVALID_OR_REVOKED: "Invalid, expired, or revoked X-API-Key.",
        API_KEY_SCOPE_FORBIDDEN: "API key does not have required scope for this operation.",
        DEVICE_TYPE_INVALID_TARGET:
            "Device registration target does not match device type requirements.",
        TEMPLATE_NOT_FOUND: "Mission template is not found.",
        TEMPLATE_CODE_ALREADY_EXISTED: "Mission template code already exists.",
        TEMPLATE_VERSION_NOT_FOUND: "Requested mission template version is not found.",
        TEMPLATE_IN_USE_CANNOT_DELETE:
            "Cannot delete mission template that has already been instantiated.",
        TEMPLATE_NOT_PUBLISHED: "Mission template must be published before instantiation.",
        TEMPLATE_VARIABLE_MISSING: "Required template variable is missing.",
        FLEET_ASSIGNMENT_NOT_FOUND: "Fleet assignment is not found.",
        FLEET_ASSIGNMENT_INVALID_STATE:
            "Fleet assignment cannot perform this transition in its current status.",
        FLEET_NO_SUITABLE_DRONE: "No suitable available drone meets mission requirements.",
        FLEET_CONFIG_NOT_FOUND: "Fleet configuration is not found.",
        FLEET_CONFIG_NAME_ALREADY_EXISTED: "Fleet configuration name already exists.",
        FLEET_PRESET_IMMUTABLE: "System preset fleet configurations cannot be modified.",
        REBALANCING_TASK_NOT_FOUND: "Hub rebalancing task is not found.",
        REBALANCING_INVALID_STATE:
            "Hub rebalancing task cannot perform this transition in its current status.",
        WEATHER_UPSTREAM_UNAVAILABLE:
            "Aviation weather or airspace upstream data source is unavailable.",
        FORESIGHT_CONFLICT_NOT_FOUND:
            "Predicted conflict is not found in current foresight window.",
        COPILOT_INVALID_REQUEST: "Copilot chat request must contain at least one message.",
        WAYPOINT_HUB_REQUIRED:
            "Hub waypoint requires an active hub selection and a valid stopover action.",
        MISSION_SEGMENT_EXCEEDS_HUB_NETWORK_RANGE:
            "Mission segment exceeds single-charge range and cannot be bridged across active hubs.",
        TURNAROUND_TIME_NOT_ELAPSED:
            "Minimum ground turnaround time since prerequisite leg landing has not elapsed.",
        INSUFFICIENT_BATTERY_FOR_FLIGHT:
            "Drone current battery level is insufficient for the planned flight leg with safety reserve.",
        MISSION_EXECUTION_PAUSED:
            "Cannot start flight leg while parent mission execution is paused or aborted.",
        DRONE_NOT_AT_DEPARTURE_HUB:
            "Assigned drone is not currently positioned at the leg departure hub.",
        TRAJECTORY_CONFLICT_DETECTED:
            "Planned flight trajectory conflicts with an active or authorized flight corridor.",
        BENCHMARK_ALREADY_RUNNING:
            "Another benchmark run is already in progress. Cancel or wait for it to finish first.",
        BENCHMARK_JOB_NOT_FOUND: "Benchmark run is not found or has expired from history.",
        INVALID_BENCHMARK_MODE: "Unsupported benchmark ablation mode specified.",
        FLIGHT_FEASIBILITY_OVERRIDE_REQUIRED:
            "Cannot authorize an infeasible flight without an approved feasibility override. Open the Details tab to authorize an override or adjust the route/drone.",
        FLIGHT_PLAN_HORIZON_EXCEEDED:
            "Scheduled flight window exceeds the 30-day ASTM F3548 planning horizon.",
        FLIGHT_ROUTE_VERTICES_EXCEEDED:
            "Planned flight route exceeds the maximum 10,000 vertices permitted under ASTM F3548.",
        FLIGHT_ANNEX_IV_INCOMPLETE:
            "Flight authorization request is missing required EU 2021/664 Annex IV operational fields.",
        FLIGHT_SORA_CERTIFIED_REQUIRED:
            "Computed SORA v2.5 Final GRC exceeds 7 and requires Certified category regulatory approval.",
        FLIGHT_AUTHORIZATION_EXPIRED:
            "Flight authorization activation deadline has expired. Re-authorize before takeoff.",
        FLIGHT_ACTIVATION_WEATHER_BLOCKED:
            "Takeoff activation blocked by adverse live departure weather conditions.",
    },
    validation: {
        invalidValue: "Invalid value",
        required: "This field is required",
        minChars: "Must be at least {min} characters",
        maxChars: "Must be at most {max} characters",
        minItemsOne: "Add at least 1 item",
        minItems: "Add at least {min} items",
        minNumber: "Must be at least {min}",
        maxNumber: "Must be at most {max}",
        selectOption: "Please select an option",
        selectValidOption: "Please select a valid option",
        validNumber: "Please enter a valid number",
        validEmail: "Please enter a valid email address",
        validUrl: "Please enter a valid URL",
        validDateTime: "Please select a valid date and time",
        notNull: "This field is required",
        rangeChars: "Must be between {min} and {max} characters",
        rangeNumber: "Must be between {min} and {max}",
        positive: "Must be greater than 0",
        positiveOrZero: "Must be 0 or greater",
        pattern: "Invalid format",
        future: "Must be in the future",
        past: "Must be in the past",
    },
};
