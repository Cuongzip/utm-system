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

export function ControlCenterView() {
    const t = useTranslations("guide.safetySimulationSection.c2");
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

    const c2StepsRaw = t.raw("steps");
    const conformanceFieldsRaw = t.raw("conformanceFields");
    const conformanceStatesRaw = t.raw("conformanceStates");
    const commandFieldsRaw = t.raw("commandFields");
    const commandStatusesRaw = t.raw("commandStatuses");

    return (
        <div>
            <GuideH2 anchorId="safe-c2-steps" title={t("stepsHeading")} first />
            <GuideProcedureList
                steps={isGuideStepList(c2StepsRaw) ? c2StepsRaw : []}
                resultLabel={tableLabels.stepResultLabel}
            />

            <GuideH2 anchorId="safe-c2-conformance" title={t("conformanceHeading")} />
            <GuideFieldTable
                fields={isGuideFieldList(conformanceFieldsRaw) ? conformanceFieldsRaw : []}
                labels={tableLabels}
            />
            <GuideStatusTable
                statuses={isGuideStatusList(conformanceStatesRaw) ? conformanceStatesRaw : []}
                labels={tableLabels}
            />

            <GuideH2 anchorId="safe-c2-commands" title={t("commandsHeading")} />
            <GuideFieldTable
                fields={isGuideFieldList(commandFieldsRaw) ? commandFieldsRaw : []}
                labels={tableLabels}
            />
            <GuideStatusTable
                statuses={isGuideStatusList(commandStatusesRaw) ? commandStatusesRaw : []}
                labels={tableLabels}
            />
        </div>
    );
}
