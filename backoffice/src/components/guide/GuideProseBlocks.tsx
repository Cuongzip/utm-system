import Link from "next/link";
import { ChevronLeft, ChevronRight } from "lucide-react";
import { ChamferButton } from "@/components/ui/ChamferButton";
import { StatusBadge } from "@/components/ui/StatusBadge";
import { cn } from "@/lib";
import { getGuideTopicHref, type GuideTopicSlug } from "./guideCatalog";

export interface GuideStepEntry {
    readonly title: string;
    readonly detail: string;
    readonly result: string;
}

export interface GuideFieldEntry {
    readonly field: string;
    readonly rule: string;
    readonly purpose: string;
}

export interface GuideStatusEntry {
    readonly status: string;
    readonly code: string;
    readonly meaning: string;
    readonly impact: string;
}

export interface GuideTableColumnLabels {
    readonly fieldCol: string;
    readonly unitRuleCol: string;
    readonly purposeCol: string;
    readonly statusCol: string;
    readonly meaningCol: string;
    readonly impactCol: string;
    readonly stepResultLabel: string;
}

export interface GuideProseListItem {
    readonly href: string;
    readonly label: string;
    readonly description: string;
}

export function isGuideStepList(val: unknown): val is GuideStepEntry[] {
    return (
        Array.isArray(val) &&
        val.every(
            (item) =>
                typeof item === "object" &&
                item !== null &&
                typeof (item as GuideStepEntry).title === "string" &&
                typeof (item as GuideStepEntry).detail === "string" &&
                typeof (item as GuideStepEntry).result === "string"
        )
    );
}

export function isGuideFieldList(val: unknown): val is GuideFieldEntry[] {
    return (
        Array.isArray(val) &&
        val.every(
            (item) =>
                typeof item === "object" &&
                item !== null &&
                typeof (item as GuideFieldEntry).field === "string" &&
                typeof (item as GuideFieldEntry).rule === "string" &&
                typeof (item as GuideFieldEntry).purpose === "string"
        )
    );
}

export function isGuideStatusList(val: unknown): val is GuideStatusEntry[] {
    return (
        Array.isArray(val) &&
        val.every(
            (item) =>
                typeof item === "object" &&
                item !== null &&
                typeof (item as GuideStatusEntry).status === "string" &&
                typeof (item as GuideStatusEntry).code === "string" &&
                typeof (item as GuideStatusEntry).meaning === "string" &&
                typeof (item as GuideStatusEntry).impact === "string"
        )
    );
}

interface GuideHeadingProps {
    anchorId: string;
    title: string;
    first?: boolean;
}

export function GuideH2({ anchorId, title, first = false }: GuideHeadingProps) {
    return (
        <h2
            id={anchorId}
            className={cn(
                "scroll-mt-20 text-[22px] sm:text-2xl font-sans font-bold tracking-tight text-[var(--color-text-primary)]",
                first ? "pt-6" : "mt-12"
            )}
        >
            {title}
        </h2>
    );
}

export function GuideH3({ anchorId, title }: GuideHeadingProps) {
    return (
        <h3
            id={anchorId}
            className="scroll-mt-20 mt-8 text-lg font-sans font-semibold text-[var(--color-text-primary)]"
        >
            {title}
        </h3>
    );
}

export function GuideProseList({ items }: { items: readonly GuideProseListItem[] }) {
    return (
        <ul className="mt-4 space-y-3 list-disc pl-5 text-base font-sans leading-7 text-[var(--color-text-secondary)]">
            {items.map((item) => (
                <li key={item.href}>
                    <Link
                        href={item.href}
                        className="font-semibold text-[var(--color-text-primary)] underline decoration-[var(--color-border-control)] underline-offset-4 hover:decoration-[var(--color-accent-active)] transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--color-accent)] rounded-[3px]"
                    >
                        {item.label}
                    </Link>
                    <span>: {item.description}</span>
                </li>
            ))}
        </ul>
    );
}

interface GuideProcedureListProps {
    steps: readonly GuideStepEntry[];
    resultLabel: string;
}

export function GuideProcedureList({ steps, resultLabel }: GuideProcedureListProps) {
    return (
        <ol className="mt-4 divide-y divide-[var(--color-border-subtle)]">
            {steps.map((step, index) => (
                <li key={`${step.title}-${index}`} className="py-5 flex items-start gap-4">
                    <span className="font-mono text-[13px] font-semibold tabular-nums text-[var(--color-text-muted)] shrink-0 mt-0.5">
                        {String(index + 1).padStart(2, "0")}.
                    </span>
                    <div className="space-y-1.5 min-w-0 flex-1">
                        <p className="text-base font-sans font-semibold text-[var(--color-text-primary)] leading-snug">
                            {step.title}
                        </p>
                        <p className="text-[15px] font-sans leading-7 text-[var(--color-text-secondary)]">
                            {step.detail}
                        </p>
                        <p className="text-sm font-sans text-[var(--color-text-muted)] leading-6">
                            <span className="font-semibold text-[var(--color-text-secondary)]">
                                {resultLabel}{" "}
                            </span>
                            <span>{step.result}</span>
                        </p>
                    </div>
                </li>
            ))}
        </ol>
    );
}

interface GuideFieldTableProps {
    fields: readonly GuideFieldEntry[];
    labels: Pick<GuideTableColumnLabels, "fieldCol" | "unitRuleCol" | "purposeCol">;
}

export function GuideFieldTable({ fields, labels }: GuideFieldTableProps) {
    return (
        <div className="mt-4 overflow-x-auto utm-scroll border-b border-[var(--color-border-default)]">
            <table className="w-full text-left border-collapse min-w-[580px]">
                <thead>
                    <tr className="border-y border-[var(--color-border-default)] bg-[var(--color-surface-base)]">
                        <th className="py-3 pr-4 pl-2 text-[13px] font-sans font-semibold text-[var(--color-text-primary)] w-[28%]">
                            {labels.fieldCol}
                        </th>
                        <th className="py-3 px-3 text-[13px] font-sans font-semibold text-[var(--color-text-primary)] w-[24%]">
                            {labels.unitRuleCol}
                        </th>
                        <th className="py-3 pl-3 pr-2 text-[13px] font-sans font-semibold text-[var(--color-text-primary)]">
                            {labels.purposeCol}
                        </th>
                    </tr>
                </thead>
                <tbody className="divide-y divide-[var(--color-border-subtle)]">
                    {fields.map((row) => (
                        <tr
                            key={row.field}
                            className="hover:bg-[var(--color-surface-card)]/40 transition-colors"
                        >
                            <td className="py-3.5 pr-4 pl-2 text-sm font-sans font-semibold text-[var(--color-text-primary)] align-top">
                                {row.field}
                            </td>
                            <td className="py-3.5 px-3 font-mono text-[13px] font-medium text-[var(--color-text-secondary)] align-top">
                                {row.rule}
                            </td>
                            <td className="py-3.5 pl-3 pr-2 text-sm font-sans leading-6 text-[var(--color-text-secondary)] align-top">
                                {row.purpose}
                            </td>
                        </tr>
                    ))}
                </tbody>
            </table>
        </div>
    );
}

interface GuideStatusTableProps {
    statuses: readonly GuideStatusEntry[];
    labels: Pick<GuideTableColumnLabels, "statusCol" | "meaningCol" | "impactCol">;
}

export function GuideStatusTable({ statuses, labels }: GuideStatusTableProps) {
    return (
        <div className="mt-6 overflow-x-auto utm-scroll border-b border-[var(--color-border-default)]">
            <table className="w-full text-left border-collapse min-w-[580px]">
                <thead>
                    <tr className="border-y border-[var(--color-border-default)] bg-[var(--color-surface-base)]">
                        <th className="py-3 pr-4 pl-2 text-[13px] font-sans font-semibold text-[var(--color-text-primary)] w-[24%]">
                            {labels.statusCol}
                        </th>
                        <th className="py-3 px-3 text-[13px] font-sans font-semibold text-[var(--color-text-primary)] w-[36%]">
                            {labels.meaningCol}
                        </th>
                        <th className="py-3 pl-3 pr-2 text-[13px] font-sans font-semibold text-[var(--color-text-primary)]">
                            {labels.impactCol}
                        </th>
                    </tr>
                </thead>
                <tbody className="divide-y divide-[var(--color-border-subtle)]">
                    {statuses.map((item) => (
                        <tr
                            key={`${item.status}-${item.code}`}
                            className="hover:bg-[var(--color-surface-card)]/40 transition-colors"
                        >
                            <td className="py-3.5 pr-4 pl-2 align-top">
                                <StatusBadge status={item.status} className="text-xs" />
                            </td>
                            <td className="py-3.5 px-3 text-sm font-sans leading-6 text-[var(--color-text-primary)] align-top">
                                {item.meaning}
                            </td>
                            <td className="py-3.5 pl-3 pr-2 text-sm font-sans leading-6 text-[var(--color-text-secondary)] align-top">
                                {item.impact}
                            </td>
                        </tr>
                    ))}
                </tbody>
            </table>
        </div>
    );
}

interface GuidePrevNextNavProps {
    ariaLabel: string;
    prevLabel: string;
    nextLabel: string;
    prevTopic: { slug: GuideTopicSlug; title: string } | null;
    nextTopic: { slug: GuideTopicSlug; title: string } | null;
}

export function GuidePrevNextNav({
    ariaLabel,
    prevLabel,
    nextLabel,
    prevTopic,
    nextTopic,
}: GuidePrevNextNavProps) {
    return (
        <nav
            aria-label={ariaLabel}
            className="mt-12 pt-6 border-t border-[var(--color-border-default)] flex flex-col sm:flex-row items-stretch sm:items-center justify-between gap-3"
        >
            <div>
                {prevTopic && (
                    <ChamferButton
                        href={getGuideTopicHref(prevTopic.slug)}
                        variant="outline"
                        size="sm"
                        className="w-full sm:w-auto"
                    >
                        <ChevronLeft className="w-4 h-4 shrink-0" aria-hidden="true" />
                        <span>
                            {prevLabel}: {prevTopic.title}
                        </span>
                    </ChamferButton>
                )}
            </div>
            <div>
                {nextTopic && (
                    <ChamferButton
                        href={getGuideTopicHref(nextTopic.slug)}
                        variant="dark"
                        size="sm"
                        className="w-full sm:w-auto"
                    >
                        <span>
                            {nextLabel}: {nextTopic.title}
                        </span>
                        <ChevronRight className="w-4 h-4 shrink-0" aria-hidden="true" />
                    </ChamferButton>
                )}
            </div>
        </nav>
    );
}
