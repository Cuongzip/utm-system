import { MESSAGES } from "@/i18n";

export function actionVi(raw: string): string {
    const key = raw.trim().toUpperCase();
    return (MESSAGES.vi.domainLabels.responseActions as Record<string, string>)[key] ?? raw;
}

export function flightEventVi(raw: string): string {
    const key = raw.trim().toUpperCase();
    return (
        (MESSAGES.vi.domainLabels.flightLifecycleEvents as Record<string, string>)[key] ??
        raw.replace(/_/g, " ")
    );
}
