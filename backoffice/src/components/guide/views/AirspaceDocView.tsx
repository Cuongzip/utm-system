import { useTranslations } from "next-intl";
import {
    GuideFieldTable,
    GuideH2,
    GuideProcedureList,
    GuideStatusTable,
    isGuideFieldList,
    isGuideStatusList,
    isGuideStepList,
} from "../GuideProseBlocks";
import { AirspaceDatumSchematic } from "../sections/AirspaceDatumSchematic";

export function AirspaceDocView() {
    const t = useTranslations("guide.tacticalMapSection");
    const tTables = useTranslations("guide.commonTables");

    const tableLabels = {
        fieldCol: tTables("fieldCol"),
        unitRuleCol: tTables("unitRuleCol"),
        purposeCol: tTables("purposeCol"),
        statusCol: tTables("statusCol"),
        meaningCol: tTables("meaningCol"),
        impactCol: tTables("impactCol"),
        stepResultLabel: tTables("stepResultLabel"),
    };

    const airspaceStepsRaw = t.raw("airspaceSteps");
    const airspaceFieldsRaw = t.raw("airspaceFields");
    const airspaceStatusesRaw = t.raw("airspaceStatuses");

    return (
        <div>
            <GuideH2 anchorId="map-airspace-steps" title={t("airspaceStepsHeading")} first />
            <GuideProcedureList
                steps={isGuideStepList(airspaceStepsRaw) ? airspaceStepsRaw : []}
                resultLabel={tableLabels.stepResultLabel}
            />

            <GuideH2 anchorId="map-airspace-datum" title={t("airspaceDatumHeading")} />
            <div className="mt-4 grid grid-cols-1 md:grid-cols-12 gap-5 items-center py-4">
                <div className="md:col-span-6">
                    <AirspaceDatumSchematic
                        ariaLabel={t("schematicAria")}
                        amslLabel={t("schematicAmslLabel")}
                        bandLabel={t("schematicBandLabel")}
                        terrainLabel={t("schematicTerrainLabel")}
                        mslLabel={t("schematicMslLabel")}
                    />
                </div>
                <div className="md:col-span-6 space-y-2.5 text-[15px] font-sans leading-7 text-[var(--color-text-secondary)]">
                    <p className="font-semibold text-[var(--color-text-primary)]">
                        {t("airspaceSummary")}
                    </p>
                    <p>{t("aglNote")}</p>
                    <p>{t("amslNote")}</p>
                </div>
            </div>

            <GuideFieldTable
                fields={isGuideFieldList(airspaceFieldsRaw) ? airspaceFieldsRaw : []}
                labels={tableLabels}
            />

            <GuideH2 anchorId="map-airspace-statuses" title={t("airspaceStatusesHeading")} />
            <GuideStatusTable
                statuses={isGuideStatusList(airspaceStatusesRaw) ? airspaceStatusesRaw : []}
                labels={tableLabels}
            />
        </div>
    );
}
