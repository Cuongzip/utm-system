import { useTranslations } from "next-intl";
import { MAP_CONTROL_KEYS } from "../guideData";
import { GuideFieldTable, GuideH2, isGuideFieldList } from "../GuideProseBlocks";

export function MapControlsView() {
    const t = useTranslations("guide.tacticalMapSection");
    const tTables = useTranslations("guide.commonTables");

    const colorLegendRaw = t.raw("colorLegend");

    return (
        <div>
            <GuideH2 anchorId="map-gestures" title={t("gesturesSubheading")} first />
            <div className="mt-4 overflow-x-auto utm-scroll border-b border-[var(--color-border-default)]">
                <table className="w-full text-left border-collapse min-w-[540px]">
                    <thead>
                        <tr className="border-y border-[var(--color-border-default)] bg-[var(--color-surface-base)]">
                            <th className="py-3 pr-4 pl-2 text-[13px] font-sans font-semibold text-[var(--color-text-primary)]">
                                {t("colAction")}
                            </th>
                            <th className="py-3 px-3 text-[13px] font-sans font-semibold text-[var(--color-text-primary)]">
                                {t("colMode2d")}
                            </th>
                            <th className="py-3 pl-3 pr-2 text-[13px] font-sans font-semibold text-[var(--color-text-primary)]">
                                {t("colMode3d")}
                            </th>
                        </tr>
                    </thead>
                    <tbody className="divide-y divide-[var(--color-border-subtle)]">
                        {MAP_CONTROL_KEYS.map((key) => (
                            <tr
                                key={key}
                                className="hover:bg-[var(--color-surface-card)]/40 transition-colors"
                            >
                                <td className="py-3.5 pr-4 pl-2 align-top">
                                    <span className="inline-block px-2 py-0.5 rounded-[3px] border border-[var(--color-border-default)] bg-[var(--color-surface-base)] font-mono text-[13px] font-semibold text-[var(--color-text-primary)] whitespace-nowrap">
                                        {t(`controls.${key}.gesture`)}
                                    </span>
                                </td>
                                <td className="py-3.5 px-3 text-sm font-sans leading-6 text-[var(--color-text-secondary)] align-top">
                                    {t(`controls.${key}.mode2d`)}
                                </td>
                                <td className="py-3.5 pl-3 pr-2 text-sm font-sans leading-6 text-[var(--color-text-secondary)] align-top">
                                    {t(`controls.${key}.mode3d`)}
                                </td>
                            </tr>
                        ))}
                    </tbody>
                </table>
            </div>

            <GuideH2 anchorId="map-colors" title={t("colorsSubheading")} />
            <GuideFieldTable
                fields={isGuideFieldList(colorLegendRaw) ? colorLegendRaw : []}
                labels={{
                    fieldCol: tTables("fieldCol"),
                    unitRuleCol: tTables("unitRuleCol"),
                    purposeCol: tTables("purposeCol"),
                }}
            />
        </div>
    );
}
