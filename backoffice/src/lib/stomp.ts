import { Client, type IMessage, type StompSubscription } from "@stomp/stompjs";

export type StompServiceName = "telemetry" | "alert" | "emergency";

type StompMessageListener = (data: unknown, message: IMessage) => void;

interface SharedStompSubscription {
    stompSub: StompSubscription | null;
    listeners: Set<StompMessageListener>;
    connectionListener: (connected: boolean) => void;
}

const serviceClients = new Map<StompServiceName, Client>();
const serviceConnectionListeners = new Map<StompServiceName, Set<(connected: boolean) => void>>();
const serviceSubscriptions = new Map<StompServiceName, Map<string, SharedStompSubscription>>();

function getServiceBrokerUrl(service: StompServiceName): string {
    if (process.env.NEXT_PUBLIC_WS_URL) {
        if (service === "telemetry") {
            return process.env.NEXT_PUBLIC_WS_URL;
        }
        try {
            const parsed = new URL(process.env.NEXT_PUBLIC_WS_URL);
            const newPathname = parsed.pathname.replace(/\/telemetry\/ws$/, `/${service}/ws`);
            return `${parsed.protocol}//${parsed.host}${newPathname}`;
        } catch {
            return process.env.NEXT_PUBLIC_WS_URL.replace(/telemetry\/ws$/, `${service}/ws`);
        }
    }
    if (typeof window !== "undefined") {
        const protocol = window.location.protocol === "https:" ? "wss:" : "ws:";
        const host = window.location.hostname;
        return `${protocol}//${host}:8081/${service}/ws`;
    }
    return `ws://localhost:8081/${service}/ws`;
}

function getServiceListeners(service: StompServiceName): Set<(connected: boolean) => void> {
    let listeners = serviceConnectionListeners.get(service);
    if (!listeners) {
        listeners = new Set();
        serviceConnectionListeners.set(service, listeners);
    }
    return listeners;
}

export function getServiceClient(service: StompServiceName): Client {
    let client = serviceClients.get(service);
    if (!client) {
        client = new Client({
            brokerURL: getServiceBrokerUrl(service),
            reconnectDelay: 5000,
            heartbeatIncoming: 4000,
            heartbeatOutgoing: 4000,
            onConnect: () => {
                getServiceListeners(service).forEach((listener) => listener(true));
            },
            onDisconnect: () => {
                getServiceListeners(service).forEach((listener) => listener(false));
            },
            onStompError: (frame) => {
                console.error(`STOMP error [${service}]:`, frame.headers["message"], frame.body);
            },
            onWebSocketClose: () => {
                getServiceListeners(service).forEach((listener) => listener(false));
            },
        });
        serviceClients.set(service, client);
    }
    return client;
}

export function connectServiceStomp(service: StompServiceName, token?: string): void {
    const client = getServiceClient(service);
    if (token) {
        client.connectHeaders = {
            Authorization: `Bearer ${token}`,
            token,
        };
    }
    if (!client.active) {
        client.activate();
    }
}

function getServiceDestinationMap(service: StompServiceName): Map<string, SharedStompSubscription> {
    let destMap = serviceSubscriptions.get(service);
    if (!destMap) {
        destMap = new Map();
        serviceSubscriptions.set(service, destMap);
    }
    return destMap;
}

export function subscribeServiceStomp<T = unknown>(
    service: StompServiceName,
    destination: string,
    callback: (data: T, message: IMessage) => void
): () => void {
    const client = getServiceClient(service);
    const connectionListeners = getServiceListeners(service);
    const destMap = getServiceDestinationMap(service);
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
    const listeners = getServiceListeners(service);
    listeners.add(callback);
    const client = serviceClients.get(service);
    if (client) {
        callback(client.connected);
    } else {
        callback(false);
    }
    return () => {
        listeners.delete(callback);
    };
}
