package com.utm.telemetrygw.connectivity.service;

import com.utm.commonlibrary.exception.AccessDeniedException;
import com.utm.commonlibrary.exception.NotFoundException;
import com.utm.commonlibrary.kafka.event.DroneCommandEvent;
import com.utm.telemetrygw.connectivity.api.viewmodel.certificate.CaCertificateVm;
import com.utm.telemetrygw.connectivity.api.viewmodel.certificate.DeviceCertificateBundleVm;
import com.utm.telemetrygw.connectivity.api.viewmodel.client.DroneBriefVm;
import com.utm.telemetrygw.connectivity.api.viewmodel.client.DroneCreateClientVm;
import com.utm.telemetrygw.connectivity.api.viewmodel.integration.IntegrationDroneRegisteredVm;
import com.utm.telemetrygw.connectivity.api.viewmodel.integration.IntegrationRegisterDronePostVm;
import com.utm.telemetrygw.connectivity.api.viewmodel.integration.IntegrationTelemetryPostVm;
import com.utm.telemetrygw.connectivity.api.viewmodel.integration.IntegrationTelemetryResultVm;
import com.utm.telemetrygw.connectivity.api.viewmodel.integration.ManufacturerApiKeyCreatedVm;
import com.utm.telemetrygw.connectivity.api.viewmodel.integration.ManufacturerApiKeyPostVm;
import com.utm.telemetrygw.connectivity.api.viewmodel.stats.CommandStatsVm;
import com.utm.telemetrygw.connectivity.api.viewmodel.telemetry.DeviceTelemetryModeVm;
import com.utm.telemetrygw.connectivity.application.AdaptiveRateServiceImpl;
import com.utm.telemetrygw.connectivity.application.CertificateServiceImpl;
import com.utm.telemetrygw.connectivity.application.CommandRouterServiceImpl;
import com.utm.telemetrygw.connectivity.application.ConnectivityStatsQueryService;
import com.utm.telemetrygw.connectivity.application.DeviceRegistrationService;
import com.utm.telemetrygw.connectivity.application.IntegrationServiceImpl;
import com.utm.telemetrygw.connectivity.application.ManufacturerApiKeyAuthService;
import com.utm.telemetrygw.connectivity.application.ProtocolGatewayService;
import com.utm.telemetrygw.connectivity.domain.model.DeviceConnectionStatus;
import com.utm.telemetrygw.connectivity.domain.model.DeviceRegistrationStatus;
import com.utm.telemetrygw.connectivity.domain.model.DeviceType;
import com.utm.telemetrygw.connectivity.domain.model.OutboundDroneCommand;
import com.utm.telemetrygw.connectivity.domain.model.TelemetryMode;
import com.utm.telemetrygw.connectivity.domain.policy.AdaptiveRatePolicy;
import com.utm.telemetrygw.connectivity.domain.policy.CommandPriorityPolicy;
import com.utm.telemetrygw.connectivity.infrastructure.client.DroneClientService;
import com.utm.telemetrygw.connectivity.infrastructure.kafka.CommandAckPublisher;
import com.utm.telemetrygw.connectivity.infrastructure.kafka.ConnectivityDeviceEventPublisher;
import com.utm.telemetrygw.connectivity.infrastructure.persistence.entity.DeviceCertificate;
import com.utm.telemetrygw.connectivity.infrastructure.persistence.entity.DeviceRegistration;
import com.utm.telemetrygw.connectivity.infrastructure.persistence.entity.ManufacturerApiKey;
import com.utm.telemetrygw.connectivity.infrastructure.persistence.repository.DeviceCertificateRepository;
import com.utm.telemetrygw.connectivity.infrastructure.persistence.repository.DeviceRegistrationRepository;
import com.utm.telemetrygw.connectivity.infrastructure.persistence.repository.ManufacturerApiKeyRepository;
import com.utm.telemetrygw.telemetry.api.TelemetryIngestCommand;
import com.utm.telemetrygw.telemetry.api.TelemetryIngestPort;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.kafka.core.KafkaTemplate;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("Unit Tests: Connectivity PKI, Adaptive Rate, Command Router & OEM Integration")
class ConnectivityPkiAndIntegrationTest {

    @Mock
    private DeviceRegistrationService deviceRegistrationService;

    @Mock
    private DeviceRegistrationRepository deviceRegistrationRepository;

    @Mock
    private DeviceCertificateRepository certificateRepository;

    @Mock
    private ManufacturerApiKeyRepository apiKeyRepository;

    @Mock
    private DroneClientService droneClientService;

    @Mock
    private TelemetryIngestPort telemetryIngestPort;

    @Mock
    private KafkaTemplate<String, Object> kafkaTemplate;

    @Mock
    private ProtocolGatewayService protocolGatewayService;

    private CertificateServiceImpl certificateService;
    private AdaptiveRateServiceImpl adaptiveRateService;
    private CommandRouterServiceImpl commandRouterService;
    private IntegrationServiceImpl integrationService;
    private DeviceRegistration sampleDevice;

    @BeforeEach
    void setUp() {
        certificateService = new CertificateServiceImpl(
                deviceRegistrationService, deviceRegistrationRepository, certificateRepository, null, null);
        certificateService.initializeRootCa();

        adaptiveRateService = new AdaptiveRateServiceImpl(
                deviceRegistrationService, deviceRegistrationRepository, null,
                new AdaptiveRatePolicy(), AdaptiveRateServiceImpl.DEFAULT_DOWNGRADE_DWELL_MS, java.time.Clock.systemUTC());

        ConnectivityStatsQueryService statsQueryService = new ConnectivityStatsQueryService(
                deviceRegistrationRepository, adaptiveRateService, protocolGatewayService);
        commandRouterService = new CommandRouterServiceImpl(
                deviceRegistrationRepository, statsQueryService, new CommandPriorityPolicy(),
                new CommandAckPublisher(kafkaTemplate, "utm.drone.command.acks"), protocolGatewayService);

        ManufacturerApiKeyAuthService apiKeyAuthService = new ManufacturerApiKeyAuthService(
                apiKeyRepository, null, null);
        integrationService = new IntegrationServiceImpl(
                apiKeyAuthService, deviceRegistrationRepository, droneClientService,
                telemetryIngestPort, null, null, null);

        sampleDevice = DeviceRegistration.builder()
                .id("dev-001")
                .deviceType(DeviceType.DRONE)
                .droneId("drone-001")
                .deviceIdentifier("DRONE-VN-UAV-001")
                .registrationStatus(DeviceRegistrationStatus.ACTIVE)
                .connectionStatus(DeviceConnectionStatus.ONLINE)
                .telemetryMode(TelemetryMode.NORMAL)
                .supportedProtocols(List.of("websocket"))
                .build();
    }

    @Test
    @DisplayName("Should initialize RSA-2048 Root CA and sign 90-day X.509 v3 device certificate")
    void issueDeviceCertificate_validDevice_generatesSignedPemAndFingerprint() {
        when(deviceRegistrationService.requireEntityByKey("dev-001")).thenReturn(sampleDevice);
        when(certificateRepository.findByDeviceRegistrationIdAndRevokedAtIsNull("dev-001")).thenReturn(List.of());
        when(certificateRepository.saveAndFlush(any(DeviceCertificate.class))).thenAnswer(inv -> inv.getArgument(0));

        CaCertificateVm ca = certificateService.getCaCertificate();
        DeviceCertificateBundleVm bundle = certificateService.issueDeviceCertificate("dev-001");

        assertThat(ca.commonName()).isEqualTo("UTM Root CA");
        assertThat(ca.caCertificatePem()).contains("BEGIN CERTIFICATE");
        assertThat(bundle.certificatePem()).contains("BEGIN CERTIFICATE");
        assertThat(bundle.privateKeyPem()).contains("PRIVATE KEY");
        assertThat(bundle.commonName()).isEqualTo("DRONE-VN-UAV-001");
        assertThat(bundle.fingerprint()).hasSize(64);
    }

    @Test
    @DisplayName("Should update device telemetry mode to EMERGENCY with 10 Hz rate")
    void setDeviceTelemetryMode_emergencyMode_returns10HzConfiguration() {
        when(deviceRegistrationService.requireEntityByKey("dev-001")).thenReturn(sampleDevice);
        when(deviceRegistrationRepository.save(sampleDevice)).thenReturn(sampleDevice);

        DeviceTelemetryModeVm vm = adaptiveRateService.setDeviceTelemetryMode(
                "dev-001", TelemetryMode.EMERGENCY, "Battery critical");

        assertThat(vm.telemetryMode()).isEqualTo(TelemetryMode.EMERGENCY);
        assertThat(vm.rateHz()).isEqualTo(10.0);
        assertThat(vm.intervalMs()).isEqualTo(100);
    }

    @Test
    @DisplayName("Should return current device telemetry mode with rate configuration and audit timestamp")
    void getDeviceTelemetryMode_existingDevice_returnsCurrentModeAndConfig() {
        ZonedDateTime createdAt = ZonedDateTime.parse("2026-11-27T06:00:00Z");
        ZonedDateTime modifiedAt = ZonedDateTime.parse("2026-11-27T07:15:00Z");
        sampleDevice.setTelemetryMode(TelemetryMode.ENHANCED);
        sampleDevice.setTelemetryModeReason("Terminal approach corridor");
        sampleDevice.setCreatedOn(createdAt);
        sampleDevice.setLastModifiedOn(modifiedAt);
        when(deviceRegistrationService.requireEntityByKey("drone-001")).thenReturn(sampleDevice);

        DeviceTelemetryModeVm vm = adaptiveRateService.getDeviceTelemetryMode("drone-001");

        assertThat(vm.deviceId()).isEqualTo("dev-001");
        assertThat(vm.deviceIdentifier()).isEqualTo("DRONE-VN-UAV-001");
        assertThat(vm.droneId()).isEqualTo("drone-001");
        assertThat(vm.telemetryMode()).isEqualTo(TelemetryMode.ENHANCED);
        assertThat(vm.telemetryModeReason()).isEqualTo("Terminal approach corridor");
        assertThat(vm.rateHz()).isEqualTo(2.0);
        assertThat(vm.intervalMs()).isEqualTo(500);
        assertThat(vm.updatedAt()).isEqualTo(modifiedAt);
    }

    @Test
    @DisplayName("Should default to NORMAL mode and createdOn timestamp when telemetryMode and lastModifiedOn are null")
    void getDeviceTelemetryMode_nullModeAndLastModified_defaultsToNormalAndCreatedOn() {
        ZonedDateTime createdAt = ZonedDateTime.parse("2026-11-27T06:00:00Z");
        sampleDevice.setTelemetryMode(null);
        sampleDevice.setTelemetryModeReason(null);
        sampleDevice.setCreatedOn(createdAt);
        sampleDevice.setLastModifiedOn(null);
        when(deviceRegistrationService.requireEntityByKey("dev-001")).thenReturn(sampleDevice);

        DeviceTelemetryModeVm vm = adaptiveRateService.getDeviceTelemetryMode("dev-001");

        assertThat(vm.deviceId()).isEqualTo("dev-001");
        assertThat(vm.telemetryMode()).isEqualTo(TelemetryMode.NORMAL);
        assertThat(vm.rateHz()).isEqualTo(1.0);
        assertThat(vm.intervalMs()).isEqualTo(1000);
        assertThat(vm.updatedAt()).isEqualTo(createdAt);
    }

    @Test
    @DisplayName("Should propagate NotFoundException when getting telemetry mode for unknown device key")
    void getDeviceTelemetryMode_unknownDevice_throwsNotFoundException() {
        when(deviceRegistrationService.requireEntityByKey("missing-dev"))
                .thenThrow(new NotFoundException("DEVICE_NOT_FOUND", "id", "missing-dev"));

        assertThatThrownBy(() -> adaptiveRateService.getDeviceTelemetryMode("missing-dev"))
                .isInstanceOf(NotFoundException.class);
    }

    @Test
    @DisplayName("Should route P0 emergency_stop command to connected device via ProtocolGatewayService and emit SENT ACK")
    void routeCommand_onlineDeviceEmergencyStop_routesPriorityZeroAndPublishesAck() {
        when(deviceRegistrationRepository.findByDroneIdAndRegistrationStatusNot(
                "drone-001", DeviceRegistrationStatus.REVOKED)).thenReturn(Optional.of(sampleDevice));
        when(protocolGatewayService.isDeviceConnected("dev-001")).thenReturn(true);
        when(protocolGatewayService.sendCommand(eq("dev-001"), any(OutboundDroneCommand.class)))
                .thenReturn(Optional.of("mavlink"));

        DroneCommandEvent cmd = new DroneCommandEvent(
                "cmd-001", "drone-001", "flt-001", "emergency_stop", null, null, "pending", ZonedDateTime.now());
        commandRouterService.routeCommand(cmd);

        CommandStatsVm stats = commandRouterService.getCommandStats();
        assertThat(stats.totalRouted()).isEqualTo(1L);
        assertThat(stats.pendingCount()).isEqualTo(1L);
        assertThat(stats.byPriority().get(0)).isEqualTo(1L);
        verify(kafkaTemplate, org.mockito.Mockito.atLeastOnce()).send(eq("utm.drone.command.acks"), eq("drone-001"), any());
        commandRouterService.shutdownScheduler();
    }

    @Test
    @DisplayName("Should hash API key on creation and validate X-API-Key scope during OEM telemetry ingestion")
    void createAndIngestOemTelemetry_validApiKey_forwardsTelemetryAndUpdatesDevice() {
        when(apiKeyRepository.saveAndFlush(any(ManufacturerApiKey.class))).thenAnswer(inv -> {
            ManufacturerApiKey k = inv.getArgument(0);
            k.setId("key-001");
            return k;
        });

        ManufacturerApiKeyCreatedVm created = integrationService.createApiKey(
                new ManufacturerApiKeyPostVm("DJI Bridge", "DJI", null, 30, null));
        String rawKey = created.apiKey();
        String expectedHash = IntegrationServiceImpl.sha256Hex(rawKey);

        ManufacturerApiKey stored = ManufacturerApiKey.builder()
                .id("key-001")
                .name("DJI Bridge")
                .manufacturerName("DJI")
                .keyPrefix(rawKey.substring(0, 14))
                .keyHash(expectedHash)
                .scopes(List.of("telemetry:write"))
                .isActive(true)
                .build();

        when(apiKeyRepository.findByKeyHash(expectedHash)).thenReturn(Optional.of(stored));
        when(droneClientService.getDroneById("drone-001")).thenReturn(Optional.of(
                new DroneBriefVm("drone-001", "VN-UAV-001", "DJI", "Matrice 350", "in_flight")));
        when(deviceRegistrationRepository.findByDroneIdAndRegistrationStatusNot(
                "drone-001", DeviceRegistrationStatus.REVOKED)).thenReturn(Optional.of(sampleDevice));

        IntegrationTelemetryResultVm res = integrationService.ingestManufacturerTelemetry(
                rawKey,
                new IntegrationTelemetryPostVm(
                        "drone-001", "flt-001", 10.7769, 106.7009, 80.0,
                        90.0, 14.0, 82.0, 0.0, 0.0, 90.0, 95.0, "AUTO", true, null));

        assertThat(res.success()).isTrue();
        assertThat(res.droneId()).isEqualTo("drone-001");
        assertThat(res.deviceId()).isEqualTo("dev-001");
        var captor = org.mockito.ArgumentCaptor.forClass(TelemetryIngestCommand.class);
        verify(telemetryIngestPort).ingestFromGateway(captor.capture());
        assertThat(captor.getValue().signalStrength()).isEqualTo(95.0);
        assertThat(captor.getValue().flightMode()).isEqualTo("AUTO");
        assertThat(captor.getValue().source()).isEqualTo("oem_api");
    }

    @Test
    @DisplayName("Should transition telemetry mode atomically via updateTelemetryMode without full entity save")
    void onDroneModeTransition_updatesModeWithoutOptimisticSave() {
        AdaptiveRateServiceImpl rateService = new AdaptiveRateServiceImpl(
                deviceRegistrationService, deviceRegistrationRepository, protocolGatewayService,
                new AdaptiveRatePolicy(), AdaptiveRateServiceImpl.DEFAULT_DOWNGRADE_DWELL_MS, java.time.Clock.systemUTC());
        when(deviceRegistrationRepository.findByDroneIdAndRegistrationStatusNot(
                "drone-001", DeviceRegistrationStatus.REVOKED)).thenReturn(Optional.of(sampleDevice));

        rateService.onDroneModeTransition("drone-001", TelemetryMode.EMERGENCY, "Geofence breach");

        verify(deviceRegistrationRepository).updateTelemetryMode(
                "dev-001", TelemetryMode.EMERGENCY, "Geofence breach");
        verify(deviceRegistrationRepository, org.mockito.Mockito.never()).save(any());
        verify(protocolGatewayService).pushTelemetryRate("dev-001", TelemetryMode.EMERGENCY, 10.0, 100L);
    }

    @Test
    @DisplayName("Should reject OEM telemetry when X-API-Key is missing or invalid")
    void ingestManufacturerTelemetry_invalidKey_throwsAccessDeniedException() {
        IntegrationTelemetryPostVm payload = new IntegrationTelemetryPostVm(
                "drone-001", null, 10.77, 106.70, 50.0, null, null, 90.0,
                null, null, null, null, null, null, null);

        assertThatThrownBy(() -> integrationService.ingestManufacturerTelemetry("", payload))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    @DisplayName("Should register OEM drone and map DeviceRegistration via MapStruct toOemEntity")
    void registerManufacturerDrone_newDevice_mapsAndPersistsOemDeviceRegistration() {
        String rawKey = "utm_live_oem_register_test_key_001";
        ManufacturerApiKey storedKey = ManufacturerApiKey.builder()
                .id("key-oem-99")
                .name("DJI Register")
                .manufacturerName("DJI")
                .keyPrefix(rawKey.substring(0, 14))
                .keyHash(IntegrationServiceImpl.sha256Hex(rawKey))
                .scopes(List.of("drone:register"))
                .isActive(true)
                .build();

        when(apiKeyRepository.findByKeyHash(storedKey.getKeyHash())).thenReturn(Optional.of(storedKey));
        when(droneClientService.getAllDrones()).thenReturn(List.of());
        when(droneClientService.createDrone(any(DroneCreateClientVm.class))).thenReturn(Optional.of(
                new DroneBriefVm("drone-oem-99", "VN-OEM-99", "Matrice 350", "DJI", "available")));
        when(deviceRegistrationRepository.findByDroneIdAndRegistrationStatusNot(
                "drone-oem-99", DeviceRegistrationStatus.REVOKED)).thenReturn(Optional.empty());
        when(deviceRegistrationRepository.saveAndFlush(any(DeviceRegistration.class))).thenAnswer(inv -> {
            DeviceRegistration entity = inv.getArgument(0);
            entity.setId("dev-oem-99");
            return entity;
        });

        IntegrationDroneRegisteredVm result = integrationService.registerManufacturerDrone(
                rawKey,
                new IntegrationRegisterDronePostVm(
                        "vn-oem-99",
                        "DJI",
                        "Matrice 350",
                        "SN-99",
                        "owner-1",
                        "hub-1",
                        520.0,
                        2.7,
                        45,
                        25000.0,
                        18.0));

        assertThat(result.id()).isEqualTo("drone-oem-99");
        assertThat(result.deviceId()).isEqualTo("dev-oem-99");
        assertThat(result.deviceIdentifier()).isEqualTo("OEM-VN-OEM-99");

        ArgumentCaptor<DeviceRegistration> captor = ArgumentCaptor.forClass(DeviceRegistration.class);
        verify(deviceRegistrationRepository).saveAndFlush(captor.capture());
        DeviceRegistration saved = captor.getValue();
        assertThat(saved.getDeviceType()).isEqualTo(DeviceType.DRONE);
        assertThat(saved.getDroneId()).isEqualTo("drone-oem-99");
        assertThat(saved.getHubId()).isEqualTo("hub-1");
        assertThat(saved.getDeviceIdentifier()).isEqualTo("OEM-VN-OEM-99");
        assertThat(saved.getRegistrationStatus()).isEqualTo(DeviceRegistrationStatus.ACTIVE);
        assertThat(saved.getConnectionStatus()).isEqualTo(DeviceConnectionStatus.ONLINE);
        assertThat(saved.getTelemetryMode()).isEqualTo(TelemetryMode.NORMAL);
        assertThat(saved.getSupportedProtocols()).containsExactly("rest_api");
        assertThat(saved.getMetadata()).containsExactlyInAnyOrderEntriesOf(Map.of("manufacturer", "DJI"));
        assertThat(saved.getLastSeenAt()).isNotNull();
    }

    @Test
    @DisplayName("Should emit device connected once on OEM telemetry OFFLINE->ONLINE transition and skip re-emission when already ONLINE")
    void ingestManufacturerTelemetry_offlineToOnlineTransition_emitsConnectedOnce() {
        ConnectivityDeviceEventPublisher eventPublisher = mock(ConnectivityDeviceEventPublisher.class);
        ManufacturerApiKeyAuthService apiKeyAuthService = new ManufacturerApiKeyAuthService(
                apiKeyRepository, null, null);
        IntegrationServiceImpl publisherIntegrationService = new IntegrationServiceImpl(
                apiKeyAuthService, deviceRegistrationRepository, droneClientService, telemetryIngestPort,
                null, null, eventPublisher);

        String rawKey = "utm_live_oem_presence_transition_key_01";
        ManufacturerApiKey stored = ManufacturerApiKey.builder()
                .id("key-oem-pres")
                .name("DJI Bridge")
                .manufacturerName("DJI")
                .keyPrefix(rawKey.substring(0, 14))
                .keyHash(IntegrationServiceImpl.sha256Hex(rawKey))
                .scopes(List.of("telemetry:write"))
                .isActive(true)
                .build();
        DeviceRegistration offlineDevice = DeviceRegistration.builder()
                .id("dev-oem-pres")
                .deviceType(DeviceType.DRONE)
                .droneId("drone-oem-pres")
                .deviceIdentifier("OEM-VN-PRES")
                .registrationStatus(DeviceRegistrationStatus.ACTIVE)
                .connectionStatus(DeviceConnectionStatus.OFFLINE)
                .supportedProtocols(List.of("rest_api"))
                .build();

        when(apiKeyRepository.findByKeyHash(stored.getKeyHash())).thenReturn(Optional.of(stored));
        when(droneClientService.getDroneById("drone-oem-pres")).thenReturn(Optional.of(
                new DroneBriefVm("drone-oem-pres", "VN-PRES", "DJI", "Matrice 350", "in_flight")));
        when(deviceRegistrationRepository.findByDroneIdAndRegistrationStatusNot(
                "drone-oem-pres", DeviceRegistrationStatus.REVOKED)).thenReturn(Optional.of(offlineDevice));
        when(deviceRegistrationRepository.findById("dev-oem-pres")).thenReturn(Optional.of(offlineDevice));
        when(deviceRegistrationRepository.save(any(DeviceRegistration.class))).thenAnswer(inv -> inv.getArgument(0));

        IntegrationTelemetryPostVm telemetry = new IntegrationTelemetryPostVm(
                "drone-oem-pres", "flt-pres-1", 10.7769, 106.7009, 80.0,
                90.0, 14.0, 82.0, 0.0, 0.0, 90.0, 95.0, "AUTO", true, null);

        publisherIntegrationService.ingestManufacturerTelemetry(rawKey, telemetry);
        assertThat(offlineDevice.getConnectionStatus()).isEqualTo(DeviceConnectionStatus.ONLINE);
        verify(eventPublisher, times(1)).publishDeviceConnected(offlineDevice);

        publisherIntegrationService.ingestManufacturerTelemetry(rawKey, telemetry);
        verify(eventPublisher, times(1)).publishDeviceConnected(offlineDevice);
    }
}
