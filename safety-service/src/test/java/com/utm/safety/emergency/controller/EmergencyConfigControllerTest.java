package com.utm.safety.emergency.controller;

import com.utm.safety.emergency.api.controller.EmergencyConfigController;
import com.utm.safety.emergency.domain.model.OperationMode;
import com.utm.safety.emergency.application.EmergencyConfigService;
import com.utm.safety.emergency.api.viewmodel.config.EmergencySystemConfigVm;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("Unit Tests: EmergencyConfigController")
class EmergencyConfigControllerTest {

    @Mock
    private EmergencyConfigService configService;

    @InjectMocks
    private EmergencyConfigController configController;

    @Test
    @DisplayName("getConfig returns 200 with system emergency operation mode")
    void getConfig_validRequest_returnsSystemConfig() {
        when(configService.getSystemConfig())
                .thenReturn(new EmergencySystemConfigVm(OperationMode.SUPERVISED, Map.of()));
        var res = configController.getConfig();
        assertThat(res.getStatusCode().value()).isEqualTo(200);
        assertThat(res.getBody().mode()).isEqualTo(OperationMode.SUPERVISED);
    }
}
