-- ============================================================================
-- V4: screening audit trail.
--
-- Every screening the server answers is stored here with its request, its
-- results, the algorithm version and the dataset version it ran against.
-- Rows are append-only: triggers refuse UPDATE, DELETE and TRUNCATE. Each row
-- also carries the SHA-256 hash of its content chained to the previous row's
-- hash, so a row changed or removed outside the server shows up when the chain
-- is verified (GET /api/v1/audit/verify).
-- ============================================================================

CREATE TABLE screening_audit (
    seq               BIGINT           NOT NULL,
    id                UUID             NOT NULL,
    recorded_at       TIMESTAMPTZ      NOT NULL,
    kind              VARCHAR(40)      NOT NULL,
    batch_id          UUID,
    actor             VARCHAR(255),
    reference         VARCHAR(255),
    query             TEXT             NOT NULL,
    outcome           VARCHAR(20)      NOT NULL,
    match_count       INTEGER          NOT NULL,
    top_score         DOUBLE PRECISION,
    threshold         DOUBLE PRECISION NOT NULL,
    algorithm_version VARCHAR(255)     NOT NULL,
    dataset_version   VARCHAR(64)      NOT NULL,
    duration_ms       BIGINT           NOT NULL,
    request           TEXT             NOT NULL,
    result            TEXT             NOT NULL,
    dataset           TEXT             NOT NULL,
    prev_hash         CHAR(64)         NOT NULL,
    hash              CHAR(64)         NOT NULL,
    CONSTRAINT pk_screening_audit PRIMARY KEY (seq),
    CONSTRAINT uq_screening_audit_id UNIQUE (id)
);

CREATE INDEX idx_audit_recorded_at ON screening_audit (recorded_at);
CREATE INDEX idx_audit_batch       ON screening_audit (batch_id) WHERE batch_id IS NOT NULL;
CREATE INDEX idx_audit_reference   ON screening_audit (reference) WHERE reference IS NOT NULL;

-- The head of the hash chain: one row, locked by each append so concurrent
-- writers, on one server or several, take turns.
CREATE TABLE screening_audit_head (
    id   SMALLINT NOT NULL,
    seq  BIGINT   NOT NULL,
    hash CHAR(64) NOT NULL,
    CONSTRAINT pk_screening_audit_head PRIMARY KEY (id),
    CONSTRAINT ck_screening_audit_head_single CHECK (id = 1)
);

INSERT INTO screening_audit_head (id, seq, hash) VALUES (1, 0, repeat('0', 64));

CREATE FUNCTION screening_audit_append_only() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION 'screening_audit is append-only: % is not allowed', TG_OP;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_screening_audit_no_update
    BEFORE UPDATE OR DELETE ON screening_audit
    FOR EACH ROW EXECUTE FUNCTION screening_audit_append_only();

CREATE TRIGGER trg_screening_audit_no_truncate
    BEFORE TRUNCATE ON screening_audit
    FOR EACH STATEMENT EXECUTE FUNCTION screening_audit_append_only();
