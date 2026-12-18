"use client";

import { useTranslations } from "next-intl";
import { Home } from "lucide-react";
import { ChamferButton, ChamferCard } from "@/components/ui";

export default function NotFound() {
    const t = useTranslations("errorPages");

    return (
        <div className="min-h-screen w-full flex items-center justify-center bg-[var(--color-surface-base)] text-[var(--color-text-primary)] p-4 select-none font-sans">
            <div className="relative z-10 w-full max-w-md">
                <ChamferCard size="lg">
                    <div className="p-8 sm:p-10 flex flex-col items-center text-center">
                        <h1 className="text-xl sm:text-2xl font-bold tracking-tight text-[var(--color-text-primary)] mb-2">
                            {t("notFoundTitle")}
                        </h1>

                        <p className="text-xs sm:text-sm text-[var(--color-text-muted)] max-w-sm mb-8 leading-relaxed">
                            {t("notFoundDesc")}
                        </p>

                        <div className="flex flex-wrap items-center justify-center gap-3 w-full">
                            <ChamferButton href="/dashboard" size="sm" clip="sm" variant="dark">
                                <Home className="w-3.5 h-3.5" aria-hidden="true" />
                                <span>{t("returnDashboard")}</span>
                            </ChamferButton>
                        </div>
                    </div>
                </ChamferCard>
            </div>
        </div>
    );
}
