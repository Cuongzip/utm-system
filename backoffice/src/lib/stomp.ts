import { Client, type IMessage, type StompSubscription } from "@stomp/stompjs";

export type StompServiceName = "telemetry" | "safety" | "alert" | "emergency";
export type CanonicalStompChannel = "telemetry" | "safety";

type StompMessageListener = (data: unknown, message: IMessage) => void;

interface SharedStompSubscription {
    stompSub: StompSubscription | null;
    listeners: Set<StompMessageListener>;
    connectionListener: (connected: boolean) => void;
}

const serviceClients = new Map<CanonicalStompChannel, Client>();
const serviceConnectionListeners = new Map<
    CanonicalStompChannel,
    Set<(connected: boolean) => void>
>();
const serviceSubscriptions = new Map<CanonicalStompChannel, Map<string, SharedStompSubscription>>();

export function resolveStompChannel(service: StompServiceName): CanonicalStompChannel {
    return service === "telemetry" ? "telemetry" : "safety";
}

export function resolveStompBrokerUrl(service: StompServiceName): string {
    const channel = resolveStompChannel(service);
    const configuredUrl = process.env.NEXT_PUBLIC_WS_URL?.trim();
    if (configuredUrl) {
        try {
            const parsed = new URL(configuredUrl);
            return `${parsed.protocol}//${parsed.host}/ws/${channel}`;
        } catch {
            return configuredUrl.replace(
                /\/(?:ws\/)?(?:telemetry|safety|alert|emergency)(?:\/ws)?\/?$/,
                `/ws/${channel}`
            );
        }
    }
    if (typeof window !== "undefined") {
        const protocol = window.location.protocol === "https:" ? "wss:" : "ws:";
        return `${protocol}//${window.location.host}/ws/${channel}`;
    }
    return `ws://localhost:8081/ws/${channel}`;
}

function getServiceListeners(channel: CanonicalStompChannel): Set<(connected: boolean) => void> {
    let listeners = serviceConnectionListeners.get(channel);
    if (!listeners) {
        listeners = new Set();
        serviceConnectionListeners.set(channel, listeners);
    }
    return listeners;
}

export function getServiceClient(service: StompServiceName): Client {
    const channel = resolveStompChannel(service);
    let client = serviceClients.get(channel);
    if (!client) {
        client = new Client({
            brokerURL: resolveStompBrokerUrl(channel),
            reconnectDelay: 5000,
            heartbeatIncoming: 4000,
            heartbeatOutgoing: 4000,
            onConnect: () => {
                getServiceListeners(channel).forEach((listener) => listener(true));
            },
            onDisconnect: () => {
                getServiceListeners(channel).forEach((listener) => listener(false));
            },
            onStompError: (frame) => {
                console.error(`STOMP error [${channel}]:`, frame.headers["message"], frame.body);
            },
            onWebSocketClose: () => {
                getServiceListeners(channel).forEach((listener) => listener(false));
            },
        });
        serviceClients.set(channel, client);
    }
    return client;
}

export function connectServiceStomp(service: StompServiceName): void {
    const client = getServiceClient(service);
    if (!client.active) {
        client.activate();
    }
}

function getServiceDestinationMap(
    channel: CanonicalStompChannel
): Map<string, SharedStompSubscription> {
    let destMap = serviceSubscriptions.get(channel);
    if (!destMap) {
        destMap = new Map();
        serviceSubscriptions.set(channel, destMap);
    }
    return destMap;
}

export function subscribeServiceStomp<T = unknown>(
    service: StompServiceName,
    destination: string,
    callback: (data: T, message: IMessage) => void
): () => void {
    const channel = resolveStompChannel(service);
    const client = getServiceClient(channel);
    const connectionListeners = getServiceListeners(channel);
    const destMap = getServiceDestinationMap(channel);
    const typedListener = callback as StompMessageListener;

    let entry = destMap.get(destination);
    if (!entry) {
        const shared: SharedStompSubscription = {
            stompSub: null,
            listeners: new Set(),
            connectionListener: (connected: boolean) => {
                if (connected) {
                    if (client.connected && !shared.stompSub && shared.listeners.size > 0) {
                        shared.stompSub = client.subscribe(destination, (message: IMessage) => {
                            let parsed: unknown;
                            try {
                                parsed = JSON.parse(message.body);
                            } catch {
                                parsed = message.body;
                            }
                            for (const listener of Array.from(shared.listeners)) {
                                listener(parsed, message);
                            }
                        });
                    }
                } else {
                    shared.stompSub = null;
                }
            },
        };
        entry = shared;
        destMap.set(destination, entry);
        connectionListeners.add(entry.connectionListener);
    }

    entry.listeners.add(typedListener);
    if (client.connected && !entry.stompSub) {
        entry.connectionListener(true);
    }

    return () => {
        const current = destMap.get(destination);
        if (!current) return;
        current.listeners.delete(typedListener);
        if (current.listeners.size === 0) {
            connectionListeners.delete(current.connectionListener);
            if (current.stompSub) {
                current.stompSub.unsubscribe();
                current.stompSub = null;
            }
            destMap.delete(destination);
        }
    };
}

export function onServiceStompConnectionChange(
    service: StompServiceName,
    callback: (connected: boolean) => void
): () => void {
    const channel = resolveStompChannel(service);
    const listeners = getServiceListeners(channel);
    listeners.add(callback);
    const client = serviceClients.get(channel);
    if (client) {
        callback(client.connected);
    } else {
        callback(false);
    }
    return () => {
        listeners.delete(callback);
    };
}
