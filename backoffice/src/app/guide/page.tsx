import type { Metadata } from "next";
import { GuideDocPageClient } from "@/components/guide";

export const metadata: Metadata = {
    title: "Operations Guide",
};

export default function GuidePage() {
    return <GuideDocPageClient slug="quickstart" enableLegacyRedirect />;
}
