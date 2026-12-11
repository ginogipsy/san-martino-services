# San Martino — Backend Services

Monorepo Maven multi-modulo per il backend dell'ecosistema **"Le Cantine di San Martino"** (Arce, FR).

## Stack Tecnologico

- **Java 25 (LTS)** + architettura Cloud-Native **100% Quarkus 3.40.1.2 (LTS)** (*build-time DI `ArC` + Virtual
  Threads*)
- **Edge Routing Kubernetes-Native**: **CNCF Kubernetes Gateway API v1** (`GatewayClass`, `Gateway`, `HTTPRoute`) su
  **Traefik v3.7.18** in K8s + Traefik edge proxy su `:8080` in Docker Compose (zero API Gateway JVM)
- **Approccio API-First**: contratti OpenAPI 3 (`api/*.yaml`) + generazione server `openapi-generator` (`jaxrs-spec`) +
  errori standard **RFC 7807** (`application/problem+json`)
- **Persistenza**: PostgreSQL 17 + **Hibernate ORM 7.4 with Panache** (*Repository Pattern*) + migrazioni **Flyway 12**
- **Messaggistica & Saghe**: Apache Kafka (KRaft) con **SmallRye Reactive Messaging**, Dead-Letter Queue (`.dlq`) e
  **Transactional Outbox Pattern** (`FOR UPDATE SKIP LOCKED`)
- **Sicurezza & Segreti**: OAuth2 / OIDC / JWT con **Keycloak 26.8** (`quarkus-oidc`) + **HashiCorp Vault** KV v2
  (`quarkus-vault`, Token & Kubernetes ServiceAccount Auth)
- **Container & Orchestrazione**: `Dockerfile` multi-stage puro Quarkus `fast-jar` a 4 layer (`eclipse-temurin:25`,
  `java` diretto PID 1, `UID 10001`) + **Kubernetes / Kustomize** (`Kind` locale + overlay `cloud` con PSA `restricted`,
  HPA, PDB, cert-manager `gatewayHTTPRoute` e profilo risorse `-50%` RAM)
- **Testing & Qualità**: JUnit 5 + `@QuarkusTest` / REST Assured + Quarkus Dev Services / Testcontainers +
  `KafkaCompanion`
    + analisi statica gratuita **SpotBugs & PMD** in CI
- **Observability**: log JSON ECS → **Loki**, metriche Micrometer (`/q/metrics` + Traefik `:8090/metrics`) →
  **Prometheus**, tracing distribuito OpenTelemetry OTLP gRPC (Traefik → Quarkus → Kafka) → **Tempo**, **Grafana**

## Topologia & Architettura

```text
Traefik v3.7 Edge Gateway (CNCF K8s Gateway API v1 `HTTPRoute` / Compose `:8080` + OTLP Tracing + Timeouts + URLRewrite)
  ├─→ auth-service          (Quarkus 3.40 LTS :8085 — 100% Stateless BFF / ACL davanti a Keycloak 26 su /v1/auth)
  ├─→ events-service        (Quarkus 3.40 LTS :8081 + PostgreSQL 17 — edizioni della festa UPCOMING / PAST)
  ├─→ stands-service        (Quarkus 3.40 LTS :8082 + PostgreSQL 17 + Caffeine — cantine multi-edizione, menu, ricerca,
  │                          public-config, recensioni/moderazione, preferiti, analytics, coda ordini & IoT ESP32)
  ├─→ saga-orchestrator     (Quarkus 3.40 LTS :8083 + PostgreSQL 17 + SmallRye Fault Tolerance + Transactional Outbox)
  ├─→ audit-service         (Quarkus 3.40 LTS :8086 + PostgreSQL 17 + SmallRye Kafka + DLQ — audit log RBAC ROLE_ADMIN)
  └─→ notifications-service (Quarkus 3.40 LTS :8084 + SmallRye Kafka + DLQ + FCM — notifiche push)
infra: Keycloak • HashiCorp Vault • Kafka (KRaft) • Grafana / Loki / Prometheus / Tempo
iot:   esp32-stand-keypad   (Firmware ESP32 per pulsantiere fisiche Cassa / Cucina / Consegna)
```

Tutti e **6 i microservizi applicativi** girano su **Quarkus 3.40.1.2 LTS** condividendo
**`common-observability-quarkus`** (interceptor CDI build-time `@Logged` / `@Masked` / `@Auditable`,
`KeycloakRoleAugmentor`, filtri `X-Correlation-Id`, probe `/q/health/*`, metriche `/q/metrics`, OTLP gRPC su Vert.x e
log JSON ECS), mentre il routing HTTP edge, i timeout differenziati (`5s` CRUD / `20s` saghe), le riscritture legacy
(`/api/auth`, `/api/config/public`) e il TLS sono delegati nativamente al piano infrastrutturale (**CNCF Kubernetes
Gateway API v1** su Traefik v3.7).

## Stato dei Moduli

- ✅ `common-observability-quarkus` — libreria condivisa Quarkus CDI build-time (`META-INF/jandex.idx`) per logging ECS,
  correlation ID HTTP/REST Client/Kafka, tracing OTLP, metriche Prometheus, `KeycloakRoleAugmentor` e `@Auditable`
- ✅ `auth-service` — **Quarkus 3.40.1.2 LTS**: BFF / Anti-Corruption Layer **100% stateless** API-First
  (`api/auth-api.yaml` su `/v1/auth` + alias `/api/auth`), `@RunOnVirtualThread`, OIDC/JWT Keycloak 26, Vault + RFC 7807
- ✅ `events-service` — **Quarkus 3.40.1.2 LTS**: CRUD API-First edizioni (`2014`–`2026`, `UPCOMING` / `PAST`), Hibernate
  ORM Panache (`PanacheRepositoryBase`), Agroal PostgreSQL 17, Flyway 12, `@RunOnVirtualThread`, `@Auditable` + RFC 7807
- ✅ `stands-service` — **Quarkus 3.40.1.2 LTS**: cantine multi-evento (`stand_event_participations`), menu per edizione,
  ricerca intelligente fuzzy/sinonimi e analytics, config pubblica (`GET /v1/stands/public-config`), moderazione
  recensioni, preferiti, staff e coda ordini ESP32 a 3 postazioni (`CASHIER`, `KITCHEN`, `DELIVERY`) con Panache
  PostgreSQL 17, cache Caffeine, OIDC + `X-Device-Token` constant-time, lock `PESSIMISTIC_WRITE` + RFC 7807
- ✅ `saga-orchestrator` — **Quarkus 3.40.1.2 LTS**: saga distribuita `create-event-with-stands` senza connessioni JDBC
  trattenute su I/O remoto, `@RegisterRestClient` + **SmallRye Fault Tolerance** (`@Timeout`, `@Retry`,
  `@CircuitBreaker`), compensazione idempotente e **Transactional Outbox Pattern** PostgreSQL 17 (`FOR UPDATE SKIP
  LOCKED` + `@Scheduled`) verso Kafka + RFC 7807
- ✅ `notifications-service` — **Quarkus 3.40.1.2 LTS**: consumer SmallRye Reactive Messaging `sanmartino.saga.events`
  (`@Incoming` + `@RunOnVirtualThread`, commit `throttled`, DLQ `sanmartino.saga.events.dlq`) e invio push FCM
- ✅ `audit-service` — **Quarkus 3.40.1.2 LTS**: consumer SmallRye Reactive Messaging `sanmartino.audit.events`
  (idempotente + DLQ `sanmartino.audit.events.dlq`), persistenza Panache PostgreSQL 17 JSONB e API-First
  `api/audit-api.yaml` protetta OIDC `ROLE_ADMIN` + RFC 7807
- ✅ `iot/esp32-stand-keypad` — firmware Arduino/ESP32 (5 display TM1637 + 10 slot LED/pulsanti)
- ✅ `k8s/` — manifest Kubernetes/Kustomize basati su **CNCF Gateway API v1** (`GatewayClass`, `Gateway`, `HTTPRoute` in
  `overlays/local` su Kind e `overlays/cloud` di produzione con `-50%` RAM e zero API Gateway JVM)
- ✅ CI/CD GitHub Actions — build/test autonomi senza Vault esterno, Smart Versioning, SpotBugs & PMD, docs OpenAPI e
  deploy GHCR

## Sviluppo Locale

L'ambiente supporta due modalità di lavoro complementari:

### Opzione A: Debug rapido & Live-Coding da IDE (Docker Compose)

Ideale per lo sviluppo quotidiano, aggiunta di feature e live-reload istantaneo (`quarkus:dev`).

```bash
# 1. Avvia l'infrastruttura di supporto + Edge Proxy Traefik su :8080
#    (PostgreSQL, Vault, Kafka, Keycloak, Traefik :8080, Grafana/Loki/Tempo/Prometheus).
#    I 6 microservizi Quarkus sono sul profilo opzionale "apps" e non partono come container di default.
docker compose up -d

# 2. (Una tantum, o dopo modifiche a common-observability-quarkus) installa la libreria condivisa in ~/.m2
#    così il tasto Run/Debug "Quarkus" del pannello Services di IntelliJ la risolve anche fuori dal reactor:
./mvnw -pl common-observability-quarkus -am install -DskipTests

# 3. Avvia i microservizi desiderati dal pannello Services -> Quarkus di IntelliJ (Run/Debug) o da CLI:
./mvnw -pl stands-service quarkus:dev    # (events :8081, stands :8082, saga :8083, notifications :8084, auth :8085, audit :8086)
# Traefik su http://localhost:8080 instrada automaticamente /v1/*, /api/auth/* e /api/config/public verso l'host!
```

### Opzione B: Integrazione completa & E2E (Kubernetes con Kind + Gateway API v1)

Ideale per testare l'intero ecosistema distribuito (6 microservizi Quarkus, Web Panel Angular, CNCF Gateway API v1 su
Traefik, Keycloak, stack di osservabilità e app Android).

```bash
# Avvia il cluster Kind, installa le CRD Gateway API v1, compila/carica le immagini e applica i manifest
./scripts/k8s-dev-up.sh

# Arresta il cluster locale
./scripts/k8s-dev-down.sh
```

> [!TIP]
> **Alternanza tra Compose e Kind:** Entrambe le modalità espongono le porte host (`8080`, `8200`, `9080`). Prima di
passare da una all'altra, arresta la precedente (`./scripts/k8s-dev-down.sh` oppure `docker compose down`).

### Comandi Utili

```bash
# Build, test autonomi (Quarkus Dev Services + Testcontainers, nessun Vault richiesto) e quality gate dell'intero reactor
./mvnw clean verify

# Analisi statica gratuita (PMD + SpotBugs su Java 25)
./mvnw test-compile pmd:pmd spotbugs:spotbugs

# Compilazione rapida di un singolo servizio con le dipendenze interne
./mvnw -pl :stands-service -am -DskipTests package

# Build locale dell'immagine container OCI multi-stage Quarkus fast-jar
docker build --build-arg SERVICE=stands-service -t ghcr.io/ginogipsy/sanmartino/stands-service:dev .
```

## Documentazione

| Documento                                                            | Contenuto                                                                                                 |
|----------------------------------------------------------------------|-----------------------------------------------------------------------------------------------------------|
| [docs/QUARKUS_MIGRATION_GUIDE.md](docs/QUARKUS_MIGRATION_GUIDE.md)   | **ADR & Guida Architetturale: Migrazione 100% Quarkus 3.40 LTS & CNCF Kubernetes Gateway API v1**         |
| [docs/RELEASE_GUIDE.md](docs/RELEASE_GUIDE.md)                       | **Guida ai Rilasci e Versionamento (Smart Versioning)**                                                   |
| [docs/ci-cd.md](docs/ci-cd.md)                                       | Pipeline GitHub Actions, cache monorepo, SpotBugs/PMD, publishing GHCR e docs OpenAPI                     |
| [docs/observability.md](docs/observability.md)                       | Interceptor CDI di logging, correlation ID, tracing OpenTelemetry/Tempo e stack Grafana                   |
| [docs/audit-logging.md](docs/audit-logging.md)                       | Business audit logging (`@Auditable`), topic Kafka, PostgreSQL e API protetta                             |
| [docs/search-engine.md](docs/search-engine.md)                       | Ricerca intelligente piatti/vini (fuzzy, sinonimi), analytics e continuità multi-edizione                 |
| [docs/VAULT_INTEGRATION.md](docs/VAULT_INTEGRATION.md)               | Integrazione HashiCorp Vault (`quarkus-vault`) per segreti e credenziali runtime                          |
| [docs/kubernetes.md](docs/kubernetes.md)                             | Architettura Kubernetes / Kustomize & CNCF Gateway API v1 (`local` Kind e `cloud`)                        |
| [docs/CODING_STANDARDS.md](docs/CODING_STANDARDS.md)                 | Standard di codice Java, sicurezza e pattern architetturali                                               |
| [docs/TODO.md](docs/TODO.md)                                         | Roadmap evolutiva (Porting Quarkus completato, Gestione Economica Piatti/Bevande, SonarQube, IoT Flasher) |
| [iot/esp32-stand-keypad/README.md](iot/esp32-stand-keypad/README.md) | Schema hardware, cablaggio GPIO e installazione firmware ESP32 della pulsantiera cantina                  |
| [docs/api/](docs/api/)                                               | Reference HTML OpenAPI **generato automaticamente** — non modificare a mano                               |
| [AGENTS.md](AGENTS.md)                                               | Entrypoint operativo unificato per umani e agenti AI (`CLAUDE.md` symlink)                                |

## Convenzioni Git Flow & Contributi

- **Branching (`git flow`):** `feature/<NNN>-<descrizione>` o `bugfix/<NNN>-<descrizione>` → PR verso `develop`;
  `release/<X.Y.Z>` e `hotfix/<X.Y.Z>` → PR verso `master` con bump automatico su `develop`.
- **Commit:** prefisso obbligatorio `(#NNN) descrizione`. Dettagli
  in [docs/CODING_STANDARDS.md](docs/CODING_STANDARDS.md).

## 🛡️ Sicurezza e Portfolio

Repository progettato secondo pratiche production-grade:

- **Zero segreti nel codice**: credenziali DB, token e chiavi API (inclusa Google Maps) sono esternalizzati su
  **HashiCorp Vault** e variabili d'ambiente (`.env.example`).
- **Container hardened**: immagini runtime basate su `eclipse-temurin:25-jre`, Quarkus `fast-jar` con `java` diretto
  come PID 1, utente non-root (`UID 10001`) e conformità Pod Security Admission `restricted`.

## Layout del Repository

```text
san-martino-services/
├── pom.xml                        Parent BOM 100% Quarkus 3.40.1.2 LTS, versioni centralizzate (${revision}) e plugin
├── Dockerfile                     Build multi-stage Quarkus fast-jar a 4 layer per tutti i 6 microservizi
├── AGENTS.md                      Entrypoint unificato per umani e agenti AI (Progressive Disclosure)
├── CLAUDE.md                      Symlink di retrocompatibilità verso AGENTS.md
├── config/spotbugs-exclude.xml    Filtri di esclusione per analisi statica SpotBugs
├── api/                           Contratti OpenAPI 3 (fonte di verità API-first)
│   ├── audit-api.yaml
│   ├── auth-api.yaml
│   ├── events-api.yaml
│   ├── sagas-api.yaml
│   └── stands-api.yaml
├── docs/                          Documentazione tecnica, guide operative e docs/api/ generate
├── .github/workflows/
│   ├── ci-cd.yml                  Build & test, validazione K8s Gateway API, immagini OCI, docs OpenAPI
│   ├── release.yml                Smart Versioning, tag Git, GitHub Release e bump su develop
│   ├── deploy.yml                 Pubblicazione immagini manuale (gate) e automatica (master/tag)
│   └── code-quality.yml           Analisi statica gratuita SpotBugs + PMD su JDK 25
├── docker-compose.yml             Infra locale + Traefik edge (:8080), Postgres, Kafka, Keycloak, Vault, LGTM
├── docker/                        Configurazioni Traefik, Prometheus, Loki, Tempo, Promtail, Grafana
├── k8s/                           Manifest Kubernetes Kustomize & CNCF Gateway API v1 (base, components, overlays)
├── scripts/                       Automazione cluster locale Kind (k8s-dev-up.sh / k8s-dev-down.sh)
├── iot/esp32-stand-keypad/        Firmware Arduino/ESP32 e documentazione hardware pulsantiera
├── common-observability-quarkus/  Libreria condivisa Quarkus 3.40 LTS (interceptor CDI build-time, OTel, metriche, audit)
├── auth-service/                  BFF / Anti-Corruption Layer stateless OIDC/JWT verso Keycloak (:8085)
├── events-service/                Gestione edizioni della festa (:8081)
├── stands-service/                Cantine multi-evento, menu, ricerca, public-config, recensioni, ordini & ESP32 (:8082)
├── saga-orchestrator/             Orchestrazione saghe distribuite + SmallRye FT + Transactional Outbox Kafka (:8083)
├── notifications-service/         Consumer SmallRye Kafka + DLQ + notifiche push FCM (:8084)
└── audit-service/                 Consumer SmallRye Kafka + DLQ + persistenza JSONB e API RBAC audit log (:8086)
```

## Indice della Documentazione

- [AGENTS.md](AGENTS.md) — Entrypoint operativo per sviluppatori e agenti AI (regole architetturali e routing
  documentale)
- [docs/TODO.md](docs/TODO.md) — Roadmap tecnica, migrazione Quarkus 3.40 LTS completata e backlog evolutivo
- [docs/QUARKUS_MIGRATION_GUIDE.md](docs/QUARKUS_MIGRATION_GUIDE.md) — Guida architetturale e ADR della migrazione 100%
  Quarkus 3.40 LTS + CNCF Kubernetes Gateway API v1
- [docs/CODING_STANDARDS.md](docs/CODING_STANDARDS.md) — Standard di codice Java 25, DTO/MapStruct, PMD e SpotBugs
- [docs/VAULT_INTEGRATION.md](docs/VAULT_INTEGRATION.md) — Gestione segreti con HashiCorp Vault (`quarkus-vault`)
- [docs/observability.md](docs/observability.md) — Logging ECS JSON, Tracing distribuito OTLP (Tempo) e Metriche
  Prometheus
- [docs/audit-logging.md](docs/audit-logging.md) — Architettura di Business Audit Logging su Kafka
- [docs/search-engine.md](docs/search-engine.md) — Motore di ricerca intelligente cantine e piatti (`/v1/stands/search`)
- [docs/kubernetes.md](docs/kubernetes.md) — Orchestrazione Kubernetes Kustomize & CNCF Gateway API v1 (`Kind` e
  `cloud`)
- [docs/ci-cd.md](docs/ci-cd.md) — Pipeline GitHub Actions, quality gate e generazione documentazione OpenAPI
- [docs/RELEASE_GUIDE.md](docs/RELEASE_GUIDE.md) — Processo Git Flow, Smart Versioning e rilascio artefatti

