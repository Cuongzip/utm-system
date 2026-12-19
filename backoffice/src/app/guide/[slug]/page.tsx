import { Suspense } from "react";
import type { Metadata } from "next";
import { notFound } from "next/navigation";
import {
    GUIDE_TOPICS,
    GUIDE_TOPIC_SLUGS,
    GuideDocPageClient,
    GuidePageSkeleton,
    isGuideTopicSlug,
} from "@/components/guide";

export function generateStaticParams() {
    return GUIDE_TOPIC_SLUGS.map((slug) => ({ slug }));
}

export async function generateMetadata({
    params,
}: {
    params: Promise<{ slug: string }>;
}): Promise<Metadata> {
    const { slug } = await params;
    if (!isGuideTopicSlug(slug)) {
        return { title: "Operations Guide" };
    }
    return {
        title: `${GUIDE_TOPICS[slug].metaTitle} | Operations Guide`,
    };
}

async function GuideTopicContent({ params }: { params: Promise<{ slug: string }> }) {
    const { slug } = await params;
    if (!isGuideTopicSlug(slug)) {
        notFound();
    }
    return <GuideDocPageClient slug={slug} />;
}

export default function GuideTopicPage({ params }: { params: Promise<{ slug: string }> }) {
    return (
        <Suspense fallback={<GuidePageSkeleton />}>
            <GuideTopicContent params={params} />
        </Suspense>
    );
}
