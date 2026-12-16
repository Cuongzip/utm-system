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

export type StopoverType = NonNullable<WaypointPostVm["stopoverType"]>;
export type ExecutionMode = NonNullable<MissionExecutePostVm["executionMode"]>;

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

export type CreateMissionPayload = MissionPostVm;
export type UpdateMissionPayload = MissionPutVm;
export type MissionQueryParams = GetMissionsParams;
export type Mission = MissionVm & { id: string };
export type MissionListResponse = Omit<MissionListVm, "items"> & { items?: Mission[] };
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
