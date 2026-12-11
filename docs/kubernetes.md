# Infrastruttura Kubernetes — San Martino

Architettura, manifest e script di automazione per il deploy in locale (Kind) e in cloud del sistema a microservizi **"Le cantine di San Martino"**.

---

## 1. Architettura & Struttura `k8s/`

La configurazione è gestita con **Kustomize** nativo e organizzata in layer componibili nel repository `san-martino-services`:

```text
k8s/
├── base/                                # Manifest applicativi comuni a tutti gli ambienti
│   ├── apps/                            # 6 microservizi Quarkus 3.40.1.2 LTS + user-panel (Angular 21 / NGINX)
│   ├── common-config.yaml               # ConfigMap di runtime (logging, profili, env)
│   ├── gateway.yaml                     # CNCF Gateway API v1 `Gateway` (`sanmartino`, listener HTTP `port: 8000`)
│   ├── routes.yaml                      # CNCF Gateway API v1 `HTTPRoute` (`sanmartino-api` + `sanmartino-panel`)
│   ├── namespace.yaml                   # Namespace `sanmartino` con Pod Security Admission (`restricted`)
│   └── quarkus-defaults.yaml            # Patch condivisa Quarkus (probe `/q/health/*`, `/q/metrics`, securityContext non-root)
├── components/                          # Componenti opzionali attivabili negli overlay
│   ├── infra-local/                     # 4 database PostgreSQL 17-alpine + Apache Kafka 3.8 KRaft
│   ├── keycloak/                        # Keycloak 26.8.2 con realm export montato
│   ├── vault-dev/                       # HashiCorp Vault 1.21 in dev mode con sidecar di seed
│   ├── vault-k8s-auth/                  # ServiceAccount + projected JWT audience `vault` (`quarkus-patch.yaml`)
│   └── observability/                   # Prometheus v3.2, Loki 3.4, Tempo, Grafana 11.6, Grafana Alloy v1.21
├── kind/                                # Configurazione cluster Kind locale e Gateway Controller Traefik
│   ├── cluster.yaml                     # Nodo v1.35.8 con port mapping host 80 e 8080 (127.0.0.1)
│   └── traefik/                         # Traefik v3.7.18 (`GatewayClass` `traefik`, `--providers.kubernetesgateway=true`, OTLP)
└── overlays/
    ├── local/                           # Overlay per sviluppo locale (Kind)
    │   ├── grafana-route.yaml           # `HTTPRoute` `grafana.sanmartino.local` -> `grafana:3000`
    │   ├── kustomization.yaml           # Include tutti i componenti locali + hostname `sanmartino.local`
    │   └── secrets/                     # Generati automaticamente da k8s-dev-up.sh (ignorati da git)
    └── cloud/                           # Overlay per ambienti di produzione / cloud (GKE, EKS, DO)
        ├── cluster/                     # cert-manager ClusterIssuers con solver `http01.gatewayHTTPRoute`
        ├── availability.yaml            # PodDisruptionBudget e HorizontalPodAutoscaler (HPA)
        ├── scaling.yaml                 # Repliche e TopologySpreadConstraints (distribuzione su nodi)
        ├── quarkus-resources.yaml       # CPU e Memory requests/limits ottimizzati Quarkus (-50% RAM)
        ├── gateway-tls.yaml             # Listener HTTPS (`port: 8443`) + `cert-manager.io/cluster-issuer` sul `Gateway`
        ├── grafana-route.yaml           # `HTTPRoute` HTTPS per `grafana.sanmartino.example.com`
        └── vault-auth.yaml              # ServiceAccount Reviewer per Vault Kubernetes Auth
```

---

## 2. Routing Edge con CNCF Kubernetes Gateway API v1

Il sistema adotta lo standard ufficiale **CNCF Kubernetes Gateway API v1 (`gateway.networking.k8s.io/v1`)** su **Traefik
v3.7.18**, eliminando il legacy `Ingress v1` e il doppio reverse proxy JVM (`gateway` Spring Cloud Gateway):

- **`GatewayClass` (`traefik`):** registrata dal controller Traefik (`traefik.io/gateway-controller`).
- **`Gateway` (`sanmartino`):** definisce i listener di ingresso nel namespace `sanmartino`. Poiché Traefik gira come
  utente non-root (`UID 65532`, conforme a Pod Security Admission `restricted`), le porte dei `listeners` del `Gateway`
  coincidono con gli `entryPoints` interni del container (`8000` per `web`, `8443` per `websecure`), mentre il
  `Service` Kubernetes rimappa trasparentemente `80 -> 8000` e `443 -> 8443`.
- **`HTTPRoute` (`sanmartino-api` & `sanmartino-panel`):**
    - `/v1/events` → `events-service:8081` (`timeouts.request: 5s`)
    - `/v1/stands` → `stands-service:8082` (`timeouts.request: 5s`)
    - `/v1/sagas` → `saga-orchestrator:8083` (`timeouts.request: 20s` per saghe multi-step + compensazioni)
    - `/v1/auth` e `/api/auth` → `auth-service:8085` (`timeouts.request: 5s`)
    - `/v1/audit-logs` → `audit-service:8086` (`timeouts.request: 5s`)
    - `/api/config/public` → filtro nativo `URLRewrite` (`ReplaceFullPath` → `/v1/stands/public-config`) verso
      `stands-service:8082`
    - `/` → `user-panel:8080` (SPA Angular 21 su NGINX unprivileged)

---

## 3. Sviluppo Locale con Kind

### Prerequisiti
- **Docker** 20.10+ (o Docker Desktop)
- **kubectl** v1.30+
- **kind** v0.25+

### Avvio dell'ambiente locale
Lo script `scripts/k8s-dev-up.sh` automatizza l'intero ciclo di bootstrap:
1. Crea il cluster Kind `sanmartino-local` se non esiste.
2. Genera credenziali casuali sicure per i 4 database applicativi, Keycloak, Grafana e Vault in
   `k8s/overlays/local/secrets/`.
3. Compila e carica nel cluster le immagini dei **6 microservizi Quarkus 3.40.1.2 LTS** (`fast-jar`) e del pannello
   Angular.
4. Installa le CRD ufficiali **Kubernetes Gateway API `v1.2.1`** (`standard-install.yaml`), attende
   `condition=Established` e distribuisce **Traefik v3.7.18**.
5. Applica i manifesti in tre fasi ordinate:
    - **Fase 1:** Database PostgreSQL 17, Kafka KRaft e Vault dev.
    - **Fase 2:** Keycloak 26.8 e stack di osservabilità (Prometheus, Loki, Tempo, Alloy, Grafana).
    - **Fase 3:** I 6 microservizi Quarkus, `Gateway`, `HTTPRoute` e `user-panel`, seguiti dagli smoke test HTTP
      end-to-end.

```bash
# Avvio ambiente locale
./scripts/k8s-dev-up.sh
```

Aggiungi a `/etc/hosts`:

```text
127.0.0.1 sanmartino.local grafana.sanmartino.local
```

### Endpoints locali
- **Web App:** [http://sanmartino.local](http://sanmartino.local)
- **API Edge (`Gateway API`):** [http://sanmartino.local/v1](http://sanmartino.local/v1) (`events`, `stands`, `sagas`,
  `auth`, `audit-logs`)
- **Grafana UI:** [http://grafana.sanmartino.local](http://grafana.sanmartino.local)
- **Android Debug Endpoint:** `http://127.0.0.1:8080/` (con `./gradlew adbReverse`)

### Spegnimento
```bash
# Elimina il cluster Kind
./scripts/k8s-dev-down.sh

# Elimina il cluster e rimuove i file di segreti generati
./scripts/k8s-dev-down.sh --purge
```

### Kind vs Docker Compose: Quando usare cosa

| Scenario                          | Strumento consigliato              | Comando                   | Note                                                                                                                                                                    |
|-----------------------------------|------------------------------------|---------------------------|-------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| **Sviluppo rapido & Live-Coding** | **Docker Compose** + `quarkus:dev` | `docker compose up -d`    | Avvia DB, Kafka, Keycloak, Vault, LGTM e **Traefik edge su `:8080`**. Permette di lanciare i microservizi con `./mvnw -pl <svc> quarkus:dev` e live-reload sub-secondo. |
| **Test E2E & Validazione K8s**    | **Kubernetes (Kind)**              | `./scripts/k8s-dev-up.sh` | Compila e avvia i 6 microservizi Quarkus, Gateway API v1 su Traefik, user-panel Angular, Alloy e policy PSA `restricted`. Replica fedelmente il cloud.                  |

> [!WARNING]
> **Conflitto porte host:** Poiché sia Kind che Docker Compose espongono porte comuni (`8080`, `8200`, `9080`), **non eseguirli contemporaneamente**. Per passare da Kind a Compose: `./scripts/k8s-dev-down.sh && docker compose up -d`. Per tornare a Kind: `docker compose down && ./scripts/k8s-dev-up.sh`.

---

## 4. Connettività App Android & Client

### Risoluzione Loopback e API 36+
Sulle immagini emulatore Android con API 36+, le **Local Network Protections** bloccano il routing convenzionale verso la subnet `10.0.2.2`.
Per questo motivo:

1. Sia il cluster Kind sia Docker Compose espongono Traefik sulla porta `8080` di `127.0.0.1`.
2. L'app Android punta a `http://127.0.0.1:8080/`.
3. Con l'emulatore avviato, eseguire nel repository Android `./gradlew adbReverse` (`adb reverse tcp:8080 tcp:8080`),
   instradando le chiamate direttamente a Traefik sull'host.

### User Panel Web

Il pannello Angular utilizza percorsi relativi (`/v1/*`). Quando servito da NGINX dietro il `Gateway` Traefik (o tramite
il dev server `:4200` verso Traefik `:8080`), risolve tutte le API senza accoppiamento di host.

---

## 5. Gestione Segreti & HashiCorp Vault (`quarkus-vault`)

- **In locale (`components/vault-dev`):** Vault gira in memoria con un sidecar che esegue `configure.sh` e
  `seed-secrets.sh` al boot per i 6 microservizi Quarkus.
- **In cloud (`components/vault-k8s-auth` & `overlays/cloud`):**
    - Ogni microservizio monta il token proiettato della propria `ServiceAccount` con audience `vault`
      (`quarkus-patch.yaml`).
    - `quarkus-vault` invia il JWT proiettato a `auth/kubernetes/login` tramite
      `QUARKUS_VAULT_AUTHENTICATION_KUBERNETES_ROLE` senza alcun token statico.

---

## 6. Osservabilità & Overlay Cloud (Produzione)

- **Prometheus v3.2:** Scopre automaticamente i pod Quarkus annotati con `prometheus.io/scrape: "true"` su `/q/metrics`
  (`quarkus-defaults.yaml`) e Traefik su `:8090/metrics`.
- **Tracing OTLP End-to-End:** Traefik propaga/inizializza gli span OpenTelemetry OTLP gRPC verso `tempo:4317`,
  continuati da `quarkus-opentelemetry` e `common-observability-quarkus` fino a Kafka.
- **Loki 3.4 & Grafana Alloy v1.21:** Alloy gira come `Deployment` non-root compatibile con PSA `restricted`
  raccogliendo i log JSON ECS via API Kubernetes.
- **Overlay Cloud (`k8s/overlays/cloud`):**
    1. **cert-manager & Gateway TLS:** `gateway-tls.yaml` aggiunge l'annotazione
       `cert-manager.io/cluster-issuer: letsencrypt-prod` e i listener HTTPS (`port: 8443`, `tls.mode: Terminate`) al
       `Gateway`, risolti dai `ClusterIssuer` con solver nativo **`http01.gatewayHTTPRoute`**.
    2. **FinOps & Resilienza:** `quarkus-resources.yaml` dimezza l'impronta RAM (`128Mi–256Mi` request) sui 6
       microservizi Quarkus; `availability.yaml` e `scaling.yaml` configurano `PodDisruptionBudget`,
       `HorizontalPodAutoscaler` (`auth-service`, `events-service`, `stands-service`) e `TopologySpreadConstraints`.
    3. **Verifica statica dei 5 target Kustomize:**
       ```bash
       kubectl kustomize k8s/base > /dev/null
       kubectl kustomize k8s/kind/traefik > /dev/null
       kubectl kustomize k8s/overlays/local > /dev/null
       kubectl kustomize k8s/overlays/cloud > /dev/null
       kubectl kustomize k8s/overlays/cloud/cluster > /dev/null
       ```
