# Architettura & Guida Didattica: Migrazione da Spring Boot 4 a Quarkus 3.40 LTS

Questo documento costituisce l'**Architecture Decision Record (ADR)** e la guida architetturale viva della migrazione
dell'ecosistema **"Le Cantine di San Martino"** da **Spring Boot 4.0.6** a **Quarkus 3.40 LTS** su **Java 25 LTS**.

---

## 1. Perché le aziende migrano da Spring Boot a Quarkus? (Visione Business & FinOps)

Quando un'azienda pianifica un porting Spring Boot -> Quarkus per il Cloud / Kubernetes, la motivazione **non è quasi
mai sintattica**, ma **economica e operativa (FinOps & Cloud-Native)**:

| Dimensione                         | Spring Boot (Modello Tradizionale Runtime)                                                                                                                       | Quarkus 3.40 LTS (Modello Build-Time)                                                                                                                                                                          | Impatto di Business                                                                                                           |
|------------------------------------|------------------------------------------------------------------------------------------------------------------------------------------------------------------|----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|-------------------------------------------------------------------------------------------------------------------------------|
| **Fase di lavoro pesante**         | **A Runtime** (all'avvio del container): scansione classpath, reflection estensiva, generazione dinamica proxy CGLIB/JDK, parsing configurazioni e metadati JPA. | **A Build-Time** (`mvn package`): l'analisi CDI (`ArC`), il wiring delle rotte HTTP, l'enhancement bytecode di Hibernate e la lettura delle annotazioni avvengono durante la compilazione.                     | Startup 3x–10x più rapido su JVM standard; fino a 50x–100x in Native Image (GraalVM / Mandrel).                               |
| **Impronta RAM (RSS)**             | Più alta (metadati di reflection, classloader e proxy tenuti in memoria per tutta la vita del pod).                                                              | Ridotta del **35%–50% su JVM** (e fino all'80% in Native), perché le classi di bootstrap non finiscono nemmeno nel runtime.                                                                                    | **Taglio diretto della bolletta Cloud (AWS EKS / GCP GKE / Azure AKS)**: a parità di nodi K8s girano quasi il doppio dei pod. |
| **Autoscaling (HPA / Serverless)** | Cold-start di alcuni secondi: richiede repliche minime sempre accese (*warm*).                                                                                   | Cold-start sub-secondo: ideale per **Horizontal Pod Autoscaler (HPA)** aggressivo durante i picchi della festa (es. sabato sera alle 20:30 alle cantine) e *scale-to-zero* fuori stagione.                     | Elasticità reale sui picchi di traffico cittadino senza pagare capacità inutilizzata.                                         |
| **Motore I/O sottostante**         | Servlet bloccante Tomcat (o Netty separato su WebFlux, con due stack incompatibili).                                                                             | **Eclipse Vert.x / Netty unificato**: un unico motore event-loop non-blocking che supporta insieme codice imperativo (su worker thread o **Java 25 Virtual Threads `@RunOnVirtualThread`**) e codice reattivo. | Un solo stack HTTP/Messaging ad altissimo throughput.                                                                         |

### Svantaggi e Rischi da conoscere (Domanda classica da colloquio!)

Un buon Architect non vende mai una tecnologia come "zero difetti". Ecco i **contro reali di Quarkus** rispetto a
Spring:

1. **Ecosistema di librerie terze:** Qualsiasi libreria Java che usa *reflection* pesante a runtime funziona subito su
   JVM Quarkus, ma se si compila in **GraalVM Native** richiede un'estensione Quarkus dedicata o configurazione manuale
   di `reflect-config.json` (oltre a build native lunghe 3–6 minuti in CI). *Scelta pragmatica enterprise:* usare
   **Quarkus in modalità JVM su Java 25 LTS** (dove si ottiene già il 70% dei benefici build-time senza i costi di
   compilazione nativa) riservando il *Native* solo a workload serverless/edge.
2. **Curva di apprendimento CDI vs Spring IoC:** In Jakarta CDI (`ArC`) gli scope sono più rigorosi
   (`@ApplicationScoped` usa client proxy e richiede costruttore no-arg package-private oltre a quello `@Inject`, mentre
   `@Singleton` no), e non esiste la "magia runtime" di `@ConditionalOnBean` arbitrario a caldo: le decisioni
   architetturali sono più esplicite.
3. **Maturità di alcuni moduli di nicchia:** Spring Cloud / Spring Batch / Spring Integration hanno 15+ anni di
   connettori enterprise già pronti; su Quarkus per integrazioni complesse ci si appoggia ad **Apache Camel Quarkus** o
   alle specifiche **Jakarta EE 10 / MicroProfile**.

---

## 2. Mappa delle Equivalenze: Spring Boot 4 vs Quarkus 3.40 LTS

| Funzionalità in San Martino      | Stack attuale (Spring Boot 4)                                        | Stack Target (Quarkus 3.40 LTS)                                                                                               | Standard di Riferimento             |
|----------------------------------|----------------------------------------------------------------------|-------------------------------------------------------------------------------------------------------------------------------|-------------------------------------|
| **Dependency Injection**         | `@Service`, `@Component`, `@Configuration`, `@Bean`                  | `@ApplicationScoped`, `@Singleton`, `@Produces`, `@Inject` (`quarkus-arc`)                                                    | **Jakarta CDI 4.1**                 |
| **REST Controller & JSON**       | `@RestController`, `@GetMapping`, Jackson                            | `@Path`, `@GET`/`@POST`, `quarkus-rest-jackson` (RESTEasy Reactive)                                                           | **Jakarta REST (JAX-RS 3.1)**       |
| **Validazione DTO**              | `spring-boot-starter-validation`                                     | `quarkus-hibernate-validator` (`@Valid`, `@NotBlank`)                                                                         | **Jakarta Validation 3.0**          |
| **Configurazione**               | `@Value`, `@ConfigurationProperties` (`application.yaml`)            | `@ConfigProperty`, `@ConfigMapping` (`quarkus-config-yaml`)                                                                   | **MicroProfile Config**             |
| **Segreti Runtime**              | `spring-cloud-starter-vault-config`                                  | `quarkus-vault` (KV v1/v2 + Kubernetes Auth nativo)                                                                           | Quarkiverse Vault                   |
| **Sicurezza JWT / OIDC**         | `spring-boot-starter-oauth2-resource-server` + `SecurityFilterChain` | `quarkus-oidc` / `quarkus-smallrye-jwt` + `@RolesAllowed` / `@Authenticated`                                                  | **Jakarta Security / MP JWT**       |
| **Client HTTP**                  | `RestTemplate` / `RestClient`                                        | `@RegisterRestClient` (`quarkus-rest-client-jackson`)                                                                         | **MicroProfile REST Client**        |
| **Database & Migrazioni**        | Spring Data JPA + Flyway                                             | `quarkus-hibernate-orm-panache` + `quarkus-jdbc-postgresql` + `quarkus-flyway`                                                | **Jakarta Persistence 3.1**         |
| **Kafka Messaging**              | `spring-kafka` (`@KafkaListener`, `KafkaTemplate`)                   | `quarkus-messaging-kafka` (`@Incoming`, `@Outgoing`, `Emitter`)                                                               | **MicroProfile Reactive Messaging** |
| **Resilienza / Circuit Breaker** | Resilience4j                                                         | `quarkus-smallrye-fault-tolerance` (`@CircuitBreaker`, `@Timeout`, `@Fallback`, `@Retry`)                                     | **MicroProfile Fault Tolerance**    |
| **Health, Metriche, Tracing**    | Spring Boot Actuator + Micrometer + OTel                             | `quarkus-smallrye-health` (`/q/health/*`) + `quarkus-micrometer-registry-prometheus` (`/q/metrics`) + `quarkus-opentelemetry` | **MP Health + OTel + Prometheus**   |

---

## 3. Strategia di Migrazione Scelta: *Strangler Fig* + *Contract-First Anti-Corruption*

Per migrare un sistema in produzione senza bloccare il business né rompere App Android e Web Panel, **non si fa mai una
riscrittura "Big Bang" al buio**. Applichiamo due pattern fondamentali:

### A. Pattern *Strangler Fig* (Migrazione Incrementale per Microservizio)

1. L'**Ingress Kubernetes** e l'**API Gateway** fungono da facciata stabile verso i client esterni (`sanmartinoapp` e
   `san-martino-user-panel`).
2. Ogni microservizio possiede il proprio database isolato (*Database-per-Service*) e comunica via HTTP/OpenAPI o eventi
   Kafka JSON: **un microservizio Quarkus e un microservizio Spring Boot possono convivere nello stesso cluster e nello
   stesso monorepo Maven** senza nemmeno sapere in quale framework è scritto il vicino!
3. Migriamo un servizio alla volta verificando a ogni step che tutti i test e i contratti restino verdi.

### B. Pattern *API-First & URL Versioning* (`/v1/...`)

Analizzando il sistema prima della migrazione, sono emersi **tre debiti tecnici su `auth-service`** che avrebbero
ostacolato il porting a Quarkus e il cloud:

1. **Incoerenza dei path HTTP:** Tutti i microservizi business espongono `/v1/events`, `/v1/stands`, `/v1/sagas`,
   `/v1/audit-logs`, mentre `auth-service` esponeva `/api/auth` (costringendo l'Ingress K8s e il Gateway ad avere regole
   speciali fuori dallo standard `/v1/**`) più tre controller legacy non usati dai client (`/api/users`,
   `/api/admin/users`, `/api/users/check-plan`) che esponevano direttamente
   `org.keycloak.representations.idm.UserRepresentation` nella risposta JSON (accoppiamento stretto al vendor IAM!).
2. **Assenza di Contratto OpenAPI (`api/auth-api.yaml`):** A differenza di `events`, `stands`, `sagas` e `audit`,
   `auth-service` non era API-First e restituiva `ResponseEntity<?>` / `Map.of("message", ...)` invece dello standard
   **RFC 7807 Problem Details** (`application/problem+json`).
3. **Database inutilizzato su `auth-service`:** `auth-service` apriva un pool JDBC verso un PostgreSQL dedicato (`5437`)
   con `V1__init.sql` vuoto, senza alcuna entità JPA (tutta l'identità vive su Keycloak!). In ottica Cloud/Quarkus,
   eliminare una dipendenza stateful inutile rende `auth-service` **100% stateless**, istantaneo nello startup e
   scalabile orizzontalmente a costo zero.

---

## 4. Chiarimento Architetturale sul *Saga Pattern* in Quarkus

> **Domanda frequente:** *"Ho letto che in Quarkus non si usa il Saga Pattern: è vero?"*

**Risposta da Architect: Falso — è un equivoco molto diffuso online tra due concetti diversi!**

1. **Cosa NON si usa nei microservizi Cloud-Native (né in Quarkus né in Spring moderno):**
    - Non si usano le **transazioni distribuite sincrone 2PC/XA (`JTA` multi-risorsa bloccante)** tra microservizi
      diversi via rete, perché bloccano i lock sul DB e violano il teorema CAP / l'autonomia dei servizi.
2. **Cosa SI USA invece in Quarkus per le transazioni di business multi-servizio:**
    - **Il Saga Pattern è esattamente la soluzione raccomandata anche nell'ecosistema Quarkus / Red Hat!** Esistono tre
      modi idiomatici in Quarkus:
        1. **Saga Orchestrata (come il nostro `saga-orchestrator`):** Un servizio coordina i passi invocando gli altri
           servizi (via REST Client dichiarativo `@RegisterRestClient` o comandi Kafka) ed esegue azioni compensative
           esplicite in caso di errore, salvando lo stato della saga su PostgreSQL.
        2. **MicroProfile LRA (*Long Running Actions* — `quarkus-narayana-lra`):** Quarkus possiede addirittura
           un'estensione ufficiale Red Hat Narayana che standardizza le Saghe HTTP tramite annotazioni `@LRA`,
           `@Compensate` e `@Complete`! (Spesso non la si adotta solo perché richiede di deployare un *LRA Coordinator*
           dedicato in più nel cluster).
        3. **Saga Coreografata + *Transactional Outbox Pattern* (`quarkus-messaging-kafka` / Debezium):** Invece di fare
           `db.save()` e `kafka.send()` separati (rischio di *dual-write* se il pod muore a metà), il servizio scrive
           l'evento in una tabella `outbox_events` nella stessa transazione SQL e lo pubblica su Kafka in modo garantito
           (*At-Least-Once*) con consumatori idempotenti.

Quando migreremo `saga-orchestrator` nello Step dedicato, manterremo il flusso di business dell'orchestratore
migliorandolo con **REST Client tipizzati MicroProfile + Fault Tolerance + Outbox/Idempotency**, così avrai entrambi gli
argomenti pronti per il colloquio.

---

## 5. Piano Operativo Step-by-Step del Porting

| Step       | Modulo / Obiettivo                                                                                                 | Concetti Quarkus & Cloud Imparati                                                                                                                                                                                                                                                                                                                                                                                      | Stato             |
|------------|--------------------------------------------------------------------------------------------------------------------|------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|-------------------|
| **Step 1** | **Contratto API-First `api/auth-api.yaml` (`/v1/auth`), Statelessness & Adattamento Client (`#67`, `#65`, `#66`)** | Uniformazione API Gateway `/v1/**` + Circuit Breaker `authCb`, rimozione DB `postgres-auth` inutilizzato, rimozione leak DTO Keycloak e Lombok, RFC 7807 Problem Details, backward-compatibility zero-downtime (`/api/auth` + `/v1/auth`), generazione client OpenAPI Android + Web Panel (con protezione da *proactive auth*).                                                                                        | ✅ **Completato** |
| **Step 2** | **Primo Microservizio su Quarkus 3.40 LTS: `auth-service`**                                                        | Sostituzione interna di Spring Boot con **Quarkus 3.40.1.2 LTS** (contratto `/v1/auth` invariato!), `quarkus-rest-jackson` + `@RunOnVirtualThread` (Java 25), CDI `@ApplicationScoped`, `@ConfigMapping`, `quarkus-oidc` + `SecurityIdentityAugmentor`, `quarkus-vault:4.10.0`, `@RegisterRestClient`, `Dockerfile` ibrido `fast-jar`, K8s `quarkus-defaults.yaml` (-50% RAM), `@QuarkusTest`.                         | ✅ **Completato** |
| **Step 3** | **Libreria Condivisa & Osservabilità Quarkus (`common-observability-quarkus` / Interceptors CDI)**                 | Trasformazione degli `@Aspect` Spring AOP (`@Logged`, `@Auditable`) in **Jakarta CDI `@InterceptorBinding`** build-time (`META-INF/jandex.idx`), `@Nonbinding`, catena di priorità `100 -> 150 -> 200` esterna a `@Transactional`, `AuditExpressionEvaluator` zero-RCE senza Spring SpEL, filtri REST/Kafka per `X-Correlation-Id`.                                                                                    | ✅ **Completato** |
| **Step 4** | **Microservizio CRUD Stateful API-First: `events-service` -> Quarkus**                                             | **Hibernate ORM with Panache** (*Repository Pattern* vs *Active Record*), Flyway, **Java 25 Virtual Threads (`@RunOnVirtualThread`)**, Quarkus Dev Services / Testcontainers.                                                                                                                                                                                                                                          | ✅ **Completato** |
| **Step 5** | **Microservizio Event-Driven Kafka: `audit-service` & `notifications-service` -> Quarkus**                         | **SmallRye Reactive Messaging (`@Incoming` + `@RunOnVirtualThread`)**, commit `throttled`, Dead-Letter Queue (`.dlq`) su *poison pill*, idempotenza *At-Least-Once*, API-First RBAC `ROLE_ADMIN`.                                                                                                                                                                                                                      | ✅ **Completato** |
| **Step 6** | **Core Domain Complesso: `stands-service` -> Quarkus**                                                             | 9 `PanacheRepositoryBase` + proiezioni JPQL `record` Java 25, 5 cache Caffeine Micrometer, fix sicurezza JWT OIDC + `MessageDigest.isEqual` su `X-Device-Token`, concorrenza `LockModeType.PESSIMISTIC_WRITE` su Virtual Threads.                                                                                                                                                                                      | ✅ **Completato** |
| **Step 7** | **Saghe Distribuite & Resilienza: `saga-orchestrator` + Cloud/Container Tuning**                                   | Checkpoint DB brevi (zero JDBC trattenute su I/O HTTP), `@RegisterRestClient` + **SmallRye Fault Tolerance** (`@Timeout`, `@Retry` solo su `GET`/`DELETE` idempotenti, `@CircuitBreaker`), **Transactional Outbox Pattern** (`FOR UPDATE SKIP LOCKED` + `@Scheduled`), `6/6` servizi di dominio su Quarkus `-50%` RAM K8s.                                                                                             | ✅ **Completato** |
| **Step 8** | **Dismissione `gateway` JVM, Monorepo 100% Quarkus Puro & CNCF Kubernetes Gateway API v1**                         | Ricollocazione API-First `/v1/stands/public-config`, rimozione totale di Spring Boot (`gateway` + `common-observability`), `Dockerfile` puro Quarkus `fast-jar` a 4 layer (`java` PID 1), migrazione K8s da `Ingress v1` a **CNCF Gateway API v1** (`GatewayClass`, `Gateway` non-root `:8000`/`:8443`, `HTTPRoute` timeout `5s`/`20s` + `URLRewrite`, `cert-manager` `gatewayHTTPRoute`), Traefik `:8080` in Compose. | ✅ **Completato** |

---

## 6. Deep-Dive Step 2: `auth-service` su Quarkus 3.40.1.2 LTS

Nello Step 2 abbiamo migrato `auth-service` da Spring Boot 4.0.6 a **Quarkus 3.40.1.2 LTS** (su **Java 25 LTS**)
dimostrando sul campo il valore del pattern *Contract-First + Strangler Fig*: né l'API Gateway, né il Web Panel Angular,
né l'App Android hanno dovuto modificare una singola riga di codice.

### Scelte architetturali chiave attuate su `auth-service`

1. **API-First Jakarta REST (`jaxrs-spec`) + Java 25 Virtual Threads (`@RunOnVirtualThread`):**
    - Lo stesso file `api/auth-api.yaml` genera ora l'interfaccia `AuthApi` (`jakarta.ws.rs.*`) implementata da
      `AuthResource`.
    - Poiché le chiamate verso Keycloak (OIDC Token Endpoint + Admin REST API) sono sincrone I/O-bound, annotare
      `AuthResource` e `LegacyAuthResource` con `@RunOnVirtualThread` delega l'esecuzione ai **Virtual Threads di Java
      25**, lasciando completamente liberi gli *event-loop thread* di Eclipse Vert.x.
2. **Client HTTP Dichiarativo (`@RegisterRestClient`) al posto di `RestClient` imperativo:**
    - `KeycloakOidcTokenClient` dichiara l'interfaccia verso `/realms/{realm}/protocol/openid-connect/token`; Quarkus
      genera l'implementazione a **build-time** su Vert.x (zero proxy dinamici JDK a runtime).
3. **Configurazione Tipizzata (`@ConfigMapping`) + HashiCorp Vault (`quarkus-vault 4.10.0`):**
    - `KeycloakProperties` valida la configurazione all'avvio (*fail-fast*).
    - In locale (`%dev`) usa token statico; in Kubernetes/Cloud (`vault-k8s-auth/quarkus-patch.yaml`) usa il JWT
      proiettato della `ServiceAccount` (`audience: vault`) senza segreti statici nei pod.
4. **Sicurezza OIDC + Lazy Auth (`quarkus.http.auth.proactive=false`) + RFC 7807 (`@ServerExceptionMapper`):**
    - `KeycloakRoleAugmentor` arricchisce `SecurityIdentity` a ogni richiesta normalizzando i ruoli realm in formato
      `ROLE_*`.
    - Impostando `proactive: false`, anche i token `Bearer` mancanti o scaduti attraversano i `@ServerExceptionMapper`
      (`ProblemExceptionMappers`), garantendo risposte **100% conformi a RFC 7807 (`application/problem+json`)**.
5. **Infrastruttura Ibrida Container & Kubernetes (FinOps -50% RAM):**
    - Il `Dockerfile` multi-stage riconosce automaticamente `target/quarkus-app` (`fast-jar` a 4 layer: `lib/`,
      `quarkus-run.jar`, `quarkus/`, `app/`) continuando a supportare i JAR layered Spring Boot.
    - In Kubernetes (`k8s/base/quarkus-defaults.yaml` e `k8s/overlays/cloud/quarkus-resources.yaml`), la label
      `app.kubernetes.io/runtime: quarkus` applica probe native `/q/health/started`, `/q/health/live`,
      `/q/health/ready`, scrape `/q/metrics` e **dimezza richieste e limiti di memoria** (`192Mi`/`384Mi` su Kind;
      `256Mi`/`512Mi` in Cloud contro `512Mi`/`1Gi` di Spring Boot).

---

## 7. Deep-Dive Step 3: `common-observability-quarkus` (Build-Time CDI vs Spring AOP)

| Aspetto                             | `common-observability` (Spring Boot 4)                                    | `common-observability-quarkus` (Quarkus 3.40 LTS)                                                                                                      |
|:------------------------------------|:--------------------------------------------------------------------------|:-------------------------------------------------------------------------------------------------------------------------------------------------------|
| **Meccanismo AOP**                  | `aspectjweaver` + proxy CGLIB generati a runtime su pointcut wildcard     | **Jakarta CDI `@InterceptorBinding`** (`@Logged`, `@Auditable`) generati a **build-time** da `ArC`                                                     |
| **Discovery libreria**              | `META-INF/spring/...AutoConfiguration.imports` a runtime                  | Indice **`META-INF/jandex.idx`** (`jandex-maven-plugin`) + `META-INF/beans.xml` a compile-time                                                         |
| **Ordine Interceptor vs DB**        | `@Order(100)` prima di `TransactionInterceptor`                           | `LoggingInterceptor` (`100`) → `AuditInterceptor` (`150`) → `@Transactional` (`200`): **nessun audit fantasma su rollback DB**                         |
| **Espressioni `@Auditable`**        | `spring-expression` (`SpelExpressionParser`, reflection + superficie RCE) | `AuditExpressionEvaluator` puro Java 25 (zero dipendenze, immune da RCE, 100% compatibile con `#param.prop` / `#result?.id?.toString()`)               |
| **Attributi `@Auditable`**          | Letti via AspectJ pointcut                                                | Annotati **`@Nonbinding`** (senza di esso CDI discriminerebbe i binding sul valore letterale di `action`)                                              |
| **Propagazione `X-Correlation-Id`** | `OncePerRequestFilter` + `ClientHttpRequestInterceptor` manuale           | `@ServerRequestFilter(preMatching=true)` + `@Provider ClientRequestFilter` automatico su tutti i `@RegisterRestClient` + `KafkaCorrelationInterceptor` |
| **Dipendenze Kafka**                | Auto-config condizionale `@ConditionalOnClass`                            | `<optional>true</optional>` + `@DefaultBean NoOpAuditPublisher` (zero socket/dipendenze Kafka sui servizi HTTP stateless come `auth-service`)          |

---

## 8. Deep-Dive Step 4: `events-service` (Panache Repository, Virtual Threads + JDBC & Parent POM Neutrale)

| Aspetto                      | Prima (Spring Boot 4.0.6)                                                   | Dopo (Quarkus 3.40.1.2 LTS)                                                                                                              |
|:-----------------------------|:----------------------------------------------------------------------------|:-----------------------------------------------------------------------------------------------------------------------------------------|
| **Pattern di Persistenza**   | `JpaRepository` (proxy dinamici JDK a runtime)                              | **Panache Repository Pattern** (`PanacheRepositoryBase<EventEntity, UUID>` generato a *build-time*; `EventEntity` resta JPA pura)        |
| **Auditing Timestamp DB**    | `@EnableJpaAuditing` + `AuditingEntityListener` (reflection Spring Aspects) | Callback standard Jakarta Persistence `@PrePersist` / `@PreUpdate` (zero dipendenze framework sull'entità)                               |
| **Transazioni & Round-trip** | `@Transactional(readOnly=true)` su `SELECT`; `existsById` + `deleteById`    | `SELECT` scalari in auto-commit Agroal (zero `BEGIN`/`COMMIT` JTA); `deleteById(id)` booleano in **1 solo round-trip SQL**               |
| **Concorrenza I/O JDBC**     | Thread di piattaforma Tomcat (`200` worker thread OS da ~1 MB ciascuno)     | **`@RunOnVirtualThread`** su Java 25 LTS (JEP 491 senza pinning su `synchronized`/JDBC; event-loop Vert.x mai bloccato)                  |
| **Test di Integrazione DB**  | `@SpringBootTest` + `@Testcontainers` boilerplate + Vault obbligatorio      | `@QuarkusTest` + **Quarkus Dev Services** (`postgres:17-alpine` automatico quando `jdbc.url` è omesso in `%test`, zero dipendenza Vault) |
| **Parent POM Monorepo**      | `<parent>spring-boot-starter-parent</parent>` (sovrascriveva i BOM figli!)  | Parent root **framework-neutral** con `spring-boot-dependencies` `<scope>import</scope>`: `quarkus-bom` (Hibernate 7.4, Flyway 12) vince |
| **Superficie Runtime**       | `springdoc-openapi-starter-webmvc-ui` esposto nel container                 | Rimosso Swagger UI a runtime (fonte unica: docs statiche Redocly in `docs/api/`); K8s `runtime: quarkus` con **-50% RAM**                |

---

## 9. Deep-Dive Step 5: `notifications-service` & `audit-service` (SmallRye Reactive Messaging, DLQ & RBAC API-First)

| Aspetto                             | Prima (Spring Boot 4.0.6)                                                                                          | Dopo (Quarkus 3.40.1.2 LTS)                                                                                                                               |
|:------------------------------------|:-------------------------------------------------------------------------------------------------------------------|:----------------------------------------------------------------------------------------------------------------------------------------------------------|
| **Consumer Kafka & Threading**      | `@KafkaListener` + `KafkaConsumerConfig` manuale (83 righe di factory + `@SuppressWarnings("unchecked")`)          | **`@Incoming` + `@RunOnVirtualThread`** (`quarkus-messaging-kafka`): zero classi di factory manuali, esecuzione I/O (FCM/JDBC) su Virtual Threads Java 25 |
| **Poison Pill & Dead-Letter Queue** | `ErrorHandlingDeserializer` senza DLQ (messaggi corrotti scartati silenziosamente; errori FCM inghiottiti nel log) | `StringDeserializer` + Jackson + **`failure-strategy: dead-letter-queue`** (`.dlq`): payload JSON grezzo preservato + header `dead-letter-reason`         |
| **Commit Offset & Idempotenza**     | Auto/batch commit Spring Kafka; `JpaRepository.save()` (`SELECT` + `UPDATE`) non esplicitamente idempotente        | `commit-strategy: throttled` (*At-Least-Once*) + upsert atomico PostgreSQL `INSERT ... ON CONFLICT (id) DO NOTHING` (`1` round-trip SQL, thread-safe)     |
| **Selezione Runtime FCM vs Stub**   | `@ConditionalOnProperty` Spring + `FileInputStream` obbligatorio                                                   | `@ConfigMapping` (`FcmConfig`) + CDI `@Typed` + `@Produces @DefaultBean`: toggle runtime via Vault/K8s senza rebuild OCI, con interceptor `@Logged`       |
| **Contratto REST `audit-service`**  | Controller manuale che esponeva `org.springframework.data.domain.Page` ignorando `api/audit-api.yaml`              | **API-First `jaxrs-spec`** (`AuditLogsApi` / `AuditLogPage`) + allowlist `sort` + bound `size <= 200` + errori **RFC 7807** su 400/401/403/404            |
| **Sicurezza OIDC `ROLE_ADMIN`**     | `AuditSecurityConfig` (`SecurityFilterChain`) + `KeycloakRoleConverter` duplicato                                  | `quarkus-oidc` (`proactive: false`) + `@RolesAllowed("ROLE_ADMIN")` + **`KeycloakRoleAugmentor` centralizzato** in `common-observability-quarkus`         |
| **Colonne JSONB Hibernate 7.4**     | Mapping implicito Spring Data JPA                                                                                  | `@JdbcTypeCode(SqlTypes.JSON)` con `quarkus.hibernate-orm.mapping.format.global: ignore` e `schema-management.strategy: validate`                         |

---

## 10. Deep-Dive Step 6: `stands-service` (Sicurezza JWT vs `X-Device-Token`, `PESSIMISTIC_WRITE` su Virtual Threads, Record Projections & Caffeine)

| Aspetto                                 | Prima (Spring Boot 4.0.6)                                                                                                   | Dopo (Quarkus 3.40.1.2 LTS)                                                                                                                                      |
|:----------------------------------------|:----------------------------------------------------------------------------------------------------------------------------|:-----------------------------------------------------------------------------------------------------------------------------------------------------------------|
| **Verifica Ruoli JWT vs Token ESP32**   | **Vulnerabilità critica:** `extractJwtRolesFromRequest()` decodificava il payload Base64 del JWT **senza verificare firma** | `quarkus-oidc` (`proactive: false`) verifica RS256/JWKS Keycloak → `SecurityIdentity` + `KeycloakRoleAugmentor`; `MessageDigest.isEqual` constant-time per ESP32 |
| **Concorrenza Pulsantiera & Piatti**    | Nessun lock DB: 3 postazioni ESP32 + Web potevano generare `orderNumber` duplicati o overselling `availablePlates`          | **`LockModeType.PESSIMISTIC_WRITE`** (`SELECT ... FOR UPDATE` su `stand_keypad_configs` *prima* del load L1 di `StandEntity`) + `INSERT ... ON CONFLICT` atomico |
| **Aggregazioni Analytics & Rating**     | Interfacce Spring Data Projection (`Object[]` / proxy JDK dinamici a runtime)                                               | **JPQL Constructor Expressions (`SELECT new ...Record(...)`)** su Java 25 `record` immutabili in 9 `PanacheRepositoryBase` build-time                            |
| **Caching In-Memory Multi-Edizione**    | `@Cacheable` / `@CacheEvict(allEntries=true)` Spring Cache (`SimpleKey` multi-parametro implicito)                          | `quarkus-cache` (**Caffeine** + metriche Micrometer): `@CacheResult` + `@CacheInvalidateAll` atomico sulle 5 cache correlate di catalogo/ricerca/recensioni      |
| **Audit Producer Kafka (`@Auditable`)** | `KafkaTemplate` + auto-configurazione Spring Kafka completa                                                                 | `kafka-clients` puro in `AuditKafkaConfig` → `KafkaProducerAuditPublisher`: zero overhead di canali Reactive Messaging inutilizzati per un solo producer         |
| **Contratto REST & Errori**             | 7 `@RestController` Spring MVC (`spring-mvc` OpenAPI) + `GlobalExceptionHandler`                                            | 7 `*Resource` Jakarta REST (`jaxrs-spec` da `api/stands-api.yaml` invariato) + `@RunOnVirtualThread` + `ProblemExceptionMappers` **RFC 7807** + **-50% RAM** K8s |

---

## 11. Deep-Dive Step 7: `saga-orchestrator` & Cloud Tuning (Checkpoint Atomici `REQUIRES_NEW`, Transactional Outbox `FOR UPDATE SKIP LOCKED` & SmallRye Fault Tolerance)

| Aspetto                                    | Prima (Spring Boot 4.0.6)                                                                                                   | Dopo (Quarkus 3.40.1.2 LTS)                                                                                                                                               |
|:-------------------------------------------|:----------------------------------------------------------------------------------------------------------------------------|:--------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| **Scope Transazionale vs I/O di Rete**     | **Bug critico:** singolo `@Transactional` esterno su `execute()` che teneva occupata 1 connessione JDBC durante HTTP remoti | **Zero connessioni JDBC durante I/O HTTP:** checkpoint atomici `TxType.REQUIRES_NEW` in `SagaPersistenceService` (`created_event_id` durevole prima dello Step 2)         |
| **Emissione Eventi Kafka (*Dual-Write*)**  | `TransactionSynchronization.afterCommit()` volatile in RAM: se il pod crashava o Kafka era giù, l'evento andava **perso**   | **Transactional Outbox Pattern** (`V2__saga_outbox_events.sql` JSONB + indice parziale `PENDING`): salvataggio atomico col DB + relay post-commit & `@Scheduled`          |
| **Concorrenza Multi-Replica sull'Outbox**  | Non presente (invio in-memory singolo thread)                                                                               | `SELECT ... WHERE status = 'PENDING' ORDER BY created_at FOR UPDATE SKIP LOCKED` in `SagaOutboxRepository`: zero contesa e zero invii duplicati tra pod K8s               |
| **Resilienza Client HTTP & Idempotenza**   | `RestClient` imperativo senza timeout espliciti, retry o circuit breaker                                                    | `@RegisterRestClient` + **SmallRye Fault Tolerance**: `@Timeout` + `@CircuitBreaker(skipOn=ClientErrorException)` su tutto; `@Retry` **solo** su `GET`/`DELETE` (no POST) |
| **Compensazione Idempotente (`DELETE`)**   | Qualsiasi errore HTTP durante `deleteEvent` marcava la saga `FAILED`                                                        | `404 NotFoundException` su `DELETE /v1/events/{id}` trattato come compensazione idempotente già applicata (`COMPENSATED`); `5xx` transitori ritentati con jitter          |
| **Impronta FinOps & Cloud Tuning Cluster** | 6 microservizi Spring Boot (`~256–512 MiB` RAM ciascuno) + `depends_on: service_healthy` rotto su container senza check     | **6/6 microservizi di dominio su Quarkus 3.40.1.2 LTS (`-50%` RAM K8s)**; nello Step 8 dismesso anche `gateway` JVM a favore di CNCF Gateway API v1                       |

---

## 12. Deep-Dive Step 8: Dismissione `gateway` JVM, Monorepo 100% Quarkus Puro & CNCF Kubernetes Gateway API v1

Completata la migrazione dei 6 microservizi di dominio, mantenere in vita il modulo `gateway` (Spring Cloud Gateway MVC)
e `common-observability` (Spring AOP) avrebbe significato pagare **tre tasse architetturali ingiustificate**:

1. **Doppio Reverse Proxy (*Double-Hop Tax*):** in Kubernetes ogni richiesta attraversava **Traefik** (edge proxy in Go)
   solo per essere inoltrata a **`gateway`** (secondo reverse proxy in Java/Tomcat) che la ri-serializzava verso il
   microservizio Quarkus target (`+1` hop TCP, `+256–512 MiB` RAM per replica, doppio punto di guasto).
2. **Inquinamento di Dominio nell'API Gateway:** `gateway` ospitava `PublicConfigController` (`GET /api/config/public`
   che esponeva `GOOGLE_MAPS_API_KEY`), violando il principio *"Smart Endpoints, Dumb Pipes"* — e causando persino un
   **bug reale su Kubernetes**, dove `/api/config/public` non era mappato nell'`Ingress` e cadeva nel fallback `/`
   dell'NGINX del Web Panel (restituendo `index.html` anziché JSON!).
3. **Dipendenza Ibrida Maven/Docker/CI:** `spring-boot-dependencies` nel `pom.xml` root, `Dockerfile` ibrido con
   `sh -c` e obbligo di avviare un container HashiCorp Vault in CI solo per far partire il contesto Spring nei test.

Nello **Step 8** abbiamo completato la transizione definitiva a un sistema **100% Quarkus + Kubernetes-native**:

| Dimensione                           | Vecchio Stack Ibrido (`Ingress v1` + `gateway` Spring Boot)                                           | Nuovo Stack Cloud-Native (**CNCF Kubernetes Gateway API v1** + **100% Quarkus 3.40.1.2 LTS**)                                                                               |
|:-------------------------------------|:------------------------------------------------------------------------------------------------------|:----------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| **Standard di Routing Kubernetes**   | `networking.k8s.io/v1` `Ingress` (limitato a host/path, estendibile solo con annotation proprietarie) | **`gateway.networking.k8s.io/v1`** (`GatewayClass`, `Gateway`, `HTTPRoute`): standard CNCF vendor-neutral portabile tra Traefik v3, Envoy Gateway, Cilium, GKE/EKS          |
| **Timeouts & URL Rewriting**         | Codice Java/YAML dentro `gateway` (`5s` CRUD, `20s` saghe, `/api/auth` fallback)                      | Dichiarativi nelle regole `HTTPRoute` (`timeouts.request: 5s` / `20s` su `/v1/sagas` e filtro nativo `URLRewrite` `/api/config/public -> /v1/stands/public-config`)         |
| **Bounded Context `public-config`**  | `PublicConfigController` dentro l'API Gateway (rotto su K8s!)                                         | Contratto API-First `GET /v1/stands/public-config` in `api/stands-api.yaml` (`StandsResource`), con alias zero-downtime `/api/config/public` riscritto all'edge             |
| **Sicurezza Non-Root (PSA) & Porte** | `Ingress` astratto dalla porta container                                                              | `Gateway` listener su `port: 8000` (`web`) e `port: 8443` (`websecure`) allineati agli `entryPoints` non-root (`UID 65532`) di Traefik v3, rimappati `80/443` dal `Service` |
| **Automazione TLS (`cert-manager`)** | Annotation `ingress` + solver `http01.ingress`                                                        | Annotation `cert-manager.io/cluster-issuer` sul `Gateway` (`tls.mode: Terminate`) + solver nativo **`http01.gatewayHTTPRoute`** nei `ClusterIssuer`                         |
| **Parità Sviluppo Locale (`:8080`)** | Avvio manuale di `GatewayApplication` da IDE                                                          | Container leggero **`traefik:v3.7.18`** (`~35 MiB` RAM) avviato da `docker compose up -d` su `:8080` (`docker/traefik/dynamic.yml`) con CORS `:4200` e OTLP Tempo           |
| **Build Monorepo, OCI & CI**         | `pom.xml` misto Quarkus/Spring, `Dockerfile` ibrido `sh -c`, container Vault in CI                    | **`pom.xml` 100% Quarkus 3.40.1.2 LTS puro**, `Dockerfile` `fast-jar` a 4 layer (`ENTRYPOINT ["java", "-jar", "/app/quarkus-run.jar"]` PID 1), CI autonoma zero-Vault       |
