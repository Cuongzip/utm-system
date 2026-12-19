import type { enGuide } from "../en/guide";
import { viGuideCoreAndRoles } from "./guide/coreAndRoles";
import { viGuideRegistryAssets } from "./guide/registryAssets";
import { viGuideMapAndPlanning } from "./guide/mapAndPlanning";
import { viGuideSafetyAndHelp } from "./guide/safetyAndHelp";

export const viGuide: typeof enGuide = {
    guide: {
        ...viGuideCoreAndRoles,
        ...viGuideRegistryAssets,
        ...viGuideMapAndPlanning,
        safetySimulationSection: viGuideSafetyAndHelp.safetySimulationSection,
    },
    contextualHelp: viGuideSafetyAndHelp.contextualHelp,
};
