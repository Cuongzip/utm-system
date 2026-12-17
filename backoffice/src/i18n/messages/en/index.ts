import { enCore } from "./core";
import { enPlanning } from "./planning";
import { enAssets } from "./assets";
import { enSimulation } from "./simulation";
import { enSafety } from "./safety";
import { enServerEvents } from "./serverEvents";
import { enErrors } from "./errors";
import { enEnums } from "./enums";
import { enDomainLabels } from "./domainLabels";
import { enGuide } from "./guide";

export const enMessages = {
    ...enCore,
    ...enPlanning,
    ...enAssets,
    ...enSimulation,
    ...enSafety,
    ...enServerEvents,
    ...enErrors,
    ...enEnums,
    ...enDomainLabels,
    ...enGuide,
};
