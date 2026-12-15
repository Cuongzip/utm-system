package com.utm.registry.drone.domain.policy;

import com.utm.commonlibrary.exception.BadRequestException;
import com.utm.registry.drone.domain.model.DroneComplianceSpec;
import com.utm.registry.drone.domain.model.MtowClass;
import com.utm.registry.drone.domain.model.RegistrationAuthority;

import java.util.Locale;
import java.util.regex.Pattern;

public final class DroneIdentifierComplianceValidator {

    private static final Pattern CTA2063_PATTERN =
            Pattern.compile("^[0-9A-HJ-NP-Z]{4}[1-9A-F][0-9A-HJ-NP-Z]{1,15}$");

    private static final Pattern VN_REG_PATTERN = Pattern.compile(
            "^(11|12|14|15|19|20|22|24|25|26|27|29|35|36|37|38|43|47|49|59|60|64|65|66|67|69|70|74|75|76|79|80|81|89|99)-[CK]-(?!0000)\\d{4}-(TN|NN)$");

    private DroneIdentifierComplianceValidator() {
    }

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
        if (isExternalOrExempt(authority)) {
            return Boolean.TRUE;
        }
        return isVnRegistrationValid(regId);
    }

    public static boolean isExternalOrExempt(RegistrationAuthority authority) {
        return authority == RegistrationAuthority.MND_EXEMPT
                || authority == RegistrationAuthority.MPS_EXEMPT
                || authority == RegistrationAuthority.FOREIGN_CAA;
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

    public static DroneComplianceSpec validateAndNormalize(DroneComplianceSpec spec) {
        if (spec == null) {
            return null;
        }
        if (spec.mtowKg() != null && spec.mtowKg() <= 0.0) {
            throw new BadRequestException("Maximum takeoff weight (mtowKg) must be positive (> 0 kg)");
        }
        if (spec.radioFrequencyMhz() != null && spec.radioFrequencyMhz() <= 0.0) {
            throw new BadRequestException("Radio frequency (radioFrequencyMhz) must be positive (> 0 MHz)");
        }

        String normalizedCta = null;
        if (spec.cta2063SerialNumber() != null && !spec.cta2063SerialNumber().isBlank()) {
            String sn = spec.cta2063SerialNumber().trim().toUpperCase(Locale.ROOT);
            if (!isCta2063Valid(sn)) {
                throw new BadRequestException(
                        "Invalid ANSI/CTA-2063-A physical serial number format or length code");
            }
            normalizedCta = sn;
        }

        String normalizedVn = null;
        RegistrationAuthority authority = spec.registrationAuthority();
        if (spec.vnRegistrationId() != null && !spec.vnRegistrationId().isBlank()) {
            String vn = spec.vnRegistrationId().trim().toUpperCase(Locale.ROOT);
            if (!isExternalOrExempt(authority) && !isVnRegistrationValid(vn)) {
                throw new BadRequestException(
                        "Invalid Circular 78/2026/TT-BCA Vietnam registration identifier format");
            }
            normalizedVn = vn;
        }

        MtowClass resolvedMtowClass = spec.mtowClass() != null
                ? spec.mtowClass()
                : (spec.mtowKg() != null ? deriveMtowClass(spec.mtowKg()) : null);
        RegistrationAuthority resolvedAuthority = authority != null
                ? authority
                : (normalizedVn != null ? inferRegistrationAuthority(normalizedVn, spec.mtowKg()) : null);

        return new DroneComplianceSpec(
                spec.mtowKg(),
                spec.radioFrequencyMhz(),
                normalizedCta,
                normalizedVn,
                resolvedMtowClass,
                resolvedAuthority);
    }
}
