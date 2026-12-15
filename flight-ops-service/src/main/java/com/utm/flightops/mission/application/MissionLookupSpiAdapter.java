package com.utm.flightops.mission.application;

import com.utm.flightops.flight.api.MissionLookupSpi;
import com.utm.flightops.flight.api.MissionLookupSummary;
import com.utm.flightops.flight.api.MissionLookupSummary.WaypointItem;
import com.utm.flightops.mission.infrastructure.persistence.entity.Mission;
import com.utm.flightops.mission.infrastructure.persistence.entity.MissionExecution;
import com.utm.flightops.mission.infrastructure.persistence.entity.Waypoint;
import com.utm.flightops.mission.infrastructure.persistence.repository.MissionExecutionRepository;
import com.utm.flightops.mission.infrastructure.persistence.repository.MissionRepository;
import com.utm.flightops.mission.infrastructure.persistence.repository.WaypointRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

@Service
public class MissionLookupSpiAdapter implements MissionLookupSpi {

    private final MissionRepository missionRepository;
    private final WaypointRepository waypointRepository;
    private final MissionExecutionRepository missionExecutionRepository;

    public MissionLookupSpiAdapter(
            MissionRepository missionRepository,
            WaypointRepository waypointRepository,
            MissionExecutionRepository missionExecutionRepository) {
        this.missionRepository = missionRepository;
        this.waypointRepository = waypointRepository;
        this.missionExecutionRepository = missionExecutionRepository;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<MissionLookupSummary> getMissionById(String missionId) {
        if (missionId == null || missionId.isBlank()) {
            return Optional.empty();
        }
        return missionRepository.findById(missionId.trim()).map(this::toSummary);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<String> getExecutionStatus(String executionId) {
        if (executionId == null || executionId.isBlank()) {
            return Optional.empty();
        }
        return missionExecutionRepository.findById(executionId.trim())
                .map(MissionExecution::getStatus)
                .filter(status -> status != null)
                .map(status -> status.getValue());
    }

    private MissionLookupSummary toSummary(Mission mission) {
        List<Waypoint> waypoints = waypointRepository.findByMissionIdOrderBySequenceAsc(mission.getId());
        List<WaypointItem> wpItems = waypoints.stream()
                .map(wp -> new WaypointItem(
                        wp.getSequence(),
                        wp.getLatitude(),
                        wp.getLongitude(),
                        wp.getAltitude(),
                        wp.getHoverDurationSec()))
                .toList();
        return new MissionLookupSummary(
                mission.getId(),
                mission.getCode(),
                mission.getName(),
                mission.getPayloadWeightKg(),
                mission.getDepartureHubId(),
                mission.getArrivalHubId(),
                mission.getEstimatedDistance(),
                mission.getEstimatedDuration(),
                wpItems);
    }
}
