-- ============================================================================
-- V7: ongoing monitoring of customer portfolios (roadmap 4.3).
--
-- monitored_customer holds each customer the caller asked to monitor, with
-- the screening request it is re-screened with. monitoring_hit holds the hits
-- each customer has now, so a re-screen after a dataset change can tell new,
-- changed and removed hits apart. monitoring_event keeps every such change;
-- it is append-only, like the audit trail.
-- ============================================================================

CREATE TABLE monitored_customer (
    reference            VARCHAR(255) NOT NULL,
    name                 TEXT         NOT NULL,
    request              TEXT         NOT NULL,
    added_at             TIMESTAMPTZ  NOT NULL,
    added_by             VARCHAR(255),
    last_screened_at     TIMESTAMPTZ  NOT NULL,
    last_dataset_version VARCHAR(64),
    last_audit_id        UUID,
    CONSTRAINT pk_monitored_customer PRIMARY KEY (reference)
);

CREATE TABLE monitoring_hit (
    reference             VARCHAR(255)     NOT NULL,
    list_source           VARCHAR(64)      NOT NULL,
    entity_id             VARCHAR(255)     NOT NULL,
    name                  TEXT             NOT NULL,
    score                 DOUBLE PRECISION NOT NULL,
    record_digest         CHAR(16)         NOT NULL,
    first_seen_at         TIMESTAMPTZ      NOT NULL,
    first_dataset_version VARCHAR(64),
    CONSTRAINT pk_monitoring_hit PRIMARY KEY (reference, list_source, entity_id),
    CONSTRAINT fk_monitoring_hit_customer FOREIGN KEY (reference)
        REFERENCES monitored_customer (reference) ON DELETE CASCADE
);

CREATE TABLE monitoring_event (
    id              BIGSERIAL        NOT NULL,
    at              TIMESTAMPTZ      NOT NULL,
    run_id          UUID,
    cause           VARCHAR(20)      NOT NULL,
    reference       VARCHAR(255)     NOT NULL,
    change          VARCHAR(20)      NOT NULL,
    list_source     VARCHAR(64)      NOT NULL,
    entity_id       VARCHAR(255)     NOT NULL,
    name            TEXT             NOT NULL,
    score           DOUBLE PRECISION,
    previous_score  DOUBLE PRECISION,
    dataset_version VARCHAR(64),
    audit_id        UUID,
    CONSTRAINT pk_monitoring_event PRIMARY KEY (id)
);

CREATE INDEX idx_monitoring_event_reference ON monitoring_event (reference, id);

CREATE FUNCTION monitoring_event_append_only() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION 'monitoring_event is append-only: % is not allowed', TG_OP;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_monitoring_event_no_update
    BEFORE UPDATE OR DELETE ON monitoring_event
    FOR EACH ROW EXECUTE FUNCTION monitoring_event_append_only();

CREATE TRIGGER trg_monitoring_event_no_truncate
    BEFORE TRUNCATE ON monitoring_event
    FOR EACH STATEMENT EXECUTE FUNCTION monitoring_event_append_only();
