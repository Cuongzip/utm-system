"use client";

import React from "react";
import { cn } from "@/lib";
import { ChamferCard } from "./ChamferCard";
import { Pagination } from "./Pagination";
import {
    Table,
    TableBody,
    TableCell,
    TableHead,
    TableHeader,
    TableLoading,
    TableRow,
} from "./Table";

export interface DataTableColumn<T> {
    id: string;
    header: React.ReactNode;
    align?: "left" | "center" | "right";
    headerClassName?: string;
    cellClassName?: string;
    mono?: boolean;
    bold?: boolean;
    muted?: boolean;
    subtle?: boolean;
    darkText?: boolean;
    truncate?: boolean;
    stopPropagation?: boolean;
    tooltip?: (item: T) => string | undefined;
    render: (item: T) => React.ReactNode;
}

export interface DataTablePaginationProps {
    currentPage: number;
    totalPages: number;
    totalItems: number;
    pageSize?: number;
    itemLabel?: string;
    onPageChange: (page: number) => void;
}

export interface DataTableProps<T> {
    items: readonly T[];
    columns: readonly DataTableColumn<T>[];
    getRowKey: (item: T) => string;
    loading?: boolean;
    loadingMessage?: string;
    renderDesktopLoading?: (colSpan: number) => React.ReactNode;
    emptyState: React.ReactNode;
    mobileEmptyState?: React.ReactNode;
    renderMobileCard: (item: T) => React.ReactNode;
    mobileLayout?: "grid" | "divide";
    isRowSelected?: (item: T) => boolean;
    onRowClick?: (item: T) => void;
    rowClassName?: string;
    stickyHeader?: boolean;
    desktopWrapperClassName?: string;
    mobileWrapperClassName?: string;
    cardClassName?: string;
    cardInnerClassName?: string;
    pagination?: DataTablePaginationProps;
}

export function DataTable<T>({
    items,
    columns,
    getRowKey,
    loading = false,
    loadingMessage,
    renderDesktopLoading,
    emptyState,
    mobileEmptyState,
    renderMobileCard,
    mobileLayout = "grid",
    isRowSelected,
    onRowClick,
    rowClassName,
    stickyHeader = false,
    desktopWrapperClassName,
    mobileWrapperClassName,
    cardClassName,
    cardInnerClassName,
    pagination,
}: DataTableProps<T>) {
    const colSpan = columns.length;

    return (
        <ChamferCard
            size="lg"
            className={cn("w-full", cardClassName)}
            innerClassName={cardInnerClassName}
        >
            <div className={cn("hidden lg:block", desktopWrapperClassName)}>
                <Table fixed={false}>
                    <TableHeader className={stickyHeader ? "sticky top-0 z-10" : undefined}>
                        <TableRow>
                            {columns.map((col) => (
                                <TableHead
                                    key={col.id}
                                    align={col.align}
                                    className={col.headerClassName}
                                >
                                    {col.header}
                                </TableHead>
                            ))}
                        </TableRow>
                    </TableHeader>
                    <TableBody aria-busy={loading}>
                        {loading ? (
                            renderDesktopLoading ? (
                                renderDesktopLoading(colSpan)
                            ) : (
                                <TableLoading colSpan={colSpan} message={loadingMessage} />
                            )
                        ) : items.length === 0 ? (
                            <TableRow>
                                <TableCell colSpan={colSpan} className="py-10 text-center">
                                    {emptyState}
                                </TableCell>
                            </TableRow>
                        ) : (
                            items.map((item) => (
                                <TableRow
                                    key={getRowKey(item)}
                                    selected={isRowSelected?.(item)}
                                    className={rowClassName}
                                    onClick={onRowClick ? () => onRowClick(item) : undefined}
                                >
                                    {columns.map((col) => (
                                        <TableCell
                                            key={col.id}
                                            align={col.align}
                                            mono={col.mono}
                                            bold={col.bold}
                                            muted={col.muted}
                                            subtle={col.subtle}
                                            darkText={col.darkText}
                                            truncate={col.truncate}
                                            tooltip={col.tooltip?.(item)}
                                            className={col.cellClassName}
                                            onClick={
                                                col.stopPropagation
                                                    ? (e) => e.stopPropagation()
                                                    : undefined
                                            }
                                        >
                                            {col.render(item)}
                                        </TableCell>
                                    ))}
                                </TableRow>
                            ))
                        )}
                    </TableBody>
                </Table>
            </div>

            <div
                className={cn(
                    "lg:hidden",
                    mobileLayout === "divide" && "divide-y divide-[var(--color-border-subtle)]",
                    mobileWrapperClassName
                )}
            >
                {loading ? (
                    <div className="p-4 text-xs text-[var(--color-text-muted)]">
                        {loadingMessage ?? "..."}
                    </div>
                ) : items.length === 0 ? (
                    <div className="p-4">{mobileEmptyState ?? emptyState}</div>
                ) : mobileLayout === "grid" ? (
                    <div className="grid grid-cols-1 md:grid-cols-2 gap-px bg-[var(--color-border-subtle)]">
                        {items.map((item) => (
                            <React.Fragment key={getRowKey(item)}>
                                {renderMobileCard(item)}
                            </React.Fragment>
                        ))}
                    </div>
                ) : (
                    items.map((item) => (
                        <React.Fragment key={getRowKey(item)}>
                            {renderMobileCard(item)}
                        </React.Fragment>
                    ))
                )}
            </div>

            {pagination && (
                <Pagination
                    currentPage={pagination.currentPage}
                    totalPages={pagination.totalPages}
                    totalItems={pagination.totalItems}
                    pageSize={pagination.pageSize}
                    itemLabel={pagination.itemLabel}
                    onPageChange={pagination.onPageChange}
                />
            )}
        </ChamferCard>
    );
}
