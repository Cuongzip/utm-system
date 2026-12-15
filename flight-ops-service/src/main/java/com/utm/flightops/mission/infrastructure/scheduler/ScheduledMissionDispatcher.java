package com.utm.flightops.mission.infrastructure.scheduler;

import com.utm.flightops.mission.application.MissionExecutionService;
import com.utm.flightops.mission.infrastructure.persistence.entity.Mission;
import com.utm.flightops.mission.domain.model.MissionScheduleType;
import com.utm.flightops.mission.domain.model.MissionStatus;
import com.utm.flightops.mission.infrastructure.persistence.repository.MissionRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.support.CronExpression;
import org.springframework.stereotype.Component;

import java.time.ZonedDateTime;
import java.util.List;

@Component
@RequiredArgsConstructor
@Slf4j
public class ScheduledMissionDispatcher {

    private static final int DEFAULT_DISPATCH_GRACE_MINUTES = 30;

    private final MissionRepository missionRepository;
    private final MissionExecutionService missionExecutionService;

    @Scheduled(fixedDelay = 30000)
    public void dispatchDueMissions() {
        ZonedDateTime now = ZonedDateTime.now();
        List<Mission> dueMissions = missionRepository.findByStatusAndScheduleTypeInAndScheduledAtLessThanEqual(
                MissionStatus.SCHEDULED,
                List.of(MissionScheduleType.SCHEDULED, MissionScheduleType.RECURRING),
                now);

        for (Mission mission : dueMissions) {
            int graceMinutes = mission.getDispatchGraceMinutes() != null && mission.getDispatchGraceMinutes() > 0
                    ? mission.getDispatchGraceMinutes()
                    : DEFAULT_DISPATCH_GRACE_MINUTES;
            ZonedDateTime deadline = mission.getScheduledAt() != null
                    ? mission.getScheduledAt().plusMinutes(graceMinutes)
                    : now.plusMinutes(graceMinutes);

            if (now.isAfter(deadline)) {
                if (mission.getScheduleType() == MissionScheduleType.RECURRING
                        && mission.getRecurringPattern() != null
                        && !mission.getRecurringPattern().isBlank()) {
                    ZonedDateTime nextRun = parseNextCronRun(mission.getRecurringPattern(), now);
                    if (nextRun != null) {
                        mission.setScheduledAt(nextRun);
                        missionRepository.save(mission);
                        log.warn("Recurring mission {} ({}) missed grace window ({}m); advanced scheduledAt to {}",
                                mission.getCode(), mission.getId(), graceMinutes, nextRun);
                        continue;
                    }
                }
                mission.setStatus(MissionStatus.FAILED);
                missionRepository.save(mission);
                log.warn("Scheduled mission {} ({}) expired past dispatch grace window ({}m); marked FAILED",
                        mission.getCode(), mission.getId(), graceMinutes);
                continue;
            }

            try {
                String pilotId = (mission.getPilotId() != null && !mission.getPilotId().isBlank())
                        ? mission.getPilotId().trim()
                        : (mission.getCreatedBy() != null && !mission.getCreatedBy().isBlank()
                                ? mission.getCreatedBy()
                                : "SYSTEM_SCHEDULER");
                missionExecutionService.executeScheduledMission(mission.getId(), mission.getDroneId(), pilotId);
                log.info("Auto-dispatched scheduled mission {} ({})", mission.getCode(), mission.getId());
            } catch (Exception ex) {
                log.error("Failed to auto-dispatch scheduled mission {} ({}): {}",
                        mission.getCode(), mission.getId(), ex.getMessage());
            }
        }
    }

    private ZonedDateTime parseNextCronRun(String cronPattern, ZonedDateTime now) {
        try {
            return CronExpression.parse(cronPattern.trim()).next(now);
        } catch (IllegalArgumentException ex) {
            log.warn("Invalid recurring cron pattern '{}': {}", cronPattern, ex.getMessage());
            return null;
        }
    }
}
