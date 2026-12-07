import { toValidDate } from "./toValidDate";

export function toLocalDateTimeInputValue(val?: string | Date | number | null): string {
    const d = toValidDate(val);
    if (!d) return "";
    const year = d.getFullYear();
    const month = String(d.getMonth() + 1).padStart(2, "0");
    const day = String(d.getDate()).padStart(2, "0");
    const hh = String(d.getHours()).padStart(2, "0");
    const mm = String(d.getMinutes()).padStart(2, "0");
    return `${year}-${month}-${day}T${hh}:${mm}`;
}
