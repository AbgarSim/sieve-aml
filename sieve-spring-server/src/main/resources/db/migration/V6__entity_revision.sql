-- ============================================================================
-- V6: record revisions, so the data of any past dataset version can be rebuilt
-- and a past screening re-run against it (roadmap 4.2).
--
-- Each row is one content of one record, valid from the dataset version that
-- brought it in (from_version) until the version that changed or removed it
-- (to_version, NULL while current). The records of version N are the rows with
-- from_version <= N and (to_version IS NULL OR to_version > N).
-- ============================================================================

CREATE TABLE entity_revision (
    id           BIGSERIAL    NOT NULL,
    entity_id    VARCHAR(255) NOT NULL,
    list_source  VARCHAR(50)  NOT NULL,
    from_version BIGINT       NOT NULL,
    to_version   BIGINT,
    data         JSONB        NOT NULL,
    CONSTRAINT pk_entity_revision PRIMARY KEY (id)
);

CREATE UNIQUE INDEX uq_entity_revision_open ON entity_revision (entity_id) WHERE to_version IS NULL;
CREATE INDEX idx_entity_revision_from ON entity_revision (from_version);
CREATE INDEX idx_entity_revision_to   ON entity_revision (to_version);
