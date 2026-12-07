import type zod from "zod";
import type {
    createOrganizationBody,
    updateOrganizationBody,
    getOrganizationByIdResponse,
    getOrganizationsResponse,
    getOrganizationsQueryParams,
} from "@/generated/organization";

export type CreateOrganizationPayload = zod.infer<typeof createOrganizationBody>;
export type UpdateOrganizationPayload = zod.infer<typeof updateOrganizationBody>;
export type OrganizationQueryParams = zod.infer<typeof getOrganizationsQueryParams>;

type OrganizationType = zod.infer<typeof createOrganizationBody>["type"];

const ORGANIZATION_TYPE = {
    OPERATOR: "operator",
    PARTNER: "partner",
    REGULATORY: "regulatory",
    SERVICE_PROVIDER: "service_provider",
    AUTHORITY: "authority",
    ENTERPRISE: "enterprise",
} as const satisfies Record<string, OrganizationType>;

export const ORGANIZATION_TYPES = Object.values(ORGANIZATION_TYPE) as readonly OrganizationType[];

export const DEFAULT_ORGANIZATION_TYPE: OrganizationType = ORGANIZATION_TYPE.OPERATOR;

type OrganizationStatus = NonNullable<zod.infer<typeof updateOrganizationBody>["status"]>;

export const ORGANIZATION_STATUS = {
    ACTIVE: "active",
    SUSPENDED: "suspended",
    INACTIVE: "inactive",
    PENDING: "pending",
    PENDING_VERIFICATION: "pending_verification",
} as const satisfies Record<string, OrganizationStatus>;

export const ORGANIZATION_STATUSES = Object.values(
    ORGANIZATION_STATUS
) as readonly OrganizationStatus[];

export const DEFAULT_ORGANIZATION_STATUS: OrganizationStatus = ORGANIZATION_STATUS.ACTIVE;

export type OrganizationFormPayload = CreateOrganizationPayload &
    Partial<Pick<UpdateOrganizationPayload, "status">>;

export type Organization = NonNullable<zod.infer<typeof getOrganizationByIdResponse>> & {
    id: string;
    name: string;
};

export type OrganizationListResponse = Omit<
    NonNullable<zod.infer<typeof getOrganizationsResponse>>,
    "items"
> & {
    items?: Organization[];
};
