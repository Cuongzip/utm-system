package com.utm.drone.service;

import com.utm.commonlibrary.exception.BadRequestException;
import com.utm.drone.model.Drone;
import com.utm.drone.model.enumeration.MtowClass;
import com.utm.drone.model.enumeration.RegistrationAuthority;
import java.util.Locale;
import java.util.regex.Pattern;

public final class DroneIdentifierComplianceValidator {

    private static final Pattern CTA2063_PATTERN =
            Pattern.compile("^[0-9A-HJ-NP-Z]{4}[1-9A-F][0-9A-HJ-NP-Z]{1,15}$");

    private static final Pattern VN_REG_PATTERN = Pattern.compile(
            "^(11|12|14|15|19|20|22|24|25|26|27|29|35|36|37|38|43|47|49|59|60|64|65|66|67|69|70|74|75|76|79|80|81|89|99)-[CK]-(?!0000)\\d{4}-(TN|NN)$");

    private DroneIdentifierComplianceValidator() {}

    public static Boolean computeCta2063Compliance(String serialNumber) {
        if (serialNumber == null || serialNumber.isBlank()) {
            return null;
        }
        return isCta2063Valid(serialNumber);
    }

    public static boolean isCta2063Valid(String raw) {
        if (raw == null || raw.isBlank()) {
            return false;
        }
        String sn = raw.trim().toUpperCase(Locale.ROOT);
        if (!CTA2063_PATTERN.matcher(sn).matches()) {
            return false;
        }
        int declaredLen = Integer.parseInt(sn.substring(4, 5), 16);
        int actualMsnLen = sn.length() - 5;
        return declaredLen == actualMsnLen;
    }

    public static Boolean computeVnRegistrationCompliance(String regId) {
        return computeVnRegistrationCompliance(regId, null);
    }

    public static Boolean computeVnRegistrationCompliance(String regId, RegistrationAuthority authority) {
        if (regId == null || regId.isBlank()) {
            return null;
        }
        if (authority == RegistrationAuthority.MND_EXEMPT
                || authority == RegistrationAuthority.MPS_EXEMPT
                || authority == RegistrationAuthority.FOREIGN_CAA) {
            return Boolean.TRUE;
        }
        return isVnRegistrationValid(regId);
    }

    public static boolean isVnRegistrationValid(String raw) {
        if (raw == null || raw.isBlank()) {
            return false;
        }
        String normalized = raw.trim().toUpperCase(Locale.ROOT);
        return VN_REG_PATTERN.matcher(normalized).matches();
    }

    public static MtowClass deriveMtowClass(Double mtowKg) {
        if (mtowKg == null || mtowKg <= 0.0) {
            return null;
        }
        if (mtowKg < 0.25) {
            return MtowClass.MICRO_UNDER_250G;
        }
        if (mtowKg < 2.0) {
            return MtowClass.LIGHT_250G_2KG;
        }
        if (mtowKg < 25.0) {
            return MtowClass.MEDIUM_2KG_25KG;
        }
        if (mtowKg <= 150.0) {
            return MtowClass.HEAVY_25KG_150KG;
        }
        return MtowClass.LARGE_OVER_150KG;
    }

    public static RegistrationAuthority inferRegistrationAuthority(String vnRegistrationId, Double mtowKg) {
        if (vnRegistrationId == null || vnRegistrationId.isBlank()) {
            return null;
        }
        String norm = vnRegistrationId.trim().toUpperCase(Locale.ROOT);
        if (norm.startsWith("80-")) {
            return RegistrationAuthority.CUC_A05;
        }
        if (mtowKg != null && mtowKg < 2.0 && norm.endsWith("-TN")) {
            return RegistrationAuthority.COMMUNE_POLICE;
        }
        return RegistrationAuthority.PROVINCIAL_POLICE;
    }

    public static void validateAndNormalize(Drone drone) {
        if (drone == null) {
            return;
        }
        if (drone.getMtowKg() != null && drone.getMtowKg() <= 0.0) {
            throw new BadRequestException("Maximum takeoff weight (mtowKg) must be positive (> 0 kg)");
        }
        if (drone.getRadioFrequencyMhz() != null && drone.getRadioFrequencyMhz() <= 0.0) {
            throw new BadRequestException("Radio frequency (radioFrequencyMhz) must be positive (> 0 MHz)");
        }

        if (drone.getCta2063SerialNumber() != null) {
            if (drone.getCta2063SerialNumber().isBlank()) {
                drone.setCta2063SerialNumber(null);
            } else {
                String sn = drone.getCta2063SerialNumber().trim().toUpperCase(Locale.ROOT);
                if (!isCta2063Valid(sn)) {
                    throw new BadRequestException(
                            "Invalid ANSI/CTA-2063-A physical serial number format or length code");
                }
                drone.setCta2063SerialNumber(sn);
            }
        }

        if (drone.getVnRegistrationId() != null) {
            if (drone.getVnRegistrationId().isBlank()) {
                drone.setVnRegistrationId(null);
            } else {
                String vn = drone.getVnRegistrationId().trim().toUpperCase(Locale.ROOT);
                RegistrationAuthority auth = drone.getRegistrationAuthority();
                boolean externalOrExempt = auth == RegistrationAuthority.MND_EXEMPT
                        || auth == RegistrationAuthority.MPS_EXEMPT
                        || auth == RegistrationAuthority.FOREIGN_CAA;
                if (!externalOrExempt && !isVnRegistrationValid(vn)) {
                    throw new BadRequestException(
                            "Invalid Circular 78/2026/TT-BCA Vietnam registration identifier format");
                }
                drone.setVnRegistrationId(vn);
            }
        }

        if (drone.getMtowClass() == null && drone.getMtowKg() != null) {
            drone.setMtowClass(deriveMtowClass(drone.getMtowKg()));
        }
        if (drone.getRegistrationAuthority() == null && drone.getVnRegistrationId() != null) {
            drone.setRegistrationAuthority(
                    inferRegistrationAuthority(drone.getVnRegistrationId(), drone.getMtowKg()));
        }
    }
}
