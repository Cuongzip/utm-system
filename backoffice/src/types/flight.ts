import type zod from "zod";
import type { LocalizedMessageLike } from "@/utils";
import { toLocalDateTimeInputValue } from "@/utils/format/toLocalDateTimeInputValue";
import type {
    createFlightBody,
    updateFlightBody,
    getFlightByIdResponse,
    getFlightsResponse,
    getFlightsQueryParams,
    getConformanceResponse,
    checkFeasibilityResponse,
    returnToHomeBody,
    returnToHomeResponse,
    divertFlightBody,
} from "@/generated/flight";

export interface FlightWaypoint {
    id?: string;
    tempId?: string;
    sequence: number;
    name?: string;
    latitude: number;
    longitude: number;
    altitude: number;
    actions?: Record<string, unknown>;
    conditions?: Record<string, unknown>;
}

export type CreateFlightPayload = zod.infer<typeof createFlightBody> & {
    waypoints?: FlightWaypoint[];
};
export type UpdateFlightPayload = zod.infer<typeof updateFlightBody> & {
    waypoints?: FlightWaypoint[];
};
export type FlightQueryParams = zod.infer<typeof getFlightsQueryParams>;
export type FlightStatus = NonNullable<zod.infer<typeof getFlightByIdResponse>["status"]>;
export type FlightAuthorizationStatus = NonNullable<
    zod.infer<typeof getFlightByIdResponse>["authorizationStatus"]
>;

export const FLIGHT_STATUS = {
    PLANNED: "planned",
    SCHEDULED: "scheduled",
    AUTHORIZED: "authorized",
    ACTIVE: "active",
    COMPLETED: "completed",
    DIVERTED: "diverted",
    EMERGENCY_LANDING: "emergency_landing",
    CANCELLED: "cancelled",
} as const satisfies Record<string, FlightStatus>;

export const FLIGHT_STATUSES = Object.values(FLIGHT_STATUS) as readonly FlightStatus[];

export const FLIGHT_AUTHORIZATION_STATUS = {
    PENDING: "pending",
    APPROVED: "approved",
    REJECTED: "rejected",
} as const satisfies Record<string, FlightAuthorizationStatus>;

export const FLIGHT_TYPE = {
    DELIVERY: "delivery",
    INSPECTION: "inspection",
    SURVEILLANCE: "surveillance",
    TRAINING: "training",
    TEST: "test",
    REPOSITIONING: "repositioning",
    EMERGENCY: "emergency",
    SURVEY: "survey",
} as const;
export type FlightType = (typeof FLIGHT_TYPE)[keyof typeof FLIGHT_TYPE];

export const OPERATION_CATEGORY = {
    OPEN: "open",
    SPECIFIC: "specific",
    CERTIFIED: "certified",
} as const;
export type OperationCategory = (typeof OPERATION_CATEGORY)[keyof typeof OPERATION_CATEGORY];

export const VLOS_MODE = {
    VLOS: "vlos",
    EVLOS: "evlos",
    BVLOS: "bvlos",
} as const;
export type VisualLineOfSightMode = (typeof VLOS_MODE)[keyof typeof VLOS_MODE];

export const LOST_C2_LINK_PROCEDURE = {
    RETURN_TO_HOME: "return_to_home",
    HOVER_AND_WAIT: "hover_and_wait",
    LAND_IMMEDIATELY: "land_immediately",
    CONTINUE_MISSION: "continue_mission",
    DIVERT_TO_ALTERNATE: "divert_to_alternate",
} as const;
export type LostC2LinkProcedure =
    (typeof LOST_C2_LINK_PROCEDURE)[keyof typeof LOST_C2_LINK_PROCEDURE];

export const IDENTIFICATION_TECHNOLOGY = {
    NETWORK_REMOTE_ID: "network_remote_id",
    DIRECT_REMOTE_ID: "direct_remote_id",
    DUAL_REMOTE_ID: "dual_remote_id",
    NONE: "none",
} as const;
export type IdentificationTechnology =
    (typeof IDENTIFICATION_TECHNOLOGY)[keyof typeof IDENTIFICATION_TECHNOLOGY];

export const OPERATIONAL_INTENT_STATE = {
    PLANNED: "planned",
    ACCEPTED: "accepted",
    ACTIVATED: "activated",
    NONCONFORMING: "nonconforming",
    CONTINGENT: "contingent",
    ENDED: "ended",
} as const;
export type OperationalIntentState =
    (typeof OPERATIONAL_INTENT_STATE)[keyof typeof OPERATIONAL_INTENT_STATE];

export const POPULATION_DENSITY_CLASS = {
    CONTROLLED_GROUND_AREA: "controlled_ground_area",
    SPARSE_UNDER_5: "sparse_under_5",
    RURAL_UNDER_50: "rural_under_50",
    SUBURBAN_UNDER_500: "suburban_under_500",
    URBAN_UNDER_5000: "urban_under_5000",
    DENSE_URBAN_UNDER_50000: "dense_urban_under_50000",
    GATHERING_OVER_50000: "gathering_over_50000",
} as const;
export type PopulationDensityClass =
    (typeof POPULATION_DENSITY_CLASS)[keyof typeof POPULATION_DENSITY_CLASS];

export const AIRSPACE_ENCOUNTER_CATEGORY = {
    AEC_1: "aec_1",
    AEC_2: "aec_2",
    AEC_3: "aec_3",
    AEC_4: "aec_4",
    AEC_5: "aec_5",
    AEC_6: "aec_6",
    AEC_7: "aec_7",
    AEC_8: "aec_8",
    AEC_9: "aec_9",
    AEC_10: "aec_10",
    AEC_11: "aec_11",
    AEC_12: "aec_12",
} as const;
export type AirspaceEncounterCategory =
    (typeof AIRSPACE_ENCOUNTER_CATEGORY)[keyof typeof AIRSPACE_ENCOUNTER_CATEGORY];

export const SAIL_LEVEL = {
    SAIL_I: "sail_i",
    SAIL_II: "sail_ii",
    SAIL_III: "sail_iii",
    SAIL_IV: "sail_iv",
    SAIL_V: "sail_v",
    SAIL_VI: "sail_vi",
    CERTIFIED: "certified",
} as const;
export type SailLevel = (typeof SAIL_LEVEL)[keyof typeof SAIL_LEVEL];

export type SoraAssessment = NonNullable<
    zod.infer<typeof getFlightByIdResponse>["soraAssessmentJson"]
>;

export const EDITABLE_FLIGHT_STATUSES: readonly FlightStatus[] = [
    FLIGHT_STATUS.PLANNED,
    FLIGHT_STATUS.SCHEDULED,
    FLIGHT_STATUS.AUTHORIZED,
] as const;

export const ACTIVE_FLIGHT_STATUSES: readonly FlightStatus[] = [
    FLIGHT_STATUS.ACTIVE,
    FLIGHT_STATUS.DIVERTED,
] as const;

export const CONTROLLABLE_FLIGHT_STATUSES: readonly FlightStatus[] = [
    FLIGHT_STATUS.ACTIVE,
    FLIGHT_STATUS.DIVERTED,
    FLIGHT_STATUS.AUTHORIZED,
] as const;

export const DEFAULT_FLIGHT_STATUS: FlightStatus = FLIGHT_STATUS.PLANNED;

export type FlightFormPayload = Omit<CreateFlightPayload, "plannedRoute"> & {
    cruisingAltitudeM?: number;
    feasibilityOverride?: string;
    waypoints?: FlightWaypoint[];
    plannedRoute?: Record<string, unknown> | null;
};

export function getInitialFlightFormPayload(initialData?: Flight | null): FlightFormPayload {
    const now = new Date();
    const depTime = new Date(now.getTime() + 30 * 60 * 1000);
    const arrTime = new Date(now.getTime() + 90 * 60 * 1000);

    return {
        flightNumber: initialData?.flightNumber || undefined,
        droneId: initialData?.droneId || "",
        departureHubId: initialData?.departureHubId || "",
        arrivalHubId: initialData?.arrivalHubId || "",
        pilotId: initialData?.pilotId || "",
        scheduledDeparture: toLocalDateTimeInputValue(initialData?.scheduledDeparture ?? depTime),
        scheduledArrival: toLocalDateTimeInputValue(initialData?.scheduledArrival ?? arrTime),
        cruisingAltitudeM: initialData?.cruisingAltitudeM ?? 120,
        corridorRadiusM: initialData?.corridorRadiusM ?? 15,
        altitudeBufferM: initialData?.altitudeBufferM ?? 10,
        flightType: initialData?.flightType ?? FLIGHT_TYPE.DELIVERY,
        operationCategory: initialData?.operationCategory ?? OPERATION_CATEGORY.SPECIFIC,
        vlosMode: initialData?.vlosMode ?? VLOS_MODE.BVLOS,
        lostC2LinkProcedure:
            initialData?.lostC2LinkProcedure ?? LOST_C2_LINK_PROCEDURE.RETURN_TO_HOME,
        identificationTechnology:
            initialData?.identificationTechnology ?? IDENTIFICATION_TECHNOLOGY.NETWORK_REMOTE_ID,
        enduranceMinutes: initialData?.enduranceMinutes ?? undefined,
        operatorRegistrationNumber: initialData?.operatorRegistrationNumber ?? "",
        aircraftSerialNumber: initialData?.aircraftSerialNumber ?? "",
        priority: initialData?.priority ?? 0,
        specialOperation: initialData?.specialOperation ?? false,
        populationDensityClass:
            initialData?.populationDensityClass ?? POPULATION_DENSITY_CLASS.SUBURBAN_UNDER_500,
        groundMitigationScore: initialData?.groundMitigationScore ?? 0,
        airspaceEncounterCategory:
            initialData?.airspaceEncounterCategory ?? AIRSPACE_ENCOUNTER_CATEGORY.AEC_10,
        arcStrategicMitigation: initialData?.arcStrategicMitigation ?? 0,
        notes: initialData?.notes || "",
        executionId: initialData?.executionId || "",
        feasibilityOverride: initialData?.feasibilityOverride || "",
    };
}

export type Flight = NonNullable<zod.infer<typeof getFlightByIdResponse>> & {
    id: string;
    waypoints?: FlightWaypoint[];
    feasibilityOverride?: string;
};

export type FlightListResponse = Omit<
    NonNullable<zod.infer<typeof getFlightsResponse>>,
    "items"
> & {
    items?: Flight[];
};

type GeneratedFeasibilityResult = NonNullable<zod.infer<typeof checkFeasibilityResponse>>;
type GeneratedFeasibilitySolution = NonNullable<
    NonNullable<GeneratedFeasibilityResult["solutions"]>[number]
>;
export type FeasibilitySolution = GeneratedFeasibilitySolution & {
    labelMessage?: LocalizedMessageLike;
    detailMessage?: LocalizedMessageLike;
};
export type FeasibilityResult = Omit<GeneratedFeasibilityResult, "solutions"> & {
    solutions?: FeasibilitySolution[];
    explanationMessages?: LocalizedMessageLike[];
};
export type FeasibilityVerdict = NonNullable<FeasibilityResult["verdict"]>;

export interface FeasibilityCheckPayload {
    payloadKg?: number;
    distanceM?: number;
    hoverTimeS?: number;
}

export interface FeasibilityOverridePayload {
    reason: string;
    approvedBy: string;
}

export type FlightRthPayload = Pick<
    zod.infer<typeof returnToHomeBody>,
    "reason" | "allowSafeFallback"
>;

export type FlightDivertPayload = zod.infer<typeof divertFlightBody>;

export type FlightContingencyActionResult = Omit<
    NonNullable<zod.infer<typeof returnToHomeResponse>>,
    "flight" | "summaryMessage"
> & {
    flight: Flight;
    summaryMessage?: LocalizedMessageLike | null;
};

type ConformanceStatus = NonNullable<zod.infer<typeof getFlightByIdResponse>["conformanceStatus"]>;

export const CONFORMANCE_STATUS = {
    CONFORMANT: "conformant",
    NON_CONFORMING: "non_conforming",
    CONTINGENT: "contingent",
    UNKNOWN: "unknown",
} as const satisfies Record<string, ConformanceStatus>;

export type FlightConformance = NonNullable<zod.infer<typeof getConformanceResponse>>;

export const FEASIBILITY_VERDICT = {
    GO: "go",
    MARGINAL: "marginal",
    NO_GO: "no_go",
} as const satisfies Record<string, FeasibilityVerdict>;
