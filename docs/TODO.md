# Roadmap & Backlog — Ecosistema San Martino

Documento di tracciamento delle evoluzioni tecniche, didattiche e di business pianificate per l'ecosistema **"Le Cantine
di San Martino"** (`san-martino-services`, `san-martino-user-panel`, `sanmartinoapp`).

---

## 1. Porting Architetturale & Didattico Spring Boot 4 -> Quarkus 3.40 LTS + CNCF Gateway API v1 (Completato 100%)

Guida architetturale e ADR di riferimento: [docs/QUARKUS_MIGRATION_GUIDE.md](QUARKUS_MIGRATION_GUIDE.md).

- [x] **Step 1 — Strategia *Strangler Fig*, Contratto API-First `api/auth-api.yaml` (`/v1/auth`), Statelessness &
  Adattamento Client (`#67`, `#65`, `#66`):**
    - Creata guida ADR [docs/QUARKUS_MIGRATION_GUIDE.md](QUARKUS_MIGRATION_GUIDE.md) (confronto FinOps build-time vs
      runtime, pro/contro Quarkus, chiarimento *Saga Pattern* vs 2PC/XA, roadmap in 7 step).
    - Formalizzato contratto OpenAPI 3 [api/auth-api.yaml](../api/auth-api.yaml) su `/v1/auth` con errori standard **RFC
      7807 Problem Details** (`application/problem+json`), mantenendo `LegacyAuthController` su `/api/auth` per
      retrocompatibilità zero-downtime.
    - Reso `auth-service` **100% stateless** (rimossi PostgreSQL `postgres-auth` inutilizzato da Compose/K8s/Vault,
      Flyway, JPA, Lombok, `RestTemplate` e 3 controller legacy che esponevano `UserRepresentation` di Keycloak).
    - Aggiunta rotta `/v1/auth/**` + Circuit Breaker `authCb` + fallback RFC 7807 su `gateway`.
    - Adattati `san-martino-user-panel` (`#65`) e `sanmartinoapp` (`#66`, client generato `openApiGenerateAuth`) a
      `/v1/auth`, proteggendo gli interceptor dal rifiuto *proactive auth* di Quarkus su header `Bearer` scaduti verso
      endpoint pubblici.
- [x] **Step 2 — Primo Microservizio su Quarkus 3.40.1.2 LTS (`auth-service`):**
    - Sostituito integralmente Spring Boot con **Quarkus 3.40.1.2 LTS** su Java 25 LTS mantenendo invariato il contratto
      `/v1/auth` (+ adapter zero-downtime `/api/auth`): Jakarta CDI `ArC` (`@ApplicationScoped`, `@Produces`),
      `quarkus-rest-jackson` + `@RunOnVirtualThread`, `@ConfigMapping` (`KeycloakProperties`), `quarkus-oidc` +
      `KeycloakRoleAugmentor`, `quarkus-vault:4.10.0` (Token + K8s ServiceAccount Auth), MicroProfile
      `@RegisterRestClient` (`KeycloakOidcTokenClient`), `@ServerExceptionMapper` RFC 7807, `Dockerfile` multi-stage
      ibrido (`fast-jar` + Spring layered JAR), manifest K8s `quarkus-defaults.yaml` (-50% RAM) e suite `@QuarkusTest`
      (13/13 test verdi, 0 issue PMD/SpotBugs).
- [x] **Step 3 — Libreria di Osservabilità & Audit Quarkus (`common-observability-quarkus`):**
    - Creato il modulo `common-observability-quarkus` indicizzato a build-time con Jandex (`META-INF/jandex.idx`):
      interceptor CDI `@Logged`/`@Masked` (`LoggingInterceptor`, priorità `100`) e `@Auditable` con `@Nonbinding`
      (`AuditInterceptor`, priorità `150` esterna a `@Transactional` `200` per zero audit fantasma su rollback),
      `AuditExpressionEvaluator` puro Java 25 (zero `spring-expression` / zero RCE), `ObservabilityHttpFilter`,
      `@Provider CorrelationIdClientRequestFilter`, `KafkaCorrelationInterceptor`, `KafkaProducerAuditPublisher` e
      `ObservabilityMetricsConfig`. Migrato `auth-service` sulla nuova libreria rimuovendo le classi prototipo duplicate
      (24/24 test verdi tra libreria e `auth-service`, 0 issue PMD/SpotBugs).
- [x] **Step 4 — Microservizio CRUD Stateful API-First (`events-service` -> Quarkus 3.40.1.2 LTS):**
    - Migrato `events-service` a **Quarkus 3.40.1.2 LTS**: API-First `jaxrs-spec` + `@RunOnVirtualThread`, **Hibernate
      ORM 7.4 with Panache** (*Repository Pattern* `PanacheRepositoryBase<EventEntity, UUID>` + callback JPA puri
      `@PrePersist`/`@PreUpdate` al posto di `AuditingEntityListener`), pool Agroal PostgreSQL 17, Flyway 12,
      validazione dominio `endDate >= startDate` RFC 7807 (`400`), `@Auditable` (`EVENT:CREATE`/`UPDATE`/`DELETE`),
      Quarkus Dev Services `postgres:17-alpine` in `%test` (9/9 test verdi, 0 issue PMD/SpotBugs), parent Maven root
      reso **framework-neutral** e manifest K8s/Prometheus/Vault aggiornati (-50% RAM).
- [x] **Step 5 — Microservizi Event-Driven su Kafka (`audit-service` & `notifications-service` -> Quarkus 3.40.1.2
  LTS):**
    - Migrati `notifications-service` e `audit-service` a **Quarkus 3.40.1.2 LTS** con **SmallRye Reactive Messaging**
      (`quarkus-messaging-kafka`, `@Incoming` + `@RunOnVirtualThread`), commit `throttled` *At-Least-Once*, routing
      automatico *poison pill* su **Dead-Letter Queue** (`sanmartino.saga.events.dlq` e `sanmartino.audit.events.dlq`)
      preservando il payload JSON grezzo, propagazione `X-Correlation-Id` in MDC, push FCM selezionabile a runtime via
      CDI `@Typed` + `@DefaultBean`, persistenza idempotente Panache PostgreSQL 17 JSONB + API-First `jaxrs-spec`
      `api/audit-api.yaml` protetta OIDC `ROLE_ADMIN` (`KeycloakRoleAugmentor` centralizzato in
      `common-observability-quarkus`), RFC 7807 e suite `@QuarkusTest` + `KafkaCompanion` (0 issue PMD/SpotBugs, -50%
      RAM K8s).
- [x] **Step 6 — Core Domain Complesso (`stands-service` -> Quarkus 3.40.1.2 LTS):**
    - Migrato `stands-service` a **Quarkus 3.40.1.2 LTS** (API-First `jaxrs-spec` su 7 risorse REST con
      `@RunOnVirtualThread`, 9 repository `PanacheRepositoryBase` + proiezioni JPQL su Java 25 `record`, 5 cache
      Caffeine Micrometer, `@Auditable` Kafka + RFC 7807); sanate due vulnerabilità architetturali legacy in
      `StandKeypadService`: **(1) Security** — rimossa decodifica Base64 JWT non verificata a favore di OIDC
      `SecurityIdentity` + `KeycloakRoleAugmentor` e confronto constant-time `MessageDigest.isEqual` su
      `X-Device-Token`; **(2) Concorrenza Virtual Threads** — serializzazione per cantina tramite PostgreSQL
      `LockModeType.PESSIMISTIC_WRITE` (`SELECT ... FOR UPDATE` acquisito *prima* del caricamento L1 di
      `StandEntity`/`MenuItemEntity`) + upsert atomico `INSERT ... ON CONFLICT DO NOTHING` (`20/20` test verdi incluso
      stress test a 12 Virtual Thread, `0` issue PMD/SpotBugs, `-50%` RAM K8s).
- [x] **Step 7 — Saghe Distribuite, Resilienza & Cloud Tuning (`saga-orchestrator` + Container/K8s):**
    - Migrato `saga-orchestrator` a **Quarkus 3.40.1.2 LTS** (`SagasResource` `jaxrs-spec` + `@RunOnVirtualThread` +
      RFC 7807, `@Auditable` `SAGA:CREATE_EVENT_WITH_STANDS`); eliminati tre anti-pattern distribuiti del legacy:
      **(1) Pool Exhaustion** — spezzata la macro-transazione `@Transactional` che tratteneva connessioni JDBC durante
      chiamate HTTP remote in checkpoint atomici brevi (`SagaPersistenceService`, `created_event_id` persistito subito);
      **(2) Dual-Write DB/Kafka** — sostituito `afterCommit() -> kafka.send()` con **Transactional Outbox Pattern**
      (`V2__saga_outbox_events.sql` JSONB + partial index `WHERE status = 'PENDING'`, relay multi-replica
      `FOR UPDATE SKIP LOCKED` + `@Scheduled` + flush best-effort immediato); **(3) Resilienza HTTP** — client
      dichiarativi `@RegisterRestClient` (`EventsRestClient`, `StandsRestClient`) protetti da **SmallRye Fault
      Tolerance** (`@Timeout`, `@CircuitBreaker` con `skipOn = ClientErrorException`, `@Retry` solo su `GET`/`DELETE`
      idempotenti e compensazione `404` idempotente). Finalizzato il Cloud/Container tuning (`6/6` microservizi di
      dominio su Quarkus `-50%` RAM K8s, `docker-compose.yml` `--profile apps`, Prometheus `/q/metrics` e smoke-check
      Ingress `/q/health` in `scripts/k8s-dev-up.sh`).
- [x] **Step 8 — Dismissione `gateway` JVM, Monorepo 100% Quarkus 3.40.1.2 LTS Puro & CNCF Kubernetes Gateway API v1:**
    - Ricollocato l'unico endpoint di dominio che viveva impropriamente nel gateway (`GET /api/config/public` ->
      `GOOGLE_MAPS_API_KEY`) nel suo bounded context naturale `stands-service` come contratto API-First `GET
      /v1/stands/public-config` in [api/stands-api.yaml](../api/stands-api.yaml), con riscrittura edge `URLRewrite`
      `/api/config/public -> /v1/stands/public-config` (sanando anche un bug reale di K8s dove `/api/config/public` non
      era mappato nell'Ingress e cadeva nel fallback HTML della SPA NGINX).
    - Eliminati integralmente i moduli `gateway` e `common-observability` (Spring AOP), ogni dipendenza/plugin Spring
      Boot e Spring Cloud dal `pom.xml` root (ora **100% Quarkus 3.40.1.2 LTS puro**) e semplificato il `Dockerfile`
      multi-stage a puro Quarkus `fast-jar` a 4 layer (`java` diretto PID 1), risparmiando ulteriori `-256/512 MiB` RAM
      per replica e `-1` network hop su ogni chiamata API.
    - Migrato l'intero layer di routing Kubernetes (`k8s/`) dal legacy `Ingress v1` allo standard **CNCF Kubernetes
      Gateway API v1 (`gateway.networking.k8s.io/v1`)** su `traefik:v3.7.18` non-root (PSA `restricted`):
      `GatewayClass`, `Gateway` (`port: 8000` / `8443` + `cert-manager` `gatewayHTTPRoute`), `HTTPRoute` con timeout
      differenziati (`5s` CRUD, `20s` `/v1/sagas`), filtri `URLRewrite` e tracing OTLP gRPC verso Tempo; introdotto
      `traefik:v3.7.18` su `:8080` in `docker-compose.yml` (`docker/traefik/dynamic.yml`) per parità Dev/Prod e rimosso
      l'avvio di Vault dai test CI in `.github/workflows/ci-cd.yml`.

---

## 2. Governance Documentale Umani/AI (Diátaxis + ADR) & Design System Cross-Platform

Obiettivo: rendere la conoscenza architetturale, operativa e visiva dell'ecosistema **100% resiliente** a riavvii di
chat, cambi di modello/agente AI o ingresso di nuovi sviluppatori umani su tutti e 3 i repository
(`san-martino-services`,
`san-martino-user-panel`, `sanmartinoapp`).

- [x] **Fondamenta `AGENTS.md` Backend (`san-martino-services`):**
    - Introdotto lo standard vendor-neutral [AGENTS.md](../AGENTS.md) con *Progressive Disclosure* (tabella di routing
      verso `docs/*`), le 8 direttive obbligatorie (inclusi *No Sycophancy* e *Token-Efficient Docs*) e symlink di
      retrocompatibilità `CLAUDE.md -> AGENTS.md`.
- [ ] **Ristrutturazione `docs/` secondo il framework Diátaxis & introduzione ADR (`san-martino-services`):**
    - Normalizzazione di tutti i file in `kebab-case.md` organizzati per scopo cognitivo:
        - `docs/ROADMAP.md` (evoluzione di `TODO.md` + consolidamento dei TODO sparsi, es. in `search-engine.md`).
        - `docs/adr/` (*Architecture Decision Records* in formato MADR numerato e immutabile: es.
          `0001-quarkus-3-40-lts-strangler-fig.md`, `0002-stateless-auth-keycloak-bff.md`,
          `0003-saga-kafka-vs-2pc-lra.md`, `0004-cdi-build-time-interceptors.md`).
        - `docs/architecture/` (visione d'insieme, flussi end-to-end, topologia dati/eventi).
        - `docs/guides/` (runbook operativi: `vault.md`, `kubernetes.md`, `ci-cd.md`, `release.md`, `observability.md`,
          `audit-logging.md`).
        - `docs/standards/` (`coding-standards.md`, linee guida contratti OpenAPI & errori RFC 7807).
- [ ] **Estensione standard `AGENTS.md` + Diátaxis a `san-martino-user-panel` e `sanmartinoapp`:**
    - Creazione di `AGENTS.md` (+ symlink `CLAUDE.md`), `docs/ROADMAP.md`, `docs/adr/` e `docs/standards/` anche nei
      repository Angular e Android, con routing esplicito verso contratti OpenAPI e Design System condiviso.
- [ ] **Design System & Linee Guida UI/UX Unificate (`DESIGN_SYSTEM.md` — Web Panel + App Android):**
    - **Palette Colori & Design Tokens semantici (modello W3C Design Tokens):** definizione di ruoli semantici
      Light/Dark (`brand.primary`, `brand.secondary`, `surface.canvas`, `surface.card`, `text.primary`, `text.muted`,
      `status.success`, `status.warning`, `status.danger`) con verifica contrasto WCAG AA e mappatura 1:1 tra CSS
      Variables / Angular (`san-martino-user-panel`) e Material 3 `ColorScheme` in Jetpack Compose (`sanmartinoapp`).
    - **Tipografia, Griglia Spaziature & Elevazioni:** gerarchia tipografica, scala di spacing (`4px` / `8px`),
      `border-radius`, ombre e breakpoint responsive/mobile.
    - **Iconografia Unificata:** adozione e mappatura 1:1 di una famiglia coerente tra Web e Android (dimensioni
      standard
      `16/20/24px`, spessore uniforme e dizionario semantico delle icone di dominio: cantina, piatto, vino/bevanda,
      pulsantiera/coda ordini, edizione evento, recensione, moderazione, ruoli staff).
    - **Contratto Stati UI & Gestione Errori:** pattern condivisi per *Loading (Skeleton vs Spinner)*, *Empty State*,
      *Toast/Feedback*, modali distruttive, visibilità azioni RBAC e traduzione uniforme degli errori backend **RFC
      7807 (`application/problem+json`)** comprensivi di `X-Correlation-Id`.
    - **Audit & Convergenza UI:** rimozione progressiva di colori HEX hardcoded, icone incoerenti e stili duplicati su
      Web Panel e App Android a favore dei token centralizzati.

---

## 3. Gestione Economica di Piatti, Bevande e Incassi (Business)

- [ ] **Listino prezzi multi-edizione (`menu_items`):**
    - Introduzione del prezzo unitario (`BigDecimal` / `NUMERIC(10,2)` o centesimi interi) per piatti e vini,
      differenziabile per singola edizione della festa mantenendo il legame storico tramite `canonical_item_id`.
    - Visualizzazione prezzi su App Android (`MenuScreen`, scheda cantina) e gestione nel Web Panel (`admin-stand`).
- [ ] **Gestione Cassa, Totale Ordine e Pagamenti:**
    - Storicizzazione dello *snapshot* del prezzo unitario in `stand_order_items` all'emissione dell'ordine in
      **Postazione Cassa**, calcolo automatico di `total_amount` e resto.
    - Tracciamento metodo di pagamento (`CASH`, `POS`, `TOKEN` gettoni cantina, `FREE` omaggio staff) ed eventuali menu
      degustazione/combo.
- [ ] **Dashboard Incassi & Rendicontazione Cantina:**
    - Reportistica economica in tempo reale e storica per cantina (`ROLE_STAND_OWNER` / `ROLE_ADMIN`): incasso totale,
      split cibo/bevande, top piatti per ricavo, confronto tra edizioni ed export CSV/PDF di chiusura serata.

---

## 4. Qualità del Codice & Copertura Test (CI/CD & Portfolio)

- [ ] **Test Coverage con JaCoCo (`jacoco-maven-plugin`):**
    - Generazione report XML aggregati di copertura test su tutti i moduli (con esclusione dei package generati da
      OpenAPI).
- [ ] **Integrazione SonarQube Cloud (workflow non bloccante):**
    - Affiancare al controllo autonomo SpotBugs + PMD un workflow GitHub Actions dedicato a **SonarQube Cloud** (piano
      gratuito *Open Source* per repository pubblici) per esporre badge e metriche di *Quality Gate*, *Coverage*,
      *Security Hotspots* e *Technical Debt*.

---

## 5. Provisioning Hardware ESP32 da Browser (IoT)

- [ ] **Web Flasher / Configuratore USB nel Pannello Cantina (`Web Serial API`):**
    - Pulsante *"Carica su dispositivo"* nella configurazione Pulsantiera di `san-martino-user-panel` per scrivere via
      USB sull'ESP32 il firmware e i parametri della cantina (`standId`, `deviceToken`, `stationRole`, Wi-Fi), definendo
      la policy di autorizzazione (`ROLE_ADMIN` / `ROLE_IOT_INSTALLER` vs `ROLE_STAND_OWNER`).
