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
export type BenchmarkMode = BenchmarkRunPostVm["modes"][number];
export type BenchmarkJobStatus = NonNullable<BenchmarkJobVm["status"]>;
export type BenchmarkRunPayload = BenchmarkRunPostVm;
export type BenchmarkJob = BenchmarkJobVm;
export type BenchmarkModeSummary = BenchmarkModeSummaryVm;
export type BenchmarkRunItem = BenchmarkRunItemVm;
