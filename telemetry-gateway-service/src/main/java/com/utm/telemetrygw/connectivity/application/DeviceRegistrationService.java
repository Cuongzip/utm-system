package com.utm.telemetrygw.connectivity.application;

import com.utm.telemetrygw.connectivity.api.viewmodel.device.DeviceHeartbeatPostVm;
import com.utm.telemetrygw.connectivity.api.viewmodel.device.DeviceRegistrationListVm;
import com.utm.telemetrygw.connectivity.api.viewmodel.device.DeviceRegistrationPostVm;
import com.utm.telemetrygw.connectivity.api.viewmodel.device.DeviceRegistrationVm;
import com.utm.telemetrygw.connectivity.api.viewmodel.device.HeartbeatResultVm;
import com.utm.telemetrygw.connectivity.api.viewmodel.device.RevokeResultVm;
import com.utm.telemetrygw.connectivity.domain.model.DeviceConnectionStatus;
import com.utm.telemetrygw.connectivity.infrastructure.persistence.entity.DeviceRegistration;

import java.util.List;

public interface DeviceRegistrationService {

    DeviceRegistrationVm registerDevice(DeviceRegistrationPostVm postVm);

    DeviceRegistrationListVm getDevices(DeviceConnectionStatus connectionStatus, String search, int limit, int offset);

    DeviceRegistrationListVm getDevices(DeviceConnectionStatus connectionStatus, String hubId, String search, int limit, int offset);

    List<DeviceRegistrationVm> getOnlineDevices();

    DeviceRegistrationVm getDeviceById(String id);

    DeviceRegistrationVm getDeviceById(String id, boolean enrich);

    DeviceRegistration requireEntityByKey(String idOrIdentifier);

    HeartbeatResultVm processHeartbeat(String idOrIdentifier, DeviceHeartbeatPostVm heartbeatVm);

    HeartbeatResultVm disconnectDevice(String idOrIdentifier);

    RevokeResultVm revokeDeviceRegistration(String id);
}
