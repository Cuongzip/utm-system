import type { enMessages } from "../en";
import { viCore } from "./core";
import { viPlanning } from "./planning";
import { viAssets } from "./assets";
import { viSimulation } from "./simulation";
import { viSafety } from "./safety";
import { viServerEvents } from "./serverEvents";
import { viErrors } from "./errors";
import { viEnums } from "./enums";
import { viDomainLabels } from "./domainLabels";

export const viMessages: typeof enMessages = {
    ...viCore,
    ...viPlanning,
    ...viAssets,
    ...viSimulation,
    ...viSafety,
    ...viServerEvents,
    ...viErrors,
    ...viEnums,
    ...viDomainLabels,
};
