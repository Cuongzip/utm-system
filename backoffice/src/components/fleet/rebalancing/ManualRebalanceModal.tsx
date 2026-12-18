import { useMemo, useState } from "react";
import { useTranslations } from "next-intl";
import { Modal, CustomSelect, Switch } from "@/components/ui";
import type { CreateRebalancingPayload, Drone, Hub } from "@/types";

interface ManualRebalanceModalProps {
    isOpen: boolean;
    onClose: () => void;
    hubs: Hub[];
    activeHubs: Hub[];
    drones: Drone[];
    loading: boolean;
    onSubmitTask: (payload: CreateRebalancingPayload, onReset: () => void) => void;
}

export function ManualRebalanceModal({
    isOpen,
    onClose,
    hubs,
    activeHubs,
    drones,
    loading,
    onSubmitTask,
}: ManualRebalanceModalProps) {
    const t = useTranslations("fleet.rebalancing");
    const [sourceHubId, setSourceHubId] = useState("");
    const [targetHubId, setTargetHubId] = useState("");
    const [droneId, setDroneId] = useState("");
    const [autoApprove, setAutoApprove] = useState(false);
    const [fieldErrors, setFieldErrors] = useState<{
        sourceHubId?: string;
        targetHubId?: string;
        droneId?: string;
    }>({});

    const hubOptions = useMemo(
        () =>
            (activeHubs.length > 0 ? activeHubs : hubs).map((h) => ({
                value: h.id,
                label: `${h.code ? `${h.code} - ` : ""}${h.name || h.id}`,
            })),
        [activeHubs, hubs]
    );

    const eligibleDrones = useMemo(() => {
        if (!sourceHubId) return drones;
        const atSource = drones.filter((d) => d.homeHubId === sourceHubId);
        return atSource.length > 0 ? atSource : drones;
    }, [drones, sourceHubId]);

    const droneOptions = useMemo(
        () =>
            eligibleDrones.map((d) => ({
                value: d.id,
                label: `${d.registrationNumber}${d.model ? ` (${d.model})` : ""}`,
            })),
        [eligibleDrones]
    );

    const handleManualSubmit = (e: React.FormEvent) => {
        e.preventDefault();
        const nextErrors: { sourceHubId?: string; targetHubId?: string; droneId?: string } = {};
        if (!sourceHubId) nextErrors.sourceHubId = t("selectRequiredToast");
        if (!targetHubId) nextErrors.targetHubId = t("selectRequiredToast");
        if (!droneId) nextErrors.droneId = t("selectRequiredToast");
        if (sourceHubId && targetHubId && sourceHubId === targetHubId) {
            nextErrors.targetHubId = t("differentHubsToast");
        }
        if (Object.keys(nextErrors).length > 0) {
            setFieldErrors(nextErrors);
            return;
        }
        setFieldErrors({});
        onSubmitTask({ sourceHubId, targetHubId, droneId, autoApprove }, () => {
            setSourceHubId("");
            setTargetHubId("");
            setDroneId("");
            setAutoApprove(false);
            setFieldErrors({});
        });
    };

    return (
        <Modal
            isOpen={isOpen}
            onClose={() => {
                setFieldErrors({});
                onClose();
            }}
            title={t("modalTitle")}
            onSubmit={handleManualSubmit}
            loading={loading}
            submitText={t("createTaskBtn")}
            loadingText={t("creatingTask")}
        >
            <div className="form-group">
                <label className="form-label" htmlFor="rebalance-source-hub">
                    {t("sourceHubLabel")}{" "}
                    <span className="text-[var(--color-status-alert-text)]">*</span>
                </label>
                <CustomSelect
                    id="rebalance-source-hub"
                    value={sourceHubId}
                    error={Boolean(fieldErrors.sourceHubId)}
                    onValueChange={(val) => {
                        setSourceHubId(val);
                        setDroneId("");
                        setFieldErrors((prev) => ({ ...prev, sourceHubId: undefined }));
                    }}
                    options={hubOptions}
                    placeholder={t("sourceHubPlaceholder")}
                />
                {fieldErrors.sourceHubId && (
                    <span role="alert" className="form-error-msg">
                        {fieldErrors.sourceHubId}
                    </span>
                )}
            </div>
            <div className="form-group">
                <label className="form-label" htmlFor="rebalance-target-hub">
                    {t("targetHubLabel")}{" "}
                    <span className="text-[var(--color-status-alert-text)]">*</span>
                </label>
                <CustomSelect
                    id="rebalance-target-hub"
                    value={targetHubId}
                    error={Boolean(fieldErrors.targetHubId)}
                    onValueChange={(val) => {
                        setTargetHubId(val);
                        setFieldErrors((prev) => ({ ...prev, targetHubId: undefined }));
                    }}
                    options={hubOptions.filter((o) => o.value !== sourceHubId)}
                    placeholder={t("targetHubPlaceholder")}
                />
                {fieldErrors.targetHubId && (
                    <span role="alert" className="form-error-msg">
                        {fieldErrors.targetHubId}
                    </span>
                )}
            </div>
            <div className="form-group">
                <label className="form-label" htmlFor="rebalance-drone">
                    {t("droneLabel")}{" "}
                    <span className="text-[var(--color-status-alert-text)]">*</span>
                </label>
                <CustomSelect
                    id="rebalance-drone"
                    value={droneId}
                    error={Boolean(fieldErrors.droneId)}
                    onValueChange={(val) => {
                        setDroneId(val);
                        setFieldErrors((prev) => ({ ...prev, droneId: undefined }));
                    }}
                    options={droneOptions}
                    placeholder={t("dronePlaceholder")}
                />
                {fieldErrors.droneId && (
                    <span role="alert" className="form-error-msg">
                        {fieldErrors.droneId}
                    </span>
                )}
            </div>
            <div className="flex items-center justify-between pt-3 border-t border-[var(--color-border-subtle)]">
                <div>
                    <div className="text-xs font-semibold text-[var(--color-text-primary)]">
                        {t("autoApproveTitle")}
                    </div>
                    <div className="text-[11px] text-[var(--color-text-muted)]">
                        {t("autoApproveDesc")}
                    </div>
                </div>
                <Switch
                    label={t("autoApproveAria")}
                    checked={autoApprove}
                    onCheckedChange={setAutoApprove}
                />
            </div>
        </Modal>
    );
}
