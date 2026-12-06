import { createRoot } from "react-dom/client";
import { StrictMode } from "react";
import { KcPage } from "./kc.gen";
import "./index.css";

import { getKcContextMock } from "./login/KcPageStory";

if (import.meta.env.DEV) {
    const pageParam = new URLSearchParams(window.location.search).get("page");
    window.kcContext = getKcContextMock({
        pageId: pageParam === "register.ftl" ? "register.ftl" : "login.ftl",
        overrides: {}
    });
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
