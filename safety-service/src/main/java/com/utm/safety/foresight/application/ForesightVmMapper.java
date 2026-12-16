package com.utm.safety.foresight.application;

import com.utm.contracts.viewmodel.common.LocalizedMessageVm;
import com.utm.safety.foresight.api.viewmodel.AutoResolutionEventVm;
import com.utm.safety.foresight.api.viewmodel.DirectorOptionVm;
import com.utm.safety.foresight.api.viewmodel.ForesightFrameObjectVm;
import com.utm.safety.foresight.api.viewmodel.ForesightFrameVm;
import com.utm.safety.foresight.api.viewmodel.ForesightObjectVm;
import com.utm.safety.foresight.api.viewmodel.LatLonVm;
import com.utm.safety.foresight.api.viewmodel.ObjectRefVm;
import com.utm.safety.foresight.api.viewmodel.PredictedConflictVm;
import com.utm.safety.foresight.api.viewmodel.ResolutionManeuverVm;
import com.utm.safety.foresight.api.viewmodel.ScheduledManeuverVm;
import com.utm.safety.foresight.domain.model.ForesightDomainModels.AutoResolutionRecord;
import com.utm.safety.foresight.domain.model.ForesightDomainModels.ConflictSummary;
import com.utm.safety.foresight.domain.model.ForesightDomainModels.DomainLocalizedText;
import com.utm.safety.foresight.domain.model.ForesightDomainModels.ForesightAgent;
import com.utm.safety.foresight.domain.model.ForesightDomainModels.FrameSnapshot;
import com.utm.safety.foresight.domain.model.ForesightDomainModels.GeoPoint;
import com.utm.safety.foresight.domain.model.ForesightDomainModels.ManeuverOption;
import com.utm.safety.foresight.domain.model.ForesightDomainModels.ManeuverRequest;
import com.utm.safety.foresight.domain.model.ForesightDomainModels.RestrictedZone;
import com.utm.safety.foresight.domain.model.ForesightDomainModels.ScheduledManeuverSummary;
import com.utm.safety.foresight.domain.model.ForesightDomainModels.WindObservation;
import com.utm.safety.foresight.api.viewmodel.client.AirspaceZoneClientVm;
import com.utm.safety.foresight.api.viewmodel.client.MetarReportClientVm;

import java.util.List;

public final class ForesightVmMapper {

    private ForesightVmMapper() {
    }

    public static ForesightAgent toDomainAgent(ForesightObjectVm vm) {
        return new ForesightAgent(
                vm.id(), vm.kind(), vm.label(), vm.lat(), vm.lon(), vm.altitudeM(),
                vm.headingDeg(), vm.speedMps(), vm.verticalSpeedMps());
    }

    public static ForesightObjectVm toVmAgent(ForesightAgent a) {
        return new ForesightObjectVm(
                a.id(), a.kind(), a.label(), a.lat(), a.lon(), a.altitudeM(),
                a.headingDeg(), a.speedMps(), a.verticalSpeedMps());
    }

    public static ManeuverRequest toDomainManeuver(ResolutionManeuverVm vm) {
        return new ManeuverRequest(
                vm.objectId(), vm.kind(), vm.delaySec(), vm.altitudeDeltaM(),
                vm.lateralOffsetM(), vm.targetSpeedMps());
    }

    public static List<WindObservation> toDomainWinds(List<MetarReportClientVm> metars) {
        if (metars == null || metars.isEmpty()) {
            return List.of();
        }
        return metars.stream()
                .map(m -> new WindObservation(
                        m.icaoId(), m.latitude(), m.longitude(), m.windSpeedMs(), m.windGustMs()))
                .toList();
    }

    public static List<RestrictedZone> toDomainZones(List<AirspaceZoneClientVm> zones) {
        if (zones == null || zones.isEmpty()) {
            return List.of();
        }
        return zones.stream()
                .map(z -> new RestrictedZone(
                        z.id(), z.zoneType(), z.altitudeFloor(), z.altitudeCeiling(), z.status(),
                        z.geometry() != null ? z.geometry().coordinates() : null,
                        z.restriction(), z.reason(), z.verticalReference(),
                        z.effectiveStart(), z.effectiveEnd(), z.rules(), z.schedule()))
                .toList();
    }

    public static ConflictSummary toDomainConflict(PredictedConflictVm vm) {
        return new ConflictSummary(
                vm.id(),
                vm.timeToConflictSec(),
                vm.minSeparationM(),
                vm.location() != null ? new GeoPoint(vm.location().lat(), vm.location().lon()) : null,
                vm.altitudeM(),
                vm.primary() != null ? vm.primary().id() : null,
                vm.primary() != null ? vm.primary().label() : null,
                vm.secondary() != null ? vm.secondary().id() : null,
                vm.secondary() != null ? vm.secondary().label() : null,
                vm.autoResolveInSec());
    }

    public static PredictedConflictVm toVmConflict(ConflictSummary c) {
        return new PredictedConflictVm(
                c.id(),
                c.timeToConflictSec(),
                c.minSeparationM(),
                c.location() != null ? new LatLonVm(c.location().lat(), c.location().lon()) : null,
                c.altitudeM(),
                new ObjectRefVm(c.primaryId(), c.primaryLabel()),
                new ObjectRefVm(c.secondaryId(), c.secondaryLabel()),
                c.autoResolveInSec());
    }

    public static ForesightFrameVm toVmFrame(FrameSnapshot f) {
        return new ForesightFrameVm(
                f.offsetSec(),
                f.objects().stream()
                        .map(o -> new ForesightFrameObjectVm(o.id(), o.lat(), o.lon(), o.altitudeM()))
                        .toList());
    }

    public static LocalizedMessageVm toVmLocalized(DomainLocalizedText text) {
        if (text == null) {
            return null;
        }
        return text.params() == null || text.params().isEmpty()
                ? new LocalizedMessageVm(text.key(), text.defaultMessage())
                : new LocalizedMessageVm(text.key(), text.params(), text.defaultMessage());
    }

    public static DomainLocalizedText toDomainLocalized(LocalizedMessageVm vm) {
        if (vm == null) {
            return null;
        }
        return new DomainLocalizedText(vm.code(), vm.params(), vm.defaultMessage());
    }

    public static DirectorOptionVm toVmOption(ManeuverOption o) {
        return new DirectorOptionVm(
                o.kind(), o.label(), o.delaySec(), o.altitudeDeltaM(), o.lateralOffsetM(),
                o.objectId(), o.rationale(), o.sideEffects(), o.targetSpeedMps(),
                toVmLocalized(o.labelMessage()),
                toVmLocalized(o.rationaleMessage()),
                toVmLocalized(o.sideEffectsMessage()));
    }

    public static ManeuverOption toDomainOption(DirectorOptionVm o) {
        return new ManeuverOption(
                o.kind(), o.label(), o.delaySec(), o.altitudeDeltaM(), o.lateralOffsetM(),
                o.objectId(), o.rationale(), o.sideEffects(), o.targetSpeedMps(),
                toDomainLocalized(o.labelMessage()),
                toDomainLocalized(o.rationaleMessage()),
                toDomainLocalized(o.sideEffectsMessage()));
    }

    public static ScheduledManeuverVm toVmScheduledManeuver(ScheduledManeuverSummary s) {
        return new ScheduledManeuverVm(
                s.objectId(), s.flightLabel(), s.kind(), s.status(),
                s.targetAltitudeM(), s.returnCruiseAltM(),
                s.targetSpeedMps(), s.returnCruiseSpeedMps(), s.activatesInSec());
    }

    public static AutoResolutionEventVm toVmAutoResolution(AutoResolutionRecord r) {
        if (r == null) {
            return null;
        }
        return new AutoResolutionEventVm(
                r.id(), r.conflictId(), r.executedAt(), r.reason(), r.kind(), r.label(), r.targetLabel());
    }
}
