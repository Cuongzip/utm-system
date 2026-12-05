import type { Metadata } from "next";
import { ConflictsClient } from "./ConflictsClient";

export const metadata: Metadata = {
    title: "Airspace Conflicts",
};

export default function ConflictsPage() {
    return <ConflictsClient />;
}
