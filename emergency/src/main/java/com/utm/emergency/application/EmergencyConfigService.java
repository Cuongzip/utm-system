package com.utm.emergency.application;

import com.utm.emergency.domain.model.OperationMode;
import com.utm.emergency.api.viewmodel.config.ConfigValueVm;
import com.utm.emergency.api.viewmodel.config.EmergencyConfigVm;
import com.utm.emergency.api.viewmodel.config.EmergencySystemConfigVm;
import com.utm.emergency.api.viewmodel.config.OperationModeVm;

public interface EmergencyConfigService {
    EmergencySystemConfigVm getSystemConfig();
    OperationModeVm setMode(OperationMode mode);
    EmergencyConfigVm setConfig(String key, ConfigValueVm vm);
}