# syntax=docker/dockerfile:1
# ---------------------------------------------------------------------------
# Immagine multi-stage Quarkus 3.40 LTS (`fast-jar`) a 4 layer OCI per uno
# dei 6 microservizi del monorepo, selezionato con --build-arg SERVICE.
#
#   docker build --build-arg SERVICE=auth-service \
#                -t ghcr.io/ginogipsy/sanmartino/auth-service:<versione> .
#
# Il context è la radice del repo: Maven ha bisogno del parent pom, dei
# contratti api/*.yaml e di common-observability-quarkus.
#
# Struttura Quarkus fast-jar su 4 layer OCI ordinati per frequenza di modifica:
#   1. `lib/`              dipendenze terze parti (cambia solo su bump BOM)
#   2. `quarkus-run.jar`   launcher Quarkus (cambia raramente)
#   3. `quarkus/`          bytecode build-time ArC/Panache/RESTEasy Reactive
#   4. `app/`              codice applicativo del singolo microservizio
# ---------------------------------------------------------------------------

ARG JAVA_VERSION=25
ARG MAVEN_VERSION=3.9.11

# --- Stage 1: build --------------------------------------------------------
FROM maven:${MAVEN_VERSION}-eclipse-temurin-${JAVA_VERSION} AS build
ARG SERVICE
ARG REVISION=""
RUN test -n "${SERVICE}" || (echo "--build-arg SERVICE=<modulo> è obbligatorio" >&2; exit 1)
WORKDIR /workspace

COPY . .
RUN --mount=type=cache,target=/root/.m2 \
    mvn -B -ntp \
        -Dhttp.keepAlive=false \
        -Dmaven.wagon.http.retryHandler.count=5 \
        -pl ":${SERVICE}" -am -DskipTests ${REVISION:+-Drevision=${REVISION}} package

RUN mkdir -p /extracted/lib /extracted/loader /extracted/quarkus /extracted/app \
 && cp -r "${SERVICE}/target/quarkus-app/lib" /extracted/lib/ \
 && cp "${SERVICE}/target/quarkus-app/quarkus-run.jar" /extracted/loader/ \
 && cp -r "${SERVICE}/target/quarkus-app/quarkus" /extracted/quarkus/ \
 && cp -r "${SERVICE}/target/quarkus-app/app" /extracted/app/

# --- Stage 2: runtime (UID 10001 non-root, K8s PSA `restricted` compliant) -
FROM eclipse-temurin:${JAVA_VERSION}-jre

RUN groupadd --system --gid 10001 app \
 && useradd --system --uid 10001 --gid app --no-create-home app
WORKDIR /app

COPY --from=build /extracted/lib/ ./
COPY --from=build /extracted/loader/ ./
COPY --from=build /extracted/quarkus/ ./
COPY --from=build /extracted/app/ ./

# LOG_DIR di default per Docker Compose locale; in K8s (readOnlyRootFilesystem)
# QUARKUS_LOG_FILE_ENABLED=false e i log escono su stdout in JSON ECS.
RUN mkdir logs && chown app:app logs
USER 10001

ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75.0 -XX:+ExitOnOutOfMemoryError"

# `java` come PID 1 diretto (nessun wrapper /bin/sh: gestione immediata SIGTERM).
ENTRYPOINT ["java", "-jar", "/app/quarkus-run.jar"]
