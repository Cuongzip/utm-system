package com.utm.registry.airspace.domain.engine;

import com.utm.registry.airspace.domain.model.AirspaceReason;
import com.utm.registry.airspace.domain.model.AirspaceRestriction;
import com.utm.registry.airspace.domain.model.AirspaceZoneType;
import com.utm.registry.airspace.domain.model.EvaluatedViolation;
import com.utm.registry.airspace.domain.model.ParsedSchedule;
import com.utm.registry.airspace.domain.model.VerticalReferenceType;
import com.utm.registry.airspace.domain.model.ZonePolicyProfile;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Pure Domain Tests: Ed269RestrictionPolicy & AirspaceScheduleEvaluator")
class Ed269RestrictionPolicyTest {

    private final Ed269RestrictionPolicy policy = new Ed269RestrictionPolicy(new AirspaceScheduleEvaluator());

    @Test
    @DisplayName("resolveEffectiveRestriction applies rule flag overrides and ED-269 zoneType defaults")
    void resolveEffectiveRestriction_appliesRulesAndDefaults() {
        assertThat(policy.resolveEffectiveRestriction(
                AirspaceRestriction.NO_RESTRICTION, AirspaceZoneType.HUB_CORRIDOR, Map.of("prohibited", true)))
                .isEqualTo(AirspaceRestriction.PROHIBITED);
        assertThat(policy.resolveEffectiveRestriction(
                AirspaceRestriction.NO_RESTRICTION, AirspaceZoneType.HUB_CORRIDOR, Map.of("authorizationRequired", "true")))
                .isEqualTo(AirspaceRestriction.REQ_AUTHORISATION);
        assertThat(policy.resolveEffectiveRestriction(null, AirspaceZoneType.RESTRICTED, null))
                .isEqualTo(AirspaceRestriction.REQ_AUTHORISATION);
    }

    @Test
    @DisplayName("evaluateZonePoint flags prohibited, conditional, ceiling, and corridor floor violations accurately")
    void evaluateZonePoint_evaluatesAllRestrictionModes() {
        ZonePolicyProfile prohibited = new ZonePolicyProfile(
                "z1", "Palace NFZ", AirspaceZoneType.NO_FLY_ZONE, 0.0, 120.0,
                AirspaceRestriction.PROHIBITED, AirspaceReason.SENSITIVE, VerticalReferenceType.AGL,
                null, null, ParsedSchedule.ALWAYS_ACTIVE);
        Optional<EvaluatedViolation> insideNfz = policy.evaluateZonePoint(prohibited, 60.0, false, false, false);
        Optional<EvaluatedViolation> overNfz = policy.evaluateZonePoint(prohibited, 150.0, false, false, false);

        assertThat(insideNfz).isPresent();
        assertThat(insideNfz.get().severity()).isEqualTo("critical");
        assertThat(overNfz).isEmpty();

        ZonePolicyProfile corridor = new ZonePolicyProfile(
                "z2", "River Corridor", AirspaceZoneType.HUB_CORRIDOR, 20.0, 120.0,
                AirspaceRestriction.NO_RESTRICTION, AirspaceReason.AIR_TRAFFIC, VerticalReferenceType.AGL,
                null, null, ParsedSchedule.ALWAYS_ACTIVE);
        assertThat(policy.evaluateZonePoint(corridor, 10.0, false, false, false)).isPresent();
        assertThat(policy.evaluateZonePoint(corridor, 10.0, true, false, false)).isEmpty();
        assertThat(policy.evaluateZonePoint(corridor, 130.0, true, false, false)).isPresent();
    }

    @Test
    @DisplayName("isEffectiveInWindow handles overnight wrap-around schedule across midnight boundary")
    void isEffectiveInWindow_overnightSchedule_evaluatesAcrossMidnight() {
        ParsedSchedule overnight = policy.parseSchedule(Map.of(
                "daysOfWeek", List.of("FRI"),
                "startTime", "22:00",
                "endTime", "06:00",
                "timezone", "UTC"));
        assertThat(policy.isEffectiveInWindow(
                null, null, overnight,
                ZonedDateTime.parse("2026-11-28T02:00:00Z"),
                ZonedDateTime.parse("2026-11-28T03:00:00Z"),
                ZonedDateTime.parse("2026-11-28T02:00:00Z"))).isTrue();
        assertThat(policy.isEffectiveInWindow(
                null, null, overnight,
                ZonedDateTime.parse("2026-11-29T02:00:00Z"),
                ZonedDateTime.parse("2026-11-29T03:00:00Z"),
                ZonedDateTime.parse("2026-11-29T02:00:00Z"))).isFalse();
    }
}
