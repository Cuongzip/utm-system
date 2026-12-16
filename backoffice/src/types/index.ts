import type { CapabilityMap, StandardRole } from "@/utils/auth/rbac";
import type {
    AuthCapabilitiesVm,
    AuthenticatedUser as GeneratedAuthenticatedUser,
    DashboardSnapshotVm,
    DashboardSummaryVm,
    EntityCodeEntryVm,
    FlightReplayDossierVm,
    LiveAlertsFeedVm,
} from "@/generated/backoffice-bff/model";
import type {
    AdsbAircraftVm,
    AdsbFeedVm,
    ChatMessageVm,
    CopilotChatResponseVm,
    CurrentWeatherVm,
    FlightAssessmentVm,
    FlightBriefingVm,
    MetarReportVm,
    NotamFeedVm,
    ProposedActionVm,
    SigmetReportVm,
    TafReportVm,
    ToolTraceItemVm,
    WeatherAlertVm,
    WeatherForecastVm,
    WeatherGoNoGoVm,
} from "@/generated/external-ais-ai/model";
import type {
    ApproveRebalancingPostVm,
    AutoPlanHubsRequestVm,
    AutoPlanHubsResultVm,
    CancelRebalancingPostVm,
    CreateRebalancingPostVm,
    DroneClientVm,
    FeasibilityCheckPostVm,
    FeasibilityOverridePostVm,
    FeasibilityResultVm,
    FeasibilitySolutionVm,
    FleetConfigPostVm,
    FleetConfigPutVm,
    FleetConfigurationVm,
    FleetOverviewVm,
    FlightConformanceVm,
    FlightContingencyActionVm,
    FlightDivertPostVm,
    FlightListVm,
    FlightPostVm,
    FlightPutVm,
    FlightRthPostVm,
    FlightVm,
    FlightWaypointVm,
    GetFlightsParams,
    GetMissionsParams,
    HubFleetStatusVm,
    MissionExecutePostVm,
    MissionExecutionPlanVm,
    MissionExecutionResultVm,
    MissionExecutionVm,
    MissionListVm,
    MissionPostVm,
    MissionPutVm,
    MissionVm,
    PlannedLegVm,
    RebalancingRecommendationVm,
    RebalancingTaskVm,
    ScoredDroneCandidateVm,
    SoraAssessmentVm,
    WaypointPostVm,
    WaypointPutVm,
    WaypointReorderVm,
    WaypointVm,
} from "@/generated/flight-ops/model";
import type {
    AirspaceCheckPathResultVm,
    AirspaceCheckPathVm,
    AirspaceZoneAuthorityVm,
    AirspaceZoneListVm,
    AirspaceZonePostVm,
    AirspaceZonePutVm,
    AirspaceZoneVm,
    DroneCommandListVm,
    DroneCommandPostVm,
    DroneCommandVm,
    DroneListVm,
    DronePostVm,
    DronePutVm,
    DroneVm,
    GetAllZonesParams,
    GetCommandsParams,
    GetDronesParams,
    GetHubsParams,
    GetOrganizationsParams,
    HubListVm,
    HubPostVm,
    HubPutVm,
    HubVm,
    OrganizationListVm,
    OrganizationPostVm,
    OrganizationPutVm,
    OrganizationVm,
} from "@/generated/registry/model";
import type {
    AlertVm as GeneratedAlertVm,
    AutoResolutionEventVm,
    BenchmarkJobVm,
    BenchmarkModeSummaryVm,
    BenchmarkRunItemVm,
    BenchmarkRunPostVm,
    BlackboxEntryVm as GeneratedBlackboxEntryVm,
    ConfirmIncidentVm,
    ConflictResolutionAdviceVm,
    ConflictResolvePostVm,
    ConflictScanResultVm,
    ConflictVm,
    DirectorAdviceVm,
    DirectorOptionVm,
    EmergencyIncidentVm as GeneratedEmergencyIncidentVm,
    EmergencyProtocolPutVm,
    EmergencyProtocolVm as GeneratedEmergencyProtocolVm,
    EmergencyStatsVm as GeneratedEmergencyStatsVm,
    EmergencySystemConfigVm,
    EmergencyTrendVm,
    ForesightAdvisePostVm,
    ForesightApplyPostVm,
    ForesightAutoConfigVm,
    ForesightSimulatePostVm,
    ForesightTimelineVm,
    GetAllConflictsParams,
    GetIncidentsParams,
    GetStatsParams,
    GetTrendsParams,
    IncidentPageVm as GeneratedIncidentPageVm,
    OperationModeVm,
    PendingConfirmationVm as GeneratedPendingConfirmationVm,
    PredictedConflictVm,
    ResolutionAdviceOptionVm,
    ResolutionManeuverVm,
    ResolveIncidentVm,
    RootCauseVm,
    ScheduledManeuverVm,
} from "@/generated/safety/model";
import type {
    DemoStateVm,
    GetSessionsParams,
    InjectScenarioResultVm,
    InjectScenarioVm,
    SimulationEventVm,
    SimulationSessionCreateVm,
    SimulationSessionListVm,
    SimulationSessionVm,
} from "@/generated/simulation/model";
import type {
    CaCertificateVm,
    ConnectivityStatusVm,
    DeviceCertificateBundleVm,
    DeviceCertificateVm,
    DeviceRegistrationListVm,
    DeviceRegistrationPostVm,
    DeviceRegistrationVm,
    DeviceTelemetryModeVm,
    GetDevicesParams,
    ManufacturerApiKeyCreatedVm,
    ManufacturerApiKeyPostVm,
    ManufacturerApiKeyVm,
    TelemetryModeConfigVm,
    TelemetryModePutVm,
    TelemetryRecordVm,
} from "@/generated/telemetry-gateway/model";

export * from "./domainConstants";
export * from "./uiTypes";

export type AuthenticatedUser = GeneratedAuthenticatedUser;
export type EntityCodeEntry = Omit<EntityCodeEntryVm, "id" | "code" | "name" | "status"> & {
    id: string;
    code?: string | null;
    name?: string | null;
    status?: string | null;
};
export type DashboardSnapshotSummary = Required<DashboardSummaryVm>;

export type AirspaceZoneType = NonNullable<AirspaceZonePostVm["zoneType"]>;
export type AirspaceZoneStatus = NonNullable<AirspaceZonePostVm["status"]>;
export type AirspaceRestriction = NonNullable<AirspaceZonePutVm["restriction"]>;
export type AirspaceReason = NonNullable<AirspaceZonePutVm["reason"]>;
export type VerticalReferenceType = NonNullable<AirspaceZonePutVm["verticalReference"]>;
export type AirspaceZoneAuthority = AirspaceZoneAuthorityVm;
export type AirspaceAuthorityPurpose = NonNullable<AirspaceZoneAuthorityVm["purpose"]>;
export type CreateAirspaceZonePayload = Omit<AirspaceZonePostVm, "altitudeCeiling" | "status"> & {
    altitudeCeiling: number;
    status: AirspaceZoneStatus;
};
export type UpdateAirspaceZonePayload = AirspaceZonePutVm;
export type AirspaceQueryParams = GetAllZonesParams;
export type AirspaceZone = AirspaceZoneVm & { id: string };
export type AirspaceZoneListResponse = Omit<AirspaceZoneListVm, "items"> & {
    items?: AirspaceZone[];
};
export type CheckPathPayload = AirspaceCheckPathVm;
export type PathPoint = AirspaceCheckPathVm["points"][number];
export type CheckPathResult = AirspaceCheckPathResultVm;

export type AlertVm = GeneratedAlertVm & { id: string };

export type ResolutionStrategy = NonNullable<ConflictVm["resolutionStrategy"]>;
export type ConflictQueryParams = GetAllConflictsParams;
export type ConflictScanResult = ConflictScanResultVm;
export type ResolveConflictPayload = ConflictResolvePostVm;
export type Conflict = ConflictVm & { id: string };
export type ResolutionAdviceOption = Omit<
    ResolutionAdviceOptionVm,
    | "strategy"
    | "rank"
    | "commandType"
    | "expectedSeparationGainM"
    | "estimatedDelaySeconds"
    | "rationale"
> &
    Required<
        Pick<
            ResolutionAdviceOptionVm,
            | "strategy"
            | "rank"
            | "commandType"
            | "expectedSeparationGainM"
            | "estimatedDelaySeconds"
            | "rationale"
        >
    >;
export type ConflictResolutionAdvice = Omit<ConflictResolutionAdviceVm, "options"> & {
    options: ResolutionAdviceOption[];
};

export type DeviceConnectionStatus = NonNullable<GetDevicesParams["connectionStatus"]>;
export type TelemetryMode = TelemetryModePutVm["mode"];
export type DeviceRegistrationPayload = DeviceRegistrationPostVm;
export type DeviceRegistration = DeviceRegistrationVm & { id: string };
export type DeviceQueryParams = GetDevicesParams;
export type DeviceRegistrationListResponse = Omit<DeviceRegistrationListVm, "items"> & {
    items?: DeviceRegistration[];
};
export type TelemetryModeConfig = TelemetryModeConfigVm;
export type SetTelemetryModePayload = TelemetryModePutVm;
export type SetTelemetryModeResponse = DeviceTelemetryModeVm;
export type ConnectivityStatusResponse = ConnectivityStatusVm;
export type CaCertificate = CaCertificateVm;
export type DeviceCertificate = DeviceCertificateVm;
export type IssuedCertificateBundle = DeviceCertificateBundleVm;
export type ApiKeyInfo = ManufacturerApiKeyVm;
export type CreateApiKeyPayload = ManufacturerApiKeyPostVm;
export type CreateApiKeyResponse = ManufacturerApiKeyCreatedVm;

export type CreateDronePayload = DronePostVm;
export type UpdateDronePayload = DronePutVm;
export type DroneQueryParams = GetDronesParams;
export type Drone = DroneVm & { id: string };
export type DroneListResponse = Omit<DroneListVm, "items"> & { items?: Drone[] };

type CommandTypeGenerated = NonNullable<DroneCommandPostVm["commandType"]>;
type CommandStatusGenerated = NonNullable<GetCommandsParams["status"]>;
export type CommandType = CommandTypeGenerated | Uppercase<CommandTypeGenerated>;
type CommandStatus = CommandStatusGenerated | Uppercase<CommandStatusGenerated>;
export type DroneCommandQueryParams = GetCommandsParams;
export type SendCommandPayload = Omit<DroneCommandPostVm, "commandType"> & {
    commandType: CommandType;
};
export type DroneCommand = Omit<DroneCommandVm, "id" | "commandType" | "status"> & {
    id: string;
    commandType: CommandType;
    status?: CommandStatus;
};
export type DroneCommandListResponse = Omit<DroneCommandListVm, "items"> & {
    items?: DroneCommand[];
};

export type EmergencySeverity = NonNullable<GeneratedEmergencyIncidentVm["severity"]>;
export type EmergencyType = NonNullable<GeneratedEmergencyIncidentVm["emergencyType"]>;
export type IncidentStatus = NonNullable<GeneratedEmergencyIncidentVm["status"]>;
export type ResponseAction = NonNullable<GeneratedEmergencyIncidentVm["responseAction"]>;
export type OperationMode = NonNullable<OperationModeVm["mode"]>;
export type RootCause = RootCauseVm["rootCause"];
export type ConfirmIncidentPayload = ConfirmIncidentVm;
export type ResolveIncidentPayload = ResolveIncidentVm;
export type RootCausePayload = RootCauseVm;
export type UpdateEmergencyProtocolPayload = EmergencyProtocolPutVm;
export type EmergencyIncidentVm = GeneratedEmergencyIncidentVm & {
    id: string;
    droneId: string;
    emergencyType: EmergencyType;
    severity: EmergencySeverity;
    status: IncidentStatus;
};
export type IncidentPageVm = Omit<GeneratedIncidentPageVm, "data"> & {
    data: EmergencyIncidentVm[];
};
export type EmergencyStatsVm = Omit<
    GeneratedEmergencyStatsVm,
    "byStatus" | "byType" | "bySeverity" | "byDrone" | "resolutionStats"
> & {
    byStatus?: Array<
        Omit<NonNullable<GeneratedEmergencyStatsVm["byStatus"]>[number], "status" | "count"> & {
            status: string;
            count: number;
        }
    >;
    byType?: Array<
        Omit<NonNullable<GeneratedEmergencyStatsVm["byType"]>[number], "type" | "count"> & {
            type: string;
            count: number;
        }
    >;
    bySeverity?: Array<
        Omit<NonNullable<GeneratedEmergencyStatsVm["bySeverity"]>[number], "severity" | "count"> & {
            severity: string;
            count: number;
        }
    >;
    byDrone?: Array<
        Omit<NonNullable<GeneratedEmergencyStatsVm["byDrone"]>[number], "droneId" | "count"> & {
            droneId: string;
            count: number;
        }
    >;
    resolutionStats?: Array<
        Omit<NonNullable<GeneratedEmergencyStatsVm["resolutionStats"]>[number], "count"> & {
            count: number;
        }
    >;
};
export type { EmergencyTrendVm, EmergencySystemConfigVm, OperationModeVm };
export type BlackboxEntryVm = GeneratedBlackboxEntryVm & {
    id: string;
    timestamp: string;
};
export type EmergencyProtocolVm = GeneratedEmergencyProtocolVm & {
    id: string;
    name: string;
    emergencyType: EmergencyType;
    severity: EmergencySeverity;
    responseAction: ResponseAction;
    isActive: boolean;
};
export type PendingConfirmationVm = Omit<
    GeneratedPendingConfirmationVm,
    "incidentId" | "incident" | "protocol" | "timeoutAt"
> & {
    incidentId: string;
    incident: EmergencyIncidentVm;
    protocol: EmergencyProtocolVm;
    timeoutAt: string;
};
export type IncidentQueryParams = GetIncidentsParams;
export type EmergencyStatsQueryParams = GetStatsParams;
export type EmergencyTrendsQueryParams = GetTrendsParams;

export type FleetOverview = FleetOverviewVm;
export type HubFleetStatus = HubFleetStatusVm;
export type FleetDroneSummary = DroneClientVm;
export type FleetConfig = FleetConfigurationVm;
export type CreateFleetConfigPayload = FleetConfigPostVm;
export type UpdateFleetConfigPayload = FleetConfigPutVm;
export type RebalancingTask = RebalancingTaskVm;
export type RebalancingRecommendation = RebalancingRecommendationVm;
export type CreateRebalancingPayload = CreateRebalancingPostVm;
export type ApproveRebalancingPayload = ApproveRebalancingPostVm;
export type CancelRebalancingPayload = CancelRebalancingPostVm;

export type FlightWaypoint = Omit<
    FlightWaypointVm,
    "sequence" | "latitude" | "longitude" | "altitude" | "waypointType" | "stopoverType"
> & {
    id?: string;
    tempId?: string;
    sequence: number;
    latitude: number;
    longitude: number;
    altitude: number;
    waypointType?: WaypointPostVm["waypointType"];
    stopoverType?: StopoverType;
};
export type CreateFlightPayload = Omit<FlightPostVm, "waypoints"> & {
    waypoints?: FlightWaypoint[];
};
export type UpdateFlightPayload = Omit<FlightPutVm, "waypoints"> & {
    waypoints?: FlightWaypoint[];
};
export type FlightQueryParams = GetFlightsParams;
export type FlightStatus = NonNullable<FlightVm["status"]>;
export type FlightAuthorizationStatus = NonNullable<FlightVm["authorizationStatus"]>;
export type FlightType = NonNullable<FlightVm["flightType"]>;
export type OperationCategory = NonNullable<FlightVm["operationCategory"]>;
export type VisualLineOfSightMode = NonNullable<FlightVm["vlosMode"]>;
export type LostC2LinkProcedure = NonNullable<FlightVm["lostC2LinkProcedure"]>;
export type IdentificationTechnology = NonNullable<FlightVm["identificationTechnology"]>;
export type OperationalIntentState = NonNullable<FlightVm["operationalIntentState"]>;
export type PopulationDensityClass = NonNullable<FlightVm["populationDensityClass"]>;
export type AirspaceEncounterCategory = NonNullable<FlightVm["airspaceEncounterCategory"]>;
export type SailLevel = NonNullable<FlightVm["sailLevel"]>;
export type SoraAssessment = SoraAssessmentVm;
export type Flight = Omit<FlightVm, "id" | "waypoints"> & {
    id: string;
    waypoints?: FlightWaypoint[];
};
export type FlightListResponse = Omit<FlightListVm, "items"> & { items?: Flight[] };
export type FeasibilitySolution = FeasibilitySolutionVm;
export type FeasibilityResult = FeasibilityResultVm;
export type FeasibilityVerdict = NonNullable<FeasibilityResultVm["verdict"]>;
export type FeasibilityCheckPayload = FeasibilityCheckPostVm;
export type FeasibilityOverridePayload = FeasibilityOverridePostVm;
export type FlightRthPayload = FlightRthPostVm;
export type FlightDivertPayload = FlightDivertPostVm;
export type FlightContingencyActionResult = Omit<FlightContingencyActionVm, "flight"> & {
    flight: Flight;
};
export type FlightConformance = FlightConformanceVm;

export type CreateHubPayload = HubPostVm;
export type UpdateHubPayload = HubPutVm;
export type HubQueryParams = GetHubsParams;
export type HubStatus = NonNullable<HubVm["status"]>;
export type Hub = HubVm & { id: string };
export type HubListResponse = Omit<HubListVm, "items"> & { items?: Hub[]; total?: number };

export type ForesightPrediction = ForesightTimelineVm;
export type ForesightPredictedConflict = PredictedConflictVm;
export type ForesightScheduledManeuver = ScheduledManeuverVm;
export type ForesightAutoResolutionEvent = AutoResolutionEventVm;
export type ForesightAutoConfig = ForesightAutoConfigVm;
export type ForesightAdvisePayload = ForesightAdvisePostVm;
export type ForesightResolutionOption = DirectorOptionVm;
export type ForesightAdvice = DirectorAdviceVm;
export type SimulateResolutionPayload = ForesightSimulatePostVm;
export type ForesightResolutionManeuver = ResolutionManeuverVm;
export type ApplyForesightResolutionPayload = ForesightApplyPostVm;
export type ForesightDemoState = DemoStateVm;
export type CopilotMessage = ChatMessageVm;
export type CopilotChatResponse = CopilotChatResponseVm;
export type CopilotToolTraceItem = ToolTraceItemVm;
export type CopilotProposedAction = ProposedActionVm;
export type FlightBriefing = FlightBriefingVm;
export type FlightAssessment = FlightAssessmentVm;
export type BenchmarkMode = BenchmarkRunPostVm["modes"][number];
export type BenchmarkJobStatus = NonNullable<BenchmarkJobVm["status"]>;
export type BenchmarkRunPayload = BenchmarkRunPostVm;
export type BenchmarkJob = BenchmarkJobVm;
export type BenchmarkModeSummary = BenchmarkModeSummaryVm;
export type BenchmarkRunItem = BenchmarkRunItemVm;

export type CreateMissionPayload = MissionPostVm;
export type UpdateMissionPayload = MissionPutVm;
export type MissionQueryParams = GetMissionsParams;
export type Mission = MissionVm & { id: string };
export type MissionListResponse = Omit<MissionListVm, "items"> & { items?: Mission[] };
export type StopoverType = NonNullable<WaypointPostVm["stopoverType"]>;
export type ExecutionMode = NonNullable<MissionExecutePostVm["executionMode"]>;
export type Waypoint = WaypointVm & { tempId?: string };
export type AddWaypointPayload = WaypointPostVm;
export type UpdateWaypointPayload = WaypointPutVm;
export type ReorderWaypointsPayload = WaypointReorderVm;
export type AutoPlanHubsPayload = AutoPlanHubsRequestVm;
export type AutoPlanHubsResult = AutoPlanHubsResultVm;
export type ExecuteMissionPayload = MissionExecutePostVm;
export type ScoredDroneCandidate = Omit<ScoredDroneCandidateVm, "droneId"> & {
    droneId: string;
};
export type PlannedLeg = Omit<
    PlannedLegVm,
    | "legIndex"
    | "distanceMeters"
    | "estimatedDurationSeconds"
    | "estimatedEnergyWh"
    | "airspaceSafe"
    | "candidateDrones"
> & {
    legIndex: number;
    distanceMeters: number;
    estimatedDurationSeconds: number;
    estimatedEnergyWh: number;
    airspaceSafe: boolean;
    candidateDrones?: ScoredDroneCandidate[];
};
export type MissionExecutionPlan = Omit<
    MissionExecutionPlanVm,
    | "missionId"
    | "recommendedMode"
    | "totalLegs"
    | "totalDistanceMeters"
    | "totalDurationSeconds"
    | "totalEnergyWh"
    | "feasible"
    | "legs"
> & {
    missionId: string;
    recommendedMode: ExecutionMode;
    totalLegs: number;
    totalDistanceMeters: number;
    totalDurationSeconds: number;
    totalEnergyWh: number;
    feasible: boolean;
    legs: PlannedLeg[];
};
export type MissionExecution = MissionExecutionVm;
export type MissionExecutionResult = MissionExecutionResultVm;

export type CreateOrganizationPayload = OrganizationPostVm;
export type UpdateOrganizationPayload = OrganizationPutVm;
export type OrganizationQueryParams = GetOrganizationsParams;
export type Organization = OrganizationVm & { id: string; name: string };
export type OrganizationListResponse = Omit<OrganizationListVm, "items"> & {
    items?: Organization[];
};

export type CreateSimulationSessionPayload = SimulationSessionCreateVm;
export type InjectScenarioPayload = InjectScenarioVm;
export type InjectScenarioResult = InjectScenarioResultVm;
export type SimulationSession = SimulationSessionVm & { id: string };
export type InjectScenarioType = InjectScenarioVm["scenario"];
export type SimulationEvent = SimulationEventVm;
export type SimulationSessionFilterParams = GetSessionsParams;
export type SimulationSessionList = Omit<SimulationSessionListVm, "items" | "total"> & {
    items: SimulationSession[];
    total: number;
};

export type TelemetryRecord = TelemetryRecordVm;

export type MetarObservation = MetarReportVm;
export type TafForecast = TafReportVm;
export type SigmetAdvisory = SigmetReportVm;
export type HubCurrentWeather = CurrentWeatherVm;
export type HubForecastResponse = WeatherForecastVm;
export type HubWeatherAlert = WeatherAlertVm;
export type HubGoNoGo = WeatherGoNoGoVm;
export type NotamResponse = NotamFeedVm;
export type AdsbResponse = AdsbFeedVm;
export type AdsbAircraft = AdsbAircraftVm;

export type LiveAlertsFeedResponse = Omit<
    LiveAlertsFeedVm,
    | "alerts"
    | "activeIncidents"
    | "pendingIncidents"
    | "flights"
    | "drones"
    | "hubs"
    | "degradedSources"
    | "asOf"
> & {
    alerts: AlertVm[];
    activeIncidents: EmergencyIncidentVm[];
    pendingIncidents: PendingConfirmationVm[];
    flights: Record<string, EntityCodeEntry>;
    drones: Record<string, EntityCodeEntry>;
    hubs: Record<string, EntityCodeEntry>;
    degradedSources: string[];
    asOf: string;
};

export type FlightReplayDossierResponse = Omit<
    FlightReplayDossierVm,
    | "flight"
    | "conformance"
    | "telemetry"
    | "commands"
    | "airspaceZones"
    | "conflicts"
    | "incidents"
    | "drone"
    | "hubs"
    | "degradedSources"
    | "asOf"
> & {
    flight: Flight;
    conformance: FlightConformance | null;
    telemetry: TelemetryRecord[];
    commands: DroneCommand[];
    airspaceZones: AirspaceZone[];
    conflicts: Conflict[];
    incidents: EmergencyIncidentVm[];
    drone: Drone | null;
    hubs: Hub[];
    degradedSources: string[];
    asOf: string;
};

export type DashboardSnapshotResponse = Omit<
    DashboardSnapshotVm,
    | "flights"
    | "activeFlights"
    | "hubs"
    | "drones"
    | "airspaceZones"
    | "activeConflicts"
    | "activeIncidents"
    | "activeAlerts"
    | "weatherAlerts"
    | "summary"
    | "degradedSources"
    | "asOf"
> & {
    flights: Flight[];
    activeFlights: Flight[];
    hubs: Hub[];
    drones: Drone[];
    airspaceZones: AirspaceZone[];
    activeConflicts: Conflict[];
    activeIncidents: EmergencyIncidentVm[];
    activeAlerts: AlertVm[];
    weatherAlerts: SigmetAdvisory[];
    summary: DashboardSnapshotSummary;
    degradedSources: string[];
    asOf: string;
};

export type AuthCapabilitiesResponse = Omit<
    AuthCapabilitiesVm,
    "user" | "roles" | "capabilities" | "asOf"
> & {
    user: AuthenticatedUser;
    roles: StandardRole[];
    capabilities: CapabilityMap;
    asOf: string;
};
