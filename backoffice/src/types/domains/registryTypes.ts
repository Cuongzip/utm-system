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

export type CreateHubPayload = HubPostVm;
export type UpdateHubPayload = HubPutVm;
export type HubQueryParams = GetHubsParams;
export type HubStatus = NonNullable<HubVm["status"]>;
export type Hub = HubVm & { id: string };
export type HubListResponse = Omit<HubListVm, "items"> & { items?: Hub[]; total?: number };

export type CreateOrganizationPayload = OrganizationPostVm;
export type UpdateOrganizationPayload = OrganizationPutVm;
export type OrganizationQueryParams = GetOrganizationsParams;
export type Organization = OrganizationVm & { id: string; name: string };
export type OrganizationListResponse = Omit<OrganizationListVm, "items"> & {
    items?: Organization[];
};
