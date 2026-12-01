# syntax=docker/dockerfile:1
# ---------------------------------------------------------------------------
# Immagine multi-stage ibrida di UN servizio del monorepo (Quarkus fast-jar
# oppure Spring Boot layered JAR), scelto con --build-arg SERVICE.
#
#   docker build --build-arg SERVICE=auth-service \
#                -t ghcr.io/ginogipsy/sanmartino/auth-service:<versione> .
#
# Il context è la radice del repo, non la cartella del modulo: Maven ha bisogno
# del parent pom, dei contratti api/*.yaml e delle librerie comuni.
#
# Supporta in modo trasparente la convivenza Strangler Fig:
#   - Quarkus 3.40 LTS (`target/quarkus-app/`): separa `lib/`, `quarkus-run.jar`,
#     `quarkus/` (bytecode build-time) e `app/` su 4 layer OCI indipendenti.
#   - Spring Boot 4 (`jarmode=tools extract --layers`): separa `dependencies/`,
#     `spring-boot-loader/`, `snapshot-dependencies/` e `application/`.
# ---------------------------------------------------------------------------

ARG JAVA_VERSION=25
ARG MAVEN_VERSION=3.9.11

# --- Stage 1: build --------------------------------------------------------
# Usiamo l'immagine ufficiale con Maven 3.9.11 preinstallato sopra Temurin 25:
# evita che 7+ job paralleli in CI scarichino il binario di Maven da Maven Central
# incappando in HTTP 429 (Too Many Requests).
FROM maven:${MAVEN_VERSION}-eclipse-temurin-${JAVA_VERSION} AS build
ARG SERVICE
ARG REVISION=""
RUN test -n "${SERVICE}" || (echo "--build-arg SERVICE=<modulo> è obbligatorio" >&2; exit 1)
WORKDIR /workspace

COPY . .
# ~/.m2 in una cache mount: le dipendenze sopravvivono fra una build e l'altra
# (e fra i sette servizi) senza finire in un layer dell'immagine.
RUN --mount=type=cache,target=/root/.m2 \
    mvn -B -ntp \
        -Dhttp.keepAlive=false \
        -Dmaven.wagon.http.retryHandler.count=5 \
        -pl ":${SERVICE}" -am -DskipTests ${REVISION:+-Drevision=${REVISION}} package

# Estrazione unificata su 4 layer ordinati per frequenza di modifica crescente:
# un cambio al codice del servizio invalida solo l'ultimo layer (`application`).
RUN mkdir -p /extracted/dependencies /extracted/spring-boot-loader /extracted/snapshot-dependencies /extracted/application \
 && if [ -d "${SERVICE}/target/quarkus-app" ]; then \
      cp -r "${SERVICE}/target/quarkus-app/lib" /extracted/dependencies/ && \
      cp "${SERVICE}/target/quarkus-app/quarkus-run.jar" /extracted/spring-boot-loader/ && \
      cp -r "${SERVICE}/target/quarkus-app/quarkus" /extracted/snapshot-dependencies/ && \
      cp -r "${SERVICE}/target/quarkus-app/app" /extracted/application/; \
    else \
      java -Djarmode=tools -jar "${SERVICE}/target/${SERVICE}-"*.jar \
           extract --layers --launcher --destination /extracted; \
    fi

# --- Stage 2: runtime ------------------------------------------------------
FROM eclipse-temurin:${JAVA_VERSION}-jre

# Utente non root con UID numerico, così il pod può dichiarare runAsNonRoot e
# Kubernetes è in grado di verificarlo.
RUN groupadd --system --gid 10001 app \
 && useradd --system --uid 10001 --gid app --no-create-home app \
 && printf '#!/bin/sh\nif [ -f /app/quarkus-run.jar ]; then\n  exec java -jar /app/quarkus-run.jar "$@"\nelse\n  exec java org.springframework.boot.loader.launch.JarLauncher "$@"\nfi\n' > /usr/local/bin/entrypoint.sh \
 && chmod 0755 /usr/local/bin/entrypoint.sh
WORKDIR /app

COPY --from=build /extracted/dependencies/ ./
COPY --from=build /extracted/spring-boot-loader/ ./
COPY --from=build /extracted/snapshot-dependencies/ ./
COPY --from=build /extracted/application/ ./

# LOG_DIR di default è ./logs, relativo alla working directory: deve esistere ed
# essere scrivibile dall'utente del processo. In K8s, con il filesystem in sola
# lettura, i log escono solo su stdout in formato JSON ECS.
RUN mkdir logs && chown app:app logs
USER 10001

# Dimensiona la heap sul limite di memoria del container invece che sulla RAM del
# nodo. È un default: JAVA_TOOL_OPTIONS si sovrascrive dal Deployment.
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75.0 -XX:+ExitOnOutOfMemoryError"

# Entrypoint unificato (exec mantiene `java` come PID 1 per ricevere SIGTERM).
ENTRYPOINT ["/usr/local/bin/entrypoint.sh"]
