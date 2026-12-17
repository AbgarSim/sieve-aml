-- ============================================================================
-- V8: alert handling (roadmap 4.4).
--
-- alert_decision holds each decision an analyst took on a hit: the hit is
-- confirmed as the customer, or cleared as a false positive. A decision is
-- tied to the screening it was taken on and to the customer's reference, and
-- keeps a digest of the listed record as it was: a clearance lasts only while
-- the list leaves the record unchanged. When a second reviewer is required,
-- alert_review holds their approval or rejection. Both tables are
-- append-only: a later decision on the same hit replaces an earlier one.
-- ============================================================================

CREATE TABLE alert_decision (
    id            UUID         NOT NULL,
    decided_at    TIMESTAMPTZ  NOT NULL,
    reference     VARCHAR(255) NOT NULL,
    list_source   VARCHAR(64)  NOT NULL,
    entity_id     VARCHAR(255) NOT NULL,
    entity_name   TEXT,
    record_digest CHAR(16),
    decision      VARCHAR(20)  NOT NULL,
    note          TEXT         NOT NULL,
    decided_by    VARCHAR(255) NOT NULL,
    screening_id  UUID         NOT NULL,
    needs_review  BOOLEAN      NOT NULL,
    audit_id      UUID,
    CONSTRAINT pk_alert_decision PRIMARY KEY (id),
    CONSTRAINT ck_alert_decision CHECK (decision IN ('CONFIRMED', 'CLEARED'))
);

CREATE INDEX idx_alert_decision_hit
    ON alert_decision (reference, list_source, entity_id, decided_at);
CREATE INDEX idx_alert_decision_pending ON alert_decision (decided_at) WHERE needs_review;

CREATE TABLE alert_review (
    id          UUID         NOT NULL,
    decision_id UUID         NOT NULL,
    reviewed_at TIMESTAMPTZ  NOT NULL,
    reviewer    VARCHAR(255) NOT NULL,
    approved    BOOLEAN      NOT NULL,
    note        TEXT,
    audit_id    UUID,
    CONSTRAINT pk_alert_review PRIMARY KEY (id),
    CONSTRAINT uq_alert_review_decision UNIQUE (decision_id),
    CONSTRAINT fk_alert_review_decision FOREIGN KEY (decision_id) REFERENCES alert_decision (id)
);

CREATE FUNCTION alert_decision_append_only() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION '% is append-only: % is not allowed', TG_TABLE_NAME, TG_OP;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_alert_decision_no_update
    BEFORE UPDATE OR DELETE ON alert_decision
    FOR EACH ROW EXECUTE FUNCTION alert_decision_append_only();
CREATE TRIGGER trg_alert_decision_no_truncate
    BEFORE TRUNCATE ON alert_decision
    FOR EACH STATEMENT EXECUTE FUNCTION alert_decision_append_only();
CREATE TRIGGER trg_alert_review_no_update
    BEFORE UPDATE OR DELETE ON alert_review
    FOR EACH ROW EXECUTE FUNCTION alert_decision_append_only();
CREATE TRIGGER trg_alert_review_no_truncate
    BEFORE TRUNCATE ON alert_review
    FOR EACH STATEMENT EXECUTE FUNCTION alert_decision_append_only();

-- A monitoring change on a hit the customer is cleared for is logged but not
-- sent to the webhook.
ALTER TABLE monitoring_event ADD COLUMN cleared BOOLEAN NOT NULL DEFAULT FALSE;
