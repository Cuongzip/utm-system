"use client";

import { useState } from "react";
import { useTranslations } from "next-intl";
import { Landmark, Edit, PowerOff } from "lucide-react";
import {
    ChamferCard,
    ChamferButton,
    StatusBadge,
    ActionMenu,
    type ActionMenuItem,
    ConfirmDialog,
    Table,
    TableHeader,
    TableBody,
    TableRow,
    TableHead,
    TableCell,
    TableLoading,
    EmptyState,
    Pagination,
} from "@/components/ui";
import { usePagination } from "@/hooks";
import { formatDate, formatNullable } from "@/utils";
import { type Organization, DEFAULT_ORGANIZATION_STATUS, ORGANIZATION_STATUS } from "@/types";

interface OrganizationsTableProps {
    organizations: Organization[];
    loading: boolean;
    canManage: boolean;
    hasFilters?: boolean;
    onClearFilters?: () => void;
    onEditOrganization: (organization: Organization) => void;
    onDeleteOrganization: (id: string) => void;
}

export function OrganizationsTable({
    organizations = [],
    loading = false,
    canManage,
    hasFilters = false,
    onClearFilters,
    onEditOrganization,
    onDeleteOrganization,
}: OrganizationsTableProps) {
    const t = useTranslations("organizations.table");
    const tOrg = useTranslations("organizations");
    const tCommon = useTranslations("common");
    const [orgToDelete, setOrgToDelete] = useState<Organization | null>(null);
    const { currentPage, totalPages, totalItems, paginatedItems, setCurrentPage } =
        usePagination(organizations);

    const getActions = (org: Organization): ActionMenuItem[] => {
        const items: ActionMenuItem[] = [
            {
                label: tCommon("edit"),
                icon: <Edit className="w-3.5 h-3.5 text-slate-500" />,
                onClick: () => onEditOrganization(org),
            },
        ];

        if (org.status !== ORGANIZATION_STATUS.INACTIVE) {
            items.push({
                label: t("deactivate"),
                icon: <PowerOff className="w-3.5 h-3.5" />,
                danger: true,
                onClick: () => setOrgToDelete(org),
            });
        }

        return items;
    };

    const colSpan = canManage ? 7 : 6;

    return (
        <div className="flex flex-col gap-4 w-full">
            <ChamferCard size="lg" className="w-full">
                <div className="hidden lg:block">
                    <Table fixed={true}>
                        <TableHeader>
                            <TableRow>
                                <TableHead className="w-[13%] px-3">
                                    {t("colRegistration")}
                                </TableHead>
                                <TableHead className="w-[22%] px-3">
                                    {t("colOrganization")}
                                </TableHead>
                                <TableHead className="w-[12%] px-3">{t("colType")}</TableHead>
                                <TableHead className="w-[14%] px-3">{t("colStatus")}</TableHead>
                                <TableHead className="w-[22%] px-3">{t("colContact")}</TableHead>
                                <TableHead className="w-[9%] px-3">{t("colCreated")}</TableHead>
                                {canManage && (
                                    <TableHead align="right" className="w-[8%] pl-3 pr-5">
                                        {t("colActions")}
                                    </TableHead>
                                )}
                            </TableRow>
                        </TableHeader>
                        <TableBody>
                            {loading ? (
                                <TableLoading colSpan={colSpan} message={t("loading")} />
                            ) : organizations.length === 0 ? (
                                <TableRow>
                                    <TableCell colSpan={colSpan} className="py-10 text-center">
                                        <EmptyState
                                            icon={Landmark}
                                            title={
                                                hasFilters
                                                    ? t("emptyFilteredTitle")
                                                    : t("emptyTitle")
                                            }
                                            description={
                                                hasFilters ? t("emptyFilteredDesc") : t("emptyDesc")
                                            }
                                            action={
                                                hasFilters && onClearFilters ? (
                                                    <ChamferButton
                                                        variant="outline"
                                                        size="sm"
                                                        onClick={onClearFilters}
                                                    >
                                                        {t("clearFilters")}
                                                    </ChamferButton>
                                                ) : undefined
                                            }
                                        />
                                    </TableCell>
                                </TableRow>
                            ) : (
                                paginatedItems.map((org) => {
                                    const regText = formatNullable(org.registrationNumber);
                                    const typeLabel = org.type ? tOrg(`types.${org.type}`) : "--";
                                    const contactText = formatNullable(org.contactInfo);
                                    const contactParts = org.contactInfo
                                        ? org.contactInfo
                                              .split("|")
                                              .map((part) => part.trim())
                                              .filter(Boolean)
                                        : [];
                                    const currentStatus = org.status ?? DEFAULT_ORGANIZATION_STATUS;

                                    return (
                                        <TableRow
                                            key={org.id}
                                            onClick={
                                                canManage
                                                    ? () => onEditOrganization(org)
                                                    : undefined
                                            }
                                        >
                                            <TableCell
                                                mono
                                                bold
                                                truncate
                                                className="px-3 whitespace-nowrap"
                                                tooltip={regText}
                                            >
                                                {canManage ? (
                                                    <button
                                                        type="button"
                                                        onClick={(e) => {
                                                            e.stopPropagation();
                                                            onEditOrganization(org);
                                                        }}
                                                        className="font-mono font-bold text-[var(--color-accent-hover)] hover:underline text-left truncate max-w-full block focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--color-accent)] rounded"
                                                    >
                                                        {regText}
                                                    </button>
                                                ) : (
                                                    regText
                                                )}
                                            </TableCell>
                                            <TableCell
                                                darkText
                                                bold
                                                truncate
                                                className="px-3"
                                                tooltip={org.name}
                                            >
                                                {org.name}
                                            </TableCell>
                                            <TableCell
                                                muted
                                                truncate
                                                className="px-3"
                                                tooltip={typeLabel}
                                            >
                                                {typeLabel}
                                            </TableCell>
                                            <TableCell className="px-3">
                                                <StatusBadge
                                                    status={currentStatus}
                                                    label={
                                                        currentStatus ===
                                                        ORGANIZATION_STATUS.PENDING_VERIFICATION
                                                            ? tOrg("statusPendingVerification")
                                                            : undefined
                                                    }
                                                />
                                            </TableCell>
                                            <TableCell
                                                truncate
                                                tooltip={contactText}
                                                className="px-3"
                                            >
                                                {contactParts.length > 1 ? (
                                                    <div className="flex flex-col min-w-0">
                                                        <span className="text-xs font-medium text-[var(--color-text-secondary)] truncate">
                                                            {contactParts[0]}
                                                        </span>
                                                        <span className="text-[11px] font-mono text-[var(--color-text-muted)] truncate">
                                                            {contactParts.slice(1).join(" · ")}
                                                        </span>
                                                    </div>
                                                ) : (
                                                    <span className="text-[var(--color-text-secondary)] font-medium truncate block">
                                                        {contactText}
                                                    </span>
                                                )}
                                            </TableCell>
                                            <TableCell
                                                mono
                                                muted
                                                className="px-3 whitespace-nowrap"
                                            >
                                                {formatDate(org.createdOn)}
                                            </TableCell>
                                            {canManage && (
                                                <TableCell
                                                    align="right"
                                                    className="pl-3 pr-5"
                                                    onClick={(e) => e.stopPropagation()}
                                                >
                                                    <ActionMenu items={getActions(org)} />
                                                </TableCell>
                                            )}
                                        </TableRow>
                                    );
                                })
                            )}
                        </TableBody>
                    </Table>
                </div>

                <div className="lg:hidden">
                    {loading ? (
                        <div className="p-4 text-xs text-[var(--color-text-muted)]">
                            {t("loading")}
                        </div>
                    ) : organizations.length === 0 ? (
                        <div className="p-4">
                            <EmptyState
                                icon={Landmark}
                                title={hasFilters ? t("emptyFilteredTitle") : t("emptyTitle")}
                                description={hasFilters ? t("emptyFilteredDesc") : t("emptyDesc")}
                            />
                        </div>
                    ) : (
                        <div className="grid grid-cols-1 md:grid-cols-2 gap-px bg-[var(--color-border-subtle)]">
                            {paginatedItems.map((org) => {
                                const regText = formatNullable(org.registrationNumber);
                                const typeLabel = org.type ? tOrg(`types.${org.type}`) : "--";
                                const currentStatus = org.status ?? DEFAULT_ORGANIZATION_STATUS;
                                return (
                                    <div
                                        key={org.id}
                                        className="px-4 py-3 flex items-start justify-between gap-3 bg-white hover:bg-[var(--color-surface-base)] transition-colors"
                                    >
                                        <div className="min-w-0 flex-1 space-y-1">
                                            <div className="flex flex-wrap items-center gap-2">
                                                {canManage ? (
                                                    <button
                                                        type="button"
                                                        onClick={() => onEditOrganization(org)}
                                                        className="min-h-11 inline-flex items-center font-mono text-sm font-bold text-[var(--color-accent-hover)] hover:underline text-left focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--color-accent)] rounded"
                                                    >
                                                        {regText}
                                                    </button>
                                                ) : (
                                                    <span className="font-mono text-sm font-bold text-[var(--color-text-primary)]">
                                                        {regText}
                                                    </span>
                                                )}
                                                <StatusBadge status={currentStatus} />
                                            </div>
                                            <div className="text-xs font-semibold text-[var(--color-text-primary)] truncate">
                                                {org.name}
                                            </div>
                                            <div className="text-[11px] font-mono text-[var(--color-text-muted)] truncate">
                                                {typeLabel} · {formatDate(org.createdOn)}
                                            </div>
                                        </div>
                                        {canManage && (
                                            <div className="shrink-0">
                                                <ActionMenu items={getActions(org)} />
                                            </div>
                                        )}
                                    </div>
                                );
                            })}
                        </div>
                    )}
                </div>

                <Pagination
                    currentPage={currentPage}
                    totalPages={totalPages}
                    totalItems={totalItems}
                    onPageChange={setCurrentPage}
                    itemLabel={tOrg("itemLabel")}
                />
            </ChamferCard>

            <ConfirmDialog
                isOpen={Boolean(orgToDelete)}
                title={t("deactivateTitle")}
                description={t("deactivateDesc", { name: orgToDelete?.name ?? "" })}
                confirmText={t("deactivate")}
                onConfirm={() => {
                    if (orgToDelete) {
                        onDeleteOrganization(orgToDelete.id);
                    }
                    setOrgToDelete(null);
                }}
                onClose={() => setOrgToDelete(null)}
            />
        </div>
    );
}
