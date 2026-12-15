package com.utm.safety.emergency.application;

import com.utm.safety.emergency.api.viewmodel.blackbox.BlackboxEntryPostVm;
import com.utm.safety.emergency.api.viewmodel.blackbox.BlackboxEntryVm;
import org.springframework.stereotype.Service;

import java.time.ZonedDateTime;
import java.util.List;

@Service
public class BlackboxServiceImpl implements BlackboxService {

    private final BlackboxRecordingUseCase blackboxUseCase;

    public BlackboxServiceImpl(BlackboxRecordingUseCase blackboxUseCase) {
        this.blackboxUseCase = blackboxUseCase;
    }

    @Override
    public BlackboxEntryVm recordEntry(BlackboxEntryPostVm postVm) {
        return blackboxUseCase.recordEntry(postVm);
    }

    @Override
    public List<BlackboxEntryVm> getIncidentBlackbox(String incidentId, ZonedDateTime from, ZonedDateTime to) {
        return blackboxUseCase.getIncidentBlackbox(incidentId, from, to);
    }

    @Override
    public List<BlackboxEntryVm> getFlightBlackbox(String flightId, ZonedDateTime from, ZonedDateTime to, int limit) {
        return blackboxUseCase.getFlightBlackbox(flightId, from, to, limit);
    }
}
