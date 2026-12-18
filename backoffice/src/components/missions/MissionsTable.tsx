import { useState } from "react";
import { useTranslations } from "next-intl";
import { Compass, Play, Copy, Trash2, CalendarClock, CalendarOff } from "lucide-react";
import {
    ChamferButton,
    type ActionMenuItem,
    ConfirmDialog,
    DataTable,
    EmptyState,
} from "@/components/ui";
import { usePagination } from "@/hooks";
import {
    type Mission,
    MISSION_STATUS,
    EXECUTABLE_MISSION_STATUSES,
    MISSION_SCHEDULE_TYPE,
    DEFAULT_MISSION_STATUS,
} from "@/types";
import { buildMissionColumns, renderMissionMobileCard } from "./missionColumns";

interface MissionsTableProps {
    missions: Mission[];
    loading: boolean;
    hasFilters?: boolean;
    onClearFilters?: () => void;
    onSelectMission: (mission: Mission) => void;
    onExecuteMission: (mission: Mission) => void;
    onScheduleMission: (mission: Mission) => void;
    onUnscheduleMission: (mission: Mission) => void;
    onDuplicateMission: (mission: Mission) => void;
    onDeleteMission: (mission: Mission) => void;
    onNewMission: () => void;
    hubMap: Map<string, string>;
}

const EMPTY_HUB_MAP = new Map<string, string>();

export function MissionsTable({
    missions = [],
    loading = false,
    hasFilters = false,
    onClearFilters,
    onSelectMission,
    onExecuteMission,
    onScheduleMission,
    onUnscheduleMission,
    onDuplicateMission,
    onDeleteMission,
    onNewMission,
    hubMap = EMPTY_HUB_MAP,
}: MissionsTableProps) {
    const t = useTranslations("missions");
    const tCommon = useTranslations("common");
    const [missionToDelete, setMissionToDelete] = useState<Mission | null>(null);
    const { currentPage, totalPages, totalItems, paginatedItems, setCurrentPage } =
        usePagination(missions);

    const getActions = (mission: Mission): ActionMenuItem[] => {
        const status = (mission.status || DEFAULT_MISSION_STATUS).toLowerCase();
        const isDraft = status === MISSION_STATUS.DRAFT;
        const isScheduled = status === MISSION_STATUS.SCHEDULED;
        const canSchedule =
            isDraft &&
            mission.scheduleType === MISSION_SCHEDULE_TYPE.SCHEDULED &&
            Boolean(mission.scheduledAt);

        const items: ActionMenuItem[] = [
            {
                label: isDraft ? t("actions.edit") : t("actions.viewDetails"),
                icon: <Compass className="w-3.5 h-3.5 text-slate-500" />,
                onClick: () => onSelectMission(mission),
            },
        ];

        if (EXECUTABLE_MISSION_STATUSES.has(status)) {
            items.push({
                label:
                    status === MISSION_STATUS.COMPLETED ||
                    status === MISSION_STATUS.ABORTED ||
                    status === MISSION_STATUS.FAILED
                        ? t("actions.reExecute")
                        : t("actions.execute"),
                icon: <Play className="w-3.5 h-3.5 text-slate-500" />,
                onClick: () => onExecuteMission(mission),
            });
        }

        if (canSchedule) {
            items.push({
                label: t("actions.scheduleDispatch"),
                icon: <CalendarClock className="w-3.5 h-3.5 text-slate-500" />,
                onClick: () => onScheduleMission(mission),
            });
        }

        if (isScheduled) {
            items.push({
                label: t("actions.unscheduleDraft"),
                icon: <CalendarOff className="w-3.5 h-3.5 text-slate-500" />,
                onClick: () => onUnscheduleMission(mission),
            });
        }

        items.push({
            label: t("actions.duplicate"),
            icon: <Copy className="w-3.5 h-3.5 text-slate-500" />,
            onClick: () => onDuplicateMission(mission),
        });

        if (status !== MISSION_STATUS.EXECUTING && status !== MISSION_STATUS.PAUSED) {
            items.push({
                label: tCommon("delete"),
                icon: <Trash2 className="w-3.5 h-3.5" />,
                danger: true,
                onClick: () => setMissionToDelete(mission),
            });
        }

        return items;
    };

    const columnParams = { t, hubMap, onSelectMission, getActions };
    const columns = buildMissionColumns(columnParams);

    const emptyState = (
        <EmptyState
            icon={Compass}
            title={hasFilters ? t("empty.filteredTitle") : t("empty.title")}
            description={hasFilters ? t("empty.filteredDesc") : t("empty.desc")}
            action={
                hasFilters && onClearFilters ? (
                    <ChamferButton variant="outline" size="sm" onClick={onClearFilters}>
                        {t("empty.clearFilters")}
                    </ChamferButton>
                ) : (
                    { label: t("empty.createFirst"), onClick: onNewMission }
                )
            }
        />
    );

    return (
        <>
            <DataTable
                items={paginatedItems}
                columns={columns}
                getRowKey={(mission) => mission.id}
                loading={loading}
                loadingMessage={t("table.loading")}
                onRowClick={onSelectMission}
                emptyState={emptyState}
                renderMobileCard={(mission) => renderMissionMobileCard(mission, columnParams)}
                pagination={{
                    currentPage,
                    totalPages,
                    totalItems,
                    onPageChange: setCurrentPage,
                    itemLabel: t("itemLabel"),
                }}
            />

            <ConfirmDialog
                isOpen={Boolean(missionToDelete)}
                tone="danger"
                title={t("deleteDialog.title")}
                description={t("deleteDialog.desc", { name: missionToDelete?.name || "" })}
                confirmText={t("deleteDialog.confirm")}
                onConfirm={() => {
                    if (missionToDelete) onDeleteMission(missionToDelete);
                    setMissionToDelete(null);
                }}
                onClose={() => setMissionToDelete(null)}
            />
        </>
    );
}
