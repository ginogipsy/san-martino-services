-- Transactional Outbox Pattern per garantire consistenza atomica tra stato della saga su PostgreSQL
-- ed emissione At-Least-Once di SagaEvent su Kafka (zero dual-write).
CREATE TABLE saga_outbox_events
(
    id             UUID PRIMARY KEY,
    saga_id        UUID         NOT NULL REFERENCES saga_instances (id) ON DELETE CASCADE,
    topic          VARCHAR(150) NOT NULL,
    event_key      VARCHAR(100) NOT NULL,
    payload        JSONB        NOT NULL,
    correlation_id VARCHAR(128),
    status         VARCHAR(20)  NOT NULL,
    attempts       INT          NOT NULL DEFAULT 0,
    last_error     TEXT,
    created_at     TIMESTAMPTZ  NOT NULL,
    published_at   TIMESTAMPTZ,
    CONSTRAINT chk_saga_outbox_status CHECK (status IN ('PENDING', 'PUBLISHED'))
);

-- Indice parziale sui soli record in coda: esclude i record storici gia' pubblicati (costo O(1) per il relay).
CREATE INDEX idx_saga_outbox_pending ON saga_outbox_events (created_at ASC)
    WHERE status = 'PENDING';
