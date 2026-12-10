# San Martino — Backend Services

Monorepo Maven multi-modulo per il backend dell'ecosistema **"Le Cantine di San Martino"** (Arce, FR).

## Stack Tecnologico

- **Java 25 (LTS)** + architettura Cloud-Native progressiva **Quarkus 3.40.1.2 (LTS)** & **Spring Boot 4.0.6**
  (*Strangler Fig*)
- **Approccio API-First**: contratti OpenAPI 3 (`api/*.yaml`) + generazione server `openapi-generator` (`jaxrs-spec` su
  Quarkus, `spring` su Spring Boot)
- **Persistenza**: PostgreSQL 17 + migrazioni **Flyway** (con seed storico multi-edizione)
- **Messaggistica & Saghe**: Apache Kafka (KRaft) per orchestrazione saghe e audit trail asincrono
- **Sicurezza & Segreti**: OAuth2 / OIDC / JWT con **Keycloak 26.8** + **HashiCorp Vault** KV (`quarkus-vault` &
  `spring-cloud-vault`)
- **Container & Orchestrazione**: `Dockerfile` multi-stage ibrido (`eclipse-temurin:25`, Quarkus `fast-jar` 4-layer +
  Spring layered JAR non-root) + **Kubernetes / Kustomize** (`Kind` locale + overlay `cloud` con PSA `restricted`, HPA,
  PDB, cert-manager e profilo risorse dedicato Quarkus -50% RAM)
- **Testing & Qualità**: JUnit 5 + `@QuarkusTest` / REST Assured + Testcontainers + MockMvc + analisi statica gratuita
  **SpotBugs & PMD** in CI
- **Observability**: log JSON ECS → **Loki**, metriche Micrometer (`/q/metrics` e `/actuator/prometheus`) →
  **Prometheus**, tracing distribuito OpenTelemetry OTLP → **Tempo**, dashboard **Grafana**

## Topologia & Architettura

```
gateway (Spring Cloud Gateway MVC + Resilience4j + CORS + Public Config)
  ├─→ auth-service          (Quarkus 3.40 LTS — 100% Stateless BFF / ACL davanti a Keycloak 26 su /v1/auth)
  ├─→ events-service        (Quarkus 3.40 LTS + PostgreSQL 17 — edizioni della festa UPCOMING / PAST)
  ├─→ stands-service        (Quarkus 3.40 LTS + PostgreSQL 17 + Caffeine — cantine multi-edizione, menu, ricerca fuzzy,
  │                          recensioni/moderazione, preferiti, analytics, coda ordini & pulsantiera IoT ESP32)
  ├─→ saga-orchestrator     (Quarkus 3.40 LTS + PostgreSQL 17 + SmallRye Fault Tolerance + Transactional Outbox Kafka)
  ├─→ audit-service         (Quarkus 3.40 LTS + PostgreSQL 17 + SmallRye Kafka + DLQ — audit log RBAC ROLE_ADMIN)
  └─→ notifications-service (Quarkus 3.40 LTS + SmallRye Kafka + DLQ + FCM — notifiche push)
infra: Keycloak • HashiCorp Vault • Kafka • Grafana / Loki / Prometheus / Tempo
iot:   esp32-stand-keypad   (Firmware ESP32 per pulsantiere fisiche Cassa / Cucina / Consegna)
```

Tutti e **6 i microservizi di dominio** girano su **Quarkus 3.40.1.2 LTS** condividendo
**`common-observability-quarkus`**
(interceptor CDI build-time `@Logged` / `@Masked` / `@Auditable`, `KeycloakRoleAugmentor`, filtri `X-Correlation-Id`,
probe `/q/health/*`, metriche `/q/metrics`, OTLP gRPC su Vert.x e log JSON ECS), mentre **`gateway`** utilizza Spring
Cloud Gateway MVC + Resilience4j (`common-observability`).

## Stato dei Moduli

- ✅ `common-observability-quarkus` & `common-observability` — librerie condivise di logging ECS, correlation ID, tracing
  OTLP, metriche Prometheus, `KeycloakRoleAugmentor` e `@Auditable` (Quarkus CDI build-time Jandex + Spring AOP per
  `gateway`)
- ✅ `gateway` — routing centralizzato (`/v1/**`), circuit breaker/timeout Resilience4j, fallback e public config da
  Vault
- ✅ `auth-service` — **migrato a Quarkus 3.40.1.2 LTS** (Step 2): BFF / Anti-Corruption Layer **100% stateless**
  API-First (`api/auth-api.yaml` su `/v1/auth` + alias `/api/auth`), `@RunOnVirtualThread`, OIDC/JWT Keycloak 26, Vault
  ed errori RFC 7807
- ✅ `events-service` — **migrato a Quarkus 3.40.1.2 LTS** (Step 4): CRUD API-First edizioni (`2014`–`2026`, `UPCOMING` /
  `PAST`), Hibernate ORM Panache (`PanacheRepositoryBase`), Agroal PostgreSQL 17, Flyway 12, `@RunOnVirtualThread`,
  `@Auditable` ed errori RFC 7807
- ✅ `stands-service` — **migrato a Quarkus 3.40.1.2 LTS** (Step 6): cantine multi-evento (`stand_event_participations`),
  menu per edizione e continuità storica recensioni, ricerca intelligente con sinonimi/fuzzy e analytics, moderazione
  recensioni, preferiti, gestione staff e coda ordini per pulsantiera ESP32 a 3 postazioni (`CASHIER`, `KITCHEN`,
  `DELIVERY`) con Panache PostgreSQL 17, cache Caffeine, OIDC + `X-Device-Token` constant-time, lock `PESSIMISTIC_WRITE`
  su Virtual Threads ed errori RFC 7807
- ✅ `saga-orchestrator` — **migrato a Quarkus 3.40.1.2 LTS** (Step 7): saga distribuita `create-event-with-stands` senza
  connessioni JDBC trattenute su I/O remoto, client HTTP dichiarativi `@RegisterRestClient` + **SmallRye Fault
  Tolerance** (`@Timeout`, `@Retry`, `@CircuitBreaker`), compensazione idempotente e **Transactional Outbox Pattern**
  PostgreSQL 17 (`FOR UPDATE SKIP LOCKED` + `@Scheduled`) verso Kafka + RFC 7807
- ✅ `notifications-service` — **migrato a Quarkus 3.40.1.2 LTS** (Step 5): consumer SmallRye Reactive Messaging
  `sanmartino.saga.events` (`@Incoming` + `@RunOnVirtualThread`, commit `throttled`, DLQ `sanmartino.saga.events.dlq`) e
  invio push FCM
- ✅ `audit-service` — **migrato a Quarkus 3.40.1.2 LTS** (Step 5): consumer SmallRye Reactive Messaging
  `sanmartino.audit.events` (idempotente + DLQ `sanmartino.audit.events.dlq`), persistenza Panache PostgreSQL 17 JSONB e
  API-First `api/audit-api.yaml` protetta OIDC `ROLE_ADMIN` + RFC 7807
- ✅ `iot/esp32-stand-keypad` — firmware Arduino/ESP32 (5 display TM1637 + 10 slot LED/pulsanti)
- ✅ `k8s/` — manifest Kubernetes/Kustomize (`overlays/local` su Kind e `overlays/cloud` di produzione con `-50%` RAM sui
  6 microservizi Quarkus)
- ✅ CI/CD GitHub Actions — build/test, Smart Versioning, analisi statica SpotBugs & PMD, docs OpenAPI e deploy GHCR

## Sviluppo Locale

L'ambiente supporta due modalità di lavoro complementari:

### Opzione A: Debug rapido da IDE (Docker Compose)

Ideale per lo sviluppo quotidiano, aggiunta di feature e debug con breakpoint da IntelliJ IDEA.

```bash
# 1. Avvia SOLO l'infrastruttura di supporto (PostgreSQL, Vault, Kafka, Keycloak, Grafana/Loki/Tempo/Prometheus)
#    I microservizi applicativi sono sul profilo "apps" e non vengono avviati come container di default.
docker compose up -d

# 2. Avvia il microservizio desiderato da IntelliJ o da CLI:
#    - I 6 microservizi Quarkus (live-coding): ./mvnw -pl stands-service quarkus:dev (events, stands, saga, notifications, auth, audit)
#    - L'API Gateway (Spring Cloud Gateway MVC): GatewayApplication
#    - Il servizio recupera i segreti da Vault su http://localhost:8200 e si collega al proprio PostgreSQL locale
```

### Opzione B: Integrazione completa & E2E (Kubernetes con Kind)

Ideale per testare l'intero ecosistema distribuito (7 microservizi, Web Panel Angular, Ingress Traefik, Keycloak, stack
di osservabilità e app Android).

```bash
# Avvia il cluster Kind locale, compila/carica le immagini e applica i manifest
./scripts/k8s-dev-up.sh

# Arresta il cluster locale
./scripts/k8s-dev-down.sh
```

> [!TIP]
> **Alternanza tra Compose e Kind:** Entrambe le modalità espongono le porte host (`8080`, `8200`, `9080`). Prima di
passare da una all'altra, arresta la precedente (`./scripts/k8s-dev-down.sh` oppure `docker compose down`).

### Comandi Utili

```bash
# Build e test completo del reactor Maven (richiede Vault attivo; i DB dei test sono forniti da Testcontainers)
./mvnw clean verify

# Analisi statica gratuita (PMD + SpotBugs su Java 25)
./mvnw test-compile pmd:pmd spotbugs:spotbugs

# Compilazione rapida di un singolo servizio con le dipendenze interne
./mvnw -pl :stands-service -am -DskipTests package

# Build locale dell'immagine container OCI multi-stage
docker build --build-arg SERVICE=stands-service -t ghcr.io/ginogipsy/sanmartino/stands-service:dev .
```

## Documentazione

| Documento                                                            | Contenuto                                                                                                 |
|----------------------------------------------------------------------|-----------------------------------------------------------------------------------------------------------|
| [docs/QUARKUS_MIGRATION_GUIDE.md](docs/QUARKUS_MIGRATION_GUIDE.md)   | **ADR & Guida Architetturale: Migrazione Cloud-Native da Spring Boot 4 a Quarkus 3.40 LTS**               |
| [docs/RELEASE_GUIDE.md](docs/RELEASE_GUIDE.md)                       | **Guida ai Rilasci e Versionamento (Smart Versioning)**                                                   |
| [docs/ci-cd.md](docs/ci-cd.md)                                       | Pipeline GitHub Actions, cache monorepo, SpotBugs/PMD, publishing GHCR e docs OpenAPI                     |
| [docs/observability.md](docs/observability.md)                       | Aspect AOP di logging, correlation ID, tracing OpenTelemetry/Tempo e stack Grafana                        |
| [docs/audit-logging.md](docs/audit-logging.md)                       | Business audit logging (`@Auditable`), topic Kafka, PostgreSQL e API protetta                             |
| [docs/search-engine.md](docs/search-engine.md)                       | Ricerca intelligente piatti/vini (fuzzy, sinonimi), analytics e continuità multi-edizione                 |
| [docs/VAULT_INTEGRATION.md](docs/VAULT_INTEGRATION.md)               | Integrazione HashiCorp Vault per segreti e credenziali runtime                                            |
| [docs/kubernetes.md](docs/kubernetes.md)                             | Architettura Kubernetes / Kustomize (`local` Kind e `cloud`)                                              |
| [docs/CODING_STANDARDS.md](docs/CODING_STANDARDS.md)                 | Standard di codice Java, sicurezza e pattern architetturali                                               |
| [docs/TODO.md](docs/TODO.md)                                         | Roadmap evolutiva (Porting Quarkus, Gestione Economica Piatti/Bevande, SonarQube/JaCoCo, Web Flasher IoT) |
| [iot/esp32-stand-keypad/README.md](iot/esp32-stand-keypad/README.md) | Schema hardware, cablaggio GPIO e installazione firmware ESP32 della pulsantiera cantina                  |
| [docs/api/](docs/api/)                                               | Reference HTML OpenAPI **generato automaticamente** — non modificare a mano                               |
| [CLAUDE.md](CLAUDE.md)                                               | Istruzioni operative unificate per l'intero ecosistema San Martino                                        |

## Convenzioni Git Flow & Contributi

- **Branching (`git flow`):** `feature/<NNN>-<descrizione>` o `bugfix/<NNN>-<descrizione>` → PR verso `develop`;
  `release/<X.Y.Z>` e `hotfix/<X.Y.Z>` → PR verso `master` con bump automatico su `develop`.
- **Commit:** prefisso obbligatorio `(#NNN) descrizione`. Dettagli
  in [docs/CODING_STANDARDS.md](docs/CODING_STANDARDS.md).

## 🛡️ Sicurezza e Portfolio

Repository progettato secondo pratiche production-grade:

- **Zero segreti nel codice**: credenziali DB, token e chiavi API (inclusa Google Maps) sono esternalizzati su
  **HashiCorp Vault** e variabili d'ambiente (`.env.example`).
- **Container hardened**: immagini runtime basate su `eclipse-temurin:25-jre`, utente non-root (`UID 10001`) e
  conformità Pod Security Admission `restricted`.

## Layout del Repository

```
san-martino-services/
├── pom.xml                        Parent BOM, versioni centralizzate (${revision}) e plugin
├── Dockerfile                     Build multi-stage layered JAR per tutti i 7 microservizi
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
│   ├── ci-cd.yml                  Build & test, validazione K8s, immagini OCI, docs OpenAPI
│   ├── release.yml                Smart Versioning, tag Git, GitHub Release e bump su develop
│   ├── deploy.yml                 Pubblicazione immagini manuale (gate) e automatica (master/tag)
│   └── code-quality.yml           Analisi statica gratuita SpotBugs + PMD su JDK 25
├── docker-compose.yml             Infrastruttura locale (Postgres, Kafka, Keycloak, Vault, LGTM)
├── docker/                        Configurazioni Prometheus, Loki, Tempo, Alloy/Promtail, Grafana
├── k8s/                           Manifest Kubernetes Kustomize (base, components, overlays local/cloud)
├── scripts/                       Automazione cluster locale Kind (k8s-dev-up.sh / k8s-dev-down.sh)
├── iot/esp32-stand-keypad/        Firmware Arduino/ESP32 e documentazione hardware pulsantiera
├── common-observability/          Libreria condivisa Spring Boot (logging AOP, correlation ID, tracing, audit)
├── common-observability-quarkus/  Libreria condivisa Quarkus 3.40 LTS (interceptor CDI build-time, OTel, metriche, audit)
├── gateway/                       API Gateway MVC + Resilience4j
├── auth-service/                  BFF / Anti-Corruption Layer stateless OIDC/JWT verso Keycloak (Quarkus 3.40 LTS)
├── events-service/                Gestione edizioni della festa
├── stands-service/                Cantine multi-evento, menu, ricerca, recensioni, ordini & pulsantiera
├── saga-orchestrator/             Orchestrazione saghe distribuite + Kafka producer
├── notifications-service/         Consumer Kafka + notifiche push FCM
└── audit-service/                 Consumer Kafka + persistenza e API audit log
```

## Indice della Documentazione

- [AGENTS.md](AGENTS.md) — Entrypoint operativo per sviluppatori e agenti AI (regole architetturali e routing
  documentale)
- [docs/TODO.md](docs/TODO.md) — Roadmap tecnica, stato migrazione Quarkus 3.40 LTS e backlog evolutivo
- [docs/QUARKUS_MIGRATION_GUIDE.md](docs/QUARKUS_MIGRATION_GUIDE.md) — Guida architetturale e ADR della migrazione
  Spring Boot 4 → Quarkus 3.40 LTS
- [docs/CODING_STANDARDS.md](docs/CODING_STANDARDS.md) — Standard di codice Java 25, DTO/MapStruct, PMD e SpotBugs
- [docs/VAULT_INTEGRATION.md](docs/VAULT_INTEGRATION.md) — Gestione segreti con HashiCorp Vault (Spring Boot & Quarkus)
- [docs/observability.md](docs/observability.md) — Logging ECS JSON, Tracing distribuito OTLP (Tempo) e Metriche
  Prometheus
- [docs/audit-logging.md](docs/audit-logging.md) — Architettura di Business Audit Logging su Kafka
- [docs/search-engine.md](docs/search-engine.md) — Motore di ricerca intelligente cantine e piatti (`/v1/stands/search`)
- [docs/kubernetes.md](docs/kubernetes.md) — Orchestrazione Kubernetes Kustomize (Kind locale e Cloud overlay)
- [docs/ci-cd.md](docs/ci-cd.md) — Pipeline GitHub Actions, quality gate e generazione documentazione OpenAPI
- [docs/RELEASE_GUIDE.md](docs/RELEASE_GUIDE.md) — Processo Git Flow, Smart Versioning e rilascio artefatti

