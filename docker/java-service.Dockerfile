# syntax=docker/dockerfile:1.7

FROM maven:3.9.9-eclipse-temurin-21-alpine AS builder
ARG SERVICE_MODULE
ARG SERVICE_PORT=8080

WORKDIR /build

COPY pom.xml ./
COPY common-library/pom.xml ./common-library/
COPY utm-contracts/pom.xml ./utm-contracts/
COPY utm-common-starter/pom.xml ./utm-common-starter/
COPY organization/pom.xml ./organization/
COPY drone/pom.xml ./drone/
COPY hub/pom.xml ./hub/
COPY flight/pom.xml ./flight/
COPY airspace/pom.xml ./airspace/
COPY telemetry/pom.xml ./telemetry/
COPY simulation/pom.xml ./simulation/
COPY conflict/pom.xml ./conflict/
COPY alert/pom.xml ./alert/
COPY connectivity/pom.xml ./connectivity/
COPY mission/pom.xml ./mission/
COPY backoffice-bff/pom.xml ./backoffice-bff/
COPY emergency/pom.xml ./emergency/
COPY weather-ais/pom.xml ./weather-ais/
COPY fleet/pom.xml ./fleet/
COPY intelligence/pom.xml ./intelligence/

RUN --mount=type=cache,target=/root/.m2 \
    mvn -pl "${SERVICE_MODULE}" -am dependency:go-offline -DexcludeGroupIds=com.utm -B

COPY common-library/src ./common-library/src
COPY utm-contracts/src ./utm-contracts/src
COPY utm-common-starter/src ./utm-common-starter/src
COPY ${SERVICE_MODULE}/src ./${SERVICE_MODULE}/src

RUN --mount=type=cache,target=/root/.m2 \
    mvn -pl "${SERVICE_MODULE}" -am package -DskipTests -B

RUN set -eux; \
    JAR_FILE=$(find "/build/${SERVICE_MODULE}/target" -maxdepth 1 -type f -name "*.jar" ! -name "*-plain.jar" ! -name "original-*.jar" | head -n 1); \
    test -n "${JAR_FILE}"; \
    mkdir -p /build/extracted; \
    java -Djarmode=tools -jar "${JAR_FILE}" extract --layers --launcher --destination /build/extracted

FROM eclipse-temurin:21-jre-alpine AS runtime
ARG SERVICE_MODULE
ARG SERVICE_PORT=8080

RUN apk add --no-cache curl \
    && addgroup -S utm \
    && adduser -S -G utm utm

WORKDIR /app

COPY --from=builder --chown=utm:utm /build/extracted/dependencies/ ./
COPY --from=builder --chown=utm:utm /build/extracted/spring-boot-loader/ ./
COPY --from=builder --chown=utm:utm /build/extracted/snapshot-dependencies/ ./
COPY --from=builder --chown=utm:utm /build/extracted/application/ ./

USER utm

ENV SERVER_PORT=${SERVICE_PORT}
ENV SERVICE_MODULE=${SERVICE_MODULE}

EXPOSE ${SERVICE_PORT}

HEALTHCHECK --interval=15s --timeout=5s --start-period=45s --retries=5 \
    CMD curl -fsS "http://127.0.0.1:${SERVER_PORT}/actuator/health" >/dev/null 2>&1 || curl -fsS "http://127.0.0.1:${SERVER_PORT}/${SERVICE_MODULE}/actuator/health" >/dev/null 2>&1 || exit 1

ENTRYPOINT ["java", "org.springframework.boot.loader.launch.JarLauncher"]
