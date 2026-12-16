import { useState } from "react";
import { useTranslations } from "next-intl";
import { BarChart3 } from "lucide-react";
import { TacticalCallout } from "@/components/ui";
import type { ReferenceFigureMeta } from "@/data/benchmarkReference";
import { useAppLocale, type AppLocale } from "@/i18n";
import { ReferenceAblationSection, type DensityFilter } from "./ReferenceAblationSection";
import { ReferenceFiguresGallery } from "./ReferenceFiguresGallery";

export function ReferenceBenchmarkPanel() {
    const locale = useAppLocale();
    const t = useTranslations("simulation.benchmark");

    const [densityFilter, setDensityFilter] = useState<DensityFilter>("all");
    const [figLangOverride, setFigLangOverride] = useState<AppLocale | null>(null);
    const [zoomedFigure, setZoomedFigure] = useState<ReferenceFigureMeta | null>(null);

    const activeFigLang: AppLocale = figLangOverride ?? locale;

    return (
        <div className="flex flex-col gap-5 w-full">
            <TacticalCallout
                tone="info"
                icon={BarChart3}
                title={t("refIntroTitle")}
                description={t("refIntroDesc")}
            />

            <ReferenceAblationSection
                densityFilter={densityFilter}
                onDensityChange={setDensityFilter}
            />

            <ReferenceFiguresGallery
                activeFigLang={activeFigLang}
                zoomedFigure={zoomedFigure}
                onChangeFigLang={setFigLangOverride}
                onZoomFigure={setZoomedFigure}
            />
        </div>
    );
}
