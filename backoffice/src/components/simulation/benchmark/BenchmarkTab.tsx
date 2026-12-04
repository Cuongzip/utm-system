"use client";

import { useState } from "react";
import { useTranslations } from "next-intl";
import { BarChart3, Play } from "lucide-react";
import { LiveBenchmarkRunner } from "./LiveBenchmarkRunner";
import { ReferenceBenchmarkPanel } from "./ReferenceBenchmarkPanel";

type BenchmarkSubView = "live" | "reference";

const TAB_ID_LIVE = "benchmark-subtab-live";
const TAB_ID_REFERENCE = "benchmark-subtab-reference";
const PANEL_ID_LIVE = "benchmark-panel-live";
const PANEL_ID_REFERENCE = "benchmark-panel-reference";

export function BenchmarkTab() {
    const t = useTranslations("simulation.benchmark");
    const [subView, setSubView] = useState<BenchmarkSubView>("live");

    return (
        <div className="flex flex-col gap-5 w-full">
            <div
                role="tablist"
                aria-label={t("viewsAria")}
                className="inline-flex flex-wrap items-center gap-2 self-start rounded-md border border-[var(--color-border-default)] bg-white p-1"
            >
                <button
                    id={TAB_ID_LIVE}
                    type="button"
                    role="tab"
                    aria-selected={subView === "live"}
                    aria-controls={PANEL_ID_LIVE}
                    onClick={() => setSubView("live")}
                    className={`inline-flex items-center gap-1.5 h-8 px-3 rounded text-xs font-mono font-bold uppercase tracking-wider cursor-pointer transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-slate-400 focus-visible:ring-offset-1 ${
                        subView === "live"
                            ? "bg-slate-900 text-white"
                            : "text-slate-600 hover:text-slate-900 hover:bg-slate-50"
                    }`}
                >
                    <Play className="w-3.5 h-3.5" />
                    <span>{t("modeLive")}</span>
                </button>
                <button
                    id={TAB_ID_REFERENCE}
                    type="button"
                    role="tab"
                    aria-selected={subView === "reference"}
                    aria-controls={PANEL_ID_REFERENCE}
                    onClick={() => setSubView("reference")}
                    className={`inline-flex items-center gap-1.5 h-8 px-3 rounded text-xs font-mono font-bold uppercase tracking-wider cursor-pointer transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-slate-400 focus-visible:ring-offset-1 ${
                        subView === "reference"
                            ? "bg-slate-900 text-white"
                            : "text-slate-600 hover:text-slate-900 hover:bg-slate-50"
                    }`}
                >
                    <BarChart3 className="w-3.5 h-3.5" />
                    <span>{t("modeReference")}</span>
                </button>
            </div>

            <div
                id={subView === "live" ? PANEL_ID_LIVE : PANEL_ID_REFERENCE}
                role="tabpanel"
                aria-labelledby={subView === "live" ? TAB_ID_LIVE : TAB_ID_REFERENCE}
                className="w-full"
            >
                {subView === "live" ? <LiveBenchmarkRunner /> : <ReferenceBenchmarkPanel />}
            </div>
        </div>
    );
}
