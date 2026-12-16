import { useTranslations } from "next-intl";
import type { FieldErrors, UseFormRegister } from "react-hook-form";
import { CollapsibleFormSection, FormInput } from "@/components/ui";
import type { DroneFormPayload } from "@/types";

export const optionalNumberValueAs = (value: unknown) => {
    if (value === "" || value === null || value === undefined) return undefined;
    const num = Number(value);
    return Number.isNaN(num) ? undefined : num;
};

export const optionalStringValueAs = (value: unknown) => {
    if (typeof value !== "string") return undefined;
    const trimmed = value.trim();
    return trimmed.length > 0 ? trimmed : undefined;
};

interface PropulsionBatteryTabProps {
    open: boolean;
    onToggle: () => void;
    register: UseFormRegister<DroneFormPayload>;
    errors: FieldErrors<DroneFormPayload>;
}

export function PropulsionBatteryTab({
    open,
    onToggle,
    register,
    errors,
}: PropulsionBatteryTabProps) {
    const t = useTranslations("drones.form");

    return (
        <CollapsibleFormSection
            title={t("advancedTitle")}
            open={open}
            onToggle={onToggle}
            contentClassName="flex flex-col gap-3.5"
        >
            <div className="form-row-2">
                <FormInput
                    id="hoverPowerW"
                    label={t("hoverPowerW")}
                    type="number"
                    step="any"
                    min={1}
                    placeholder="350"
                    error={errors.hoverPowerW?.message}
                    {...register("hoverPowerW", { setValueAs: optionalNumberValueAs })}
                />
                <FormInput
                    id="cruisePowerW"
                    label={t("cruisePowerW")}
                    type="number"
                    step="any"
                    min={1}
                    placeholder="280"
                    error={errors.cruisePowerW?.message}
                    {...register("cruisePowerW", { setValueAs: optionalNumberValueAs })}
                />
            </div>

            <div className="form-row-2">
                <FormInput
                    id="cruiseSpeedMs"
                    label={t("cruiseSpeedMs")}
                    type="number"
                    step="any"
                    min={1}
                    placeholder="15"
                    error={errors.cruiseSpeedMs?.message}
                    {...register("cruiseSpeedMs", { setValueAs: optionalNumberValueAs })}
                />
                <FormInput
                    id="windToleranceMs"
                    label={t("windToleranceMs")}
                    type="number"
                    step="any"
                    min={1}
                    placeholder="12"
                    error={errors.windToleranceMs?.message}
                    {...register("windToleranceMs", { setValueAs: optionalNumberValueAs })}
                />
            </div>

            <div className="form-row-2">
                <FormInput
                    id="batteryHealthPct"
                    label={t("batteryHealthPct")}
                    type="number"
                    step="any"
                    min={1}
                    max={100}
                    placeholder="100"
                    error={errors.batteryHealthPct?.message}
                    {...register("batteryHealthPct", { setValueAs: optionalNumberValueAs })}
                />
            </div>
        </CollapsibleFormSection>
    );
}
