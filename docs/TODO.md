# Roadmap & Backlog — Ecosistema San Martino

Documento di tracciamento delle evoluzioni tecniche, didattiche e di business pianificate per l'ecosistema **"Le Cantine
di San Martino"** (`san-martino-services`, `san-martino-user-panel`, `sanmartinoapp`).

---

## 1. Porting Architetturale & Didattico Spring Boot 4 -> Quarkus 3.40 LTS (In Corso)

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
- [ ] **Step 3 — Libreria di Osservabilità & Audit Quarkus (`common-observability-quarkus`):**
    - Porting di `@Logged`, `@Masked` e `@Auditable` da Spring AOP runtime a **Jakarta CDI `@InterceptorBinding`**
      build-time (zero reflection), filtri JAX-RS per `X-Correlation-Id`, OpenTelemetry OTLP, Prometheus (`/q/metrics`)
      e SmallRye Health (`/q/health/*`).
- [ ] **Step 4 — Microservizio CRUD Stateful API-First (`events-service` -> Quarkus 3.40 LTS):**
    - **Hibernate ORM with Panache** (*Repository Pattern* vs *Active Record*), Flyway, **Java 25 Virtual Threads (
      `@RunOnVirtualThread`)**, Quarkus Dev Services / Testcontainers.
- [ ] **Step 5 — Microservizi Event-Driven su Kafka (`audit-service` & `notifications-service` -> Quarkus 3.40 LTS):**
    - **SmallRye Reactive Messaging (`@Incoming`)**, gestione offset/DLQ e push FCM.
- [ ] **Step 6 — Core Domain Complesso (`stands-service` -> Quarkus 3.40 LTS):**
    - Query Panache/JPA multi-edizione, concorrenza `StandKeypadService` e sicurezza granulare `@RolesAllowed` +
      `JsonWebToken`.
- [ ] **Step 7 — Saghe Distribuite, Resilienza & Cloud Tuning (`saga-orchestrator` + Container/K8s):**
    - MicroProfile `@RegisterRestClient`, **SmallRye Fault Tolerance** (`@Timeout`, `@Retry`, `@CircuitBreaker`,
      `@Fallback`), *Transactional Outbox Pattern* e ottimizzazione `Dockerfile` (`fast-jar` Quarkus) + probe K8s
      `/q/health/live` e `/q/health/ready`.

---

## 2. Gestione Economica di Piatti, Bevande e Incassi (Business)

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

## 3. Qualità del Codice & Copertura Test (CI/CD & Portfolio)

- [ ] **Test Coverage con JaCoCo (`jacoco-maven-plugin`):**
    - Generazione report XML aggregati di copertura test su tutti i moduli (con esclusione dei package generati da
      OpenAPI).
- [ ] **Integrazione SonarQube Cloud (workflow non bloccante):**
    - Affiancare al controllo autonomo SpotBugs + PMD un workflow GitHub Actions dedicato a **SonarQube Cloud** (piano
      gratuito *Open Source* per repository pubblici) per esporre badge e metriche di *Quality Gate*, *Coverage*,
      *Security Hotspots* e *Technical Debt*.

---

## 4. Provisioning Hardware ESP32 da Browser (IoT)

- [ ] **Web Flasher / Configuratore USB nel Pannello Cantina (`Web Serial API`):**
    - Pulsante *"Carica su dispositivo"* nella configurazione Pulsantiera di `san-martino-user-panel` per scrivere via
      USB sull'ESP32 il firmware e i parametri della cantina (`standId`, `deviceToken`, `stationRole`, Wi-Fi), definendo
      la policy di autorizzazione (`ROLE_ADMIN` / `ROLE_IOT_INSTALLER` vs `ROLE_STAND_OWNER`).
