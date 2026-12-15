package com.utm.flightops.fleet.application;

import com.utm.commonlibrary.constants.MessageCode;
import com.utm.commonlibrary.exception.AccessDeniedException;
import com.utm.commonlibrary.exception.BadRequestException;
import com.utm.commonlibrary.exception.DuplicatedException;
import com.utm.commonlibrary.exception.NotFoundException;
import com.utm.flightops.fleet.api.viewmodel.config.FleetConfigPostVm;
import com.utm.flightops.fleet.api.viewmodel.config.FleetConfigPutVm;
import com.utm.flightops.fleet.api.viewmodel.config.FleetConfigurationVm;
import com.utm.flightops.fleet.api.viewmodel.config.FleetThresholdsVm;
import com.utm.flightops.fleet.api.viewmodel.config.ScoringWeightsVm;
import com.utm.flightops.fleet.domain.engine.UnifiedDroneScoringEngine;
import com.utm.flightops.fleet.infrastructure.mapper.FleetMapper;
import com.utm.flightops.fleet.infrastructure.persistence.entity.FleetConfiguration;
import com.utm.flightops.fleet.infrastructure.persistence.repository.FleetConfigurationRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class FleetConfigUseCase {

    private final FleetConfigurationRepository configRepository;
    private final FleetMapper fleetMapper;
    private final UnifiedDroneScoringEngine scoringEngine;

    public FleetConfigUseCase(
            FleetConfigurationRepository configRepository,
            FleetMapper fleetMapper,
            UnifiedDroneScoringEngine scoringEngine) {
        this.configRepository = configRepository;
        this.fleetMapper = fleetMapper;
        this.scoringEngine = scoringEngine;
    }

    @Transactional
    public FleetConfigurationVm getActiveConfig() {
        return fleetMapper.toConfigVm(ensureActiveConfig());
    }

    @Transactional(readOnly = true)
    public List<FleetConfigurationVm> getAllConfigs() {
        return fleetMapper.toConfigVmList(configRepository.findAllByOrderByIsActiveDescIsPresetDescNameAsc());
    }

    @Transactional(readOnly = true)
    public FleetConfigurationVm getConfigById(String id) {
        FleetConfiguration config = configRepository.findById(id)
                .orElseThrow(() -> new NotFoundException(MessageCode.FLEET_CONFIG_NOT_FOUND, "id", id));
        return fleetMapper.toConfigVm(config);
    }

    @Transactional
    public FleetConfigurationVm createConfig(FleetConfigPostVm postVm) {
        if (postVm == null || postVm.name() == null || postVm.name().isBlank()) {
            throw new BadRequestException(MessageCode.FLEET_CONFIG_NAME_REQUIRED);
        }
        String name = postVm.name().trim();
        if (configRepository.existsByNameIgnoreCase(name)) {
            throw new DuplicatedException(MessageCode.FLEET_CONFIG_NAME_ALREADY_EXISTED, "name", name);
        }
        if (postVm.weights() != null) {
            validateWeights(postVm.weights());
        }
        FleetConfiguration config = fleetMapper.toConfigEntity(postVm, name);
        return fleetMapper.toConfigVm(configRepository.save(config));
    }

    @Transactional
    public FleetConfigurationVm updateConfig(String id, FleetConfigPutVm putVm) {
        FleetConfiguration config = configRepository.findById(id)
                .orElseThrow(() -> new NotFoundException(MessageCode.FLEET_CONFIG_NOT_FOUND, "id", id));
        if (Boolean.TRUE.equals(config.getIsPreset())) {
            throw new AccessDeniedException(MessageCode.FLEET_PRESET_IMMUTABLE);
        }
        if (putVm != null && putVm.weights() != null) {
            validateWeights(putVm.weights());
        }
        if (putVm != null && putVm.name() != null && !putVm.name().isBlank()
                && !putVm.name().trim().equalsIgnoreCase(config.getName())) {
            if (configRepository.existsByNameIgnoreCase(putVm.name().trim())) {
                throw new DuplicatedException(MessageCode.FLEET_CONFIG_NAME_ALREADY_EXISTED, "name", putVm.name().trim());
            }
            config.setName(putVm.name().trim());
        }
        if (putVm != null) {
            fleetMapper.updateConfigEntity(putVm, config);
        }
        return fleetMapper.toConfigVm(configRepository.save(config));
    }

    @Transactional
    public FleetConfigurationVm activateConfig(String id) {
        FleetConfiguration config = configRepository.findById(id)
                .orElseThrow(() -> new NotFoundException(MessageCode.FLEET_CONFIG_NOT_FOUND, "id", id));
        configRepository.deactivateAll();
        config.setIsActive(true);
        return fleetMapper.toConfigVm(configRepository.save(config));
    }

    public FleetConfiguration ensureActiveConfig() {
        return configRepository.findFirstByIsActiveTrue().orElseGet(() -> {
            FleetConfiguration fallback = new FleetConfiguration();
            fallback.setName("Balanced Mode");
            fallback.setDescription("Balance efficiency with fleet health and capability matching");
            fallback.setWeights(ScoringWeightsVm.balancedDefault());
            fallback.setThresholds(FleetThresholdsVm.balancedDefault());
            fallback.setIsPreset(true);
            fallback.setIsActive(true);
            return configRepository.save(fallback);
        });
    }

    private void validateWeights(ScoringWeightsVm weights) {
        String error = scoringEngine.validateWeights(ScoringEngineService.toWeights(weights));
        if (error != null) {
            throw new BadRequestException(error);
        }
    }
}
