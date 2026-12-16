import Image from "next/image";
import { useTranslations } from "next-intl";
import { Download, Maximize2 } from "lucide-react";
import { ChamferCard, Modal } from "@/components/ui";
import { REFERENCE_FIGURES, type ReferenceFigureMeta } from "@/data/benchmarkReference";
import type { AppLocale } from "@/i18n";

const FOCUS_RING_CLASS =
    "focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-slate-400 focus-visible:ring-offset-1";

interface ReferenceFiguresGalleryProps {
    activeFigLang: AppLocale;
    zoomedFigure: ReferenceFigureMeta | null;
    onChangeFigLang: (lang: AppLocale) => void;
    onZoomFigure: (fig: ReferenceFigureMeta | null) => void;
}

export function ReferenceFiguresGallery({
    activeFigLang,
    zoomedFigure,
    onChangeFigLang,
    onZoomFigure,
}: ReferenceFiguresGalleryProps) {
    const t = useTranslations("simulation.benchmark");

    return (
        <>
            <ChamferCard size="lg" className="w-full">
                <div className="p-5 flex flex-col gap-4">
                    <div className="flex flex-wrap items-center justify-between gap-2 border-b border-slate-100 pb-3">
                        <h2 className="text-xs font-mono font-bold uppercase tracking-wider text-slate-900">
                            {t("figuresHeading")}
                        </h2>
                        <div className="flex items-center gap-1.5">
                            {(["vi", "en"] as const).map((lang) => {
                                const active = activeFigLang === lang;
                                return (
                                    <button
                                        key={lang}
                                        type="button"
                                        aria-pressed={active}
                                        onClick={() => onChangeFigLang(lang)}
                                        className={`h-7 px-2.5 rounded border text-xs font-mono font-semibold cursor-pointer transition-colors ${FOCUS_RING_CLASS} ${
                                            active
                                                ? "bg-[var(--color-accent)] text-white border-[var(--color-accent)]"
                                                : "bg-white text-[var(--color-text-secondary)] border-[var(--color-border-control)] hover:border-[var(--color-accent-hover)]"
                                        }`}
                                    >
                                        {lang === "vi" ? t("figLangVi") : t("figLangEn")}
                                    </button>
                                );
                            })}
                        </div>
                    </div>

                    <div className="grid grid-cols-1 md:grid-cols-2 xl:grid-cols-3 gap-4">
                        {REFERENCE_FIGURES.map((fig) => {
                            const src = `/benchmarks/${activeFigLang}/${fig.filename}`;
                            const title = t(`figures.${fig.id}.title`);
                            const caption = t(`figures.${fig.id}.caption`);
                            return (
                                <div
                                    key={fig.id}
                                    className="rounded-md border border-slate-200 bg-white overflow-hidden flex flex-col"
                                >
                                    <button
                                        type="button"
                                        onClick={() => onZoomFigure(fig)}
                                        className="relative group bg-white border-b border-slate-100 cursor-pointer overflow-hidden text-left"
                                        aria-label={t("zoomFigure")}
                                    >
                                        <Image
                                            src={src}
                                            alt={title}
                                            width={1600}
                                            height={720}
                                            unoptimized
                                            className="w-full h-44 object-contain bg-white p-1.5"
                                        />
                                        <span className="absolute top-2 right-2 w-7 h-7 rounded bg-[var(--color-tactical-bg)]/85 text-white inline-flex items-center justify-center opacity-0 group-hover:opacity-100 transition-opacity">
                                            <Maximize2 className="w-3.5 h-3.5" />
                                        </span>
                                    </button>

                                    <div className="p-3 flex flex-col gap-1.5 flex-1 justify-between">
                                        <div>
                                            <h3 className="text-xs font-mono font-bold text-slate-900">
                                                {title}
                                            </h3>
                                            <p className="text-[11px] text-slate-500 mt-0.5 leading-snug">
                                                {caption}
                                            </p>
                                        </div>
                                        <div className="flex items-center justify-end gap-2 pt-1">
                                            <a
                                                href={src}
                                                download={fig.filename}
                                                className="inline-flex items-center gap-1.5 h-7 px-2.5 rounded border border-slate-200 hover:border-slate-400 bg-white hover:bg-slate-50 text-xs font-mono font-semibold text-slate-700 transition-colors"
                                            >
                                                <Download className="w-3 h-3" />
                                                <span>{t("downloadPng")}</span>
                                            </a>
                                        </div>
                                    </div>
                                </div>
                            );
                        })}
                    </div>
                </div>
            </ChamferCard>

            <Modal
                isOpen={Boolean(zoomedFigure)}
                onClose={() => onZoomFigure(null)}
                title={zoomedFigure ? t(`figures.${zoomedFigure.id}.title`) : ""}
                maxWidth="1040px"
            >
                {zoomedFigure && (
                    <div className="flex flex-col gap-3">
                        <Image
                            src={`/benchmarks/${activeFigLang}/${zoomedFigure.filename}`}
                            alt={t(`figures.${zoomedFigure.id}.title`)}
                            width={1800}
                            height={840}
                            unoptimized
                            className="w-full h-auto object-contain bg-white rounded border border-slate-200 p-2"
                        />
                        <p className="text-xs text-slate-600">
                            {t(`figures.${zoomedFigure.id}.caption`)}
                        </p>
                    </div>
                )}
            </Modal>
        </>
    );
}
