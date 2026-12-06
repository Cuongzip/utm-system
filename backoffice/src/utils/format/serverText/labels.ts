import { viDomainLabels } from "@/i18n/messages/vi/domainLabels";

export function actionVi(raw: string): string {
    const key = raw.trim().toUpperCase();
    return (viDomainLabels.domainLabels.responseActions as Record<string, string>)[key] ?? raw;
}

export function flightEventVi(raw: string): string {
    const key = raw.trim().toUpperCase();
    return (
        (viDomainLabels.domainLabels.flightLifecycleEvents as Record<string, string>)[key] ??
        raw.replace(/_/g, " ")
    );
}
