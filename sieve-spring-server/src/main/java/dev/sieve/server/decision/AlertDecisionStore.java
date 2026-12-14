package dev.sieve.server.decision;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Decisions on hits and their reviews, in tables {@code alert_decision} and {@code alert_review}.
 */
public class AlertDecisionStore {

    private static final String SELECT =
            "SELECT d.id, d.decided_at, d.reference, d.list_source, d.entity_id, d.entity_name,"
                    + " d.record_digest, d.decision, d.note, d.decided_by, d.screening_id,"
                    + " d.needs_review, d.audit_id, r.id AS review_id, r.reviewed_at, r.reviewer,"
                    + " r.approved, r.note AS review_note, r.audit_id AS review_audit_id"
                    + " FROM alert_decision d LEFT JOIN alert_review r ON r.decision_id = d.id";

    private final JdbcTemplate jdbc;

    /**
     * Creates the store.
     *
     * @param jdbc access to the database
     */
    public AlertDecisionStore(JdbcTemplate jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc must not be null");
    }

    /**
     * Stores a decision.
     *
     * @param d the decision, without a review
     */
    public void insert(AlertDecision d) {
        jdbc.update(
                "INSERT INTO alert_decision (id, decided_at, reference, list_source, entity_id,"
                        + " entity_name, record_digest, decision, note, decided_by, screening_id,"
                        + " needs_review, audit_id) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                d.id(),
                Timestamp.from(d.decidedAt()),
                d.reference(),
                d.list(),
                d.entityId(),
                d.entityName(),
                d.recordDigest(),
                d.decision(),
                d.note(),
                d.decidedBy(),
                d.screeningId(),
                d.needsReview(),
                d.auditId());
    }

    /**
     * Stores the review of a decision.
     *
     * @param decisionId the decision
     * @param review the review
     * @return {@code false} when the decision already had one
     */
    public boolean insertReview(UUID decisionId, DecisionReview review) {
        try {
            jdbc.update(
                    "INSERT INTO alert_review (id, decision_id, reviewed_at, reviewer, approved,"
                            + " note, audit_id) VALUES (?, ?, ?, ?, ?, ?, ?)",
                    review.id(),
                    decisionId,
                    Timestamp.from(review.reviewedAt()),
                    review.reviewer(),
                    review.approved(),
                    review.note(),
                    review.auditId());
            return true;
        } catch (DuplicateKeyException e) {
            return false;
        }
    }

    /**
     * Finds one decision.
     *
     * @param id the decision's id
     * @return the decision with its review, if stored
     */
    public Optional<AlertDecision> find(UUID id) {
        return jdbc.query(SELECT + " WHERE d.id = ?", (rs, i) -> read(rs), id).stream().findFirst();
    }

    /**
     * Lists decisions, newest first.
     *
     * @param reference only this customer's, or {@code null}
     * @param pendingOnly only decisions waiting for a second reviewer
     * @param before only decisions taken before this time, for paging, or {@code null}
     * @param limit how many at most
     * @return the decisions
     */
    public List<AlertDecision> list(
            String reference, boolean pendingOnly, Instant before, int limit) {
        StringBuilder sql = new StringBuilder(SELECT).append(" WHERE TRUE");
        List<Object> args = new ArrayList<>();
        if (reference != null) {
            sql.append(" AND d.reference = ?");
            args.add(reference);
        }
        if (pendingOnly) {
            sql.append(" AND d.needs_review AND r.id IS NULL");
        }
        if (before != null) {
            sql.append(" AND d.decided_at < ?");
            args.add(Timestamp.from(before));
        }
        sql.append(" ORDER BY d.decided_at DESC, d.id LIMIT ?");
        args.add(limit);
        return jdbc.query(sql.toString(), (rs, i) -> read(rs), args.toArray());
    }

    /**
     * The decision in force for each of a customer's hits: the latest one that needs no review or
     * was approved. Pending and rejected decisions leave the one before in place.
     *
     * @param reference the customer
     * @return decisions by {@code LIST/id}
     */
    public Map<String, AlertDecision> inForce(String reference) {
        Map<String, AlertDecision> byKey = new LinkedHashMap<>();
        for (AlertDecision d :
                jdbc.query(
                        SELECT
                                + " WHERE d.reference = ? AND (NOT d.needs_review OR r.approved)"
                                + " ORDER BY d.decided_at, d.id",
                        (rs, i) -> read(rs),
                        reference)) {
            byKey.put(d.key(), d);
        }
        return byKey;
    }

    private static AlertDecision read(ResultSet rs) throws SQLException {
        UUID reviewId = rs.getObject("review_id", UUID.class);
        DecisionReview review =
                reviewId == null
                        ? null
                        : new DecisionReview(
                                reviewId,
                                rs.getTimestamp("reviewed_at").toInstant(),
                                rs.getString("reviewer"),
                                rs.getBoolean("approved"),
                                rs.getString("review_note"),
                                rs.getObject("review_audit_id", UUID.class));
        return new AlertDecision(
                rs.getObject("id", UUID.class),
                rs.getTimestamp("decided_at").toInstant(),
                rs.getString("reference"),
                rs.getString("list_source"),
                rs.getString("entity_id"),
                rs.getString("entity_name"),
                rs.getString("record_digest"),
                rs.getString("decision"),
                rs.getString("note"),
                rs.getString("decided_by"),
                rs.getObject("screening_id", UUID.class),
                rs.getBoolean("needs_review"),
                rs.getObject("audit_id", UUID.class),
                review);
    }
}
