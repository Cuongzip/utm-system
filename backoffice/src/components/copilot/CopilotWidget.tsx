import { useState, useRef, useEffect } from "react";
import { usePathname } from "next/navigation";
import { useTranslations } from "next-intl";
import { useMutation } from "@tanstack/react-query";
import { X, Send, Trash2 } from "lucide-react";
import { toast } from "sonner";
import { ChamferButton, ChamferCard } from "@/components/ui";
import {
    clampFloatingOffset,
    COPILOT_OFFSET_STORAGE_KEY,
    FLOATING_FAB_SIZE_PX,
    useFloatingPosition,
    type ViewportOffset,
} from "@/hooks";
import { chat } from "@/generated/external-ais-ai/api/operations-copilot/operations-copilot";
import { executeDynamicApiRequest } from "@/services/apiClient";
import type { CopilotProposedAction } from "@/types";
import { CopilotEmptyPrompts } from "./CopilotEmptyPrompts";
import { CopilotMessageBubble, type CopilotChatEntry } from "./CopilotMessageBubble";

const COPILOT_TOGGLE_EVENT = "utm:copilot-toggle";
const COPILOT_CLOSE_EVENT = "utm:copilot-close";
const COPILOT_STATE_EVENT = "utm:copilot-state";

const PANEL_WIDTH_PX = 400;
const PANEL_HEIGHT_PX = 520;
const DEFAULT_OFFSET: ViewportOffset = { right: 20, bottom: 20 };
const IS_COCKPIT_PATH_RE = /^\/dashboard\/flights\/[^/]+\/cockpit(?:\/|$)/;

export function CopilotWidget() {
    const pathname = usePathname();
    const t = useTranslations("copilot");
    const [open, setOpen] = useState(false);
    const { activeOffset, isDragging, startDrag, moveDrag, endDrag, cancelDrag } =
        useFloatingPosition({
            storageKey: COPILOT_OFFSET_STORAGE_KEY,
            defaultOffset: DEFAULT_OFFSET,
            boxSize: FLOATING_FAB_SIZE_PX,
        });
    const [input, setInput] = useState("");
    const [entries, setEntries] = useState<CopilotChatEntry[]>([]);
    const [expandedTraces, setExpandedTraces] = useState<Record<string, boolean>>({});
    const [executedActions, setExecutedActions] = useState<Record<string, boolean>>({});
    const [executingActionKey, setExecutingActionKey] = useState<string | null>(null);
    const scrollRef = useRef<HTMLDivElement>(null);
    const nextIdRef = useRef(0);

    const quickPrompts = [t("quickPrompts.p1"), t("quickPrompts.p2"), t("quickPrompts.p3")];

    useEffect(() => {
        const handleToggle = () => setOpen((prev) => !prev);
        const handleClose = () => setOpen(false);
        window.addEventListener(COPILOT_TOGGLE_EVENT, handleToggle);
        window.addEventListener(COPILOT_CLOSE_EVENT, handleClose);
        return () => {
            window.removeEventListener(COPILOT_TOGGLE_EVENT, handleToggle);
            window.removeEventListener(COPILOT_CLOSE_EVENT, handleClose);
        };
    }, []);

    useEffect(() => {
        window.dispatchEvent(new CustomEvent(COPILOT_STATE_EVENT, { detail: { open } }));
    }, [open]);

    useEffect(() => {
        if (open && scrollRef.current) {
            scrollRef.current.scrollTop = scrollRef.current.scrollHeight;
        }
    }, [open, entries]);

    useEffect(() => {
        if (!open) return;
        const handleKeyDown = (e: KeyboardEvent) => {
            if (e.key !== "Escape") return;
            if (
                document.querySelector(
                    '[role="dialog"][data-state="open"], [role="alertdialog"][data-state="open"]'
                )
            ) {
                return;
            }
            setOpen(false);
        };
        document.addEventListener("keydown", handleKeyDown);
        return () => document.removeEventListener("keydown", handleKeyDown);
    }, [open]);

    const chatMutation = useMutation({
        mutationFn: async (nextEntries: CopilotChatEntry[]) => {
            const messages = nextEntries.map((e) => ({ role: e.role, content: e.content }));
            return chat({ messages });
        },
        meta: { defaultErrorMessage: t("requestFailed") },
        onSuccess: (res) => {
            const replyText =
                res.reply?.trim() || (res.enabled === false ? t("llmDisabled") : t("noResponse"));
            nextIdRef.current += 1;
            const entryId = `asst-${nextIdRef.current}`;
            setEntries((prev) => [
                ...prev,
                {
                    id: entryId,
                    role: "assistant",
                    content: replyText,
                    toolTrace: res.toolTrace,
                    proposedActions: res.proposedActions,
                },
            ]);
        },
    });

    const sendPrompt = (text: string) => {
        const trimmed = text.trim();
        if (!trimmed || chatMutation.isPending) return;
        nextIdRef.current += 1;
        const userEntry: CopilotChatEntry = {
            id: `usr-${nextIdRef.current}`,
            role: "user",
            content: trimmed,
        };
        const nextEntries = [...entries, userEntry];
        setEntries(nextEntries);
        setInput("");
        chatMutation.mutate(nextEntries);
    };

    const executeActionMutation = useMutation({
        mutationFn: async ({
            action,
        }: {
            key: string;
            target: string;
            action: CopilotProposedAction;
        }) => executeDynamicApiRequest(action.method!, action.path!, action.body),
        onSuccess: (_data, vars) => {
            setExecutedActions((prev) => ({ ...prev, [vars.key]: true }));
            toast.success(t("executedToast", { target: vars.target }));
        },
        onSettled: () => {
            setExecutingActionKey(null);
        },
        meta: { defaultErrorMessage: t("requestFailed") },
    });

    const handleExecuteAction = (entryId: string, idx: number, action: CopilotProposedAction) => {
        if (!action.method || !action.path) return;
        const key = `${entryId}-${idx}`;
        setExecutingActionKey(key);
        const target = action.label || action.path;
        executeActionMutation.mutate({ key, target, action });
    };

    if (pathname && IS_COCKPIT_PATH_RE.test(pathname)) {
        return null;
    }

    if (!open) {
        return null;
    }

    const panelW =
        typeof window !== "undefined"
            ? Math.min(PANEL_WIDTH_PX, window.innerWidth - 24)
            : PANEL_WIDTH_PX;
    const panelH =
        typeof window !== "undefined"
            ? Math.min(PANEL_HEIGHT_PX, window.innerHeight - 24)
            : PANEL_HEIGHT_PX;
    const clampedPanel = clampFloatingOffset(activeOffset, panelW, panelH);

    return (
        <div
            role="dialog"
            aria-label={t("title")}
            style={{ right: `${clampedPanel.right}px`, bottom: `${clampedPanel.bottom}px` }}
            className="fixed z-[var(--z-floating-utility)] w-[calc(100vw-1.5rem)] sm:w-[400px] h-[520px] max-h-[calc(100dvh-1.5rem)] drop-shadow-2xl flex flex-col"
        >
            <ChamferCard
                size="lg"
                className="w-full h-full overflow-hidden"
                innerClassName="overflow-hidden"
            >
                <div
                    onPointerDown={(e) => {
                        if ((e.target as HTMLElement).closest("button")) return;
                        startDrag(e, clampedPanel, panelW, panelH);
                    }}
                    onPointerMove={moveDrag}
                    onPointerUp={(e) => endDrag(e)}
                    onPointerCancel={cancelDrag}
                    title={t("dragTooltip")}
                    className={`px-5 py-3 bg-white border-b border-slate-200 flex items-center justify-between gap-2 shrink-0 touch-none select-none ${
                        isDragging ? "cursor-grabbing" : "cursor-grab"
                    }`}
                >
                    <div className="flex items-center pointer-events-none min-w-0">
                        <span className="text-xs font-sans font-bold text-[var(--color-text-primary)] truncate">
                            {t("title")}
                        </span>
                    </div>
                    <div className="flex items-center gap-1 shrink-0">
                        {entries.length > 0 && (
                            <button
                                type="button"
                                onClick={() => setEntries([])}
                                title={t("clearChat")}
                                aria-label={t("clearChat")}
                                className="min-h-11 min-w-11 lg:min-h-0 lg:min-w-0 lg:w-7 lg:h-7 chamfer-xs border border-transparent hover:border-[var(--color-border-default)] flex items-center justify-center text-[var(--color-text-secondary)] hover:text-[var(--color-text-primary)] hover:bg-[var(--color-surface-card)] focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--color-accent)] transition-colors"
                            >
                                <Trash2 className="w-3.5 h-3.5" aria-hidden="true" />
                            </button>
                        )}
                        <button
                            type="button"
                            onClick={() => setOpen(false)}
                            title={t("minimize")}
                            aria-label={t("minimize")}
                            className="min-h-11 min-w-11 lg:min-h-0 lg:min-w-0 lg:w-7 lg:h-7 rounded border border-transparent hover:border-[var(--color-border-default)] flex items-center justify-center text-[var(--color-text-secondary)] hover:text-[var(--color-text-primary)] hover:bg-[var(--color-surface-card)] focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--color-accent)] transition-colors"
                        >
                            <X className="w-4 h-4" aria-hidden="true" />
                        </button>
                    </div>
                </div>

                <div
                    ref={scrollRef}
                    className="flex-1 overflow-y-auto utm-scroll p-3.5 flex flex-col gap-3 bg-slate-50/80"
                >
                    {entries.length === 0 ? (
                        <CopilotEmptyPrompts
                            quickPrompts={quickPrompts}
                            onSelectPrompt={sendPrompt}
                        />
                    ) : (
                        entries.map((entry) => (
                            <CopilotMessageBubble
                                key={entry.id}
                                entry={entry}
                                traceOpen={Boolean(expandedTraces[entry.id])}
                                onToggleTrace={() =>
                                    setExpandedTraces((prev) => ({
                                        ...prev,
                                        [entry.id]: !prev[entry.id],
                                    }))
                                }
                                executedActions={executedActions}
                                executingActionKey={executingActionKey}
                                onExecuteAction={handleExecuteAction}
                            />
                        ))
                    )}

                    {chatMutation.isPending && (
                        <div
                            role="status"
                            aria-busy="true"
                            aria-label={t("querying")}
                            className="max-w-[78%] rounded-md border border-slate-200 bg-white px-3.5 py-2.5 flex flex-col gap-1.5 shadow-2xs"
                        >
                            <div className="h-3 w-44 rounded bg-slate-200/75 animate-pulse" />
                            <div className="h-3 w-32 rounded bg-slate-200/75 animate-pulse" />
                            <span className="sr-only">{t("querying")}</span>
                        </div>
                    )}
                </div>

                <form
                    onSubmit={(e) => {
                        e.preventDefault();
                        sendPrompt(input);
                    }}
                    className="px-4 py-3 border-t border-slate-200 bg-white flex items-center gap-2 shrink-0"
                >
                    <input
                        type="text"
                        value={input}
                        onChange={(e) => setInput(e.target.value)}
                        onKeyDown={(e) => {
                            if (e.key === "Escape") {
                                e.preventDefault();
                                setOpen(false);
                            }
                        }}
                        placeholder={t("inputPlaceholder")}
                        aria-label={t("inputPlaceholder")}
                        disabled={chatMutation.isPending}
                        className="flex-1 min-h-11 lg:min-h-0 lg:h-9 px-3 rounded-md border border-[var(--color-border-control)] bg-white text-xs text-[var(--color-text-primary)] placeholder:text-[var(--color-text-muted)] focus-visible:outline-none focus-visible:border-[var(--color-accent)] focus-visible:ring-2 focus-visible:ring-[var(--color-accent)] transition-colors"
                    />
                    <ChamferButton
                        variant="dark"
                        size="sm"
                        clip="xs"
                        type="submit"
                        disabled={chatMutation.isPending || !input.trim()}
                        aria-label={t("sendMessage")}
                        className="min-h-11 min-w-11 lg:min-h-0 lg:min-w-0 lg:h-9 lg:w-9 px-0 shrink-0 disabled:opacity-70"
                    >
                        <Send className="w-3.5 h-3.5" aria-hidden="true" />
                    </ChamferButton>
                </form>
            </ChamferCard>
        </div>
    );
}
