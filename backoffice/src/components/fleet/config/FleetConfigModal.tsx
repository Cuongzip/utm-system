import { useState, type Dispatch, type SetStateAction } from "react";
import { useTranslations } from "next-intl";
import { CollapsibleFormSection, Modal, FormInput, Switch } from "@/components/ui";
import type { CreateFleetConfigPayload, FleetConfig } from "@/types";
import {
    parseNum,
    toCreateFleetConfigPayload,
    type ConfigFormState,
    type WeightFieldOption,
} from "./fleetConfigFormUtils";

interface FleetConfigModalProps {
    isOpen: boolean;
    editingConfig: FleetConfig | null;
    form: ConfigFormState;
    setForm: Dispatch<SetStateAction<ConfigFormState>>;
    weightFields: WeightFieldOption[];
    loading: boolean;
    onClose: () => void;
    onSave: (payload: CreateFleetConfigPayload) => void;
}

export function FleetConfigModal({
    isOpen,
    editingConfig,
    form,
    setForm,
    weightFields,
    loading,
    onClose,
    onSave,
}: FleetConfigModalProps) {
    const t = useTranslations("fleet.config");
    const tCommon = useTranslations("common");
    const [nameError, setNameError] = useState<string | null>(null);
    const [weightError, setWeightError] = useState<string | null>(null);
    const [thresholdsOpen, setThresholdsOpen] = useState(false);

    const weightSum = Object.values(form.weights).reduce((acc, v) => acc + parseNum(v, 0), 0);

    const handleSubmit = (e: React.FormEvent) => {
        e.preventDefault();
        let hasError = false;
        if (!form.name.trim()) {
            setNameError(t("nameRequiredToast"));
            hasError = true;
        } else {
            setNameError(null);
        }
        if (weightSum !== 100) {
            setWeightError(t("weightSumToast", { sum: weightSum }));
            hasError = true;
        } else {
            setWeightError(null);
        }
        if (hasError) return;
        onSave(toCreateFleetConfigPayload(form));
    };

    const handleClose = () => {
        setNameError(null);
        setWeightError(null);
        setThresholdsOpen(false);
        onClose();
    };

    return (
        <Modal
            isOpen={isOpen}
            onClose={handleClose}
            title={editingConfig ? t("editModalTitle") : t("createModalTitle")}
            maxWidth={560}
            onSubmit={handleSubmit}
            loading={loading}
            submitText={editingConfig ? tCommon("saveChanges") : t("createProfileBtn")}
        >
            <FormInput
                id="fleet-config-name"
                label={t("profileNameLabel")}
                required
                value={form.name}
                error={nameError ?? undefined}
                onChange={(e) => {
                    setForm((prev) => ({ ...prev, name: e.target.value }));
                    if (nameError) setNameError(null);
                }}
                placeholder={t("profileNamePlaceholder")}
            />
            <FormInput
                id="fleet-config-description"
                label={t("descriptionLabel")}
                value={form.description}
                onChange={(e) => setForm((prev) => ({ ...prev, description: e.target.value }))}
                placeholder={t("descriptionPlaceholder")}
            />

            <div className="pt-3 border-t border-[var(--color-border-subtle)] flex flex-col gap-2">
                <div className="flex items-center justify-between">
                    <h3 className="text-xs font-sans font-semibold text-[var(--color-text-primary)]">
                        {t("weightsPctHeading")}
                    </h3>
                    <span
                        className={`text-xs font-mono font-bold tabular-nums ${
                            weightSum === 100
                                ? "text-[var(--color-status-online-text)]"
                                : "text-[var(--color-status-alert-text)]"
                        }`}
                    >
                        {t("totalPct", { sum: weightSum })}
                    </span>
                </div>
                {weightError && (
                    <span role="alert" className="form-error-msg">
                        {weightError}
                    </span>
                )}
                <div className="grid grid-cols-2 sm:grid-cols-3 gap-2.5">
                    {weightFields.map(({ key, label }) => (
                        <FormInput
                            key={key}
                            id={`fleet-weight-${key}`}
                            label={`${label} (%)`}
                            type="number"
                            min={0}
                            max={100}
                            value={form.weights[key]}
                            onChange={(e) => {
                                setForm((prev) => ({
                                    ...prev,
                                    weights: {
                                        ...prev.weights,
                                        [key]: e.target.value,
                                    },
                                }));
                                if (weightError) setWeightError(null);
                            }}
                        />
                    ))}
                </div>
            </div>

            <CollapsibleFormSection
                title={t("thresholdsHeading")}
                open={thresholdsOpen}
                onToggle={() => setThresholdsOpen((prev) => !prev)}
            >
                <div className="grid grid-cols-2 sm:grid-cols-3 gap-2.5">
                    <FormInput
                        id="fleet-threshold-min-drones"
                        label={t("minDronesPerHub")}
                        type="number"
                        min={0}
                        value={form.minDronesPerHub}
                        onChange={(e) =>
                            setForm((prev) => ({
                                ...prev,
                                minDronesPerHub: e.target.value,
                            }))
                        }
                    />
                    <FormInput
                        id="fleet-threshold-min-donor"
                        label={t("minDonorReserve")}
                        type="number"
                        min={0}
                        value={form.minDonorReserve}
                        onChange={(e) =>
                            setForm((prev) => ({
                                ...prev,
                                minDonorReserve: e.target.value,
                            }))
                        }
                    />
                    <FormInput
                        id="fleet-threshold-min-battery"
                        label={t("minBatteryPct")}
                        type="number"
                        min={10}
                        max={100}
                        value={form.minBatteryForReposition}
                        onChange={(e) =>
                            setForm((prev) => ({
                                ...prev,
                                minBatteryForReposition: e.target.value,
                            }))
                        }
                    />
                    <FormInput
                        id="fleet-threshold-max-concurrent"
                        label={t("maxConcurrent")}
                        type="number"
                        min={1}
                        max={20}
                        value={form.maxConcurrentRepositions}
                        onChange={(e) =>
                            setForm((prev) => ({
                                ...prev,
                                maxConcurrentRepositions: e.target.value,
                            }))
                        }
                    />
                    <FormInput
                        id="fleet-threshold-cooldown"
                        label={t("cooldownMin")}
                        type="number"
                        min={1}
                        value={form.rebalanceCooldownMinutes}
                        onChange={(e) =>
                            setForm((prev) => ({
                                ...prev,
                                rebalanceCooldownMinutes: e.target.value,
                            }))
                        }
                    />
                </div>
                <div className="flex items-center justify-between pt-3 mt-1 border-t border-[var(--color-border-subtle)]">
                    <span className="text-xs font-medium text-[var(--color-text-secondary)]">
                        {t("quietHoursToggle")}
                    </span>
                    <Switch
                        label={t("quietHoursToggleAria")}
                        checked={form.quietHoursOnly}
                        onCheckedChange={(checked) =>
                            setForm((prev) => ({ ...prev, quietHoursOnly: checked }))
                        }
                    />
                </div>
            </CollapsibleFormSection>
        </Modal>
    );
}
