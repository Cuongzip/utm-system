import { enGuideCoreAndRoles } from "./guide/coreAndRoles";
import { enGuideRegistryAssets } from "./guide/registryAssets";
import { enGuideMapAndPlanning } from "./guide/mapAndPlanning";
import { enGuideSafetyAndHelp } from "./guide/safetyAndHelp";

export const enGuide = {
    guide: {
        ...enGuideCoreAndRoles,
        ...enGuideRegistryAssets,
        ...enGuideMapAndPlanning,
        safetySimulationSection: enGuideSafetyAndHelp.safetySimulationSection,
    },
    contextualHelp: enGuideSafetyAndHelp.contextualHelp,
};
