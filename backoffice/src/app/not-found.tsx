"use client";

import { useTranslations } from "next-intl";
import Link from "next/link";
import { Home, Compass } from "lucide-react";
import { ChamferCard } from "@/components/ui";

export default function NotFound() {
    const t = useTranslations("errorPages");

    return (
        <div className="min-h-screen w-full flex items-center justify-center bg-[var(--color-surface-base)] text-[var(--color-text-primary)] p-4 select-none font-sans">
            <div className="relative z-10 w-full max-w-md">
                <ChamferCard size="lg" className="shadow-xs">
                    <div className="p-8 sm:p-10 flex flex-col items-center text-center">
                        <div className="w-14 h-14 chamfer-border-sm [--chamfer-border:#e2e8f0] [--chamfer-bg:#f1f5f9] flex items-center justify-center text-slate-500 mb-5">
                            <Compass className="w-7 h-7 stroke-[1.75]" />
                        </div>

                        <span className="px-2.5 py-0.5 text-[11px] font-mono font-semibold text-slate-500 bg-slate-100 border border-slate-200 rounded mb-3 tracking-wider">
                            ERROR 404
                        </span>

                        <h1 className="text-xl sm:text-2xl font-bold tracking-tight text-slate-900 mb-2">
                            {t("notFoundTitle")}
                        </h1>

                        <p className="text-xs sm:text-sm text-slate-500 max-w-sm mb-8 leading-relaxed">
                            {t("notFoundDesc")}
                        </p>

                        <div className="flex flex-wrap items-center justify-center gap-3 w-full">
                            <Link
                                href="/dashboard"
                                className="inline-flex items-center justify-center gap-1.5 h-8 px-4 text-xs font-bold chamfer-sm bg-[var(--color-border-dark)] text-white hover:bg-[#1e293b] transition-colors"
                            >
                                <Home className="w-3.5 h-3.5" />
                                <span>{t("returnDashboard")}</span>
                            </Link>
                        </div>
                    </div>
                </ChamferCard>
            </div>
        </div>
    );
}
