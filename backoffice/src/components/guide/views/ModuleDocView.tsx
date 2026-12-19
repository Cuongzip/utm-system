import { useTranslations } from "next-intl";
import { getMessages, type AppLocale } from "@/i18n";
import {
    GuideFieldTable,
    GuideH2,
    GuideProcedureList,
    GuideStatusTable,
    type GuideFieldEntry,
    type GuideStatusEntry,
    type GuideStepEntry,
} from "../GuideProseBlocks";

export type StandardModuleSlug =
    | "organizations"
    | "hubs"
    | "drones"
    | "connectivity"
    | "weather"
    | "missions"
    | "flights"
    | "fleet"
    | "conflicts"
    | "emergency";

interface ResolvedModuleData {
    readonly stepsId: string;
    readonly fieldsId: string;
    readonly statusesId?: string;
    readonly stepsHeading: string;
    readonly steps: readonly GuideStepEntry[];
    readonly fieldsHeading: string;
    readonly fields: readonly GuideFieldEntry[];
    readonly statusesHeading?: string;
    readonly statuses: readonly GuideStatusEntry[];
}

function getModuleData(slug: StandardModuleSlug, locale: AppLocale): ResolvedModuleData {
    const { guide } = getMessages(locale);

    switch (slug) {
        case "organizations": {
            const m = guide.registryAssetsSection.organizations;
            return {
                stepsId: "reg-organizations-steps",
                fieldsId: "reg-organizations-ref",
                stepsHeading: m.stepsHeading,
                steps: m.steps,
                fieldsHeading: m.refHeading,
                fields: m.fields,
                statuses: m.statuses,
            };
        }
        case "hubs": {
            const m = guide.registryAssetsSection.hubs;
            return {
                stepsId: "reg-hubs-steps",
                fieldsId: "reg-hubs-fields",
                statusesId: "reg-hubs-statuses",
                stepsHeading: m.stepsHeading,
                steps: m.steps,
                fieldsHeading: m.fieldsHeading,
                fields: m.fields,
                statusesHeading: m.statusesHeading,
                statuses: m.statuses,
            };
        }
        case "drones": {
            const m = guide.registryAssetsSection.drones;
            return {
                stepsId: "reg-drones-steps",
                fieldsId: "reg-drones-fields",
                statusesId: "reg-drones-statuses",
                stepsHeading: m.stepsHeading,
                steps: m.steps,
                fieldsHeading: m.fieldsHeading,
                fields: m.fields,
                statusesHeading: m.statusesHeading,
                statuses: m.statuses,
            };
        }
        case "connectivity": {
            const m = guide.registryAssetsSection.connectivity;
            return {
                stepsId: "reg-connectivity-steps",
                fieldsId: "reg-connectivity-ref",
                stepsHeading: m.stepsHeading,
                steps: m.steps,
                fieldsHeading: m.refHeading,
                fields: m.fields,
                statuses: m.statuses,
            };
        }
        case "weather": {
            const m = guide.tacticalMapSection;
            return {
                stepsId: "map-weather-steps",
                fieldsId: "map-weather-ref",
                stepsHeading: m.weatherStepsHeading,
                steps: m.weatherSteps,
                fieldsHeading: m.weatherRefHeading,
                fields: m.weatherFields,
                statuses: m.weatherStatuses,
            };
        }
        case "missions": {
            const m = guide.flightOperationsSection.missions;
            return {
                stepsId: "ops-missions-steps",
                fieldsId: "ops-missions-fields",
                statusesId: "ops-missions-statuses",
                stepsHeading: m.stepsHeading,
                steps: m.steps,
                fieldsHeading: m.fieldsHeading,
                fields: m.fields,
                statusesHeading: m.statusesHeading,
                statuses: m.statuses,
            };
        }
        case "flights": {
            const m = guide.flightOperationsSection.flights;
            return {
                stepsId: "ops-flights-steps",
                fieldsId: "ops-flights-fields",
                statusesId: "ops-flights-statuses",
                stepsHeading: m.stepsHeading,
                steps: m.steps,
                fieldsHeading: m.fieldsHeading,
                fields: m.fields,
                statusesHeading: m.statusesHeading,
                statuses: m.statuses,
            };
        }
        case "fleet": {
            const m = guide.flightOperationsSection.fleet;
            return {
                stepsId: "ops-fleet-steps",
                fieldsId: "ops-fleet-ref",
                stepsHeading: m.stepsHeading,
                steps: m.steps,
                fieldsHeading: m.refHeading,
                fields: m.fields,
                statuses: m.statuses,
            };
        }
        case "conflicts": {
            const m = guide.safetySimulationSection.conflicts;
            return {
                stepsId: "safe-conflicts-steps",
                fieldsId: "safe-conflicts-statuses",
                stepsHeading: m.stepsHeading,
                steps: m.steps,
                fieldsHeading: m.statusesHeading,
                fields: [],
                statuses: m.statuses,
            };
        }
        case "emergency": {
            const m = guide.safetySimulationSection.emergency;
            return {
                stepsId: "safe-emergency-steps",
                fieldsId: "safe-emergency-statuses",
                stepsHeading: m.stepsHeading,
                steps: m.steps,
                fieldsHeading: m.statusesHeading,
                fields: [],
                statuses: m.statuses,
            };
        }
    }
}

interface ModuleDocViewProps {
    slug: StandardModuleSlug;
    locale: AppLocale;
}

export function ModuleDocView({ slug, locale }: ModuleDocViewProps) {
    const tTables = useTranslations("guide.commonTables");

    const data = getModuleData(slug, locale);
    const tableLabels = {
        fieldCol: tTables("fieldCol"),
        unitRuleCol: tTables("unitRuleCol"),
        purposeCol: tTables("purposeCol"),
        statusCol: tTables("statusCol"),
        meaningCol: tTables("meaningCol"),
        impactCol: tTables("impactCol"),
        stepResultLabel: tTables("stepResultLabel"),
    };

    return (
        <div>
            <GuideH2 anchorId={data.stepsId} title={data.stepsHeading} first />
            <GuideProcedureList steps={data.steps} resultLabel={tableLabels.stepResultLabel} />

            <GuideH2 anchorId={data.fieldsId} title={data.fieldsHeading} />
            {data.fields.length > 0 && (
                <GuideFieldTable fields={data.fields} labels={tableLabels} />
            )}
            {!data.statusesId && data.statuses.length > 0 && (
                <GuideStatusTable statuses={data.statuses} labels={tableLabels} />
            )}

            {data.statusesId && data.statusesHeading && data.statuses.length > 0 && (
                <>
                    <GuideH2 anchorId={data.statusesId} title={data.statusesHeading} />
                    <GuideStatusTable statuses={data.statuses} labels={tableLabels} />
                </>
            )}
        </div>
    );
}
