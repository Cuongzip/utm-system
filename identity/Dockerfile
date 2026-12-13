# syntax=docker/dockerfile:1.7

FROM node:20-alpine AS theme-builder

RUN apk add --no-cache openjdk21-jdk maven

WORKDIR /theme

COPY keycloak-theme/package.json keycloak-theme/package-lock.json ./
RUN --mount=type=cache,target=/root/.npm \
    npm ci

COPY keycloak-theme/ ./
RUN --mount=type=cache,target=/root/.m2 \
    npm run build-keycloak-theme

FROM quay.io/keycloak/keycloak:26.0.2

COPY --from=theme-builder --chown=1000:0 /theme/dist_keycloak/utm-theme.jar /opt/keycloak/providers/utm-theme.jar
COPY --chown=1000:0 --chmod=755 docker-entrypoint.sh /opt/keycloak/scripts/docker-entrypoint.sh

ENTRYPOINT ["/bin/bash", "/opt/keycloak/scripts/docker-entrypoint.sh"]
