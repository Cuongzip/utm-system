import type { AppLocale } from "@/i18n";
import type { HubFormPayload } from "@/types";

export interface ParsedGeometryViolation {
    id: string;
    field?: keyof HubFormPayload;
    label: string;
    metric: string;
    fieldHint?: string;
}

function fmtNum(raw: string): string {
    const n = Number(raw);
    if (!Number.isFinite(n)) return raw;
    return Number.isInteger(n) ? `${n}` : n.toFixed(2).replace(/\.?0+$/, "");
}

export function parseHubGeometryViolations(
    violations: readonly string[] | null | undefined,
    locale: AppLocale
): ParsedGeometryViolation[] {
    if (!violations || violations.length === 0) return [];
    const vi = locale === "vi";

    return violations.map((raw, idx) => {
        const text = raw.trim();
        let match: RegExpMatchArray | null;

        match = text.match(/^TLOF diameter ([\d.]+) m is below minimum ([\d.]+) m$/i);
        if (match) {
            const [, actual, min] = match;
            return {
                id: `tlof-${idx}`,
                field: "tlofDiameterM",
                label: "TLOF",
                metric: `${fmtNum(actual)} < ${fmtNum(min)} m`,
                fieldHint: vi ? `Tối thiểu ${fmtNum(min)} m` : `Min ${fmtNum(min)} m`,
            };
        }

        if (/^TLOF diameter is required/i.test(text)) {
            return {
                id: `tlof-req-${idx}`,
                field: "tlofDiameterM",
                label: "TLOF",
                metric: vi ? "Thiếu giá trị" : "Required",
                fieldHint: vi ? "Bắt buộc khi có D/RD" : "Required when D/RD is set",
            };
        }

        match = text.match(/^FATO diameter ([\d.]+) m is below minimum ([\d.]+) m$/i);
        if (match) {
            const [, actual, min] = match;
            return {
                id: `fato-${idx}`,
                field: "fatoDiameterM",
                label: "FATO",
                metric: `${fmtNum(actual)} < ${fmtNum(min)} m`,
                fieldHint: vi ? `Tối thiểu ${fmtNum(min)} m` : `Min ${fmtNum(min)} m`,
            };
        }

        if (/^FATO diameter is required/i.test(text)) {
            return {
                id: `fato-req-${idx}`,
                field: "fatoDiameterM",
                label: "FATO",
                metric: vi ? "Thiếu giá trị" : "Required",
                fieldHint: vi ? "Bắt buộc khi có D/RD" : "Required when D/RD is set",
            };
        }

        match = text.match(
            /^FATO-to-TLOF clearance ([\d.]+) m is below minimum 0\.68\*D \(([\d.]+) m\)$/i
        );
        if (match) {
            const [, actual, min] = match;
            return {
                id: `fato-tlof-${idx}`,
                field: "fatoDiameterM",
                label: vi ? "Khe FATO–TLOF" : "FATO–TLOF gap",
                metric: `${fmtNum(actual)} < ${fmtNum(min)} m`,
                fieldHint: vi
                    ? `Chênh lệch FATO–TLOF tối thiểu ${fmtNum(min)} m`
                    : `FATO–TLOF gap min ${fmtNum(min)} m`,
            };
        }

        match = text.match(/^Safety area width ([\d.]+) m is below minimum ([\d.]+) m$/i);
        if (match) {
            const [, actual, min] = match;
            return {
                id: `sa-${idx}`,
                field: "safetyAreaWidthM",
                label: vi ? "Vùng an toàn (SA)" : "Safety area (SA)",
                metric: `${fmtNum(actual)} < ${fmtNum(min)} m`,
                fieldHint: vi ? `Tối thiểu ${fmtNum(min)} m` : `Min ${fmtNum(min)} m`,
            };
        }

        if (/^Safety area width is required/i.test(text)) {
            return {
                id: `sa-req-${idx}`,
                field: "safetyAreaWidthM",
                label: vi ? "Vùng an toàn (SA)" : "Safety area (SA)",
                metric: vi ? "Thiếu giá trị" : "Required",
                fieldHint: vi ? "Bắt buộc khi có D/RD" : "Required when D/RD is set",
            };
        }

        match = text.match(
            /^Downwash caution area radius ([\d.]+) m must exceed FATO\/2 \+ SA \(([\d.]+) m\)$/i
        );
        if (match) {
            const [, actual, min] = match;
            return {
                id: `dca-${idx}`,
                field: "dcaRadiusM",
                label: vi ? "Vùng gió quẩn (DCA)" : "Downwash (DCA)",
                metric: `${fmtNum(actual)} ≤ ${fmtNum(min)} m`,
                fieldHint: vi ? `Phải > ${fmtNum(min)} m` : `Must exceed ${fmtNum(min)} m`,
            };
        }

        match = text.match(/^Surface slope ([\d.]+)% exceeds maximum ([\d.]+)%$/i);
        if (match) {
            const [, actual, max] = match;
            return {
                id: `slope-${idx}`,
                field: "surfaceSlopePct",
                label: vi ? "Độ dốc bề mặt" : "Surface slope",
                metric: `${fmtNum(actual)}% > ${fmtNum(max)}%`,
                fieldHint: vi ? `Tối đa ${fmtNum(max)}%` : `Max ${fmtNum(max)}%`,
            };
        }

        if (/^Wind cone indicator is required/i.test(text)) {
            return {
                id: `windcone-${idx}`,
                field: "windConeInstalled",
                label: vi ? "Ống chỉ gió" : "Wind cone",
                metric: vi ? "Chưa lắp đặt" : "Missing",
                fieldHint: vi ? "Bắt buộc lắp đặt" : "Required for operations",
            };
        }

        if (/^Active EMI hazard reported/i.test(text)) {
            return {
                id: `emi-${idx}`,
                field: "emiHazardPresent",
                label: vi ? "Nhiễu EMI" : "EMI hazard",
                metric: vi ? "Đang có nhiễu" : "Active",
                fieldHint: vi ? "Khu vực đang có nhiễu EMI" : "Active EMI hazard at site",
            };
        }

        match = text.match(
            /^Approach and departure bearings separation ([\d.]+) deg is below minimum ([\d.]+) deg$/i
        );
        if (match) {
            const [, actual, min] = match;
            return {
                id: `bearing-${idx}`,
                field: "approachBearingDeg",
                label: vi ? "Góc tiếp cận/cất cánh" : "Bearing separation",
                metric: `${fmtNum(actual)}° < ${fmtNum(min)}°`,
                fieldHint: vi
                    ? `Góc tách tối thiểu ${fmtNum(min)}°`
                    : `Min separation ${fmtNum(min)}°`,
            };
        }

        return {
            id: `raw-${idx}`,
            label: vi ? "Tiêu chí khác" : "Criteria",
            metric: text,
        };
    });
}
