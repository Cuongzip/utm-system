"use client";

import { useEffect, useState } from "react";
import { useLocale, useTranslations } from "next-intl";
import { useForm, Controller, useWatch, type Resolver, type Path } from "react-hook-form";
import { zodResolver } from "@hookform/resolvers/zod";
import { ChevronDown, ChevronRight } from "lucide-react";
import { Modal, CustomSelect, FormInput, AutoGenInput } from "@/components/ui";
import { useHubsAll, useOrganizationsAll } from "@/hooks";
import { parseApiError } from "@/utils";
import { formatStatusFallback, translateStatusLabel, type AppLocale } from "@/i18n";
import { createDroneBody, updateDroneBody } from "@/generated/drone";
import {
    DRONE_PHYSICS_DEFAULTS,
    DRONE_STATUSES,
    DEFAULT_DRONE_STATUS,
    REGISTRATION_AUTHORITIES,
    isRegistrationAuthority,
    type Drone,
    type CreateDronePayload,
    type UpdateDronePayload,
    type DroneFormPayload,
} from "@/types";

const AUTO_AUTHORITY_SENTINEL = "__auto__";

const optionalNumberValueAs = (value: unknown) => {
    if (value === "" || value === null || value === undefined) return undefined;
    const num = Number(value);
    return Number.isNaN(num) ? undefined : num;
};

const optionalStringValueAs = (value: unknown) => {
    if (typeof value !== "string") return undefined;
    const trimmed = value.trim();
    return trimmed.length > 0 ? trimmed : undefined;
};

function buildDroneFormValues(drone?: Drone | null): DroneFormPayload {
    return {
        registrationNumber: drone?.registrationNumber || drone?.id || undefined,
        manufacturer: drone?.manufacturer || "",
        model: drone?.model || "",
        ownerId: drone?.ownerId || drone?.owner?.id || undefined,
        homeHubId: drone?.homeHubId || drone?.homeHub?.id || undefined,
        batteryCapacityWh: drone?.batteryCapacityWh ?? DRONE_PHYSICS_DEFAULTS.batteryCapacityWh,
        maxPayload: drone?.maxPayload ?? DRONE_PHYSICS_DEFAULTS.maxPayload,
        status: drone?.status ?? DEFAULT_DRONE_STATUS,
        hoverPowerW: drone?.hoverPowerW ?? DRONE_PHYSICS_DEFAULTS.hoverPowerW,
        cruisePowerW: drone?.cruisePowerW ?? DRONE_PHYSICS_DEFAULTS.cruisePowerW,
        cruiseSpeedMs: drone?.cruiseSpeedMs ?? DRONE_PHYSICS_DEFAULTS.cruiseSpeedMs,
        batteryHealthPct: drone?.batteryHealthPct ?? DRONE_PHYSICS_DEFAULTS.batteryHealthPct,
        windToleranceMs: drone?.windToleranceMs ?? DRONE_PHYSICS_DEFAULTS.windToleranceMs,
        cta2063SerialNumber: drone?.cta2063SerialNumber || undefined,
        vnRegistrationId: drone?.vnRegistrationId || undefined,
        mtowKg: drone?.mtowKg ?? undefined,
        registrationAuthority: isRegistrationAuthority(drone?.registrationAuthority)
            ? drone.registrationAuthority
            : undefined,
        trackingDeviceId: drone?.trackingDeviceId || undefined,
        propulsionType: drone?.propulsionType || undefined,
        radioFrequencyMhz: drone?.radioFrequencyMhz ?? undefined,
    };
}

interface AddDroneModalProps {
    isOpen: boolean;
    droneToEdit?: Drone | null;
    onClose: () => void;
    onSubmit: (payload: CreateDronePayload | UpdateDronePayload, id?: string) => Promise<unknown>;
}

export function AddDroneModal({ isOpen, droneToEdit, onClose, onSubmit }: AddDroneModalProps) {
    const t = useTranslations("drones.form");
    const tDrones = useTranslations("drones");
    const tCommon = useTranslations("common");
    const locale = useLocale() as AppLocale;
    const { data: hubs = [] } = useHubsAll();
    const { data: organizations = [] } = useOrganizationsAll(isOpen);
    const [loading, setLoading] = useState(false);
    const [showAdvanced, setShowAdvanced] = useState(false);
    const [showRegulatory, setShowRegulatory] = useState(false);

    const {
        register,
        handleSubmit,
        reset,
        control,
        setValue,
        setError,
        formState: { errors },
    } = useForm<DroneFormPayload>({
        resolver: zodResolver(
            droneToEdit ? updateDroneBody : createDroneBody
        ) as Resolver<DroneFormPayload>,
        defaultValues: buildDroneFormValues(droneToEdit),
    });

    useEffect(() => {
        if (!isOpen) return;
        reset(buildDroneFormValues(droneToEdit));
    }, [isOpen, droneToEdit, reset]);

    const currentOwnerId = useWatch({ control, name: "ownerId" });
    useEffect(() => {
        if (isOpen && !droneToEdit && !currentOwnerId && organizations.length === 1) {
            setValue("ownerId", organizations[0].id);
        }
    }, [isOpen, droneToEdit, currentOwnerId, organizations, setValue]);

    const rawCruisePower = useWatch({ control, name: "cruisePowerW" });
    const rawCruiseSpeed = useWatch({ control, name: "cruiseSpeedMs" });
    const watchedCruisePower = rawCruisePower ?? DRONE_PHYSICS_DEFAULTS.cruisePowerW;
    const watchedCruiseSpeed = rawCruiseSpeed ?? DRONE_PHYSICS_DEFAULTS.cruiseSpeedMs;

    const hasAdvancedErrors = Boolean(
        errors.hoverPowerW ||
        errors.cruisePowerW ||
        errors.cruiseSpeedMs ||
        errors.batteryHealthPct ||
        errors.windToleranceMs
    );
    const isAdvancedExpanded = showAdvanced || hasAdvancedErrors;

    const hasRegulatoryErrors = Boolean(
        errors.cta2063SerialNumber ||
        errors.vnRegistrationId ||
        errors.mtowKg ||
        errors.registrationAuthority ||
        errors.trackingDeviceId ||
        errors.propulsionType ||
        errors.radioFrequencyMhz
    );
    const isRegulatoryExpanded = showRegulatory || hasRegulatoryErrors;

    const handleCloseModal = () => {
        setShowAdvanced(false);
        setShowRegulatory(false);
        onClose();
    };

    const onFormSubmit = async (data: DroneFormPayload) => {
        try {
            setLoading(true);
            const commonFields = {
                homeHubId: data.homeHubId || undefined,
                batteryCapacityWh: data.batteryCapacityWh,
                maxPayload: data.maxPayload,
                hoverPowerW: data.hoverPowerW,
                cruisePowerW: data.cruisePowerW,
                cruiseSpeedMs: data.cruiseSpeedMs,
                batteryHealthPct: data.batteryHealthPct,
                windToleranceMs: data.windToleranceMs,
                cta2063SerialNumber: data.cta2063SerialNumber?.trim()
                    ? data.cta2063SerialNumber.trim().toUpperCase()
                    : undefined,
                vnRegistrationId: data.vnRegistrationId?.trim()
                    ? data.vnRegistrationId.trim().toUpperCase()
                    : undefined,
                mtowKg: data.mtowKg,
                registrationAuthority: data.registrationAuthority,
                trackingDeviceId: data.trackingDeviceId?.trim() || undefined,
                propulsionType: data.propulsionType?.trim() || undefined,
                radioFrequencyMhz: data.radioFrequencyMhz,
            };

            if (droneToEdit) {
                const payload: UpdateDronePayload = {
                    ...commonFields,
                    status: data.status,
                };
                await onSubmit(payload, droneToEdit.id);
            } else {
                const payload: CreateDronePayload = {
                    ...commonFields,
                    ownerId: data.ownerId || undefined,
                    registrationNumber: data.registrationNumber?.toUpperCase(),
                    manufacturer: data.manufacturer.trim(),
                    model: data.model.trim(),
                };
                await onSubmit(payload);
            }
            handleCloseModal();
        } catch (err: unknown) {
            const parsed = parseApiError(err, tDrones("registerError"));
            if (Object.keys(parsed.fieldErrors).length > 0) {
                Object.entries(parsed.fieldErrors).forEach(([field, msg]) => {
                    setError(field as Path<DroneFormPayload>, { message: msg });
                });
            }
        } finally {
            setLoading(false);
        }
    };

    return (
        <Modal
            isOpen={isOpen}
            onClose={handleCloseModal}
            title={droneToEdit ? tDrones("editDrone") : tDrones("registerDrone")}
            maxWidth="520px"
            onSubmit={handleSubmit(onFormSubmit)}
            loading={loading}
            submitText={droneToEdit ? tCommon("saveChanges") : tDrones("registerDrone")}
            loadingText={tCommon("saving")}
        >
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

            <div className="rounded-md border border-[var(--color-border-default)] bg-[var(--color-surface-subtle)]">
                <button
                    type="button"
                    aria-expanded={isAdvancedExpanded}
                    onClick={() => setShowAdvanced((prev) => !prev)}
                    className="min-h-11 lg:min-h-0 w-full px-3.5 py-2.5 flex items-center justify-between gap-2 text-left rounded-md hover:bg-[var(--color-surface-card)]/70 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--color-accent)] transition-colors cursor-pointer"
                >
                    <span className="text-[13px] font-semibold text-[var(--color-text-primary)]">
                        {t("advancedTitle")}
                    </span>
                    <div className="flex items-center gap-2 shrink-0">
                        <span className="px-2 py-0.5 rounded bg-white border border-[var(--color-border-default)] text-[11px] font-mono text-slate-600">
                            {watchedCruiseSpeed} m/s · {watchedCruisePower}W
                        </span>
                        {isAdvancedExpanded ? (
                            <ChevronDown className="w-4 h-4 text-slate-500" />
                        ) : (
                            <ChevronRight className="w-4 h-4 text-slate-500" />
                        )}
                    </div>
                </button>

                {isAdvancedExpanded && (
                    <div className="px-3.5 pb-3.5 pt-3 border-t border-[var(--color-border-default)] flex flex-col gap-3.5 bg-[var(--color-surface-subtle)]">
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
                                {...register("cruiseSpeedMs", {
                                    setValueAs: optionalNumberValueAs,
                                })}
                            />
                            <FormInput
                                id="windToleranceMs"
                                label={t("windToleranceMs")}
                                type="number"
                                step="any"
                                min={1}
                                placeholder="12"
                                error={errors.windToleranceMs?.message}
                                {...register("windToleranceMs", {
                                    setValueAs: optionalNumberValueAs,
                                })}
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
                                {...register("batteryHealthPct", {
                                    setValueAs: optionalNumberValueAs,
                                })}
                            />
                        </div>
                    </div>
                )}
            </div>

            <div className="rounded-md border border-[var(--color-border-default)] bg-[var(--color-surface-subtle)]">
                <button
                    type="button"
                    aria-expanded={isRegulatoryExpanded}
                    onClick={() => setShowRegulatory((prev) => !prev)}
                    className="min-h-11 lg:min-h-0 w-full px-3.5 py-2.5 flex items-center justify-between gap-2 text-left rounded-md hover:bg-[var(--color-surface-card)]/70 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--color-accent)] transition-colors cursor-pointer"
                >
                    <span className="text-[13px] font-semibold text-[var(--color-text-primary)]">
                        {t("regulatoryTitle")}
                    </span>
                    <div className="flex items-center gap-2 shrink-0">
                        {isRegulatoryExpanded ? (
                            <ChevronDown className="w-4 h-4 text-slate-500" aria-hidden="true" />
                        ) : (
                            <ChevronRight className="w-4 h-4 text-slate-500" aria-hidden="true" />
                        )}
                    </div>
                </button>

                {isRegulatoryExpanded && (
                    <div className="px-3.5 pb-3.5 pt-3 border-t border-[var(--color-border-default)] flex flex-col gap-3.5 bg-[var(--color-surface-subtle)]">
                        <div className="form-row-2">
                            <FormInput
                                id="cta2063SerialNumber"
                                label={t("cta2063SerialNumber")}
                                placeholder={t("cta2063Placeholder")}
                                error={errors.cta2063SerialNumber?.message}
                                {...register("cta2063SerialNumber", {
                                    setValueAs: optionalStringValueAs,
                                })}
                            />
                            <FormInput
                                id="vnRegistrationId"
                                label={t("vnRegistrationId")}
                                placeholder={t("vnRegPlaceholder")}
                                error={errors.vnRegistrationId?.message}
                                {...register("vnRegistrationId", {
                                    setValueAs: optionalStringValueAs,
                                })}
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
                                                    val === AUTO_AUTHORITY_SENTINEL
                                                        ? undefined
                                                        : val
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
                                {...register("trackingDeviceId", {
                                    setValueAs: optionalStringValueAs,
                                })}
                            />
                            <FormInput
                                id="propulsionType"
                                label={t("propulsionType")}
                                placeholder={t("propulsionPlaceholder")}
                                error={errors.propulsionType?.message}
                                {...register("propulsionType", {
                                    setValueAs: optionalStringValueAs,
                                })}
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
                            {...register("radioFrequencyMhz", {
                                setValueAs: optionalNumberValueAs,
                            })}
                        />
                    </div>
                )}
            </div>
        </Modal>
    );
}
