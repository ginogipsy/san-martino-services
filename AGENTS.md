# AGENTS.md — Entrypoint Unificato per Umani e Agenti AI (Ecosistema San Martino)

Fonte di verità operativa per sviluppatori e agenti AI (Gemini/Antigravity, Claude Code tramite symlink `CLAUDE.md`,
JetBrains Junie, Cursor, GitHub Copilot, Codex) sull'ecosistema distribuito **"Le Cantine di San Martino"** (Arce, FR).

> **Principio di Context Engineering (*Progressive Disclosure*):** questo file è volutamente una mappa ad alta densità.
> **Prima di iniziare o riprendere qualsiasi attività**, consulta sempre [docs/TODO.md](docs/TODO.md) per lo stato
> corrente dei lavori e apri i documenti verticali indicati nella **Sezione 3** in base ai moduli toccati.

---

## 1. Mappa dell'Ecosistema Multi-Repository

```text
/home/francesco-grossi/Projects/san-martino/
├── san-martino-services/         # Backend monorepo Maven 100% Quarkus 3.40.1.2 LTS (Java 25 LTS) + K8s Gateway API v1 + IoT
├── san-martino-user-panel/       # Frontend Web SPA amministrazione cantine (Angular 21 / NGINX unprivileged)
└── sanmartinoapp/                # App Mobile Android nativa per i visitatori (Kotlin / Jetpack Compose)
```

---

## 2. Regole Architetturali & Metodo di Lavoro (Obbligatorie)

Ogni intervento (umano o AI) deve rispettare rigorosamente queste direttive:

1. **Schiettezza intellettuale assoluta (*No Sycophancy*):** gli agenti AI devono essere diretti, critici e non
   compiacenti nel valutare richieste o proporre soluzioni, senza edulcorare o mitigare la risposta. Se un flusso,
   un'idea o una scelta architetturale proposta è fallace, ridondante, sovra-ingegnerizzata o insensata, **va detto
   immediatamente ed esplicitamente**, motivando il rifiuto tecnico e proponendo l'alternativa corretta.
2. **Living Documentation coerente e *Token-Efficient*:** ogni modifica deve aggiornare contestualmente `README.md`, le
   guide impattate e [docs/TODO.md](docs/TODO.md) privilegiando **alta densità informativa e risparmio di token**
   (*Single Source of Truth*, zero duplicazioni tra file, elenchi/tabelle sintetiche e rimandi *Progressive Disclosure*
   anziché prosa prolissa).
3. **Solo versioni LTS stabili:** adottare esclusivamente le ultime release **LTS** (`Java 25 LTS`, `Quarkus 3.40 LTS` /
   `3.40.1.2`, `PostgreSQL 17`, `Node 22 LTS`).
4. **Procedere a step atomici con taglio da Senior Software Architect:** avanzare un passo alla volta spiegando *cosa*
   viene fatto e *perché* (motivazioni architetturali, impatti FinOps su RAM/CPU, scalabilità e scelte di dominio), come
   un Architect che forma un ingegnere del team.
5. **Giustificare rimozioni e introduzioni di flussi:** esplicitare sempre perché un pattern, database o flusso viene
   rimosso, mantenuto o sostituito (es. eliminazione DB superflui a favore di statelessness, scelta di *Saga Pattern* su
   Kafka rispetto a 2PC/XA o LRA, sostituzione di API Gateway JVM con CNCF Kubernetes Gateway API v1, ecc.).
6. **Pattern Cloud-Native first:** privilegiare servizi stateless dove possibile, Dependency Injection *build-time*
   (`ArC`), **Java 25 Virtual Threads** (`@RunOnVirtualThread`), contratti **API-First OpenAPI 3** con errori standard
   **RFC 7807** (`application/problem+json`), routing infrastrutturale **CNCF Kubernetes Gateway API v1**,
   esternalizzazione segreti su Vault/KMS e conformità Kubernetes Pod Security Admission `restricted`.
7. **Analisi sistematica dei Trade-off:** illustrare sempre vantaggi e svantaggi di ogni scelta progettuale.
8. **Verifica reale, Sicurezza & Git:**
    - **Mai committare segreti** (`.env*`, `*.pem`, `*.key`, credenziali Firebase, `**/secrets/`).
    - **Mai modificare file generati** in `target/generated-sources/openapi/` (la fonte di verità è `api/*.yaml`).
    - **Validare sempre con build e test reali** (`./mvnw verify`, PMD, SpotBugs, `kubectl kustomize`) distinguendo con
      trasparenza ciò che è verificato in locale da ciò che richiede CI/cluster.
    - **Nessun `git push` automatico:** eseguire `commit` o `push` solo su esplicita richiesta dell'utente.

---

## 3. Routing Documentale (*Progressive Disclosure* — Leggi prima di agire)

| Ambito / Task                                                         | Documento Fonte di Verità                                          |
|:----------------------------------------------------------------------|:-------------------------------------------------------------------|
| **Stato lavori corrente, roadmap migrazione Quarkus & backlog**       | [docs/TODO.md](docs/TODO.md)                                       |
| **Architettura e ADR migrazione 100% Quarkus 3.40 LTS + Gateway API** | [docs/QUARKUS_MIGRATION_GUIDE.md](docs/QUARKUS_MIGRATION_GUIDE.md) |
| **Standard codice Java 25, DTO, MapStruct, PMD & SpotBugs**           | [docs/CODING_STANDARDS.md](docs/CODING_STANDARDS.md)               |
| **Contratti REST API-First & documentazione HTML Redocly**            | `api/*.yaml` e `docs/api/`                                         |
| **Gestione segreti HashiCorp Vault (`quarkus-vault`)**                | [docs/VAULT_INTEGRATION.md](docs/VAULT_INTEGRATION.md)             |
| **Logging ECS JSON, Tracing OTLP (Tempo) & Metriche Prometheus**      | [docs/observability.md](docs/observability.md)                     |
| **Audit trail eventi di business su Kafka (`@Auditable`)**            | [docs/audit-logging.md](docs/audit-logging.md)                     |
| **Motore di ricerca cantine/piatti (fuzzy, sinonimi, analytics)**     | [docs/search-engine.md](docs/search-engine.md)                     |
| **Manifest Kubernetes Kustomize & CNCF Gateway API v1**               | [docs/kubernetes.md](docs/kubernetes.md)                           |
| **Pipeline GitHub Actions, quality gate e rigenerazione OpenAPI**     | [docs/ci-cd.md](docs/ci-cd.md)                                     |
| **Smart Versioning, Git Flow e processo di rilascio**                 | [docs/RELEASE_GUIDE.md](docs/RELEASE_GUIDE.md)                     |

---

## 4. Architettura Moduli, Comandi Canonici & Gotchas

### Backend (`san-martino-services`) — Monorepo 100% Quarkus 3.40.1.2 LTS + CNCF Kubernetes Gateway API v1

* **Edge Gateway (`Traefik v3.7.18` — CNCF `Gateway API v1` su K8s / File Provider `:8080` su Compose)**: sostituisce il
  vecchio `gateway` JVM eliminando 1 network hop e `256–512 MiB` RAM; gestisce `Gateway` + `HTTPRoute` (`/v1/**`,
  timeout `5s` CRUD / `20s` `/v1/sagas`, `URLRewrite` zero-downtime `/api/auth` → `/v1/auth` e `/api/config/public` →
  `/v1/stands/public-config`, CORS locale `:4200` e tracing OTLP gRPC verso Tempo).
* `auth-service` *(**Quarkus 3.40.1.2 LTS** — `:8085`)*: BFF / Anti-Corruption Layer **100% stateless** API-First
  (`api/auth-api.yaml` su `/v1/auth` + adapter legacy `/api/auth`), `@RunOnVirtualThread`, `quarkus-oidc`,
  `quarkus-vault`, `@RegisterRestClient` verso Keycloak 26.
* `events-service` *(**Quarkus 3.40.1.2 LTS** — `:8081`)*: CRUD API-First edizioni della festa (`UPCOMING` / `PAST`),
  Hibernate ORM Panache (`PanacheRepositoryBase`), Agroal PostgreSQL 17, Flyway 12, `@RunOnVirtualThread`.
* `stands-service` *(**Quarkus 3.40.1.2 LTS** — `:8082`)*: cantine multi-edizione, menu storici, ricerca intelligente,
  config pubblica (`GET /v1/stands/public-config`), moderazione recensioni, preferiti, permessi staff e coda ordini IoT
  ESP32 a 3 postazioni con Panache PostgreSQL 17, cache Caffeine, OIDC + `X-Device-Token` constant-time, lock
  `PESSIMISTIC_WRITE` e `@RunOnVirtualThread`.
* `saga-orchestrator` *(**Quarkus 3.40.1.2 LTS** — `:8083`)*: orchestrazione saghe distribuite senza connessioni DB
  trattenute su I/O remoto, `@RegisterRestClient` + **SmallRye Fault Tolerance** (`@Timeout`, `@Retry`,
  `@CircuitBreaker`), **Transactional Outbox Pattern** PostgreSQL 17 (`FOR UPDATE SKIP LOCKED` + `@Scheduled`) verso
  Kafka ed errori RFC 7807.
* `notifications-service` *(**Quarkus 3.40.1.2 LTS** — `:8084`)*: consumer Kafka SmallRye Reactive Messaging
  (`@Incoming("saga-events")` + `@RunOnVirtualThread` + DLQ `sanmartino.saga.events.dlq`) e push FCM.
* `audit-service` *(**Quarkus 3.40.1.2 LTS** — `:8086`)*: consumer Kafka SmallRye Reactive Messaging
  (`@Incoming("audit-events")` + DLQ `sanmartino.audit.events.dlq`), persistenza idempotente Panache PostgreSQL 17 JSONB
  e API-First `api/audit-api.yaml` protetta OIDC `ROLE_ADMIN`.
* `common-observability-quarkus` *(**Quarkus 3.40.1.2 LTS**)*: libreria condivisa Jandex (`META-INF/jandex.idx`) con
  `@Logged`, `@Masked`, `@Auditable`, `KeycloakRoleAugmentor` centralizzato, filtri HTTP/REST Client/Kafka
  `X-Correlation-Id`, OTLP tracing, metriche Prometheus (`/q/metrics`) e audit Kafka.
* `iot/esp32-stand-keypad`: firmware Arduino/ESP32 per pulsantiere fisiche Cassa, Cucina e Consegna (5 display TM1637 +
  10 slot LED/pulsanti).

```bash
docker compose up -d                                        # Avvia infra locale + Traefik edge (:8080), Vault, Postgres, Kafka, Keycloak, LGTM
./mvnw -pl common-observability-quarkus -am install -DskipTests # Pubblica parent + libreria in ~/.m2 (necessario prima del tasto Run/Debug Quarkus di IntelliJ)
./mvnw -pl stands-service quarkus:dev                       # Avvia un servizio Quarkus in live-coding dev mode (:8081..:8086)
./mvnw clean verify                                         # Build, test autonomi (Dev Services) e analisi statica dell'intero reactor
./mvnw -pl :<module> -am test pmd:check spotbugs:check      # Verifica rapida singolo modulo + quality gate
docker build --build-arg SERVICE=<service> -t ghcr.io/ginogipsy/sanmartino/<service>:dev .
./scripts/k8s-dev-up.sh                                     # Cluster locale Kind + Gateway API v1 CRDs + Traefik (sanmartino.local)
```

* **Gotchas Backend:** il `pom.xml` root è **100% Quarkus 3.40.1.2 LTS puro** (zero dipendenze Spring Boot/Cloud); tutti
  i test `@QuarkusTest` sono completamente autonomi senza Vault attivo (Dev Services `postgres:17-alpine` +
  `KafkaCompanionResource` + `quarkus.http.test-port: 0`; omettere sempre `jdbc.url` e `kafka.bootstrap.servers` nel
  profilo `%test`). Quando si usa il pannello **Services → Quarkus (Run/Debug)** di IntelliJ, l'IDE lancia Maven sul
  singolo sottomodulo isolato (fuori dal reactor root): se `common-observability-quarkus` o `${revision}` sono cambiati,
  eseguire una volta `./mvnw -pl common-observability-quarkus -am install -DskipTests` per installare il JAR in `~/.m2`.
  Su Kubernetes con Traefik v3 non-root (PSA `restricted`), le porte dei `listeners` del `Gateway` devono coincidere con
  gli `entryPoints` interni del container (`8000` / `8443`), mentre il `Service` rimappa `80 -> 8000` e `443 -> 8443`.

### Web User Panel (`san-martino-user-panel`) & Android App (`sanmartinoapp`)

* **Web Panel (Angular 21):** `npm install`, `npm start` (`:4200` con proxy verso `:8080`), `npm run build`, `npm test`.
  Usa esclusivamente URL relativi `/v1/*`.
* **Android App (Kotlin / Compose):** `./gradlew assembleDebug`, `./gradlew test`, `./gradlew :app:syncOpenApiSpecs`,
  `./gradlew :app:openApiGenerateEvents :app:openApiGenerateStands :app:openApiGenerateAuth`. Su emulatore API 36+ **non
  usare `10.0.2.2`**: usare `http://127.0.0.1:8080/` con `./gradlew adbReverse`. Non modificare `versionCode`/
  `versionName` fuori da `version.properties`.

---

## 5. Convenzioni Git Flow & Commit (Tutti i Repository)

* **Branch principali:** `develop` (integrazione) e `master` (produzione — **non** `main`).
* **Naming branch obbligatorio (3 cifre):** `feature/<NNN>-<descrizione-kebab-case>` o
  `bugfix/<NNN>-<descrizione-kebab-case>` → PR verso `develop`; `release/<ver>` / `hotfix/<ver>` → PR verso `master` +
  back-merge.
* **Formato messaggi di commit obbligatorio:**
  ```text
  (#NNN) descrizione concisa (un commit = un singolo cambiamento logico)
  ```
