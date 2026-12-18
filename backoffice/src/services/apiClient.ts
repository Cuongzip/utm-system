import { getStoredLocale, MESSAGES } from "@/i18n";

export const SESSION_EXPIRED_EVENT = "utm:session-expired";

export interface SessionExpiredDetail {
    redirectUrl: string;
    message: string;
}

export class ApiError extends Error {
    constructor(
        public status: number,
        message: string,
        public data?: unknown
    ) {
        super(message);
        this.name = "ApiError";
    }
}

export function cleanQueryParams<T extends object>(params?: T): Partial<T> | undefined {
    if (!params) return undefined;
    const cleaned: Record<string, unknown> = {};
    for (const [key, value] of Object.entries(params)) {
        if (value !== undefined && value !== null && value !== "" && value !== "all") {
            cleaned[key] = value;
        }
    }
    return Object.keys(cleaned).length > 0 ? (cleaned as Partial<T>) : undefined;
}

export function ensureArray<T>(res: T[] | null | undefined): T[] {
    return Array.isArray(res) ? res : [];
}

export function normalizeList<T>(res: { items?: T[]; total?: number } | T[] | null | undefined): {
    items: T[];
    total: number;
} {
    if (!res) return { items: [], total: 0 };
    if (Array.isArray(res)) {
        return { items: res, total: res.length };
    }
    return {
        items: res.items ?? [],
        total: res.total ?? res.items?.length ?? 0,
    };
}

let hasDispatchedSessionExpired = false;

export function isSessionExpiredActive(): boolean {
    return hasDispatchedSessionExpired;
}

export function resetSessionExpiredNotice(): void {
    hasDispatchedSessionExpired = false;
}

function triggerSessionRedirect(redirectUrl: string, sessionExpiredMsg: string): never {
    if (!hasDispatchedSessionExpired && typeof window !== "undefined") {
        hasDispatchedSessionExpired = true;
        window.dispatchEvent(
            new CustomEvent<SessionExpiredDetail>(SESSION_EXPIRED_EVENT, {
                detail: {
                    redirectUrl: redirectUrl || "/",
                    message: sessionExpiredMsg,
                },
            })
        );
    }
    throw new ApiError(401, sessionExpiredMsg);
}

export async function apiClient<T>(endpoint: string, options: RequestInit = {}): Promise<T> {
    const locale = getStoredLocale();
    const headers = new Headers(options.headers);
    if (!headers.has("Content-Type") && !(options.body instanceof FormData)) {
        headers.set("Content-Type", "application/json");
    }
    if (!headers.has("Accept-Language")) {
        headers.set("Accept-Language", locale);
    }

    const response = await fetch(endpoint, {
        ...options,
        headers,
    });

    const sessionExpiredMsg = MESSAGES[locale].errors.SESSION_EXPIRED_REDIRECT;

    if ((response.type === "cors" && response.redirected) || response.status === 401) {
        if (typeof window !== "undefined") {
            triggerSessionRedirect(response.url, sessionExpiredMsg);
        }
    }

    if (!response.ok) {
        let errorData: unknown;
        const text = await response.text();
        try {
            errorData = JSON.parse(text);
        } catch {
            errorData = text;
        }

        throw new ApiError(
            response.status,
            `API request failed with status ${response.status}`,
            errorData
        );
    }

    if (response.status === 204) {
        return {} as T;
    }

    const contentType = response.headers.get("content-type") || "";
    if (
        !contentType.includes("application/json") &&
        (response.url.includes("/openid-connect/auth") || response.url.includes("/login"))
    ) {
        if (typeof window !== "undefined") {
            triggerSessionRedirect(response.url, sessionExpiredMsg);
        }
    }

    const text = await response.text();
    if (!text) {
        return {} as T;
    }

    if (contentType.includes("application/json")) {
        return JSON.parse(text) as T;
    }

    try {
        return JSON.parse(text) as T;
    } catch {
        return text as unknown as T;
    }
}

export async function executeDynamicApiRequest(
    method: string,
    path: string,
    body?: Record<string, unknown>
): Promise<unknown> {
    const trimmed = path.trim();
    const normalizedPath = trimmed.startsWith("/api/v1/")
        ? trimmed
        : trimmed.startsWith("/v1/")
          ? `/api${trimmed}`
          : `/api/v1/${trimmed.replace(/^\/+/, "")}`;
    return apiClient<unknown>(normalizedPath, {
        method: method.toUpperCase(),
        ...(body && Object.keys(body).length > 0 ? { body: JSON.stringify(body) } : {}),
    });
}
