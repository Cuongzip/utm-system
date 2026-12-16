import type { Conflict, DroneCommand, EmergencyIncidentVm } from "@/types";
import type { ReplayEventWindowStatus } from "./useFlightReplayDossierData";
import { AuditCommandList } from "./AuditCommandList";
import { AuditTimelineList } from "./AuditTimelineList";

interface ReplayAuditTabProps {
    sortedCommands: DroneCommand[];
    recordedIncidents: EmergencyIncidentVm[];
    recordedConflicts: Conflict[];
    hubCodeMap: Map<string, string>;
    totalFrames: number;
    seekToTimestamp: (targetIsoOrMs?: string | number | null) => void;
    getEventWindowStatus: (iso?: string | null) => ReplayEventWindowStatus;
    humanizeAuditText: (raw: string, data?: Record<string, unknown> | null) => string;
}

export function ReplayAuditTab({
    sortedCommands,
    recordedIncidents,
    recordedConflicts,
    hubCodeMap,
    totalFrames,
    seekToTimestamp,
    getEventWindowStatus,
    humanizeAuditText,
}: ReplayAuditTabProps) {
    return (
        <div className="flex flex-col">
            <AuditCommandList
                sortedCommands={sortedCommands}
                hubCodeMap={hubCodeMap}
                totalFrames={totalFrames}
                seekToTimestamp={seekToTimestamp}
            />
            <AuditTimelineList
                recordedIncidents={recordedIncidents}
                recordedConflicts={recordedConflicts}
                totalFrames={totalFrames}
                seekToTimestamp={seekToTimestamp}
                getEventWindowStatus={getEventWindowStatus}
                humanizeAuditText={humanizeAuditText}
            />
        </div>
    );
}
