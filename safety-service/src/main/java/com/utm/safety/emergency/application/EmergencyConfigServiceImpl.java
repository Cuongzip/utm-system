package com.utm.safety.emergency.application;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utm.safety.emergency.infrastructure.mapper.EmergencyConfigMapper;
import com.utm.safety.emergency.infrastructure.persistence.entity.EmergencyConfig;
import com.utm.safety.emergency.domain.model.OperationMode;
import com.utm.safety.emergency.infrastructure.persistence.repository.EmergencyConfigRepository;
import com.utm.safety.emergency.api.viewmodel.config.ConfigValueVm;
import com.utm.safety.emergency.api.viewmodel.config.EmergencyConfigVm;
import com.utm.safety.emergency.api.viewmodel.config.EmergencySystemConfigVm;
import com.utm.safety.emergency.api.viewmodel.config.OperationModeVm;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.Map;

@Service
@RequiredArgsConstructor
@Slf4j
public class EmergencyConfigServiceImpl implements EmergencyConfigService {

    private final EmergencyConfigRepository configRepo;
    private final EmergencyConfigMapper configMapper;
    private final DecisionEngineService decisionEngineService;
    private final ObjectMapper objectMapper;

    @Override
    @Transactional(readOnly = true)
    public EmergencySystemConfigVm getSystemConfig() {
        OperationMode mode = decisionEngineService.getMode();
        Map<String, Object> configs = new HashMap<>();
        configRepo.findAll().forEach(c -> {
            try {
                configs.put(c.getKey(), objectMapper.readTree(c.getValue()));
            } catch (JsonProcessingException e) {
                configs.put(c.getKey(), c.getValue());
            }
        });
        return new EmergencySystemConfigVm(mode, configs);
    }

    @Override
    public OperationModeVm setMode(OperationMode mode) {
        decisionEngineService.setMode(mode);
        return new OperationModeVm(mode);
    }

    @Override
    @Transactional
    public EmergencyConfigVm setConfig(String key, ConfigValueVm vm) {
        String json;
        try {
            json = objectMapper.writeValueAsString(vm.value());
        } catch (JsonProcessingException e) {
            json = String.valueOf(vm.value());
        }
        final String jsonVal = json;

        EmergencyConfig config = configRepo.findByKey(key)
                .map(existing -> {
                    configMapper.updateEntityFromVm(existing, vm, jsonVal);
                    return existing;
                })
                .orElseGet(() -> configMapper.toEntity(key, vm, jsonVal));

        EmergencyConfig saved = configRepo.save(config);
        return configMapper.toVm(saved);
    }
}