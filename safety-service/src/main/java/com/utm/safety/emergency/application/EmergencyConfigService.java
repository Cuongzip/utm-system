package com.utm.safety.emergency.application;

import com.utm.safety.emergency.domain.model.OperationMode;
import com.utm.safety.emergency.api.viewmodel.config.ConfigValueVm;
import com.utm.safety.emergency.api.viewmodel.config.EmergencyConfigVm;
import com.utm.safety.emergency.api.viewmodel.config.EmergencySystemConfigVm;
import com.utm.safety.emergency.api.viewmodel.config.OperationModeVm;

public interface EmergencyConfigService {
    EmergencySystemConfigVm getSystemConfig();
    OperationModeVm setMode(OperationMode mode);
    EmergencyConfigVm setConfig(String key, ConfigValueVm vm);
}