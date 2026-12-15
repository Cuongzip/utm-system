package com.utm.simulation.simulation.application;

import com.utm.contracts.constants.MessageCode;
import com.utm.contracts.exception.NotFoundException;
import com.utm.simulation.simulation.api.viewmodel.scenario.ScenarioCatalogVm;
import com.utm.simulation.simulation.api.viewmodel.session.SimulationEventVm;
import com.utm.simulation.simulation.api.viewmodel.session.SimulationSessionListVm;
import com.utm.simulation.simulation.api.viewmodel.session.SimulationSessionVm;
import com.utm.simulation.simulation.domain.engine.EmergencyScenarioInjector;
import com.utm.simulation.simulation.domain.model.EmergencyScenarioType;
import com.utm.simulation.simulation.domain.model.SimulationStatus;
import com.utm.simulation.simulation.infrastructure.mapper.SimulationMapper;
import com.utm.simulation.simulation.infrastructure.persistence.entity.SimulationSession;
import com.utm.simulation.simulation.infrastructure.persistence.repository.SimulationEventRepository;
import com.utm.simulation.simulation.infrastructure.persistence.repository.SimulationSessionRepository;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

@Service
public class SimulationQueryUseCase {

    private final SimulationSessionRepository sessionRepository;
    private final SimulationEventRepository eventRepository;
    private final SimulationMapper simulationMapper;
    private final SimulationStatePersistenceService persistenceService;
    private final EmergencyScenarioInjector scenarioInjector;

    public SimulationQueryUseCase(
            SimulationSessionRepository sessionRepository,
            SimulationEventRepository eventRepository,
            SimulationMapper simulationMapper,
            SimulationStatePersistenceService persistenceService,
            EmergencyScenarioInjector scenarioInjector) {
        this.sessionRepository = sessionRepository;
        this.eventRepository = eventRepository;
        this.simulationMapper = simulationMapper;
        this.persistenceService = persistenceService;
        this.scenarioInjector = scenarioInjector;
    }

    @Transactional(readOnly = true)
    public SimulationSessionListVm getSessions(
            SimulationStatus status, String droneId, String flightId, String search, int limit, int offset) {
        return querySessions(status, droneId, flightId, search, limit, offset);
    }

    @Transactional(readOnly = true)
    public List<SimulationSessionVm> getAllSessions() {
        return querySessions(null, null, null, null, 0, 0).items();
    }

    @Transactional(readOnly = true)
    public List<SimulationSessionVm> getActiveSessions() {
        return sessionRepository
                .findByStatusInOrderByCreatedOnDesc(List.of(SimulationStatus.RUNNING, SimulationStatus.PAUSED)).stream()
                .map(persistenceService::syncWithRuntime)
                .map(simulationMapper::toVm)
                .toList();
    }

    @Transactional(readOnly = true)
    public SimulationSessionVm getSessionById(String id) {
        SimulationSession session = sessionRepository.findById(id)
                .orElseThrow(() -> new NotFoundException(MessageCode.SIMULATION_NOT_FOUND, "id", id));
        return simulationMapper.toVm(persistenceService.syncWithRuntime(session));
    }

    @Transactional(readOnly = true)
    public List<SimulationEventVm> getSessionEvents(String id) {
        if (!sessionRepository.existsById(id)) {
            throw new NotFoundException(MessageCode.SIMULATION_NOT_FOUND, "id", id);
        }
        return simulationMapper.toEventVmList(eventRepository.findBySessionIdOrderByCreatedOnAsc(id));
    }

    public List<ScenarioCatalogVm> getScenarioCatalog() {
        return Arrays.stream(EmergencyScenarioType.values())
                .map(type -> new ScenarioCatalogVm(
                        type.getValue(),
                        type.getDisplayName(),
                        type.getDescription(),
                        type.getDefaultSeverity(),
                        scenarioInjector.getScenarioParams(type)))
                .toList();
    }

    private SimulationSessionListVm querySessions(
            SimulationStatus status, String droneId, String flightId, String search, int limit, int offset) {
        Specification<SimulationSession> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (status != null) {
                predicates.add(cb.equal(root.get("status"), status));
            }
            if (droneId != null && !droneId.trim().isBlank()) {
                predicates.add(cb.equal(root.get("droneId"), droneId.trim()));
            }
            if (flightId != null && !flightId.trim().isBlank()) {
                predicates.add(cb.equal(root.get("flightId"), flightId.trim()));
            }
            if (search != null && !search.trim().isBlank()) {
                String searchPattern = "%" + search.trim().toLowerCase() + "%";
                predicates.add(cb.or(
                        cb.like(cb.lower(root.get("flightId")), searchPattern),
                        cb.like(cb.lower(root.get("droneId")), searchPattern),
                        cb.like(cb.lower(root.get("activeScenario")), searchPattern)));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };

        Sort sort = Sort.by(Sort.Direction.DESC, "createdOn");
        if (limit <= 0) {
            List<SimulationSessionVm> items = sessionRepository.findAll(spec, sort).stream()
                    .map(persistenceService::syncWithRuntime)
                    .map(simulationMapper::toVm)
                    .toList();
            return SimulationSessionListVm.of(items, items.size());
        }

        int pageNumber = offset > 0 ? (offset / limit) : 0;
        Pageable pageable = PageRequest.of(pageNumber, limit, sort);
        Page<SimulationSession> page = sessionRepository.findAll(spec, pageable);
        List<SimulationSessionVm> items = page.getContent().stream()
                .map(persistenceService::syncWithRuntime)
                .map(simulationMapper::toVm)
                .toList();
        return SimulationSessionListVm.of(items, page.getTotalElements());
    }
}
