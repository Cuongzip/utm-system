import type zod from "zod";
import { toLocalDateTimeInputValue } from "@/utils/format/toLocalDateTimeInputValue";
import type {
    createZoneBody,
    updateZoneBody,
    getZoneByIdResponse,
    getAllZonesResponse,
    getAllZonesQueryParams,
    checkPathBody,
    checkPathResponse,
} from "@/generated/airspace";

export type CreateAirspaceZonePayload = zod.infer<typeof createZoneBody>;
export type UpdateAirspaceZonePayload = zod.infer<typeof updateZoneBody>;
export type AirspaceQueryParams = zod.infer<typeof getAllZonesQueryParams>;
export type AirspaceZoneType = NonNullable<zod.infer<typeof createZoneBody>["zoneType"]>;
export type AirspaceZoneStatus = NonNullable<zod.infer<typeof createZoneBody>["status"]>;
export type AirspaceRestriction = NonNullable<zod.infer<typeof updateZoneBody>["restriction"]>;
export type AirspaceReason = NonNullable<zod.infer<typeof updateZoneBody>["reason"]>;
export type VerticalReferenceType = NonNullable<
    zod.infer<typeof updateZoneBody>["verticalReference"]
>;
export type AirspaceZoneAuthority = NonNullable<zod.infer<typeof updateZoneBody>["authority"]>;
export type AirspaceAuthorityPurpose = NonNullable<AirspaceZoneAuthority["purpose"]>;

export const AIRSPACE_ZONE_TYPE = {
    NO_FLY_ZONE: "no_fly_zone",
    PROHIBITED: "prohibited",
    RESTRICTED: "restricted",
    CONTROLLED: "controlled",
    HUB_CORRIDOR: "hub_corridor",
    HUB_ZONE: "hub_zone",
    WARNING: "warning",
    TEMPORARY_RESTRICTION: "temporary_restriction",
    EMERGENCY_EXCLUSION: "emergency_exclusion",
} as const satisfies Record<string, AirspaceZoneType>;

export const AIRSPACE_ZONE_TYPES = Object.values(AIRSPACE_ZONE_TYPE) as readonly AirspaceZoneType[];

export const DEFAULT_AIRSPACE_ZONE_TYPE: AirspaceZoneType = AIRSPACE_ZONE_TYPE.NO_FLY_ZONE;

export const AIRSPACE_ZONE_STATUS = {
    ACTIVE: "active",
    INACTIVE: "inactive",
} as const satisfies Record<string, AirspaceZoneStatus>;

export const AIRSPACE_ZONE_STATUSES = Object.values(
    AIRSPACE_ZONE_STATUS
) as readonly AirspaceZoneStatus[];

export const DEFAULT_AIRSPACE_ZONE_STATUS: AirspaceZoneStatus = AIRSPACE_ZONE_STATUS.ACTIVE;

export const AIRSPACE_RESTRICTION = {
    PROHIBITED: "prohibited",
    REQ_AUTHORISATION: "req_authorisation",
    CONDITIONAL: "conditional",
    NO_RESTRICTION: "no_restriction",
} as const satisfies Record<string, AirspaceRestriction>;

export const AIRSPACE_RESTRICTIONS = Object.values(
    AIRSPACE_RESTRICTION
) as readonly AirspaceRestriction[];

export const AIRSPACE_REASON = {
    AIR_TRAFFIC: "air_traffic",
    SENSITIVE: "sensitive",
    PRIVACY: "privacy",
    POPULATION: "population",
    NATURE: "nature",
    NOISE: "noise",
    FOREIGN_TERRITORY: "foreign_territory",
    EMERGENCY: "emergency",
    OTHER: "other",
} as const satisfies Record<string, AirspaceReason>;

export const AIRSPACE_REASONS = Object.values(AIRSPACE_REASON) as readonly AirspaceReason[];

export const VERTICAL_REFERENCE_TYPE = {
    AGL: "AGL",
    AMSL: "AMSL",
} as const satisfies Record<string, VerticalReferenceType>;

export const VERTICAL_REFERENCE_TYPES = Object.values(
    VERTICAL_REFERENCE_TYPE
) as readonly VerticalReferenceType[];

export const DEFAULT_VERTICAL_REFERENCE: VerticalReferenceType = VERTICAL_REFERENCE_TYPE.AGL;

export const AIRSPACE_AUTHORITY_PURPOSE = {
    AUTHORIZATION: "authorization",
    NOTIFICATION: "notification",
    INFORMATION: "information",
} as const satisfies Record<string, AirspaceAuthorityPurpose>;

export const AIRSPACE_AUTHORITY_PURPOSES = Object.values(
    AIRSPACE_AUTHORITY_PURPOSE
) as readonly AirspaceAuthorityPurpose[];

const DEFAULT_ED269_BY_ZONE_TYPE: Record<
    AirspaceZoneType,
    { restriction: AirspaceRestriction; reason: AirspaceReason }
> = {
    [AIRSPACE_ZONE_TYPE.NO_FLY_ZONE]: {
        restriction: AIRSPACE_RESTRICTION.PROHIBITED,
        reason: AIRSPACE_REASON.SENSITIVE,
    },
    [AIRSPACE_ZONE_TYPE.PROHIBITED]: {
        restriction: AIRSPACE_RESTRICTION.PROHIBITED,
        reason: AIRSPACE_REASON.SENSITIVE,
    },
    [AIRSPACE_ZONE_TYPE.EMERGENCY_EXCLUSION]: {
        restriction: AIRSPACE_RESTRICTION.PROHIBITED,
        reason: AIRSPACE_REASON.EMERGENCY,
    },
    [AIRSPACE_ZONE_TYPE.RESTRICTED]: {
        restriction: AIRSPACE_RESTRICTION.REQ_AUTHORISATION,
        reason: AIRSPACE_REASON.OTHER,
    },
    [AIRSPACE_ZONE_TYPE.TEMPORARY_RESTRICTION]: {
        restriction: AIRSPACE_RESTRICTION.REQ_AUTHORISATION,
        reason: AIRSPACE_REASON.OTHER,
    },
    [AIRSPACE_ZONE_TYPE.CONTROLLED]: {
        restriction: AIRSPACE_RESTRICTION.NO_RESTRICTION,
        reason: AIRSPACE_REASON.AIR_TRAFFIC,
    },
    [AIRSPACE_ZONE_TYPE.HUB_CORRIDOR]: {
        restriction: AIRSPACE_RESTRICTION.NO_RESTRICTION,
        reason: AIRSPACE_REASON.AIR_TRAFFIC,
    },
    [AIRSPACE_ZONE_TYPE.HUB_ZONE]: {
        restriction: AIRSPACE_RESTRICTION.NO_RESTRICTION,
        reason: AIRSPACE_REASON.AIR_TRAFFIC,
    },
    [AIRSPACE_ZONE_TYPE.WARNING]: {
        restriction: AIRSPACE_RESTRICTION.NO_RESTRICTION,
        reason: AIRSPACE_REASON.OTHER,
    },
};

export function getDefaultEd269ForZoneType(zoneType: AirspaceZoneType): {
    restriction: AirspaceRestriction;
    reason: AirspaceReason;
} {
    return DEFAULT_ED269_BY_ZONE_TYPE[zoneType];
}

export const AIRSPACE_ZONE_TYPE_LABELS: Record<AirspaceZoneType, string> = {
    [AIRSPACE_ZONE_TYPE.NO_FLY_ZONE]: "No-Fly Zone (NFZ)",
    [AIRSPACE_ZONE_TYPE.PROHIBITED]: "Prohibited Airspace",
    [AIRSPACE_ZONE_TYPE.RESTRICTED]: "Restricted Airspace",
    [AIRSPACE_ZONE_TYPE.CONTROLLED]: "Controlled Airspace",
    [AIRSPACE_ZONE_TYPE.HUB_CORRIDOR]: "Hub Corridor",
    [AIRSPACE_ZONE_TYPE.HUB_ZONE]: "Hub Zone",
    [AIRSPACE_ZONE_TYPE.WARNING]: "Advisory / Warning",
    [AIRSPACE_ZONE_TYPE.TEMPORARY_RESTRICTION]: "Temporary Restriction",
    [AIRSPACE_ZONE_TYPE.EMERGENCY_EXCLUSION]: "Emergency Exclusion",
};

export const AIRSPACE_ZONE_STATUS_LABELS: Record<AirspaceZoneStatus, string> = {
    [AIRSPACE_ZONE_STATUS.ACTIVE]: "Active",
    [AIRSPACE_ZONE_STATUS.INACTIVE]: "Inactive",
};

export type AirspaceZoneFormPayload = Omit<CreateAirspaceZonePayload, "geometry">;

export function getInitialAirspaceFormPayload(
    initialData?: AirspaceZone | null
): AirspaceZoneFormPayload {
    const zoneType = initialData?.zoneType ?? AIRSPACE_ZONE_TYPES[0];
    const defaults = getDefaultEd269ForZoneType(zoneType);
    const rawAuth = initialData?.authority;
    const authority: AirspaceZoneAuthority | undefined = rawAuth
        ? {
              name: rawAuth.name ?? undefined,
              service: rawAuth.service ?? undefined,
              email: rawAuth.email ?? undefined,
              contactName: rawAuth.contactName ?? undefined,
              siteUrl: rawAuth.siteUrl ?? undefined,
              phone: rawAuth.phone ?? undefined,
              purpose: rawAuth.purpose ?? undefined,
              intervalBefore: rawAuth.intervalBefore ?? undefined,
          }
        : undefined;

    return {
        code: initialData?.code || undefined,
        name: initialData?.name || "",
        zoneType,
        restriction: initialData?.restriction ?? defaults.restriction,
        reason: initialData?.reason ?? defaults.reason,
        verticalReference: initialData?.verticalReference ?? DEFAULT_VERTICAL_REFERENCE,
        status: initialData?.status || AIRSPACE_ZONE_STATUSES[0],
        altitudeFloor: initialData?.altitudeFloor ?? 0,
        altitudeCeiling: initialData?.altitudeCeiling ?? 120,
        effectiveStart: toLocalDateTimeInputValue(initialData?.effectiveStart),
        effectiveEnd: toLocalDateTimeInputValue(initialData?.effectiveEnd),
        hubId: initialData?.hubId || "",
        description: initialData?.description || "",
        conditionExpression: initialData?.conditionExpression ?? "",
        authority,
    };
}

export type AirspaceZone = NonNullable<zod.infer<typeof getZoneByIdResponse>> & {
    id: string;
};

export type AirspaceZoneListResponse = Omit<
    NonNullable<zod.infer<typeof getAllZonesResponse>>,
    "items"
> & {
    items?: AirspaceZone[];
};

export type CheckPathPayload = zod.infer<typeof checkPathBody>;
export type PathPoint = CheckPathPayload["points"][number];
export type CheckPathResult = zod.infer<typeof checkPathResponse>;
