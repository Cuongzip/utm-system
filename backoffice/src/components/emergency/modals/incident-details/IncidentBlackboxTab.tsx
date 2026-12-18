import { useTranslations } from "next-intl";
import { Activity } from "lucide-react";
import {
    EmptyState,
    Table,
    TableHeader,
    TableBody,
    TableRow,
    TableHead,
    TableCell,
    TableLoading,
} from "@/components/ui";
import { useAppLocale } from "@/i18n";
import { formatTime, localizeResponseAction, localizeServerText } from "@/utils";
import { EMERGENCY_TYPES, type BlackboxEntryVm, type EmergencyType } from "@/types";

interface IncidentBlackboxTabProps {
    blackboxEntries: BlackboxEntryVm[];
    blackboxLoading: boolean;
    entityMap: ReadonlyMap<string, string>;
}

export function IncidentBlackboxTab({
    blackboxEntries,
    blackboxLoading,
    entityMap,
}: IncidentBlackboxTabProps) {
    const t = useTranslations("emergency");
    const locale = useAppLocale();

    if (!blackboxLoading && blackboxEntries.length === 0) {
        return (
            <EmptyState
                icon={Activity}
                title={t("detail.noBlackboxTitle")}
                description={t("detail.noBlackboxDesc")}
            />
        );
    }

    return (
        <div className="max-h-64 overflow-y-auto utm-scroll">
            <Table fixed={false}>
                <TableHeader className="sticky top-0 z-10">
                    <TableRow>
                        <TableHead width={96} className="pl-0 pr-3 py-2.5">
                            {t("detail.colTime")}
                        </TableHead>
                        <TableHead width={92} className="px-3 py-2.5">
                            {t("detail.colAlt")}
                        </TableHead>
                        <TableHead width={96} className="px-3 py-2.5">
                            {t("detail.colSpdMs")}
                        </TableHead>
                        <TableHead width={72} className="px-3 py-2.5">
                            {t("detail.colBat")}
                        </TableHead>
                        <TableHead className="pl-3 pr-0 py-2.5">
                            {t("detail.colEventCmd")}
                        </TableHead>
                    </TableRow>
                </TableHeader>
                <TableBody>
                    {blackboxLoading ? (
                        <TableLoading colSpan={5} rows={4} message={t("detail.loadingBlackbox")} />
                    ) : (
                        blackboxEntries.slice(0, 15).map((entry) => {
                            const eventText = entry.commandExecuted
                                ? localizeResponseAction(entry.commandExecuted, locale, false)
                                : entry.emergencyType &&
                                    (EMERGENCY_TYPES as readonly string[]).includes(
                                        entry.emergencyType
                                    )
                                  ? t(`types.${entry.emergencyType as EmergencyType}`)
                                  : entry.emergencyType
                                    ? localizeServerText(entry.emergencyType, locale, {
                                          entityMap,
                                      })
                                    : "--";

                            return (
                                <TableRow key={entry.id}>
                                    <TableCell
                                        mono
                                        muted
                                        className="pl-0 pr-3 py-2.5 text-xs tabular-nums"
                                    >
                                        {formatTime(entry.timestamp)}
                                    </TableCell>
                                    <TableCell
                                        mono
                                        darkText
                                        className="px-3 py-2.5 text-xs font-semibold tabular-nums"
                                    >
                                        {entry.altitudeMsl != null
                                            ? entry.altitudeMsl.toFixed(1)
                                            : "--"}
                                    </TableCell>
                                    <TableCell
                                        mono
                                        darkText
                                        className="px-3 py-2.5 text-xs font-semibold tabular-nums"
                                    >
                                        {entry.groundSpeed != null
                                            ? entry.groundSpeed.toFixed(1)
                                            : "--"}
                                    </TableCell>
                                    <TableCell
                                        mono
                                        darkText
                                        className="px-3 py-2.5 text-xs font-semibold tabular-nums"
                                    >
                                        {entry.batteryLevel != null
                                            ? `${Math.round(entry.batteryLevel)}%`
                                            : "--"}
                                    </TableCell>
                                    <TableCell
                                        darkText
                                        truncate
                                        tooltip={eventText}
                                        className="pl-3 pr-0 py-2.5 text-xs font-sans font-medium"
                                    >
                                        {eventText}
                                    </TableCell>
                                </TableRow>
                            );
                        })
                    )}
                </TableBody>
            </Table>
        </div>
    );
}
