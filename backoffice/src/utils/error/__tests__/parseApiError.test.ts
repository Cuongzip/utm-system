import { describe, expect, it } from "vitest";
import { parseApiError } from "../parseApiError";

describe("parseApiError", () => {
    it("returns default message when error is null or undefined", () => {
        expect(parseApiError(null)).toMatchObject({
            message: "An error occurred",
            cleanMessage: "An error occurred",
            fieldErrors: {},
            params: {},
        });
        expect(parseApiError(undefined, "Custom fallback").cleanMessage).toBe("Custom fallback");
    });

    it("parses structured fieldErrors with leaf alias and single-field description", () => {
        const single = parseApiError({
            response: {
                status: 400,
                data: {
                    errorCode: "VALIDATION_FAILED",
                    fieldErrors: [{ field: "serialNumber", defaultMessage: "must not be blank" }],
                },
            },
        });

        expect(single.statusCode).toBe(400);
        expect(single.errorCode).toBe("VALIDATION_FAILED");
        expect(single.fieldErrors.serialNumber).toBeTruthy();
        expect(single.description).toBe(single.fieldErrors.serialNumber);

        const nested = parseApiError({
            response: {
                status: 400,
                data: {
                    errorCode: "VALIDATION_FAILED",
                    fieldErrors: [
                        { field: "drone.serialNumber", defaultMessage: "must not be blank" },
                    ],
                },
            },
        });

        expect(nested.fieldErrors["drone.serialNumber"]).toBeTruthy();
        expect(nested.fieldErrors.serialNumber).toBe(nested.fieldErrors["drone.serialNumber"]);
    });

    it("maps known conflict error codes onto target form fields", () => {
        const result = parseApiError({
            response: {
                status: 409,
                data: {
                    errorCode: "HUB_CODE_ALREADY_EXISTED",
                    params: { code: "HUB-HN-01" },
                    detail: "Hub code already exists",
                },
            },
        });

        expect(result.statusCode).toBe(409);
        expect(result.fieldErrors.code).toBe(result.cleanMessage);
    });

    it("handles HTTP status fallbacks and network errors", () => {
        expect(parseApiError({ response: { status: 401, data: {} } }).statusCode).toBe(401);
        expect(parseApiError({ response: { status: 403, data: {} } }).statusCode).toBe(403);
        expect(parseApiError({ response: { status: 500, data: {} } }).statusCode).toBe(500);

        const netErr = parseApiError(new TypeError("Failed to fetch"));
        expect(netErr.cleanMessage.length).toBeGreaterThan(0);
    });
});
