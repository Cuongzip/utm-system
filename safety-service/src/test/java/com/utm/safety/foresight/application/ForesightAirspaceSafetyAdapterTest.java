package com.utm.safety.foresight.application;

import com.utm.contracts.common.DegradedData;
import com.utm.safety.foresight.api.viewmodel.client.AirspaceCheckPathClientVm;
import com.utm.safety.foresight.api.viewmodel.client.AirspaceZoneClientVm;
import com.utm.safety.foresight.api.viewmodel.client.GeoJsonPolygonClientVm;
import com.utm.safety.foresight.application.ForesightAirspaceSafetyAdapter.ResolvedZones;
import com.utm.safety.foresight.application.port.ForesightInteropPort;
import com.utm.safety.foresight.domain.model.ForesightDomainModels.GeoPoint;
import com.utm.safety.foresight.domain.model.ForesightDomainModels.RestrictedZone;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@DisplayName("Unit Tests: ForesightAirspaceSafetyAdapter Local ED-269 & Fallback")
class ForesightAirspaceSafetyAdapterTest {

    private static final Instant NOW = Instant.parse("2026-12-16T08:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

    @Test
    @DisplayName("Evaluates live active zones and return legs locally with zero outbound HTTP calls")
    void resolveActiveZones_liveSnapshot_evaluatesLocallyWithZeroHttpCalls() {
        ForesightInteropPort interop = mock(ForesightInteropPort.class);
        AirspaceZoneClientVm nfz = new AirspaceZoneClientVm(
                "nfz-1", "NFZ-1", "Central NFZ", "NO_FLY_ZONE", 0.0, 150.0, "active",
                new GeoJsonPolygonClientVm("Polygon", List.of(List.of(
                        List.of(106.705, 10.772), List.of(106.710, 10.772),
                        List.of(106.710, 10.777), List.of(106.705, 10.777),
                        List.of(106.705, 10.772)))));
        when(interop.fetchActiveAirspaceZones()).thenReturn(DegradedData.live(List.of(nfz), NOW));

        ForesightAirspaceSafetyAdapter adapter = new ForesightAirspaceSafetyAdapter(interop, CLOCK);
        ResolvedZones resolved = adapter.resolveActiveZones(interop, null);

        boolean clearPath = resolved.checker().isPathSafe(
                10.770, 106.700, 60.0, List.of(new GeoPoint(10.770, 106.712)), new GeoPoint(10.770, 106.715), resolved.zones());
        boolean returnLegBlocked = resolved.checker().isPathSafe(
                10.770, 106.700, 60.0, List.of(new GeoPoint(10.775, 106.702)), new GeoPoint(10.775, 106.713), resolved.zones());
        boolean aboveCeiling = resolved.checker().isPathSafe(
                10.770, 106.700, 180.0, List.of(new GeoPoint(10.775, 106.702)), new GeoPoint(10.775, 106.713), resolved.zones());

        assertThat(clearPath).isTrue();
        assertThat(returnLegBlocked).isFalse();
        assertThat(aboveCeiling).isTrue();

        when(interop.fetchActiveAirspaceZones()).thenReturn(DegradedData.live(List.of(), NOW));
        ResolvedZones emptyResolved = adapter.resolveActiveZones(interop, null);
        assertThat(emptyResolved.checker().isPathSafe(
                10.770, 106.700, 60.0, List.of(new GeoPoint(10.775, 106.708)), null, emptyResolved.zones())).isTrue();

        verify(interop, never()).checkAirspacePath(anyList());
    }

    @Test
    @DisplayName("Falls back to HTTP checkAirspacePath when snapshot is stale, unavailable, null, or unflattened")
    void resolveActiveZones_degradedOrUnflattened_fallsBackToHttp() {
        ForesightInteropPort interop = mock(ForesightInteropPort.class);
        when(interop.checkAirspacePath(anyList())).thenReturn(Optional.of(new AirspaceCheckPathClientVm(false, List.of())));
        ForesightAirspaceSafetyAdapter adapter = new ForesightAirspaceSafetyAdapter(interop, CLOCK);
        List<GeoPoint> wps = List.of(new GeoPoint(10.775, 106.708));

        when(interop.fetchActiveAirspaceZones()).thenReturn(DegradedData.staleCache(List.of(), List.of("airspace"), NOW));
        ResolvedZones stale = adapter.resolveActiveZones(interop, null);
        assertThat(stale.checker().isPathSafe(10.770, 106.700, 60.0, wps, null, stale.zones())).isFalse();

        when(interop.fetchActiveAirspaceZones()).thenReturn(DegradedData.unavailable("airspace"));
        ResolvedZones unavailable = adapter.resolveActiveZones(interop, null);
        assertThat(unavailable.checker().isPathSafe(10.770, 106.700, 60.0, wps, null, unavailable.zones())).isFalse();

        assertThat(adapter.isPathSafe(10.770, 106.700, 60.0, wps, null, null)).isFalse();

        RestrictedZone degenerate = new RestrictedZone(
                "bad-1", "NO_FLY_ZONE", 0.0, 200.0, "active",
                List.of(List.of(List.of(106.70, 10.77), List.of(106.71, 10.77), List.of(106.70, 10.77))));
        assertThat(adapter.isPathSafe(10.770, 106.700, 60.0, wps, null, List.of(degenerate))).isFalse();

        verify(interop, times(4)).checkAirspacePath(anyList());
    }
}
