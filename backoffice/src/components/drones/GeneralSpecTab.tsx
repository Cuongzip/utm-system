import { useLocale, useTranslations } from "next-intl";
import { Controller, type Control, type FieldErrors, type UseFormRegister } from "react-hook-form";
import { AutoGenInput, CustomSelect, FormInput } from "@/components/ui";
import { formatStatusFallback, translateStatusLabel, type AppLocale } from "@/i18n";
import {
    DEFAULT_DRONE_STATUS,
    DRONE_STATUSES,
    type Drone,
    type DroneFormPayload,
    type Hub,
    type Organization,
} from "@/types";

interface GeneralSpecTabProps {
    droneToEdit?: Drone | null;
    hubs: Hub[];
    organizations: Organization[];
    register: UseFormRegister<DroneFormPayload>;
    control: Control<DroneFormPayload>;
    errors: FieldErrors<DroneFormPayload>;
}

export function GeneralSpecTab({
    droneToEdit,
    hubs,
    organizations,
    register,
    control,
    errors,
}: GeneralSpecTabProps) {
    const t = useTranslations("drones.form");
    const locale = useLocale() as AppLocale;

    return (
        <>
            <AutoGenInput
                id="registrationNumber"
                label={t("registrationNumber")}
                showAutoGen={!droneToEdit}
                disabled={Boolean(droneToEdit)}
                manualPlaceholder={t("registrationPlaceholder")}
                error={errors.registrationNumber?.message}
                {...register("registrationNumber")}
            />

            <div className="form-row-2">
                <FormInput
                    id="manufacturer"
                    label={t("manufacturer")}
                    required={!droneToEdit}
                    disabled={Boolean(droneToEdit)}
                    placeholder={t("manufacturerPlaceholder")}
                    error={errors.manufacturer?.message}
                    {...register("manufacturer")}
                />

                <FormInput
                    id="model"
                    label={t("model")}
                    required={!droneToEdit}
                    disabled={Boolean(droneToEdit)}
                    placeholder={t("modelPlaceholder")}
                    error={errors.model?.message}
                    {...register("model")}
                />
            </div>

            <div className="form-row-2">
                <div className="form-group">
                    <label className="form-label" htmlFor="homeHub">
                        {t("homeHub")}
                    </label>
                    <Controller
                        name="homeHubId"
                        control={control}
                        render={({ field }) => (
                            <CustomSelect
                                id="homeHub"
                                value={field.value || ""}
                                onValueChange={(val: string) => field.onChange(val || undefined)}
                                options={[
                                    { label: t("noHomeHub"), value: "" },
                                    ...hubs.map((hub) => ({
                                        label: `${hub.name} (${hub.code || "HUB"})`,
                                        value: hub.id,
                                    })),
                                ]}
                                placeholder={t("homeHubPlaceholder")}
                            />
                        )}
                    />
                </div>

                {droneToEdit ? (
                    <div className="form-group">
                        <label className="form-label" htmlFor="droneStatus">
                            {t("status")}
                        </label>
                        <Controller
                            name="status"
                            control={control}
                            render={({ field }) => (
                                <CustomSelect
                                    id="droneStatus"
                                    value={field.value ?? DEFAULT_DRONE_STATUS}
                                    onValueChange={field.onChange}
                                    options={DRONE_STATUSES.map((s) => ({
                                        value: s,
                                        label:
                                            translateStatusLabel(s, locale) ??
                                            formatStatusFallback(s),
                                    }))}
                                    error={Boolean(errors.status)}
                                />
                            )}
                        />
                        {errors.status && (
                            <span className="form-error-msg">{errors.status.message}</span>
                        )}
                    </div>
                ) : (
                    <div className="form-group">
                        <label className="form-label" htmlFor="ownerId">
                            {t("organization")}
                        </label>
                        <Controller
                            name="ownerId"
                            control={control}
                            render={({ field }) => (
                                <CustomSelect
                                    id="ownerId"
                                    value={field.value || ""}
                                    onValueChange={(val: string) =>
                                        field.onChange(val || undefined)
                                    }
                                    options={[
                                        { label: t("defaultOrganization"), value: "" },
                                        ...organizations.map((org) => ({
                                            label: org.name,
                                            value: org.id,
                                        })),
                                    ]}
                                    placeholder={t("organizationPlaceholder")}
                                />
                            )}
                        />
                    </div>
                )}
            </div>

            <div className="form-row-2">
                <FormInput
                    id="batteryCapacityWh"
                    label={t("batteryCapacityWh")}
                    type="number"
                    step="any"
                    min={1}
                    required
                    placeholder={t("batteryCapacityPlaceholder")}
                    error={errors.batteryCapacityWh?.message}
                    {...register("batteryCapacityWh", { valueAsNumber: true })}
                />

                <FormInput
                    id="maxPayload"
                    label={t("maxPayloadKg")}
                    type="number"
                    step="any"
                    min={0}
                    required
                    placeholder={t("maxPayloadPlaceholder")}
                    error={errors.maxPayload?.message}
                    {...register("maxPayload", { valueAsNumber: true })}
                />
            </div>
        </>
    );
}
