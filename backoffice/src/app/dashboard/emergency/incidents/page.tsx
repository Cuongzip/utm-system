import type { Metadata } from "next";
import { EmergencyIncidentsClient } from "./EmergencyIncidentsClient";

export const metadata: Metadata = {
    title: "Emergency Incidents",
};

export default function EmergencyIncidentsPage() {
    return <EmergencyIncidentsClient />;
}
