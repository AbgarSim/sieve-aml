-- ============================================================================
-- V9: data quality reports (roadmap 4.5).
--
-- Each dataset version gets a quality report for every list it changed:
-- record count, pass or fail, and the checks as JSON. A list's latest report
-- is the one of the last version that changed it.
-- ============================================================================

CREATE TABLE dataset_quality (
    version     BIGINT       NOT NULL,
    list_source VARCHAR(64)  NOT NULL,
    checked_at  TIMESTAMPTZ  NOT NULL,
    records     INTEGER      NOT NULL,
    passed      BOOLEAN      NOT NULL,
    report      TEXT         NOT NULL,
    CONSTRAINT pk_dataset_quality PRIMARY KEY (version, list_source)
);

CREATE INDEX idx_dataset_quality_source ON dataset_quality (list_source, version DESC);
