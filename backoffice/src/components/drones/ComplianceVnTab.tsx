import { useLocale, useTranslations } from "next-intl";
import { Controller, type Control, type FieldErrors, type UseFormRegister } from "react-hook-form";
import { CollapsibleFormSection, CustomSelect, FormInput } from "@/components/ui";
import { formatStatusFallback, translateStatusLabel, type AppLocale } from "@/i18n";
import { REGISTRATION_AUTHORITIES, type DroneFormPayload } from "@/types";
import { optionalNumberValueAs, optionalStringValueAs } from "./PropulsionBatteryTab";

const AUTO_AUTHORITY_SENTINEL = "__auto__";

interface ComplianceVnTabProps {
    open: boolean;
    onToggle: () => void;
    register: UseFormRegister<DroneFormPayload>;
    control: Control<DroneFormPayload>;
    errors: FieldErrors<DroneFormPayload>;
}

export function ComplianceVnTab({
    open,
    onToggle,
    register,
    control,
    errors,
}: ComplianceVnTabProps) {
    const t = useTranslations("drones.form");
    const locale = useLocale() as AppLocale;

    return (
        <CollapsibleFormSection
            title={t("regulatoryTitle")}
            open={open}
            onToggle={onToggle}
            contentClassName="flex flex-col gap-3.5"
        >
            <div className="form-row-2">
                <FormInput
                    id="cta2063SerialNumber"
                    label={t("cta2063SerialNumber")}
                    placeholder={t("cta2063Placeholder")}
                    error={errors.cta2063SerialNumber?.message}
                    {...register("cta2063SerialNumber", { setValueAs: optionalStringValueAs })}
                />
                <FormInput
                    id="vnRegistrationId"
                    label={t("vnRegistrationId")}
                    placeholder={t("vnRegPlaceholder")}
                    error={errors.vnRegistrationId?.message}
                    {...register("vnRegistrationId", { setValueAs: optionalStringValueAs })}
                />
            </div>

            <div className="form-row-2">
                <FormInput
                    id="mtowKg"
                    label={t("mtowKg")}
                    type="number"
                    step="any"
                    min={0.01}
                    placeholder={t("mtowPlaceholder")}
                    error={errors.mtowKg?.message}
                    {...register("mtowKg", { setValueAs: optionalNumberValueAs })}
                />
                <div className="form-group">
                    <label className="form-label" htmlFor="registrationAuthority">
                        {t("registrationAuthority")}
                    </label>
                    <Controller
                        name="registrationAuthority"
                        control={control}
                        render={({ field }) => (
                            <CustomSelect
                                id="registrationAuthority"
                                value={field.value ?? AUTO_AUTHORITY_SENTINEL}
                                onValueChange={(val: string) =>
                                    field.onChange(
                                        val === AUTO_AUTHORITY_SENTINEL ? undefined : val
                                    )
                                }
                                options={[
                                    {
                                        label: t("registrationAuthorityAuto"),
                                        value: AUTO_AUTHORITY_SENTINEL,
                                    },
                                    ...REGISTRATION_AUTHORITIES.map((auth) => ({
                                        value: auth,
                                        label:
                                            translateStatusLabel(auth, locale) ??
                                            formatStatusFallback(auth),
                                    })),
                                ]}
                                error={Boolean(errors.registrationAuthority)}
                            />
                        )}
                    />
                </div>
            </div>

            <div className="form-row-2">
                <FormInput
                    id="trackingDeviceId"
                    label={t("trackingDeviceId")}
                    placeholder={t("trackingDevicePlaceholder")}
                    error={errors.trackingDeviceId?.message}
                    {...register("trackingDeviceId", { setValueAs: optionalStringValueAs })}
                />
                <FormInput
                    id="propulsionType"
                    label={t("propulsionType")}
                    placeholder={t("propulsionPlaceholder")}
                    error={errors.propulsionType?.message}
                    {...register("propulsionType", { setValueAs: optionalStringValueAs })}
                />
            </div>

            <FormInput
                id="radioFrequencyMhz"
                label={t("radioFrequencyMhz")}
                type="number"
                step="any"
                min={1}
                placeholder={t("radioFrequencyPlaceholder")}
                error={errors.radioFrequencyMhz?.message}
                {...register("radioFrequencyMhz", { setValueAs: optionalNumberValueAs })}
            />
        </CollapsibleFormSection>
    );
}
