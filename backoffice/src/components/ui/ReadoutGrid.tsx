import type { ReactNode } from "react";
import { cn } from "@/lib";

export interface ReadoutGridItem {
    key?: string;
    label: ReactNode;
    value: ReactNode;
    mono?: boolean;
    fullWidth?: boolean;
    valueClassName?: string;
}

interface ReadoutGridProps {
    items: readonly ReadoutGridItem[];
    borderTop?: boolean;
    className?: string;
}

type ReadoutRow =
    | { type: "full"; key: string; item: ReadoutGridItem }
    | { type: "pair"; key: string; left: ReadoutGridItem; right: ReadoutGridItem | null };

function buildReadoutRows(items: readonly ReadoutGridItem[]): ReadoutRow[] {
    const rows: ReadoutRow[] = [];
    let pendingLeft: ReadoutGridItem | null = null;
    let pendingIdx = 0;

    items.forEach((item, idx) => {
        if (item.fullWidth) {
            if (pendingLeft) {
                rows.push({
                    type: "pair",
                    key: pendingLeft.key ?? `pair-${pendingIdx}`,
                    left: pendingLeft,
                    right: null,
                });
                pendingLeft = null;
            }
            rows.push({
                type: "full",
                key: item.key ?? `full-${idx}`,
                item,
            });
            return;
        }

        if (!pendingLeft) {
            pendingLeft = item;
            pendingIdx = idx;
        } else {
            rows.push({
                type: "pair",
                key: `${pendingLeft.key ?? pendingIdx}-${item.key ?? idx}`,
                left: pendingLeft,
                right: item,
            });
            pendingLeft = null;
        }
    });

    if (pendingLeft) {
        const trailing: ReadoutGridItem = pendingLeft;
        rows.push({
            type: "pair",
            key: trailing.key ?? `pair-${pendingIdx}`,
            left: trailing,
            right: null,
        });
    }

    return rows;
}

export function ReadoutGrid({ items, borderTop = true, className }: ReadoutGridProps) {
    if (items.length === 0) return null;

    const rows = buildReadoutRows(items);

    return (
        <dl
            className={cn(
                borderTop && "border-t border-[var(--color-border-subtle)]",
                "divide-y divide-[var(--color-border-subtle)] text-xs font-sans",
                className
            )}
        >
            {rows.map((row, idx) => {
                const isLast = idx === rows.length - 1;
                const rowSpacingClass = isLast ? "pt-3.5" : "py-3.5";

                if (row.type === "full") {
                    const { item } = row;
                    return (
                        <div key={row.key} className={cn(rowSpacingClass, "min-w-0")}>
                            <dt className="text-[var(--color-text-muted)]">{item.label}</dt>
                            <dd
                                className={cn(
                                    "mt-1 text-[var(--color-text-primary)] break-words leading-relaxed",
                                    item.mono
                                        ? "font-mono font-semibold tabular-nums"
                                        : "font-sans font-medium",
                                    item.valueClassName
                                )}
                            >
                                {item.value}
                            </dd>
                        </div>
                    );
                }

                const { left, right } = row;
                return (
                    <div
                        key={row.key}
                        className={cn(
                            "grid grid-cols-1 sm:grid-cols-2",
                            right &&
                                "divide-y sm:divide-y-0 sm:divide-x divide-[var(--color-border-subtle)]",
                            rowSpacingClass
                        )}
                    >
                        <div className={cn("min-w-0", right ? "pb-3 sm:pb-0 sm:pr-4" : "sm:pr-4")}>
                            <dt className="text-[var(--color-text-muted)]">{left.label}</dt>
                            <dd
                                className={cn(
                                    "mt-1 text-[var(--color-text-primary)] break-words",
                                    left.mono
                                        ? "font-mono font-semibold tabular-nums"
                                        : "font-sans font-semibold",
                                    left.valueClassName
                                )}
                            >
                                {left.value}
                            </dd>
                        </div>
                        {right && (
                            <div className="pt-3 sm:pt-0 sm:pl-4 min-w-0">
                                <dt className="text-[var(--color-text-muted)]">{right.label}</dt>
                                <dd
                                    className={cn(
                                        "mt-1 text-[var(--color-text-primary)] break-words",
                                        right.mono
                                            ? "font-mono font-semibold tabular-nums"
                                            : "font-sans font-semibold",
                                        right.valueClassName
                                    )}
                                >
                                    {right.value}
                                </dd>
                            </div>
                        )}
                    </div>
                );
            })}
        </dl>
    );
}
