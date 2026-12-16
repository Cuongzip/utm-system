import { useTranslations } from "next-intl";
import { ChamferButton, CustomSelect, FormInput, Modal, type SelectOption } from "@/components/ui";
import type { DeviceRegistration, TelemetryMode } from "@/types";

interface DeviceTelemetryModeModalProps {
    device: DeviceRegistration | null;
    selectedMode: TelemetryMode;
    modeReason: string;
    modeOptions: SelectOption[];
    isUpdatingMode: boolean;
    onSelectMode: (mode: TelemetryMode) => void;
    onChangeReason: (reason: string) => void;
    onClose: () => void;
    onApply: () => void;
}

export function DeviceTelemetryModeModal({
    device,
    selectedMode,
    modeReason,
    modeOptions,
    isUpdatingMode,
    onSelectMode,
    onChangeReason,
    onClose,
    onApply,
}: DeviceTelemetryModeModalProps) {
    const t = useTranslations("connectivity.table");
    const tCommon = useTranslations("common");

    return (
        <Modal
            isOpen={Boolean(device)}
            onClose={onClose}
            title={t("modeModalTitle", { id: device?.deviceIdentifier || "" })}
            maxWidth={440}
            footer={
                <>
                    <ChamferButton variant="outline" size="sm" clip="xs" onClick={onClose}>
                        {tCommon("cancel")}
                    </ChamferButton>
                    <ChamferButton
                        variant="dark"
                        size="sm"
                        disabled={isUpdatingMode}
                        onClick={onApply}
                    >
                        {t("applyMode")}
                    </ChamferButton>
                </>
            }
        >
            <div className="flex flex-col gap-4">
                <div className="form-group">
                    <label htmlFor="deviceTelemetryMode" className="form-label">
                        {t("rateModeLabel")}
                    </label>
                    <CustomSelect
                        id="deviceTelemetryMode"
                        value={selectedMode}
                        onValueChange={(val) => onSelectMode(val as TelemetryMode)}
                        options={modeOptions}
                    />
                </div>
                <FormInput
                    id="deviceTelemetryModeReason"
                    label={t("reasonLabel")}
                    value={modeReason}
                    onChange={(e) => onChangeReason(e.target.value)}
                    placeholder={t("reasonPlaceholder")}
                />
            </div>
        </Modal>
    );
}
