### Guida alla Gestione dei Segreti con HashiCorp Vault e Quarkus 3.40 LTS

Questa guida documenta la configurazione dei **6 microservizi Quarkus 3.40.1.2 LTS**
(`io.quarkiverse.vault:quarkus-vault`) per il recupero dei segreti da **HashiCorp Vault KV v2**, sia in sviluppo locale
(`%dev`, Token Auth) sia su Kubernetes/Cloud (`%prod`, Kubernetes ServiceAccount Auth), mantenendo i test `@QuarkusTest`
(`%test`) 100% autonomi senza Vault.

---

#### 1. **Prerequisiti CLI Vault**

Per interagire manualmente con Vault tramite CLI:

* **`VAULT_ADDR`**: `http://127.0.0.1:8200`
* **`VAULT_TOKEN`**: token di autenticazione (`my-root-token` **esclusivamente** in sviluppo locale; in produzione si
  usa Kubernetes Auth).

---

#### 2. **Configurazione Quarkus per Vault (`application.yaml`)**

Ogni microservizio configura `quarkus-vault` separando nettamente i profili `%dev`, `%test` e `%prod`:

```yaml
quarkus:
  vault:
    url: ${QUARKUS_VAULT_URL:http://localhost:8200}
    secret-config-kv-path: <NOME_SERVIZIO> # legge secret/<NOME_SERVIZIO> su KV v2

"%dev":
  quarkus:
    vault:
      authentication:
        client-token: ${QUARKUS_VAULT_AUTHENTICATION_CLIENT_TOKEN:my-root-token}

"%test":
  quarkus:
    vault:
      devservices:
        enabled: false
  # In %test Vault non viene contattato: DB e Kafka sono forniti da Quarkus Dev Services / KafkaCompanion.

"%prod":
  quarkus:
    vault:
      url: ${QUARKUS_VAULT_URL:http://vault:8200}
      # In Docker Compose viene passato QUARKUS_VAULT_AUTHENTICATION_CLIENT_TOKEN;
      # in Kubernetes `k8s/components/vault-k8s-auth/quarkus-patch.yaml` inietta
      # QUARKUS_VAULT_AUTHENTICATION_KUBERNETES_ROLE e il token JWT proiettato con audience `vault`.
```

---

#### 3. **Mappa Segreti KV v2 dei 6 Microservizi (`secret/<servizio>`)**

> **Fonte di verità automatica:** in locale `docker compose up -d` popola questi segreti tramite il container
> `vault-init`, mentre su Kind lo fa `k8s/components/vault-dev/scripts/seed-secrets.sh`.

```sh
# 1. auth-service (100% stateless — nessun DB locale)
vault kv put secret/auth-service \
    quarkus.oidc.auth-server-url=http://localhost:9080/realms/san-martino \
    keycloak.server-url=http://localhost:9080 \
    keycloak.realm=san-martino \
    keycloak.client-id=admin-cli-wrapper \
    keycloak.client-secret=YOUR_CLIENT_SECRET_PLACEHOLDER

# 2. events-service (Agroal PostgreSQL 17 + Kafka Audit)
vault kv put secret/events-service \
    quarkus.datasource.jdbc.url=jdbc:postgresql://localhost:5433/events \
    quarkus.datasource.username=events \
    quarkus.datasource.password=events \
    kafka.bootstrap.servers=localhost:9092

# 3. stands-service (Agroal PostgreSQL 17 + OIDC + Kafka Audit + Public Config Google Maps)
vault kv put secret/stands-service \
    quarkus.datasource.jdbc.url=jdbc:postgresql://localhost:5434/stands \
    quarkus.datasource.username=stands \
    quarkus.datasource.password=stands \
    quarkus.oidc.auth-server-url=http://localhost:9080/realms/san-martino \
    kafka.bootstrap.servers=localhost:9092 \
    GOOGLE_MAPS_API_KEY=YOUR_GOOGLE_MAPS_API_KEY

# 4. saga-orchestrator (Agroal PostgreSQL 17 + SmallRye REST Clients + Transactional Outbox Kafka)
vault kv put secret/saga-orchestrator \
    quarkus.datasource.jdbc.url=jdbc:postgresql://localhost:5435/saga \
    quarkus.datasource.username=saga \
    quarkus.datasource.password=saga \
    clients.events-base-url=http://localhost:8081 \
    clients.stands-base-url=http://localhost:8082 \
    kafka.bootstrap.servers=localhost:9092

# 5. notifications-service (SmallRye Kafka + FCM)
vault kv put secret/notifications-service \
    kafka.bootstrap.servers=localhost:9092 \
    sanmartino.fcm.credentials-path=/var/run/secrets/fcm/service-account.json

# 6. audit-service (Agroal PostgreSQL 17 + SmallRye Kafka + OIDC ROLE_ADMIN)
vault kv put secret/audit-service \
    quarkus.datasource.jdbc.url=jdbc:postgresql://localhost:5438/audit \
    quarkus.datasource.username=audit \
    quarkus.datasource.password=audit \
    quarkus.oidc.auth-server-url=http://localhost:9080/realms/san-martino \
    kafka.bootstrap.servers=localhost:9092
```

---

#### 4. **Esecuzione Comandi Vault tramite Container Docker**

```sh
docker exec -e VAULT_ADDR='http://127.0.0.1:8200' -e VAULT_TOKEN='my-root-token' \
  san-martino-vault vault kv get secret/stands-service
```

---

#### 5. **Integrazione con Kubernetes (Kubernetes Auth Method)**

Nel cluster Kubernetes (`k8s/components/vault-k8s-auth` e `k8s/overlays/cloud`), nessun token statico è presente nei
pod:

1. **ServiceAccount dedicata:** ogni servizio gira con la propria `ServiceAccount` (`auth-service`, `events-service`,
   `stands-service`, `saga-orchestrator`, `notifications-service`, `audit-service`).
2. **Projected ServiceAccount Token (`quarkus-patch.yaml`):** il pod monta un token JWT firmato dal cluster con audience
   `vault` e TTL `3600s` su `/var/run/secrets/vault/token`.
3. **Autenticazione trasparente `quarkus-vault`:** `QUARKUS_VAULT_AUTHENTICATION_KUBERNETES_ROLE=<service>` e
   `QUARKUS_VAULT_AUTHENTICATION_KUBERNETES_JWT_TOKEN_PATH=/var/run/secrets/vault/token` autenticano il pod su
   `auth/kubernetes/login`.
4. **Least-Privilege ACL (`configure.sh`):** ogni ruolo Kubernetes su Vault ha permesso `read` esclusivamente sul
   proprio prefisso `secret/data/<service>*`.

