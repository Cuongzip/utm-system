import { createRoot } from "react-dom/client";
import { StrictMode } from "react";
import { KcPage } from "./kc.gen";
import "./index.css";

import { getKcContextMock } from "./login/KcPageStory";

if (import.meta.env.DEV) {
  const params = new URLSearchParams(window.location.search);
  const pageParam = params.get("page");
  const stateParam = params.get("state");

  if (pageParam === "register.ftl") {
    const serverMessages: Record<string, string> =
      stateParam === "errors"
        ? {
            username: "Username already exists.",
            email: "Invalid email address.",
            "password-confirm": "Passwords don&#39;t match.",
          }
        : {};

    const registerContext = getKcContextMock({
      pageId: "register.ftl",
      overrides: {
        passwordPolicies: {
          length: 8,
          upperCase: 1,
          digits: 1,
          specialChars: 1,
        },
        profile: {
          attributesByName: {
            firstName: {
              name: "firstName",
              displayName: "${firstName}",
              required: false,
              readOnly: false,
              value: stateParam === "errors" ? "Nam" : "",
              annotations: {},
              html5DataAnnotations: {},
              validators: {
                length: { "ignore.empty.value": true, max: "255" },
              },
            },
            lastName: {
              name: "lastName",
              displayName: "${lastName}",
              required: false,
              readOnly: false,
              value: stateParam === "errors" ? "Nguyen" : "",
              annotations: {},
              html5DataAnnotations: {},
              validators: {
                length: { "ignore.empty.value": true, max: "255" },
              },
            },
            username: {
              name: "username",
              displayName: "${username}",
              required: true,
              readOnly: false,
              autocomplete: "username",
              value: stateParam === "errors" ? "admin" : "",
              annotations: {},
              html5DataAnnotations: {},
              validators: {
                length: { "ignore.empty.value": true, min: "3", max: "255" },
              },
            },
            email: {
              name: "email",
              displayName: "${email}",
              required: true,
              readOnly: false,
              autocomplete: "email",
              value: stateParam === "errors" ? "bad-email" : "",
              annotations: {},
              html5DataAnnotations: {},
              validators: {
                email: { "ignore.empty.value": true },
                length: { "ignore.empty.value": true, max: "255" },
              },
            },
            pilotLicense: {
              name: "pilotLicense",
              displayName: "Pilot License",
              required: false,
              readOnly: false,
              value: "",
              annotations: {},
              html5DataAnnotations: {},
              validators: {
                length: { "ignore.empty.value": true, max: "100" },
              },
            },
          },
        },
        message:
          stateParam === "errors"
            ? {
                type: "error",
                summary: "Please check the errors below.",
              }
            : undefined,
        messagesPerField: {
          existsError: (...fields: string[]) =>
            fields.some((f) => Boolean(serverMessages[f])),
          exists: (field: string) => Boolean(serverMessages[field]),
          get: (field: string) => serverMessages[field] ?? "",
          getFirstError: (...fields: string[]) =>
            fields.map((f) => serverMessages[f]).find(Boolean) ?? "",
          printIfExists: <T extends string>(field: string, text: T) =>
            serverMessages[field] ? text : undefined,
        },
      },
    });
    if (registerContext.profile.attributesByName.email?.validators) {
      delete registerContext.profile.attributesByName.email.validators.pattern;
    }
    window.kcContext = registerContext;
  } else {
    const loginServerErrors: Record<string, string> =
      stateParam === "invalid"
        ? {
            username: "Invalid username or password.",
            password: "Invalid username or password.",
          }
        : {};

    const loginBanner =
      stateParam === "disabled"
        ? {
            type: "error" as const,
            summary: "Account is disabled, contact your administrator.",
          }
        : stateParam === "warning"
          ? {
              type: "warning" as const,
              summary: "Action expired. Please continue with login now.",
            }
          : stateParam === "success"
            ? {
                type: "success" as const,
                summary: "You are logged out",
              }
            : stateParam === "info"
              ? {
                  type: "info" as const,
                  summary: "Please re-authenticate to continue",
                }
              : stateParam === "invalid"
                ? {
                    type: "error" as const,
                    summary: "Invalid username or password.",
                  }
                : undefined;

    window.kcContext = getKcContextMock({
      pageId: "login.ftl",
      overrides: {
        realm: {
          registrationAllowed: true,
          resetPasswordAllowed: true,
          rememberMe: true,
        },
        message: loginBanner,
        messagesPerField: {
          existsError: (...fields: string[]) =>
            fields.some((f) => Boolean(loginServerErrors[f])),
          exists: (field: string) => Boolean(loginServerErrors[field]),
          get: (field: string) => loginServerErrors[field] ?? "",
          getFirstError: (...fields: string[]) =>
            fields.map((f) => loginServerErrors[f]).find(Boolean) ?? "",
          printIfExists: <T extends string>(field: string, text: T) =>
            loginServerErrors[field] ? text : undefined,
        },
      },
    });
  }
}

createRoot(document.getElementById("root")!).render(
  <StrictMode>
    {!window.kcContext ? (
      <h1>No Keycloak Context</h1>
    ) : (
      <KcPage kcContext={window.kcContext} />
    )}
  </StrictMode>
);
