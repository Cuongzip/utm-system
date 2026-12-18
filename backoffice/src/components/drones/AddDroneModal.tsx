import { useEffect, useState } from "react";
import { useTranslations } from "next-intl";
import { useForm, useWatch, type Resolver, type Path } from "react-hook-form";
import { zodResolver } from "@hookform/resolvers/zod";
import { Modal } from "@/components/ui";
import { useHubsAll, useOrganizationsAll } from "@/hooks";
import { parseApiError } from "@/utils";
import { configureZodErrors } from "@/utils/validation/configureZodErrors";
import {
    createDroneBody,
    updateDroneBody,
} from "@/generated/registry/zod/drones-uas-management/drones-uas-management";
import {
    DRONE_PHYSICS_DEFAULTS,
    DEFAULT_DRONE_STATUS,
    isRegistrationAuthority,
    type Drone,
    type CreateDronePayload,
    type UpdateDronePayload,
    type DroneFormPayload,
} from "@/types";
import { GeneralSpecTab } from "./GeneralSpecTab";
import { PropulsionBatteryTab } from "./PropulsionBatteryTab";
import { ComplianceVnTab } from "./ComplianceVnTab";

configureZodErrors();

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
    const tDrones = useTranslations("drones");
    const tCommon = useTranslations("common");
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
        mode: "onTouched",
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

    const hasAdvancedErrors = Boolean(
        errors.hoverPowerW ||
        errors.cruisePowerW ||
        errors.cruiseSpeedMs ||
        errors.batteryHealthPct ||
        errors.windToleranceMs
    );
    const hasRegulatoryErrors = Boolean(
        errors.cta2063SerialNumber ||
        errors.vnRegistrationId ||
        errors.mtowKg ||
        errors.registrationAuthority ||
        errors.trackingDeviceId ||
        errors.propulsionType ||
        errors.radioFrequencyMhz
    );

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
                const payload: UpdateDronePayload = { ...commonFields, status: data.status };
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
            <GeneralSpecTab
                droneToEdit={droneToEdit}
                hubs={hubs}
                organizations={organizations}
                register={register}
                control={control}
                errors={errors}
            />

            <PropulsionBatteryTab
                open={showAdvanced || hasAdvancedErrors}
                onToggle={() => setShowAdvanced((prev) => !prev)}
                register={register}
                errors={errors}
            />

            <ComplianceVnTab
                open={showRegulatory || hasRegulatoryErrors}
                onToggle={() => setShowRegulatory((prev) => !prev)}
                register={register}
                control={control}
                errors={errors}
            />
        </Modal>
    );
}
