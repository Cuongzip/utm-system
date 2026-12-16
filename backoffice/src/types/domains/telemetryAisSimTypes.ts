import type {
    AdsbAircraftVm,
    AdsbFeedVm,
    ChatMessageVm,
    CopilotChatResponseVm,
    CurrentWeatherVm,
    FlightAssessmentVm,
    FlightBriefingVm,
    MetarReportVm,
    NotamFeedVm,
    ProposedActionVm,
    SigmetReportVm,
    TafReportVm,
    ToolTraceItemVm,
    WeatherAlertVm,
    WeatherForecastVm,
    WeatherGoNoGoVm,
} from "@/generated/external-ais-ai/model";
import type {
    DemoStateVm,
    GetSessionsParams,
    InjectScenarioResultVm,
    InjectScenarioVm,
    SimulationEventVm,
    SimulationSessionCreateVm,
    SimulationSessionListVm,
    SimulationSessionVm,
} from "@/generated/simulation/model";
import type {
    CaCertificateVm,
    ConnectivityStatusVm,
    DeviceCertificateBundleVm,
    DeviceCertificateVm,
    DeviceRegistrationListVm,
    DeviceRegistrationPostVm,
    DeviceRegistrationVm,
    DeviceTelemetryModeVm,
    GetDevicesParams,
    ManufacturerApiKeyCreatedVm,
    ManufacturerApiKeyPostVm,
    ManufacturerApiKeyVm,
    TelemetryModeConfigVm,
    TelemetryModePutVm,
    TelemetryRecordVm,
} from "@/generated/telemetry-gateway/model";

export type DeviceConnectionStatus = NonNullable<GetDevicesParams["connectionStatus"]>;
export type TelemetryMode = TelemetryModePutVm["mode"];
export type DeviceRegistrationPayload = DeviceRegistrationPostVm;
export type DeviceRegistration = DeviceRegistrationVm & { id: string };
export type DeviceQueryParams = GetDevicesParams;
export type DeviceRegistrationListResponse = Omit<DeviceRegistrationListVm, "items"> & {
    items?: DeviceRegistration[];
};
export type TelemetryModeConfig = TelemetryModeConfigVm;
export type SetTelemetryModePayload = TelemetryModePutVm;
export type SetTelemetryModeResponse = DeviceTelemetryModeVm;
export type ConnectivityStatusResponse = ConnectivityStatusVm;
export type CaCertificate = CaCertificateVm;
export type DeviceCertificate = DeviceCertificateVm;
export type IssuedCertificateBundle = DeviceCertificateBundleVm;
export type ApiKeyInfo = ManufacturerApiKeyVm;
export type CreateApiKeyPayload = ManufacturerApiKeyPostVm;
export type CreateApiKeyResponse = ManufacturerApiKeyCreatedVm;
export type TelemetryRecord = TelemetryRecordVm;

export type ForesightDemoState = DemoStateVm;
export type CreateSimulationSessionPayload = SimulationSessionCreateVm;
export type InjectScenarioPayload = InjectScenarioVm;
export type InjectScenarioResult = InjectScenarioResultVm;
export type SimulationSession = SimulationSessionVm & { id: string };
export type InjectScenarioType = InjectScenarioVm["scenario"];
export type SimulationEvent = SimulationEventVm;
export type SimulationSessionFilterParams = GetSessionsParams;
export type SimulationSessionList = Omit<SimulationSessionListVm, "items" | "total"> & {
    items: SimulationSession[];
    total: number;
};

export type CopilotMessage = ChatMessageVm;
export type CopilotChatResponse = CopilotChatResponseVm;
export type CopilotToolTraceItem = ToolTraceItemVm;
export type CopilotProposedAction = ProposedActionVm;
export type FlightBriefing = FlightBriefingVm;
export type FlightAssessment = FlightAssessmentVm;
export type MetarObservation = MetarReportVm;
export type TafForecast = TafReportVm;
export type SigmetAdvisory = SigmetReportVm;
export type HubCurrentWeather = CurrentWeatherVm;
export type HubForecastResponse = WeatherForecastVm;
export type HubWeatherAlert = WeatherAlertVm;
export type HubGoNoGo = WeatherGoNoGoVm;
export type NotamResponse = NotamFeedVm;
export type AdsbResponse = AdsbFeedVm;
export type AdsbAircraft = AdsbAircraftVm;
