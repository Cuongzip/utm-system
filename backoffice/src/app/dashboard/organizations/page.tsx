"use client";

import { useState, useCallback, useMemo, useDeferredValue } from "react";
import dynamic from "next/dynamic";
import { useLocale, useTranslations } from "next-intl";
import { Plus } from "lucide-react";
import { toast } from "sonner";
import { useMutation, useQueryClient } from "@tanstack/react-query";
import {
    ChamferButton,
    PageHeader,
    TableFilterBar,
    ErrorState,
    type SelectOption,
} from "@/components/ui";
import { OrganizationsTable } from "@/components/organizations/OrganizationsTable";
import {
    createOrganization,
    deleteOrganization as deleteOrganizationApi,
    getOrganizations,
    updateOrganization,
} from "@/generated/registry/api/organizations-management/organizations-management";
import { normalizeList } from "@/services/apiClient";
import { useCrudList, usePermissions, QUERY_KEYS } from "@/hooks";
import type { AppLocale } from "@/i18n";
import { createStatusOptions, compareCreatedDesc } from "@/utils";
import {
    ORGANIZATION_STATUSES,
    type Organization,
    type CreateOrganizationPayload,
    type UpdateOrganizationPayload,
} from "@/types";

const OrganizationModal = dynamic(
    () => import("@/components/organizations/OrganizationModal").then((m) => m.OrganizationModal),
    { ssr: false }
);

export default function OrganizationsPage() {
    const t = useTranslations("organizations");
    const locale = useLocale() as AppLocale;
    const queryClient = useQueryClient();
    const { canManageOrganizations } = usePermissions();

    const statusOptions: SelectOption[] = useMemo(
        () =>
            createStatusOptions(
                ORGANIZATION_STATUSES,
                { pending_verification: t("statusPendingVerification") },
                undefined,
                locale
            ),
        [t, locale]
    );

    const fetchOrganizations = useCallback(
        async () =>
            normalizeList<Organization>(
                (await getOrganizations({ limit: 0 })) as { items?: Organization[]; total?: number }
            ),
        []
    );
    const deleteOrganization = useCallback((id: string) => deleteOrganizationApi(id), []);

    const {
        items: organizations,
        loading,
        isError,
        refresh,
        isModalOpen,
        itemToEdit,
        openCreateModal,
        openEditModal,
        closeModal,
        handleDelete,
    } = useCrudList<Organization>({
        queryKey: QUERY_KEYS.organizations,
        fetchFn: fetchOrganizations,
        deleteFn: deleteOrganization,
        entityName: t("entityName"),
    });

    const saveMutation = useMutation({
        mutationFn: ({
            payload,
            id,
        }: {
            payload: CreateOrganizationPayload | UpdateOrganizationPayload;
            id?: string;
        }) =>
            id
                ? updateOrganization(id, payload as UpdateOrganizationPayload)
                : createOrganization(payload as CreateOrganizationPayload),
        onSuccess: (_data, variables) => {
            toast.success(variables.id ? t("updatedToast") : t("registeredToast"));
            queryClient.invalidateQueries({ queryKey: QUERY_KEYS.organizations });
            queryClient.invalidateQueries({ queryKey: QUERY_KEYS.organizationsAll });
        },
        meta: { defaultErrorMessage: t("saveError") },
    });

    const [searchQuery, setSearchQuery] = useState("");
    const deferredSearch = useDeferredValue(searchQuery);
    const [statusFilter, setStatusFilter] = useState("all");

    const hasFilters = Boolean(searchQuery.trim()) || statusFilter !== "all";

    const clearFilters = useCallback(() => {
        setSearchQuery("");
        setStatusFilter("all");
    }, []);

    const filteredOrganizations = useMemo(() => {
        const query = deferredSearch.toLowerCase().trim();
        const status = statusFilter.toLowerCase();
        return [...organizations]
            .filter((org) => {
                const matchesSearch =
                    !query ||
                    org.name.toLowerCase().includes(query) ||
                    (org.registrationNumber || "").toLowerCase().includes(query) ||
                    (org.contactInfo || "").toLowerCase().includes(query);
                const matchesStatus =
                    status === "all" || (org.status || "").toLowerCase() === status;
                return matchesSearch && matchesStatus;
            })
            .sort(compareCreatedDesc);
    }, [organizations, deferredSearch, statusFilter]);

    return (
        <div className="p-4 sm:p-6 lg:p-8 flex flex-col gap-5 w-full">
            <PageHeader title={t("title")}>
                {canManageOrganizations && (
                    <ChamferButton variant="dark" size="sm" onClick={openCreateModal}>
                        <Plus className="w-4 h-4 text-white" />
                        <span>{t("registerBtn")}</span>
                    </ChamferButton>
                )}
            </PageHeader>

            <TableFilterBar
                searchQuery={searchQuery}
                onSearchChange={setSearchQuery}
                searchPlaceholder={t("searchPlaceholder")}
                statusFilter={statusFilter}
                onStatusFilterChange={setStatusFilter}
                statusOptions={statusOptions}
                onClearFilters={clearFilters}
                totalCount={organizations.length}
                filteredCount={filteredOrganizations.length}
                itemLabel={t("itemLabel")}
            />

            {isError && organizations.length === 0 ? (
                <ErrorState
                    title={t("loadErrorTitle")}
                    description={t("loadErrorDesc")}
                    onRetry={refresh}
                />
            ) : (
                <OrganizationsTable
                    organizations={filteredOrganizations}
                    loading={loading}
                    canManage={canManageOrganizations}
                    hasFilters={hasFilters}
                    onClearFilters={clearFilters}
                    onEditOrganization={openEditModal}
                    onDeleteOrganization={handleDelete}
                />
            )}

            {canManageOrganizations && isModalOpen && (
                <OrganizationModal
                    isOpen
                    organizationToEdit={itemToEdit}
                    onClose={closeModal}
                    onSubmit={(payload, id) => saveMutation.mutateAsync({ payload, id })}
                />
            )}
        </div>
    );
}
