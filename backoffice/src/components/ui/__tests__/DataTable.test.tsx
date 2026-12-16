import { describe, expect, it, vi } from "vitest";
import { fireEvent, render, screen } from "@testing-library/react";
import { NextIntlClientProvider } from "next-intl";
import { DataTable, type DataTableColumn } from "../DataTable";

const TEST_MESSAGES = {
    common: {
        items: "items",
        loading: "Loading...",
        showingRange: "Showing {start}-{end} of {total} {label}",
        previousPage: "Previous page",
        prev: "Prev",
        pageNumber: "Page {page}",
        nextPage: "Next page",
        next: "Next",
    },
};

interface SampleRow {
    id: string;
    code: string;
    name: string;
}

const SAMPLE_ITEMS: SampleRow[] = [
    { id: "1", code: "HAN-01", name: "Hanoi North Vertiport" },
    { id: "2", code: "SGN-02", name: "Saigon South Vertiport" },
];

function renderWithIntl(ui: React.ReactNode) {
    return render(
        <NextIntlClientProvider locale="en" messages={TEST_MESSAGES}>
            {ui}
        </NextIntlClientProvider>
    );
}

describe("DataTable", () => {
    const columns: DataTableColumn<SampleRow>[] = [
        { id: "code", header: "Code", mono: true, render: (row) => row.code },
        { id: "name", header: "Name", render: (row) => row.name },
        {
            id: "action",
            header: "Action",
            stopPropagation: true,
            render: (row) => <button type="button">Inspect {row.code}</button>,
        },
    ];

    it("renders desktop columns, rows, and invokes onRowClick while respecting stopPropagation cells", () => {
        const onRowClick = vi.fn();
        renderWithIntl(
            <DataTable
                items={SAMPLE_ITEMS}
                columns={columns}
                getRowKey={(r) => r.id}
                onRowClick={onRowClick}
                emptyState={<div>No records</div>}
                renderMobileCard={(r) => <div data-testid={`mobile-${r.id}`}>{r.code}</div>}
            />
        );

        expect(screen.getByText("Hanoi North Vertiport")).toBeInTheDocument();
        expect(screen.getByText("Saigon South Vertiport")).toBeInTheDocument();

        fireEvent.click(screen.getByText("Hanoi North Vertiport"));
        expect(onRowClick).toHaveBeenCalledTimes(1);
        expect(onRowClick).toHaveBeenCalledWith(SAMPLE_ITEMS[0]);

        fireEvent.click(screen.getByRole("button", { name: "Inspect HAN-01" }));
        expect(onRowClick).toHaveBeenCalledTimes(1);
    });

    it("renders emptyState when items array is empty", () => {
        renderWithIntl(
            <DataTable
                items={[]}
                columns={columns}
                getRowKey={(r) => r.id}
                emptyState={<div>No hubs found</div>}
                mobileEmptyState={<div>No mobile hubs</div>}
                renderMobileCard={(r) => <div>{r.code}</div>}
            />
        );

        expect(screen.getByText("No hubs found")).toBeInTheDocument();
        expect(screen.getByText("No mobile hubs")).toBeInTheDocument();
    });

    it("renders custom loading state when loading is true", () => {
        renderWithIntl(
            <DataTable
                items={[]}
                columns={columns}
                getRowKey={(r) => r.id}
                loading
                loadingMessage="Fetching fleet..."
                renderDesktopLoading={(colSpan) => (
                    <tr>
                        <td colSpan={colSpan}>Custom skeleton rows</td>
                    </tr>
                )}
                emptyState={<div>Empty</div>}
                renderMobileCard={(r) => <div>{r.code}</div>}
            />
        );

        expect(screen.getByText("Custom skeleton rows")).toBeInTheDocument();
        expect(screen.getByText("Fetching fleet...")).toBeInTheDocument();
    });

    it("renders pagination controls and fires onPageChange when navigating pages", () => {
        const onPageChange = vi.fn();
        renderWithIntl(
            <DataTable
                items={SAMPLE_ITEMS}
                columns={columns}
                getRowKey={(r) => r.id}
                emptyState={<div>Empty</div>}
                renderMobileCard={(r) => <div>{r.code}</div>}
                pagination={{
                    currentPage: 1,
                    totalPages: 3,
                    totalItems: 25,
                    pageSize: 10,
                    itemLabel: "hubs",
                    onPageChange,
                }}
            />
        );

        fireEvent.click(screen.getByRole("button", { name: "Page 2" }));
        expect(onPageChange).toHaveBeenCalledWith(2);
    });
});
