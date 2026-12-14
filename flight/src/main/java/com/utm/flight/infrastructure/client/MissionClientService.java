package com.utm.flight.infrastructure.client;

import com.utm.flight.api.viewmodel.client.MissionBriefClientVm;

import java.util.Optional;

public interface MissionClientService {

    Optional<MissionBriefClientVm> getMissionById(String missionId);

    default Optional<String> getExecutionStatus(String executionId) {
        return Optional.empty();
    }
}
