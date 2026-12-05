import type { Metadata } from "next";
import { EmergencyTrendsView } from "@/components/emergency/trends/EmergencyTrendsView";

export const metadata: Metadata = {
    title: "Emergency Trends",
};

export default function EmergencyTrendsPage() {
    return <EmergencyTrendsView />;
}
