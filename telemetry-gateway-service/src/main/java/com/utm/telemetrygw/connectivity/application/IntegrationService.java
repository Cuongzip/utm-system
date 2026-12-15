package com.utm.telemetrygw.connectivity.application;

import com.utm.telemetrygw.connectivity.api.viewmodel.integration.IntegrationDroneRegisteredVm;
import com.utm.telemetrygw.connectivity.api.viewmodel.integration.IntegrationRegisterDronePostVm;
import com.utm.telemetrygw.connectivity.api.viewmodel.integration.IntegrationStatusVm;
import com.utm.telemetrygw.connectivity.api.viewmodel.integration.IntegrationTelemetryPostVm;
import com.utm.telemetrygw.connectivity.api.viewmodel.integration.IntegrationTelemetryResultVm;
import com.utm.telemetrygw.connectivity.api.viewmodel.integration.ManufacturerApiKeyCreatedVm;
import com.utm.telemetrygw.connectivity.api.viewmodel.integration.ManufacturerApiKeyPostVm;
import com.utm.telemetrygw.connectivity.api.viewmodel.integration.ManufacturerApiKeyVm;

import java.util.List;

public interface IntegrationService {

    ManufacturerApiKeyCreatedVm createApiKey(ManufacturerApiKeyPostVm postVm);

    List<ManufacturerApiKeyVm> listApiKeys();

    ManufacturerApiKeyVm revokeApiKey(String id);

    IntegrationTelemetryResultVm ingestManufacturerTelemetry(String rawApiKey, IntegrationTelemetryPostVm postVm);

    IntegrationDroneRegisteredVm registerManufacturerDrone(String rawApiKey, IntegrationRegisterDronePostVm postVm);

    IntegrationStatusVm getManufacturerStatus(String rawApiKey);
}
