package com.utm.registry.airspace.api.viewmodel.zone;

import com.utm.registry.airspace.domain.model.AirspaceAuthorityPurpose;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Size;

@Schema(description = "Competent authority metadata for authorization, notification, or information (EUROCAE ED-269 UASZoneAuthority)")
public record AirspaceZoneAuthorityVm(
        @Schema(description = "Authority name", example = "Air Defence and Air Force Command")
        @Size(max = 200, message = "Authority name must not exceed 200 characters")
        String name,

        @Schema(description = "Responsible service or unit", example = "Airspace Operations Control")
        @Size(max = 200, message = "Authority service must not exceed 200 characters")
        String service,

        @Schema(description = "Contact email")
        String email,

        @Schema(description = "Primary contact person or desk")
        @Size(max = 200, message = "Contact name must not exceed 200 characters")
        String contactName,

        @Schema(description = "Official portal or guidance URL")
        String siteUrl,

        @Schema(description = "Contact phone number")
        @Size(max = 200, message = "Phone must not exceed 200 characters")
        String phone,

        @Schema(description = "Authority contact purpose: authorization | notification | information")
        AirspaceAuthorityPurpose purpose,

        @Schema(description = "Minimum advance notice or lead interval (ISO-8601 duration, e.g. PT24H or P7D)", example = "P7D")
        String intervalBefore
) {
}
