package com.utm.intelligence.viewmodel.briefing;

import java.util.Map;

public record BriefingSectionsVm(
        Map<String, Object> weather,
        Map<String, Object> airspace,
        Map<String, Object> traffic,
        Map<String, Object> notam
) {
}
