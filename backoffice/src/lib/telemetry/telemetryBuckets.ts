import type { TelemetryRecord } from "@/types";

export interface SortedTelemetryBucket {
    records: TelemetryRecord[];
    timestamps: number[];
    keys: string[];
}

export const EMPTY_BUCKET: SortedTelemetryBucket = {
    records: [],
    timestamps: [],
    keys: [],
};

export function getRecordTimestampMs(rec: TelemetryRecord): number {
    if (!rec.timestamp) return 0;
    const parsed = Date.parse(rec.timestamp);
    return Number.isNaN(parsed) ? 0 : parsed;
}

export function getRecordDedupKey(rec: TelemetryRecord): string {
    if (rec.id) return `id:${rec.id}`;
    return `ts:${rec.timestamp ?? ""}_${rec.latitude ?? ""}_${rec.longitude ?? ""}_${rec.altitude ?? ""}`;
}

export function findInsertIndex(timestamps: readonly number[], ts: number): number {
    let lo = 0;
    let hi = timestamps.length;
    while (lo < hi) {
        const mid = (lo + hi) >>> 1;
        if (timestamps[mid] <= ts) {
            lo = mid + 1;
        } else {
            hi = mid;
        }
    }
    return lo;
}

export function buildHistoryBucket(
    raw: readonly TelemetryRecord[] | undefined
): SortedTelemetryBucket {
    if (!raw || raw.length === 0) return EMPTY_BUCKET;
    const entries: Array<{ key: string; ts: number; record: TelemetryRecord }> = [];
    const seen = new Set<string>();
    for (const item of raw) {
        if (!item || item.latitude == null || item.longitude == null) continue;
        const key = getRecordDedupKey(item);
        if (seen.has(key)) continue;
        seen.add(key);
        entries.push({ key, ts: getRecordTimestampMs(item), record: item });
    }
    entries.sort((a, b) => a.ts - b.ts);
    return {
        records: entries.map((e) => e.record),
        timestamps: entries.map((e) => e.ts),
        keys: entries.map((e) => e.key),
    };
}

export function appendToSortedBucket(
    prev: SortedTelemetryBucket,
    incoming: readonly Array<{ key: string; ts: number; record: TelemetryRecord }>[number][],
    seen: Set<string>,
    maxFrames: number
): SortedTelemetryBucket {
    const nextRecords = prev.records.slice();
    const nextTimestamps = prev.timestamps.slice();
    const nextKeys = prev.keys.slice();

    for (const item of incoming) {
        const len = nextTimestamps.length;
        if (len === 0 || item.ts >= nextTimestamps[len - 1]) {
            nextRecords.push(item.record);
            nextTimestamps.push(item.ts);
            nextKeys.push(item.key);
        } else {
            const idx = findInsertIndex(nextTimestamps, item.ts);
            nextRecords.splice(idx, 0, item.record);
            nextTimestamps.splice(idx, 0, item.ts);
            nextKeys.splice(idx, 0, item.key);
        }
    }

    if (nextRecords.length > maxFrames) {
        const trim = nextRecords.length - maxFrames;
        for (let i = 0; i < trim; i++) {
            seen.delete(nextKeys[i]);
        }
        return {
            records: nextRecords.slice(trim),
            timestamps: nextTimestamps.slice(trim),
            keys: nextKeys.slice(trim),
        };
    }

    return { records: nextRecords, timestamps: nextTimestamps, keys: nextKeys };
}

export function mergeSortedTelemetryBuckets(
    historyBucket: SortedTelemetryBucket,
    liveBucket: SortedTelemetryBucket
): TelemetryRecord[] {
    const hLen = historyBucket.records.length;
    const lLen = liveBucket.records.length;
    if (hLen === 0) return liveBucket.records;
    if (lLen === 0) return historyBucket.records;

    if (liveBucket.timestamps[0] > historyBucket.timestamps[hLen - 1]) {
        const combined = new Array<TelemetryRecord>(hLen + lLen);
        for (let i = 0; i < hLen; i++) combined[i] = historyBucket.records[i];
        for (let j = 0; j < lLen; j++) combined[hLen + j] = liveBucket.records[j];
        return combined;
    }

    const merged: TelemetryRecord[] = [];
    const seen = new Set<string>();
    let i = 0;
    let j = 0;

    while (i < hLen && j < lLen) {
        if (historyBucket.timestamps[i] <= liveBucket.timestamps[j]) {
            const k = historyBucket.keys[i];
            if (!seen.has(k)) {
                seen.add(k);
                merged.push(historyBucket.records[i]);
            }
            i++;
        } else {
            const k = liveBucket.keys[j];
            if (!seen.has(k)) {
                seen.add(k);
                merged.push(liveBucket.records[j]);
            }
            j++;
        }
    }
    while (i < hLen) {
        const k = historyBucket.keys[i];
        if (!seen.has(k)) {
            seen.add(k);
            merged.push(historyBucket.records[i]);
        }
        i++;
    }
    while (j < lLen) {
        const k = liveBucket.keys[j];
        if (!seen.has(k)) {
            seen.add(k);
            merged.push(liveBucket.records[j]);
        }
        j++;
    }
    return merged;
}
