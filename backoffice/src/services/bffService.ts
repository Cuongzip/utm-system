import { apiClient } from "./apiClient";
import { API_ENDPOINTS } from "@/constants/apiEndpoints";
import type {
    AuthCapabilitiesResponse,
    DashboardSnapshotResponse,
    FlightReplayDossierResponse,
    LiveAlertsFeedResponse,
} from "@/types";

export const bffService = {
    getLiveAlertsFeed: async (): Promise<LiveAlertsFeedResponse> => {
        return apiClient<LiveAlertsFeedResponse>(API_ENDPOINTS.BFF.LIVE_ALERTS_FEED);
    },

    getFlightReplayDossier: async (flightId: string): Promise<FlightReplayDossierResponse> => {
        return apiClient<FlightReplayDossierResponse>(
            API_ENDPOINTS.BFF.FLIGHT_REPLAY_DOSSIER(flightId)
        );
    },

    getDashboardSnapshot: async (): Promise<DashboardSnapshotResponse> => {
        return apiClient<DashboardSnapshotResponse>(API_ENDPOINTS.BFF.DASHBOARD_SNAPSHOT);
    },

    getAuthCapabilities: async (): Promise<AuthCapabilitiesResponse> => {
        return apiClient<AuthCapabilitiesResponse>(API_ENDPOINTS.BFF.AUTH_CAPABILITIES);
    },
};
