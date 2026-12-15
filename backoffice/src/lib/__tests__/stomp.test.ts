import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import type { IMessage } from "@stomp/stompjs";

describe("stomp client URL resolution & singleton lifecycle", () => {
    const originalWsUrl = process.env.NEXT_PUBLIC_WS_URL;

    beforeEach(() => {
        vi.resetModules();
        delete process.env.NEXT_PUBLIC_WS_URL;
        window.history.replaceState({}, "", "http://localhost:3000/dashboard");
    });

    afterEach(() => {
        if (originalWsUrl === undefined) {
            delete process.env.NEXT_PUBLIC_WS_URL;
        } else {
            process.env.NEXT_PUBLIC_WS_URL = originalWsUrl;
        }
        vi.restoreAllMocks();
    });

    it("resolves same-origin /ws/telemetry and /ws/safety URLs on http", async () => {
        const { resolveStompBrokerUrl } = await import("../stomp");

        expect(resolveStompBrokerUrl("telemetry")).toBe("ws://localhost:3000/ws/telemetry");
        expect(resolveStompBrokerUrl("safety")).toBe("ws://localhost:3000/ws/safety");
        expect(resolveStompBrokerUrl("alert")).toBe("ws://localhost:3000/ws/safety");
        expect(resolveStompBrokerUrl("emergency")).toBe("ws://localhost:3000/ws/safety");
    });

    it("normalizes NEXT_PUBLIC_WS_URL for both canonical and legacy paths", async () => {
        process.env.NEXT_PUBLIC_WS_URL = "wss://utm.example.com:8443/telemetry/ws";
        const { resolveStompBrokerUrl } = await import("../stomp");

        expect(resolveStompBrokerUrl("telemetry")).toBe("wss://utm.example.com:8443/ws/telemetry");
        expect(resolveStompBrokerUrl("safety")).toBe("wss://utm.example.com:8443/ws/safety");
        expect(resolveStompBrokerUrl("alert")).toBe("wss://utm.example.com:8443/ws/safety");
        expect(resolveStompBrokerUrl("emergency")).toBe("wss://utm.example.com:8443/ws/safety");
    });

    it("shares a single /ws/safety STOMP Client singleton across safety, alert, and emergency", async () => {
        const { getServiceClient } = await import("../stomp");

        const telemetryClient = getServiceClient("telemetry");
        const safetyClient = getServiceClient("safety");
        const alertClient = getServiceClient("alert");
        const emergencyClient = getServiceClient("emergency");

        expect(safetyClient).toBe(alertClient);
        expect(safetyClient).toBe(emergencyClient);
        expect(telemetryClient).not.toBe(safetyClient);
        expect(telemetryClient.brokerURL).toBe("ws://localhost:3000/ws/telemetry");
        expect(safetyClient.brokerURL).toBe("ws://localhost:3000/ws/safety");
    });

    it("activates client via cookie auth without setting any JWT connectHeaders", async () => {
        const { connectServiceStomp, getServiceClient } = await import("../stomp");

        const client = getServiceClient("telemetry");
        const activateSpy = vi.spyOn(client, "activate").mockImplementation(() => {});

        connectServiceStomp("telemetry");

        expect(activateSpy).toHaveBeenCalledTimes(1);
        expect(client.connectHeaders).toEqual({});
    });

    it("deduplicates topic subscriptions on shared safety channel and unsubscribes on last listener removal", async () => {
        const { getServiceClient, subscribeServiceStomp } = await import("../stomp");
        const client = getServiceClient("safety");

        const unsubscribeMock = vi.fn();
        let capturedHandler: ((message: IMessage) => void) | null = null;
        vi.spyOn(client, "connected", "get").mockReturnValue(true);
        const subscribeSpy = vi.spyOn(client, "subscribe").mockImplementation((_dest, cb) => {
            capturedHandler = cb;
            return { id: "sub-1", unsubscribe: unsubscribeMock };
        });

        const firstListener = vi.fn();
        const secondListener = vi.fn();

        const unsub1 = subscribeServiceStomp("alert", "/topic/alerts/live", firstListener);
        const unsub2 = subscribeServiceStomp("emergency", "/topic/alerts/live", secondListener);

        expect(subscribeSpy).toHaveBeenCalledTimes(1);
        expect(capturedHandler).not.toBeNull();

        const rawMsg = { body: JSON.stringify({ id: "alert-1", severity: "HIGH" }) } as IMessage;
        capturedHandler!(rawMsg);

        expect(firstListener).toHaveBeenCalledWith({ id: "alert-1", severity: "HIGH" }, rawMsg);
        expect(secondListener).toHaveBeenCalledWith({ id: "alert-1", severity: "HIGH" }, rawMsg);

        unsub1();
        expect(unsubscribeMock).not.toHaveBeenCalled();

        unsub2();
        expect(unsubscribeMock).toHaveBeenCalledTimes(1);
    });

    it("notifies connection listeners for alert and emergency aliases from shared safety lifecycle", async () => {
        const { getServiceClient, onServiceStompConnectionChange } = await import("../stomp");
        const safetyClient = getServiceClient("safety");

        const alertCb = vi.fn();
        const emergencyCb = vi.fn();

        const unsubAlert = onServiceStompConnectionChange("alert", alertCb);
        const unsubEmergency = onServiceStompConnectionChange("emergency", emergencyCb);

        expect(alertCb).toHaveBeenLastCalledWith(false);
        expect(emergencyCb).toHaveBeenLastCalledWith(false);

        safetyClient.onConnect({
            command: "CONNECTED",
            headers: {},
            binaryBody: new Uint8Array(),
            isBinaryBody: false,
            body: "",
        });
        expect(alertCb).toHaveBeenLastCalledWith(true);
        expect(emergencyCb).toHaveBeenLastCalledWith(true);

        safetyClient.onWebSocketClose(new Event("close"));
        expect(alertCb).toHaveBeenLastCalledWith(false);
        expect(emergencyCb).toHaveBeenLastCalledWith(false);

        unsubAlert();
        unsubEmergency();
    });
});
