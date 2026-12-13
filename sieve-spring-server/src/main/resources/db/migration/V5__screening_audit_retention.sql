-- ============================================================================
-- V5: retention for the screening audit trail.
--
-- Records older than the configured retention period may be removed, oldest
-- first, by the server's purge job only: it sets sieve.audit_purge = 'on' for
-- its own transaction, and the trigger lets DELETE through only then. UPDATE
-- and TRUNCATE stay refused. Each purge leaves a checkpoint with the position
-- and hash of the last removed record, so the chain is still verified from
-- the first kept record.
-- ============================================================================

CREATE TABLE screening_audit_purge (
    id          BIGSERIAL   NOT NULL,
    purged_at   TIMESTAMPTZ NOT NULL,
    older_than  TIMESTAMPTZ NOT NULL,
    up_to_seq   BIGINT      NOT NULL,
    up_to_hash  CHAR(64)    NOT NULL,
    records     BIGINT      NOT NULL,
    CONSTRAINT pk_screening_audit_purge PRIMARY KEY (id)
);

CREATE OR REPLACE FUNCTION screening_audit_append_only() RETURNS trigger AS $$
BEGIN
    IF TG_OP = 'DELETE' AND current_setting('sieve.audit_purge', true) = 'on' THEN
        RETURN OLD;
    END IF;
    RAISE EXCEPTION 'screening_audit is append-only: % is not allowed', TG_OP;
END;
$$ LANGUAGE plpgsql;

CREATE FUNCTION screening_audit_purge_append_only() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION 'screening_audit_purge is append-only: % is not allowed', TG_OP;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_screening_audit_purge_no_update
    BEFORE UPDATE OR DELETE ON screening_audit_purge
    FOR EACH ROW EXECUTE FUNCTION screening_audit_purge_append_only();

CREATE TRIGGER trg_screening_audit_purge_no_truncate
    BEFORE TRUNCATE ON screening_audit_purge
    FOR EACH STATEMENT EXECUTE FUNCTION screening_audit_purge_append_only();
