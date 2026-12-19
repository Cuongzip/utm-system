import { useCallback, useEffect, useState } from "react";
import type { GuideTocSpec, GuideTopicSlug } from "./guideCatalog";

function getPreferredScrollBehavior(): ScrollBehavior {
    if (
        typeof window !== "undefined" &&
        typeof window.matchMedia === "function" &&
        window.matchMedia("(prefers-reduced-motion: reduce)").matches
    ) {
        return "auto";
    }
    return "smooth";
}

function scrollTargetIntoView(target: HTMLElement | null, behavior: ScrollBehavior) {
    if (!target || typeof target.scrollIntoView !== "function") return;
    try {
        target.scrollIntoView({ behavior, block: "start" });
    } catch {
        target.scrollIntoView();
    }
}

export function useGuideScrollSpy(slug: GuideTopicSlug, tocSpecs: readonly GuideTocSpec[]) {
    const [activeAnchor, setActiveAnchor] = useState<{
        slug: GuideTopicSlug;
        id: string;
    } | null>(null);
    const [mobileTocSlug, setMobileTocSlug] = useState<GuideTopicSlug | null>(null);

    const activeAnchorId =
        (activeAnchor?.slug === slug ? activeAnchor.id : null) ?? tocSpecs[0]?.id ?? "";
    const isMobileTocOpen = mobileTocSlug === slug;

    const handleSelectAnchor = useCallback(
        (anchorId: string) => {
            setActiveAnchor({ slug, id: anchorId });
            setMobileTocSlug(null);
            if (typeof window !== "undefined") {
                try {
                    const nextUrl = `${window.location.pathname}${window.location.search}#${anchorId}`;
                    window.history.replaceState(null, "", nextUrl);
                } catch {
                    // Ignore restricted history environments in tests
                }
                scrollTargetIntoView(
                    document.getElementById(anchorId),
                    getPreferredScrollBehavior()
                );
            }
        },
        [slug]
    );

    const handleBackToTop = useCallback(() => {
        if (tocSpecs[0]) {
            setActiveAnchor({ slug, id: tocSpecs[0].id });
        }
        if (typeof window !== "undefined" && typeof window.scrollTo === "function") {
            try {
                window.scrollTo({ top: 0, behavior: getPreferredScrollBehavior() });
            } catch {
                // Ignore jsdom scrollTo gaps
            }
        }
    }, [slug, tocSpecs]);

    const toggleMobileToc = useCallback(() => {
        setMobileTocSlug((prev) => (prev === slug ? null : slug));
    }, [slug]);

    useEffect(() => {
        if (typeof window === "undefined") return;
        const hashId = window.location.hash.replace(/^#/, "").trim();
        if (hashId && tocSpecs.some((spec) => spec.id === hashId)) {
            const frame = window.requestAnimationFrame(() => {
                setActiveAnchor({ slug, id: hashId });
                scrollTargetIntoView(document.getElementById(hashId), "auto");
            });
            return () => window.cancelAnimationFrame(frame);
        }
    }, [slug, tocSpecs]);

    useEffect(() => {
        if (typeof window === "undefined" || tocSpecs.length === 0) return;
        let rafId = 0;

        const computeActiveHeading = () => {
            rafId = 0;
            const thresholdPx = 112;
            const nearBottom =
                window.innerHeight + window.scrollY >= document.documentElement.scrollHeight - 24;
            let candidateId = nearBottom
                ? (tocSpecs[tocSpecs.length - 1]?.id ?? "")
                : (tocSpecs[0]?.id ?? "");

            if (!nearBottom) {
                for (const spec of tocSpecs) {
                    const el = document.getElementById(spec.id);
                    if (!el) continue;
                    if (el.getBoundingClientRect().top <= thresholdPx) {
                        candidateId = spec.id;
                    } else {
                        break;
                    }
                }
            }

            if (candidateId) {
                setActiveAnchor((prev) =>
                    prev?.slug === slug && prev.id === candidateId
                        ? prev
                        : { slug, id: candidateId }
                );
            }
        };

        const onScrollOrResize = () => {
            if (rafId === 0) {
                rafId = window.requestAnimationFrame(computeActiveHeading);
            }
        };

        window.addEventListener("scroll", onScrollOrResize, { passive: true });
        window.addEventListener("resize", onScrollOrResize, { passive: true });
        return () => {
            if (rafId !== 0) {
                window.cancelAnimationFrame(rafId);
            }
            window.removeEventListener("scroll", onScrollOrResize);
            window.removeEventListener("resize", onScrollOrResize);
        };
    }, [slug, tocSpecs]);

    return {
        activeAnchorId,
        isMobileTocOpen,
        toggleMobileToc,
        handleSelectAnchor,
        handleBackToTop,
    };
}
