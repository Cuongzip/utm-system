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

interface SitlSpecItem {
    label: string;
    value: string;
}

function isSitlSpecList(val: unknown): val is SitlSpecItem[] {
    return (
        Array.isArray(val) &&
        val.every(
            (item) =>
                typeof item === "object" &&
                item !== null &&
                typeof (item as SitlSpecItem).label === "string" &&
                typeof (item as SitlSpecItem).value === "string"
        )
    );
}

export function SimulationDocView() {
    const t = useTranslations("guide.safetySimulationSection.simOem");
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

    const simStepsRaw = t.raw("steps");
    const sitlSpecsRaw = t.raw("sitlSpecs");
    const sitlFieldsRaw = t.raw("sitlFields");
    const simStatusesRaw = t.raw("simStatuses");
    const sitlSpecs = isSitlSpecList(sitlSpecsRaw) ? sitlSpecsRaw : [];

    return (
        <div>
            <GuideH2 anchorId="safe-sim-steps" title={t("stepsHeading")} first />
            <GuideProcedureList
                steps={isGuideStepList(simStepsRaw) ? simStepsRaw : []}
                resultLabel={tableLabels.stepResultLabel}
            />

            <GuideH2 anchorId="safe-px4-oem" title={t("px4Heading")} />
            <h3 className="mt-6 text-base font-sans font-semibold text-[var(--color-text-primary)]">
                {t("sitlSpecHeading")}
            </h3>
            <dl className="mt-3 divide-y divide-[var(--color-border-subtle)] border-t border-[var(--color-border-default)]">
                {sitlSpecs.map((spec) => (
                    <div
                        key={spec.label}
                        className="py-3 flex flex-col sm:flex-row sm:items-baseline sm:justify-between gap-1 sm:gap-6"
                    >
                        <dt className="text-sm font-sans font-medium text-[var(--color-text-secondary)]">
                            {spec.label}
                        </dt>
                        <dd className="font-mono text-sm font-semibold tabular-nums text-[var(--color-text-primary)]">
                            {spec.value}
                        </dd>
                    </div>
                ))}
            </dl>

            <GuideFieldTable
                fields={isGuideFieldList(sitlFieldsRaw) ? sitlFieldsRaw : []}
                labels={tableLabels}
            />
            <GuideStatusTable
                statuses={isGuideStatusList(simStatusesRaw) ? simStatusesRaw : []}
                labels={tableLabels}
            />
        </div>
    );
}
