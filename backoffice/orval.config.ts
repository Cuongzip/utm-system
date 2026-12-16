import { defineConfig } from "orval";

const SERVICES = [
    "registry",
    "telemetry-gateway",
    "flight-ops",
    "safety",
    "simulation",
    "external-ais-ai",
    "backoffice-bff",
] as const;

type OrvalConfigMap = Parameters<typeof defineConfig>[0];

function toCamelCase(slug: string): string {
    return slug.replace(/-([a-z])/g, (_, ch: string) => ch.toUpperCase());
}

const config: OrvalConfigMap = {};

for (const service of SERVICES) {
    const key = toCamelCase(service);
    const specPath = `../contracts/openapi/${service}.json`;

    config[`${key}Client`] = {
        input: {
            target: specPath,
        },
        output: {
            mode: "tags-split",
            target: `src/generated/${service}/api`,
            schemas: `src/generated/${service}/model`,
            client: "react-query",
            httpClient: "fetch",
            clean: true,
            prettier: false,
            indexFiles: true,
            override: {
                mutator: {
                    path: "./src/services/apiClient.ts",
                    name: "apiClient",
                },
                fetch: {
                    includeHttpResponseReturnType: false,
                },
                query: {
                    useQuery: true,
                    useMutation: true,
                    version: 5,
                    shouldExportHttpClient: true,
                    shouldExportQueryKey: true,
                },
            },
        },
    };

    config[`${key}Zod`] = {
        input: {
            target: specPath,
        },
        output: {
            mode: "tags-split",
            target: `src/generated/${service}/zod`,
            client: "zod",
            clean: true,
            prettier: false,
            indexFiles: true,
        },
    };
}

export default defineConfig(config);
