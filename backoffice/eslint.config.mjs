import { defineConfig, globalIgnores } from "eslint/config";
import nextVitals from "eslint-config-next/core-web-vitals";
import nextTs from "eslint-config-next/typescript";

const eslintConfig = defineConfig([
    ...nextVitals,
    ...nextTs,
    {
        files: ["src/**/*.{ts,tsx,js,jsx}", "next.config.ts"],
        rules: {
            "no-restricted-imports": [
                "error",
                {
                    patterns: [
                        {
                            group: [
                                "@/constants/apiEndpoints",
                                "**/constants/apiEndpoints",
                                "@/services/*Service",
                                "**/services/*Service",
                            ],
                            message:
                                "Manual API endpoint constants and service wrappers are retired; import generated clients from @/generated/* instead.",
                        },
                    ],
                },
            ],
            "no-restricted-syntax": [
                "error",
                {
                    selector: "Literal[value=/\\/api\\/api\\/v1/]",
                    message:
                        "Double-prefixed /api/api/v1 paths are retired; use canonical /api/v1 endpoints via generated clients.",
                },
                {
                    selector: "TemplateElement[value.raw=/\\/api\\/api\\/v1/]",
                    message:
                        "Double-prefixed /api/api/v1 paths are retired; use canonical /api/v1 endpoints via generated clients.",
                },
            ],
        },
    },
    {
        files: ["src/**/*.{ts,tsx}"],
        ignores: [
            "src/generated/**",
            "src/i18n/messages/**",
            "**/__tests__/**",
            "**/*.test.{ts,tsx}",
            "**/*.spec.{ts,tsx}",
        ],
        rules: {
            "max-lines": ["error", { max: 400, skipBlankLines: false, skipComments: false }],
        },
    },
    {
        files: ["**/createDroneEntities.ts", "**/computeAirspaceCrossings.ts"],
        rules: {
            "max-lines": ["error", { max: 500, skipBlankLines: false, skipComments: false }],
        },
    },
    globalIgnores([
        ".next/**",
        "out/**",
        "build/**",
        "next-env.d.ts",
        "public/**",
        "src/generated/**",
    ]),
]);

export default eslintConfig;
