package com.utm.emergency.application;

import com.utm.emergency.api.viewmodel.protocol.EmergencyProtocolPostVm;
import com.utm.emergency.api.viewmodel.protocol.EmergencyProtocolPutVm;
import com.utm.emergency.api.viewmodel.protocol.EmergencyProtocolVm;

import java.util.List;

public interface EmergencyProtocolService {
    List<EmergencyProtocolVm> getProtocols(Boolean active);
    EmergencyProtocolVm getProtocolById(String id);
    EmergencyProtocolVm createProtocol(EmergencyProtocolPostVm postVm);
    EmergencyProtocolVm updateProtocol(String id, EmergencyProtocolPutVm putVm);
}